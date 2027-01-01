package com.omnibuf.jetbrains

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OmniBufHexTest {
    @Test
    fun `empty bytes render empty file placeholder`() {
        val result = OmniBufHex.formatHexDump(ByteArray(0))
        assertEquals("(empty file: 0 bytes)", result.text)
        assertEquals(0, result.totalBytes)
        assertEquals(0, result.renderedBytes)
        assertFalse(result.truncated)
    }

    @Test
    fun `single 16-byte line formats offset hex groups and ascii`() {
        val input = byteArrayOf(
            0x21, 0x03, 0x00, 0x0a, 0x41, 0x42, 0x43, 0x7e,
            0x7f, 0x20, 0x61, 0x73, 0x6e, 0xff.toByte(), 0x72, 0x6f,
        )
        val result = OmniBufHex.formatHexDump(input)
        assertEquals(
            "00000000: 21 03 00 0a 41 42 43 7e  7f 20 61 73 6e ff 72 6f  |!...ABC~. asn.ro|",
            result.text,
        )
        assertEquals(16, result.totalBytes)
        assertEquals(16, result.renderedBytes)
        assertFalse(result.truncated)
    }

    @Test
    fun `partial trailing line pads hex columns to keep ascii aligned`() {
        val fullLine = OmniBufHex.formatHexDump(ByteArray(16) { 0x41 }).text
        val partialLine = OmniBufHex.formatHexDump(byteArrayOf(0x21, 0x03, 0x6f, 0x6b)).text

        assertEquals(fullLine.indexOf('|'), partialLine.indexOf('|'))
        assertEquals(
            "00000000: 21 03 6f 6b                                       |!.ok|",
            partialLine,
        )
    }

    @Test
    fun `multi-line dump increments hex offset by 16`() {
        val input = ByteArray(35) { i -> (0x41 + (i % 26)).toByte() }
        val result = OmniBufHex.formatHexDump(input)
        val lines = result.text.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("00000000: "))
        assertTrue(lines[1].startsWith("00000010: "))
        assertTrue(lines[2].startsWith("00000020: "))
        assertEquals(35, result.totalBytes)
        assertEquals(35, result.renderedBytes)
        assertFalse(result.truncated)
    }

    @Test
    fun `truncation enforces maxBytes and appends footer`() {
        val input = ByteArray(64) { it.toByte() }
        val result = OmniBufHex.formatHexDump(input, maxBytes = 32)
        assertTrue(result.truncated)
        assertEquals(64, result.totalBytes)
        assertEquals(32, result.renderedBytes)
        val lines = result.text.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[2].contains("truncated at 32 of 64 bytes"))
    }
}
