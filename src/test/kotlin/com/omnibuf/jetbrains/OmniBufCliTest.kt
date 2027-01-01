package com.omnibuf.jetbrains

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

class OmniBufCliTest {
    @Rule
    @JvmField
    val tempFolder = TemporaryFolder()

    @Test
    fun `buildDecodeArgs matches omnibuf CLI flags`() {
        assertEquals(
            listOf("decode", "-i", "/tmp/sample.obuf"),
            OmniBufCli.buildDecodeArgs("/tmp/sample.obuf"),
        )
        assertEquals(
            listOf("decode", "-s", "/tmp/desc.pb", "-t", "demo.PeerUpdate", "-i", "/tmp/sample.obuf"),
            OmniBufCli.buildDecodeArgs("/tmp/sample.obuf", " /tmp/desc.pb ", " demo.PeerUpdate "),
        )
        assertEquals(
            listOf("decode", "-s", "/tmp/desc.json", "-t", "demo.Msg"),
            OmniBufCli.buildDecodeStdinArgs("/tmp/desc.json", "demo.Msg"),
        )
    }

    @Test
    fun `buildEncodeArgs matches field0 schema type and deterministic flags`() {
        assertEquals(
            listOf("encode", "--field0"),
            OmniBufCli.buildEncodeArgs(),
        )
        assertEquals(
            listOf("encode", "--no-field0", "--deterministic"),
            OmniBufCli.buildEncodeArgs(includeField0 = false, deterministic = true),
        )
        assertEquals(
            listOf("encode", "-s", "/tmp/desc.pb", "--field0", "-t", "demo.PeerUpdate", "--deterministic"),
            OmniBufCli.buildEncodeArgs(
                schemaPath = "/tmp/desc.pb",
                messageType = "demo.PeerUpdate",
                includeField0 = true,
                deterministic = true,
            ),
        )
        assertEquals(
            listOf("encode", "-s", "/tmp/desc.pb", "-t", "demo.PeerUpdate"),
            OmniBufCli.buildEncodeArgs(
                schemaPath = "/tmp/desc.pb",
                messageType = "demo.PeerUpdate",
                includeField0 = false,
                deterministic = false,
            ),
        )
    }

    @Test
    fun `buildQueryArgs supports jq filter with optional file schema type and output modes`() {
        assertEquals(
            listOf("decode", "-q", ".location.city", "-i", "/tmp/sample.obuf"),
            OmniBufCli.buildQueryArgs(".location.city", "/tmp/sample.obuf"),
        )
        assertEquals(
            listOf("decode", "-q", ".router", "-s", "/tmp/desc.pb", "-t", "demo.Peer", "-c", "-r"),
            OmniBufCli.buildQueryArgs(
                query = ".router",
                filePath = null,
                schemaPath = "/tmp/desc.pb",
                messageType = "demo.Peer",
                compact = true,
                rawOutput = true,
            ),
        )
    }

    @Test
    fun `resolveExecutable finds executable on PATH and fallback directories`() {
        val binDir = tempFolder.newFolder("bin").toPath()
        val fallbackDir = tempFolder.newFolder("fallback").toPath()
        val script = fallbackDir.resolve("omnibuf-fake")
        Files.writeString(script, "#!/bin/sh\necho ok\n")
        assertTrue(script.toFile().setExecutable(true))

        val resolvedFromFallback = OmniBufCli.resolveExecutable(
            configuredPath = "omnibuf-fake",
            envPath = binDir.toString(),
            homeDir = tempFolder.root.absolutePath,
            extraSearchDirs = listOf(fallbackDir),
        )
        assertEquals(script.toAbsolutePath().normalize(), resolvedFromFallback)

        val resolvedDirect = OmniBufCli.resolveExecutable(
            configuredPath = script.toString(),
            envPath = "",
            homeDir = tempFolder.root.absolutePath,
            extraSearchDirs = emptyList(),
        )
        assertEquals(script.toAbsolutePath().normalize(), resolvedDirect)

        val missing = OmniBufCli.resolveExecutable(
            configuredPath = "/definitely/missing/omnibuf-binary",
            envPath = "",
            homeDir = tempFolder.root.absolutePath,
            extraSearchDirs = emptyList(),
        )
        assertNull(missing)
    }

    @Test
    fun `missing binary returns ENOENT with install guidance`() {
        val missingCli = tempFolder.root.toPath().resolve("does-not-exist-omnibuf").toString()
        val dummyFile = tempFolder.newFile("sample.obuf").toPath()

        val dec = OmniBufCli.decodeFile(dummyFile, DecodeOptions(cliPath = missingCli))
        assertTrue(dec is DecodeOutcome.Err)
        dec as DecodeOutcome.Err
        assertEquals(CliErrorCode.ENOENT, dec.code)
        assertTrue(dec.message.contains(OmniBufCli.INSTALL_BREW_CMD))
        assertTrue(dec.message.contains(OmniBufCli.INSTALL_MISE_CMD))

        val enc = OmniBufCli.encodeJson("{}", EncodeOptions(cliPath = missingCli))
        assertTrue(enc is EncodeOutcome.Err)
        assertEquals(CliErrorCode.ENOENT, (enc as EncodeOutcome.Err).code)

        val query = OmniBufCli.queryFile(dummyFile, QueryOptions(cliPath = missingCli, query = "."))
        assertTrue(query is QueryOutcome.Err)
        assertEquals(CliErrorCode.ENOENT, (query as QueryOutcome.Err).code)

        val ver = OmniBufCli.version(missingCli)
        assertTrue(ver is VersionOutcome.Err)
        assertEquals(CliErrorCode.ENOENT, (ver as VersionOutcome.Err).code)
    }

