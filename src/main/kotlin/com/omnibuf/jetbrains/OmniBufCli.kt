package com.omnibuf.jetbrains

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class CliErrorCode {
    ENOENT,
    FAILED,
}

data class DecodeOptions(
    val cliPath: String = "omnibuf",
    val schemaPath: String = "",
    val messageType: String = "",
    val timeoutMs: Long = OmniBufCli.DEFAULT_TIMEOUT_MS,
    val maxBufferBytes: Int = OmniBufCli.MAX_CLI_BUFFER_BYTES,
)

data class EncodeOptions(
    val cliPath: String = "omnibuf",
    val schemaPath: String = "",
    val messageType: String = "",
    val includeField0: Boolean = true,
    val deterministic: Boolean = false,
    val timeoutMs: Long = OmniBufCli.DEFAULT_TIMEOUT_MS,
    val maxBufferBytes: Int = OmniBufCli.MAX_CLI_BUFFER_BYTES,
)

data class QueryOptions(
    val cliPath: String = "omnibuf",
    val query: String,
    val schemaPath: String = "",
    val messageType: String = "",
    val compact: Boolean = false,
    val rawOutput: Boolean = false,
    val timeoutMs: Long = OmniBufCli.DEFAULT_TIMEOUT_MS,
    val maxBufferBytes: Int = OmniBufCli.MAX_CLI_BUFFER_BYTES,
)

sealed interface DecodeOutcome {
    data class Ok(val json: String) : DecodeOutcome
    data class Err(val code: CliErrorCode, val message: String) : DecodeOutcome
}

sealed interface EncodeOutcome {
    data class Ok(val bytes: ByteArray) : EncodeOutcome {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Ok) return false
            return bytes.contentEquals(other.bytes)
        }

        override fun hashCode(): Int = bytes.contentHashCode()
    }

    data class Err(val code: CliErrorCode, val message: String) : EncodeOutcome
}

sealed interface QueryOutcome {
    data class Ok(val output: String) : QueryOutcome
    data class Err(val code: CliErrorCode, val message: String) : QueryOutcome
}

sealed interface VersionOutcome {
    data class Ok(val version: String, val resolvedBinary: Path) : VersionOutcome
    data class Err(val code: CliErrorCode, val message: String) : VersionOutcome
}

object OmniBufCli {
    const val DEFAULT_TIMEOUT_MS: Long = 15_000L
    const val MAX_CLI_BUFFER_BYTES: Int = 64 * 1024 * 1024

    const val INSTALL_BREW_CMD: String = "brew install omnibuf/tap/omnibuf"
    const val INSTALL_MISE_CMD: String = "mise use -g github:omnibuf/omnibuf-cli"

    private val IS_WINDOWS: Boolean =
        System.getProperty("os.name", "").lowercase(Locale.ROOT).contains("win")

    fun buildDecodeArgs(
        filePath: String,
        schemaPath: String = "",
        messageType: String = "",
    ): List<String> {
        val args = mutableListOf("decode")
        val schema = schemaPath.trim()
        val typeName = messageType.trim()
        if (schema.isNotEmpty()) {
            args.add("-s")
            args.add(schema)
        }
        if (typeName.isNotEmpty()) {
            args.add("-t")
            args.add(typeName)
        }
        args.add("-i")
        args.add(filePath)
        return args
    }

    fun buildDecodeStdinArgs(
        schemaPath: String = "",
        messageType: String = "",
    ): List<String> {
        val args = mutableListOf("decode")
        val schema = schemaPath.trim()
        val typeName = messageType.trim()
        if (schema.isNotEmpty()) {
            args.add("-s")
            args.add(schema)
        }
        if (typeName.isNotEmpty()) {
            args.add("-t")
            args.add(typeName)
        }
        return args
    }

    fun buildEncodeArgs(
        schemaPath: String = "",
        messageType: String = "",
        includeField0: Boolean = true,
        deterministic: Boolean = false,
    ): List<String> {
        val args = mutableListOf("encode")
        val schema = schemaPath.trim()
        val typeName = messageType.trim()
        if (schema.isNotEmpty()) {
            args.add("-s")
            args.add(schema)
            if (includeField0) {
                args.add("--field0")
            }
        } else {
            args.add(if (includeField0) "--field0" else "--no-field0")
        }
        if (typeName.isNotEmpty()) {
            args.add("-t")
            args.add(typeName)
        }
        if (deterministic) {
            args.add("--deterministic")
        }
        return args
    }

