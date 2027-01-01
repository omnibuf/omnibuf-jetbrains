package com.omnibuf.jetbrains

import java.text.NumberFormat
import java.util.Locale

data class HexDumpResult(
    val text: String,
    val totalBytes: Int,
    val renderedBytes: Int,
    val truncated: Boolean,
)

/**
 * Formats binary bytes as a canonical 16-byte-per-line hex + ASCII dump:
 * 00000000: 19 30 5d 2c 00 0a 02 02  06 61 73 6e 04 12 72 6f  |.0],.....asn..ro|
 */
object OmniBufHex {
    const val DEFAULT_MAX_BYTES: Int = 262_144

    private val HEX_CHARS = charArrayOf(
        '0', '1', '2', '3', '4', '5', '6', '7',
        '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
    )

    fun formatHexDump(bytes: ByteArray, maxBytes: Int = DEFAULT_MAX_BYTES): HexDumpResult {
        val totalBytes = bytes.size
        if (totalBytes == 0) {
            return HexDumpResult(
                text = "(empty file: 0 bytes)",
                totalBytes = 0,
                renderedBytes = 0,
                truncated = false,
            )
        }

        val limit = minOf(totalBytes, maxOf(16, maxBytes))
        val truncated = totalBytes > limit
        val lineCount = (limit + 15) / 16
        val sb = StringBuilder(lineCount * 80 + if (truncated) 128 else 0)
        val ascii = CharArray(16)

        var offset = 0
        while (offset < limit) {
            if (offset > 0) {
                sb.append('\n')
            }

            appendHex32(sb, offset)
            sb.append(": ")

            var asciiLen = 0
            for (i in 0 until 16) {
                if (i == 8) {
                    sb.append(' ')
                }
                val idx = offset + i
                if (idx < limit) {
                    val b = bytes[idx].toInt() and 0xFF
                    sb.append(HEX_CHARS[b ushr 4])
                    sb.append(HEX_CHARS[b and 0x0F])
                    ascii[asciiLen++] = if (b in 0x20..0x7E) b.toChar() else '.'
                } else {
                    sb.append("  ")
                }
                if (i < 15) {
                    sb.append(' ')
                }
            }

            sb.append("  |")
            sb.append(ascii, 0, asciiLen)
            sb.append('|')

            offset += 16
        }

        if (truncated) {
            val nf = NumberFormat.getIntegerInstance(Locale.US)
            sb.append('\n')
            sb.append("... truncated at ")
            sb.append(nf.format(limit))
            sb.append(" of ")
            sb.append(nf.format(totalBytes))
            sb.append(" bytes (adjust Max Hex Bytes in Settings -> Tools -> OmniBuf to view more)")
        }

        return HexDumpResult(
            text = sb.toString(),
            totalBytes = totalBytes,
            renderedBytes = limit,
            truncated = truncated,
        )
    }

    private fun appendHex32(sb: StringBuilder, value: Int) {
        for (shift in 28 downTo 0 step 4) {
            sb.append(HEX_CHARS[(value ushr shift) and 0x0F])
        }
    }
}