    @Test
    fun `real omnibuf CLI round-trips encode decode jq and protects files on invalid JSON`() {
        val realCli = OmniBufCli.resolveExecutable("omnibuf")
        assumeNotNull("omnibuf CLI not installed; skipping real CLI integration test", realCli)
        val cliPath = realCli!!.toString()

        val ver = OmniBufCli.version(cliPath)
        assertTrue("Expected version ok, got $ver", ver is VersionOutcome.Ok)
        assertTrue((ver as VersionOutcome.Ok).version.contains("omnibuf"))

        val target: Path = tempFolder.root.toPath().resolve("peer.obuf")
        val inputJson = """{"asn": 64512, "router": "fra-01", "location": {"city": "Frankfurt"}}"""

        val saved = OmniBufCli.encodeAndSaveAtomically(
            jsonText = inputJson,
            target = target,
            options = EncodeOptions(cliPath = cliPath, includeField0 = true, deterministic = true),
        )
        assertTrue("Expected encode ok, got $saved", saved is EncodeOutcome.Ok)
        val originalBytes = (saved as EncodeOutcome.Ok).bytes
        assertTrue(originalBytes.isNotEmpty())
        assertArrayEquals(originalBytes, Files.readAllBytes(target))

        // Decode from disk
        val decodedFile = OmniBufCli.decodeFile(target, DecodeOptions(cliPath = cliPath))
        assertTrue("Expected decode ok, got $decodedFile", decodedFile is DecodeOutcome.Ok)
        val decodedJson = (decodedFile as DecodeOutcome.Ok).json
        assertTrue(decodedJson.contains("\"asn\": 64512"))
        assertTrue(decodedJson.contains("\"router\": \"fra-01\""))
        assertTrue(decodedJson.contains("\"city\": \"Frankfurt\""))

        // Decode from stdin bytes (virtual file / JAR / Git diff path)
        val decodedStdin = OmniBufCli.decodeBytes(originalBytes, DecodeOptions(cliPath = cliPath))
        assertEquals(decodedFile, decodedStdin)

        // jq query from file and bytes
        val queryFile = OmniBufCli.queryFile(
            target,
            QueryOptions(cliPath = cliPath, query = ".location.city", rawOutput = true),
        )
        assertTrue("Expected query ok, got $queryFile", queryFile is QueryOutcome.Ok)
        assertEquals("Frankfurt", (queryFile as QueryOutcome.Ok).output)

        val queryBytes = OmniBufCli.queryBytes(
            originalBytes,
            QueryOptions(cliPath = cliPath, query = ".asn"),
        )
        assertTrue("Expected query ok, got $queryBytes", queryBytes is QueryOutcome.Ok)
        assertEquals("64512", (queryBytes as QueryOutcome.Ok).output)

        // Deterministic encoding with reordered keys matches exact bytes
        val reorderedJson = """{"location": {"city": "Frankfurt"}, "router": "fra-01", "asn": 64512}"""
        val encReordered = OmniBufCli.encodeJson(
            reorderedJson,
            EncodeOptions(cliPath = cliPath, includeField0 = true, deterministic = true),
        )
        assertTrue(encReordered is EncodeOutcome.Ok)
        assertArrayEquals(originalBytes, (encReordered as EncodeOutcome.Ok).bytes)

        // --no-field0 strips field names
        val noField0 = OmniBufCli.encodeJson(
            """{"asn": 64512}""",
            EncodeOptions(cliPath = cliPath, includeField0 = false),
        )
        assertTrue(noField0 is EncodeOutcome.Ok)
        val blindNoField0 = OmniBufCli.decodeBytes((noField0 as EncodeOutcome.Ok).bytes, DecodeOptions(cliPath = cliPath))
        assertTrue(blindNoField0 is DecodeOutcome.Ok)
        assertTrue((blindNoField0 as DecodeOutcome.Ok).json.contains("\"field_1\": 64512"))

        // Invalid JSON MUST fail and NEVER corrupt or touch existing target file or leave temp files
        val badSave = OmniBufCli.encodeAndSaveAtomically(
            jsonText = "{ invalid json !!!",
            target = target,
            options = EncodeOptions(cliPath = cliPath),
        )
        assertTrue("Expected FAILED on invalid JSON, got $badSave", badSave is EncodeOutcome.Err)
        assertEquals(CliErrorCode.FAILED, (badSave as EncodeOutcome.Err).code)
        assertArrayEquals("Original .obuf bytes must remain untouched", originalBytes, Files.readAllBytes(target))

        val leftoverTemps = Files.list(target.parent).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".tmp") }.toList()
        }
        assertEquals(emptyList<Path>(), leftoverTemps)

        // Max buffer cap returns FAILED cleanly
        val capped = OmniBufCli.decodeBytes(
            originalBytes,
            DecodeOptions(cliPath = cliPath, maxBufferBytes = 4),
        )
        assertTrue(capped is DecodeOutcome.Err)
        assertEquals(CliErrorCode.FAILED, (capped as DecodeOutcome.Err).code)
        assertTrue((capped as DecodeOutcome.Err).message.contains("exceeded"))
    }

    @Test
    fun `writeBytesAtomically replaces file contents cleanly`() {
        val target = tempFolder.root.toPath().resolve("atomic.obuf")
        val first = byteArrayOf(1, 2, 3, 4)
        val second = byteArrayOf(9, 8, 7, 6, 5)

        OmniBufCli.writeBytesAtomically(target, first)
        assertArrayEquals(first, Files.readAllBytes(target))

        OmniBufCli.writeBytesAtomically(target, second)
        assertArrayEquals(second, Files.readAllBytes(target))

        val files = Files.list(target.parent).use { stream -> stream.toList() }
        assertNotNull(files)
        assertEquals(listOf(target), files)
    }
}