    fun buildQueryArgs(
        query: String,
        filePath: String? = null,
        schemaPath: String = "",
        messageType: String = "",
        compact: Boolean = false,
        rawOutput: Boolean = false,
    ): List<String> {
        val args = mutableListOf("decode", "-q", query)
        val schema = schemaPath.trim()
        val typeName = messageType.trim()
        if (schema.isNotEmpty()) {
            args.add("-s")
            args.add(schema)
        }
        if (typeName.isNotEmpty()) {
            args.add("-t")
            args.add(typeName)
        }
        if (compact) {
            args.add("-c")
        }
        if (rawOutput) {
            args.add("-r")
        }
        if (!filePath.isNullOrBlank()) {
            args.add("-i")
            args.add(filePath)
        }
        return args
    }

    fun resolveExecutable(
        configuredPath: String = "omnibuf",
        envPath: String? = System.getenv("PATH"),
        homeDir: String = System.getProperty("user.home", ""),
        extraSearchDirs: List<Path>? = null,
    ): Path? {
        val raw = configuredPath.trim().ifEmpty { "omnibuf" }
        val expanded = expandHome(raw, homeDir)

        if (expanded.contains('/') || expanded.contains('\\')) {
            val direct = runCatching { Paths.get(expanded) }.getOrNull() ?: return null
            return if (isExecutableFile(direct)) direct.toAbsolutePath().normalize() else null
        }

        val candidates = LinkedHashSet<Path>()
        if (!envPath.isNullOrBlank()) {
            for (entry in envPath.split(File.pathSeparatorChar)) {
                val trimmed = entry.trim()
                if (trimmed.isNotEmpty()) {
                    runCatching { Paths.get(expandHome(trimmed, homeDir)) }.getOrNull()?.let { candidates.add(it) }
                }
            }
        }

        val fallbacks = extraSearchDirs ?: defaultFallbackDirs(homeDir)
        candidates.addAll(fallbacks)

        val names = if (IS_WINDOWS && !expanded.lowercase(Locale.ROOT).endsWith(".exe")) {
            listOf(expanded, "$expanded.exe")
        } else {
            listOf(expanded)
        }

        for (dir in candidates) {
            for (name in names) {
                val probe = dir.resolve(name)
                if (isExecutableFile(probe)) {
                    return probe.toAbsolutePath().normalize()
                }
            }
        }

        return null
    }

    fun isAvailable(configuredPath: String = "omnibuf"): Boolean =
        resolveExecutable(configuredPath) != null

    fun decodeFile(filePath: Path, options: DecodeOptions = DecodeOptions()): DecodeOutcome {
        val args = buildDecodeArgs(filePath.toString(), options.schemaPath, options.messageType)
        return when (val res = runProcess(options.cliPath, args, null, options.timeoutMs, options.maxBufferBytes, "decode")) {
            is ProcessOutcome.Ok -> {
                val text = res.stdout.toString(StandardCharsets.UTF_8).trimEnd()
                DecodeOutcome.Ok(text.ifEmpty { "{}" })
            }
            is ProcessOutcome.Err -> DecodeOutcome.Err(res.code, res.message)
        }
    }

    fun decodeBytes(bytes: ByteArray, options: DecodeOptions = DecodeOptions()): DecodeOutcome {
        val args = buildDecodeStdinArgs(options.schemaPath, options.messageType)
        return when (val res = runProcess(options.cliPath, args, bytes, options.timeoutMs, options.maxBufferBytes, "decode")) {
            is ProcessOutcome.Ok -> {
                val text = res.stdout.toString(StandardCharsets.UTF_8).trimEnd()
                DecodeOutcome.Ok(text.ifEmpty { "{}" })
            }
            is ProcessOutcome.Err -> DecodeOutcome.Err(res.code, res.message)
        }
    }

    fun encodeJson(jsonText: String, options: EncodeOptions = EncodeOptions()): EncodeOutcome {
        val args = buildEncodeArgs(
            schemaPath = options.schemaPath,
            messageType = options.messageType,
            includeField0 = options.includeField0,
            deterministic = options.deterministic,
        )
        val inputBytes = jsonText.toByteArray(StandardCharsets.UTF_8)
        return when (val res = runProcess(options.cliPath, args, inputBytes, options.timeoutMs, options.maxBufferBytes, "encode")) {
            is ProcessOutcome.Ok -> EncodeOutcome.Ok(res.stdout)
            is ProcessOutcome.Err -> EncodeOutcome.Err(res.code, res.message)
        }
    }

