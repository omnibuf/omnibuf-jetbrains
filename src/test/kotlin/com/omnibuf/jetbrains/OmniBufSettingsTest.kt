package com.omnibuf.jetbrains

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class OmniBufSettingsTest : BasePlatformTestCase() {
    private lateinit var savedState: OmniBufSettings.State

    override fun setUp() {
        super.setUp()
        savedState = OmniBufSettings.getInstance().state.copy()
        OmniBufSettings.getInstance().loadState(OmniBufSettings.State())
    }

    override fun tearDown() {
        try {
            OmniBufSettings.getInstance().loadState(savedState)
        } finally {
            super.tearDown()
        }
    }

    fun testDefaultSettingsAndPersistence() {
        val settings = OmniBufSettings.getInstance()
        assertEquals("omnibuf", settings.cliPath)
        assertTrue(settings.defaultField0)
        assertFalse(settings.defaultDeterministic)
        assertFalse(settings.showHexByDefault)
        assertEquals("", settings.defaultSchemaPath)
        assertEquals("", settings.defaultMessageType)
        assertEquals(OmniBufHex.DEFAULT_MAX_BYTES, settings.maxHexBytes)

        settings.loadState(
            OmniBufSettings.State(
                cliPath = "  ",
                defaultField0 = false,
                defaultDeterministic = true,
                showHexByDefault = true,
                defaultSchemaPath = "/tmp/schema.pb",
                defaultMessageType = "demo.PeerUpdate",
                maxHexBytes = 4,
            ),
        )
        assertEquals("omnibuf", settings.cliPath)
        assertFalse(settings.defaultField0)
        assertTrue(settings.defaultDeterministic)
        assertTrue(settings.showHexByDefault)
        assertEquals("/tmp/schema.pb", settings.defaultSchemaPath)
        assertEquals("demo.PeerUpdate", settings.defaultMessageType)
        assertEquals(16, settings.maxHexBytes)
    }

    fun testFileTypeAndEditorProviderAcceptOnlyObufFiles() {
        assertEquals("OmniBuf", OmniBufFileType.name)
        assertEquals("obuf", OmniBufFileType.defaultExtension)
        assertTrue(OmniBufFileType.isBinary)
        assertNotNull(OmniBufFileType.icon)

        val obufFile = myFixture.addFileToProject("sample.obuf", "").virtualFile
        val jsonFile = myFixture.addFileToProject("sample.json", "{}").virtualFile

        val provider = OmniBufFileEditorProvider()
        assertTrue(provider.accept(project, obufFile))
        assertFalse(provider.accept(project, jsonFile))
    }

    fun testMissingCliNotificationProviderActivatesOnlyWhenCliMissingOnObuf() {
        val obufFile = myFixture.addFileToProject("packet.obuf", "").virtualFile
        val txtFile = myFixture.addFileToProject("notes.txt", "hello").virtualFile
        val notificationProvider = OmniBufCliNotificationProvider()

        OmniBufSettings.getInstance().cliPath = "/nonexistent/path/to/omnibuf"
        assertNotNull(notificationProvider.collectNotificationData(project, obufFile))
        assertNull(notificationProvider.collectNotificationData(project, txtFile))

        val realCli = OmniBufCli.resolveExecutable("omnibuf")
        if (realCli != null) {
            OmniBufSettings.getInstance().cliPath = realCli.toString()
            assertNull(notificationProvider.collectNotificationData(project, obufFile))
        }
    }
}