    fun queryFile(filePath: Path, options: QueryOptions): QueryOutcome {
        val args = buildQueryArgs(
            query = options.query,
            filePath = filePath.toString(),
            schemaPath = options.schemaPath,
            messageType = options.messageType,
            compact = options.compact,
            rawOutput = options.rawOutput,
        )
        return when (val res = runProcess(options.cliPath, args, null, options.timeoutMs, options.maxBufferBytes, "query")) {
            is ProcessOutcome.Ok -> QueryOutcome.Ok(res.stdout.toString(StandardCharsets.UTF_8).trimEnd())
            is ProcessOutcome.Err -> QueryOutcome.Err(res.code, res.message)
        }
    }

    fun queryBytes(bytes: ByteArray, options: QueryOptions): QueryOutcome {
        val args = buildQueryArgs(
            query = options.query,
            filePath = null,
            schemaPath = options.schemaPath,
            messageType = options.messageType,
            compact = options.compact,
            rawOutput = options.rawOutput,
        )
        return when (val res = runProcess(options.cliPath, args, bytes, options.timeoutMs, options.maxBufferBytes, "query")) {
            is ProcessOutcome.Ok -> QueryOutcome.Ok(res.stdout.toString(StandardCharsets.UTF_8).trimEnd())
            is ProcessOutcome.Err -> QueryOutcome.Err(res.code, res.message)
        }
    }

    fun version(cliPath: String = "omnibuf", timeoutMs: Long = 5_000L): VersionOutcome {
        val executable = resolveExecutable(cliPath)
            ?: return VersionOutcome.Err(CliErrorCode.ENOENT, missingBinaryMessage(cliPath))
        return when (val res = runResolvedProcess(executable, listOf("version"), null, timeoutMs, 64 * 1024, "version")) {
            is ProcessOutcome.Ok -> VersionOutcome.Ok(res.stdout.toString(StandardCharsets.UTF_8).trim(), executable)
            is ProcessOutcome.Err -> VersionOutcome.Err(res.code, res.message)
        }
    }

    /**
     * Writes bytes to a temporary sibling file, flushes to disk, and atomically replaces [target].
     * If any step fails, the temporary file is removed and [target] remains untouched.
     */
    @Throws(IOException::class)
    fun writeBytesAtomically(target: Path, bytes: ByteArray) {
        val normalized = target.toAbsolutePath().normalize()
        val parent = normalized.parent ?: throw IOException("Target path has no parent directory: $normalized")
        Files.createDirectories(parent)

        val prefix = ".${normalized.fileName}."
        val tempFile = Files.createTempFile(parent, prefix, ".tmp")
        var moved = false
        try {
            FileChannel.open(tempFile, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { ch ->
                val buf = ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) {
                    ch.write(buf)
                }
                ch.force(true)
            }
            try {
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING)
            }
            moved = true
        } finally {
            if (!moved) {
                runCatching { Files.deleteIfExists(tempFile) }
            }
        }
    }

    /**
     * Encodes [jsonText] via the omnibuf CLI and writes the resulting wire bytes atomically to [target].
     * On invalid JSON or CLI error, [target] is never modified.
     */
    fun encodeAndSaveAtomically(
        jsonText: String,
        target: Path,
        options: EncodeOptions = EncodeOptions(),
    ): EncodeOutcome {
        val encoded = encodeJson(jsonText, options)
        if (encoded !is EncodeOutcome.Ok) {
            return encoded
        }
        return try {
            writeBytesAtomically(target, encoded.bytes)
            encoded
        } catch (e: IOException) {
            EncodeOutcome.Err(CliErrorCode.FAILED, "Failed to write ${target.fileName}: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private sealed interface ProcessOutcome {
        data class Ok(val stdout: ByteArray) : ProcessOutcome
        data class Err(val code: CliErrorCode, val message: String) : ProcessOutcome
    }

    private fun runProcess(
        configuredPath: String,
        args: List<String>,
        stdinBytes: ByteArray?,
        timeoutMs: Long,
        maxBufferBytes: Int,
        actionName: String,
    ): ProcessOutcome {
        val executable = resolveExecutable(configuredPath)
            ?: return ProcessOutcome.Err(CliErrorCode.ENOENT, missingBinaryMessage(configuredPath))
        return runResolvedProcess(executable, args, stdinBytes, timeoutMs, maxBufferBytes, actionName)
    }

    private fun runResolvedProcess(
        executable: Path,
        args: List<String>,
        stdinBytes: ByteArray?,
        timeoutMs: Long,
        maxBufferBytes: Int,
        actionName: String,
    ): ProcessOutcome {
        val command = ArrayList<String>(args.size + 1)
        command.add(executable.toString())
        command.addAll(args)

        val process = try {
            ProcessBuilder(command).start()
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            val missing = msg.contains("No such file", ignoreCase = true) ||
                msg.contains("error=2") ||
                msg.contains("Cannot run program", ignoreCase = true)
            return ProcessOutcome.Err(
                if (missing) CliErrorCode.ENOENT else CliErrorCode.FAILED,
                if (missing) missingBinaryMessage(executable.toString()) else msg.ifEmpty { "Failed to start omnibuf" },
            )
        }

        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        val stdoutOverflow = AtomicBoolean(false)
        val stderrOverflow = AtomicBoolean(false)

        val stdoutThread = startDrainThread("omnibuf-stdout", process.inputStream, stdoutBuf, maxBufferBytes, stdoutOverflow, process)
        val stderrThread = startDrainThread("omnibuf-stderr", process.errorStream, stderrBuf, maxBufferBytes, stderrOverflow, process)

        val stdinThread = if (stdinBytes != null) {
            Thread({
                try {
                    process.outputStream.use { out ->
                        out.write(stdinBytes)
                        out.flush()
                    }
                } catch (_: IOException) {
                    // Process may exit early on invalid input; exit code and stderr report the reason.
                }
            }, "omnibuf-stdin").apply {
                isDaemon = true
                start()
            }
        } else {
            runCatching { process.outputStream.close() }
            null
        }

        val effectiveTimeout = maxOf(100L, timeoutMs)
        val exited = try {
            process.waitFor(effectiveTimeout, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            process.destroyForcibly()
            return ProcessOutcome.Err(CliErrorCode.FAILED, "omnibuf $actionName was interrupted")
        }

        if (!exited) {
            process.destroyForcibly()
            joinQuietly(stdoutThread)
            joinQuietly(stderrThread)
            stdinThread?.let { joinQuietly(it) }
            return ProcessOutcome.Err(
                CliErrorCode.FAILED,
                "omnibuf $actionName timed out after ${effectiveTimeout}ms",
            )
        }

        joinQuietly(stdoutThread)
        joinQuietly(stderrThread)
        stdinThread?.let { joinQuietly(it) }

        if (stdoutOverflow.get()) {
            return ProcessOutcome.Err(
                CliErrorCode.FAILED,
                "omnibuf $actionName stdout exceeded $maxBufferBytes bytes limit",
            )
        }
        if (stderrOverflow.get()) {
            return ProcessOutcome.Err(
                CliErrorCode.FAILED,
                "omnibuf $actionName stderr exceeded $maxBufferBytes bytes limit",
            )
        }

        val exitCode = process.exitValue()
        if (exitCode != 0) {
            val stderrText = stderrBuf.toString(StandardCharsets.UTF_8).trim()
            return ProcessOutcome.Err(
                CliErrorCode.FAILED,
                stderrText.ifEmpty { "omnibuf $actionName exited with status $exitCode" },
            )
        }

        return ProcessOutcome.Ok(stdoutBuf.toByteArray())
    }

    private fun startDrainThread(
        name: String,
        stream: InputStream,
        sink: ByteArrayOutputStream,
        maxBytes: Int,
        overflowFlag: AtomicBoolean,
        process: Process,
    ): Thread = Thread({
        try {
            stream.use { input ->
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        overflowFlag.set(true)
                        process.destroyForcibly()
                        break
                    }
                    sink.write(chunk, 0, read)
                }
            }
        } catch (_: IOException) {
            // Stream closed due to process termination.
        }
    }, name).apply {
        isDaemon = true
        start()
    }

    private fun joinQuietly(thread: Thread) {
        try {
            thread.join(2_000L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun defaultFallbackDirs(homeDir: String): List<Path> {
        val dirs = mutableListOf<Path>()
        if (!IS_WINDOWS) {
            dirs.add(Paths.get("/opt/homebrew/bin"))
            dirs.add(Paths.get("/usr/local/bin"))
        }
        if (homeDir.isNotBlank()) {
            val home = Paths.get(homeDir)
            dirs.add(home.resolve(".local").resolve("bin"))
            dirs.add(home.resolve(".local").resolve("share").resolve("mise").resolve("shims"))
        }
        return dirs
    }

    private fun expandHome(raw: String, homeDir: String): String {
        if (homeDir.isBlank()) return raw
        return when {
            raw == "~" -> homeDir
            raw.startsWith("~/") || raw.startsWith("~\\") -> homeDir + raw.substring(1)
            else -> raw
        }
    }

    private fun isExecutableFile(path: Path): Boolean =
        try {
            Files.isRegularFile(path) && Files.isExecutable(path)
        } catch (_: SecurityException) {
            false
        }

    private fun missingBinaryMessage(cliPath: String): String =
        "Could not find the \"$cliPath\" executable. Install omnibuf CLI ($INSTALL_BREW_CMD or $INSTALL_MISE_CMD) or configure its path in Settings -> Tools -> OmniBuf."
}
