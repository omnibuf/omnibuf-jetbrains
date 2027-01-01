package com.omnibuf.jetbrains

import com.intellij.ide.util.PropertiesComponent
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.command.CommandProcessor
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.FileEditorState
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.util.UserDataHolderBase
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.vfs.VirtualFileManager
import com.intellij.openapi.vfs.newvfs.BulkFileListener
import com.intellij.openapi.vfs.newvfs.events.VFileContentChangeEvent
import com.intellij.openapi.vfs.newvfs.events.VFileEvent
import com.intellij.ui.EditorNotifications
import com.intellij.ui.JBColor
import com.intellij.ui.JBSplitter
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Toolkit
import java.awt.event.KeyEvent
import java.beans.PropertyChangeListener
import java.beans.PropertyChangeSupport
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.JToggleButton
import javax.swing.KeyStroke

class OmniBufSplitEditor(
    private val project: Project,
    private val virtualFile: VirtualFile,
) : UserDataHolderBase(), FileEditor {

    private val propertyChangeSupport = PropertyChangeSupport(this)
    private val disposed = AtomicBoolean(false)
    private val suppressingDocumentEvents = AtomicBoolean(false)
    private val savingInProgress = AtomicBoolean(false)

    private val localPath: Path? = runCatching { virtualFile.toNioPath() }.getOrNull()
    private val editable: Boolean = virtualFile.isWritable && virtualFile.isInLocalFileSystem && localPath != null

    private var modified: Boolean = false
    private var lastLoadedBytes: ByteArray = ByteArray(0)

    private val jsonDocument: Document = EditorFactory.getInstance().createDocument("")
    private val hexDocument: Document = EditorFactory.getInstance().createDocument("")
    private val jqDocument: Document = EditorFactory.getInstance().createDocument("")

    private val jsonEditor: Editor
    private val hexEditor: Editor
    private val jqEditor: Editor

    private val mainSplitter: JBSplitter
    private val verticalSplitter: JBSplitter
    private val jqPreviewContainer: JPanel

    private val schemaField: TextFieldWithBrowseButton
    private val typeField: JBTextField
    private val field0CheckBox: JBCheckBox
    private val deterministicCheckBox: JBCheckBox
    private val hexToggleButton: JToggleButton
    private val reloadButton: JButton
    private val saveButton: JButton
    private val statusLabel: JBLabel

    private val jqField: JBTextField
    private val jqRunButton: JButton
    private val jqClearButton: JButton

    private val errorBanner: JPanel
    private val errorLabel: JBLabel

    private val rootPanel: JPanel

    init {
        val settings = OmniBufSettings.getInstance()
        val props = PropertiesComponent.getInstance(project)
        val propPrefix = "omnibuf.file.${virtualFile.path}."

        val savedSchema = props.getValue("${propPrefix}schema", settings.defaultSchemaPath)
        val savedType = props.getValue("${propPrefix}type", settings.defaultMessageType)

        val jsonFileType = FileTypeManager.getInstance().getFileTypeByExtension("json")
        jsonEditor = EditorFactory.getInstance().createEditor(jsonDocument, project, jsonFileType, !editable).also { ed ->
            ed.settings.apply {
                isLineNumbersShown = true
                isFoldingOutlineShown = true
                isAutoCodeFoldingEnabled = true
                isUseSoftWraps = false
                isRightMarginShown = false
            }
        }

        hexEditor = EditorFactory.getInstance().createEditor(hexDocument, project, PlainTextFileType.INSTANCE, true).also { ed ->
            ed.settings.apply {
                isLineNumbersShown = false
                isFoldingOutlineShown = false
                isUseSoftWraps = false
                isRightMarginShown = false
                isCaretRowShown = true
            }
        }

        jqEditor = EditorFactory.getInstance().createEditor(jqDocument, project, jsonFileType, true).also { ed ->
            ed.settings.apply {
                isLineNumbersShown = true
                isFoldingOutlineShown = true
                isUseSoftWraps = false
                isRightMarginShown = false
            }
        }

        schemaField = TextFieldWithBrowseButton().apply {
            text = savedSchema
            preferredSize = Dimension(190, preferredSize.height)
            toolTipText = "Optional FileDescriptorSet path passed via -s (.json, .pb, .pb.gz)"
            val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle("Select FileDescriptorSet Schema")
                .withFileFilter { f ->
                    val n = f.name.lowercase()
                    n.endsWith(".json") || n.endsWith(".pb") || n.endsWith(".pb.gz")
                }
            addBrowseFolderListener(project, descriptor)
        }

        typeField = JBTextField(savedType, 14).apply {
            emptyText.text = "pkg.Message"
            toolTipText = "Optional message type name passed via -t"
            addActionListener {
                persistSchemaOptions(propPrefix)
                reloadFromDisk()
            }
        }

        field0CheckBox = JBCheckBox("Field #0", settings.defaultField0).apply {
            toolTipText = "Include Field #0 inline field names when encoding (--field0 / --no-field0)"
            isEnabled = editable
        }

        deterministicCheckBox = JBCheckBox("Deterministic", settings.defaultDeterministic).apply {
            toolTipText = "Sort map keys and schema fields deterministically (--deterministic)"
            isEnabled = editable
        }

        hexToggleButton = JToggleButton("Hex", settings.showHexByDefault).apply {
            toolTipText = "Toggle read-only 16-byte hex + ASCII view"
        }

        reloadButton = JButton("Reload").apply {
            toolTipText = "Re-decode from disk using current schema and type"
            addActionListener {
                persistSchemaOptions(propPrefix)
                reloadFromDisk()
            }
        }

        saveButton = JButton("Save").apply {
            toolTipText = if (editable) "Encode JSON and atomically save .obuf (Cmd/Ctrl+S)" else "Read-only file"
            isEnabled = false
            addActionListener {
                persistSchemaOptions(propPrefix)
                saveToDisk()
            }
        }

        statusLabel = JBLabel(if (editable) "Loading..." else "Read-only").apply {
            foreground = JBColor.GRAY
        }

        jqField = JBTextField(28).apply {
            emptyText.text = "jq filter, e.g. .location.city"
            toolTipText = "Run an inline jq query via omnibuf decode -q without modifying the file"
            addActionListener { runJqQuery() }
        }

        jqRunButton = JButton("Run jq").apply {
            addActionListener { runJqQuery() }
        }

        jqClearButton = JButton("Hide").apply {
            isEnabled = false
            addActionListener { hideJqPreview() }
        }

        val row1 = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2)).apply {
            add(JBLabel("Schema:"))
            add(schemaField)
            add(JBLabel("Type:"))
            add(typeField)
            add(field0CheckBox)
            add(deterministicCheckBox)
            add(hexToggleButton)
            add(reloadButton)
            add(saveButton)
            add(statusLabel)
        }

        val row2 = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2)).apply {
            add(JBLabel("jq:"))
            add(jqField)
            add(jqRunButton)
            add(jqClearButton)
        }

        val toolbarPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border())
            add(row1)
            add(row2)
        }

        errorLabel = JBLabel().apply {
            foreground = JBColor(0x9E1C1C, 0xFF8A80)
        }
        val dismissErrorButton = JButton("Dismiss").apply {
            addActionListener { hideError() }
        }
        errorBanner = JPanel(BorderLayout(8, 0)).apply {
            background = JBColor(0xFCEAEA, 0x4A2323)
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor(0xE0A0A0, 0x7A3A3A)),
                JBUI.Borders.empty(4, 8),
            )
            add(errorLabel, BorderLayout.CENTER)
            add(dismissErrorButton, BorderLayout.EAST)
            isVisible = false
        }

        val headerPanel = JPanel(BorderLayout()).apply {
            add(toolbarPanel, BorderLayout.NORTH)
            add(errorBanner, BorderLayout.SOUTH)
        }

        mainSplitter = JBSplitter(false, 0.62f).apply {
            firstComponent = jsonEditor.component
            secondComponent = if (settings.showHexByDefault) hexEditor.component else null
        }

        hexToggleButton.addActionListener {
            mainSplitter.secondComponent = if (hexToggleButton.isSelected) hexEditor.component else null
            mainSplitter.revalidate()
            mainSplitter.repaint()
        }

        val jqHeader = JPanel(BorderLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, JBColor.border()),
                JBUI.Borders.empty(2, 8),
            )
            add(JBLabel("jq Preview (read-only)"), BorderLayout.WEST)
        }
        jqPreviewContainer = JPanel(BorderLayout()).apply {
            add(jqHeader, BorderLayout.NORTH)
            add(jqEditor.component, BorderLayout.CENTER)
        }

        verticalSplitter = JBSplitter(true, 0.72f).apply {
            firstComponent = mainSplitter
            secondComponent = null
        }

        rootPanel = JPanel(BorderLayout()).apply {
            add(headerPanel, BorderLayout.NORTH)
            add(verticalSplitter, BorderLayout.CENTER)
        }

        jsonDocument.addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                if (suppressingDocumentEvents.get() || !editable) return
                setModifiedState(true)
            }
        }, this)

        registerSaveShortcut()
        subscribeToExternalVfsChanges()
        reloadFromDisk()
    }

    private fun registerSaveShortcut() {
        val shortcutMask = Toolkit.getDefaultToolkit().menuShortcutKeyMaskEx
        val saveShortcut = CustomShortcutSet(KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcutMask))
        val saveAction = object : AnAction() {
            override fun actionPerformed(e: AnActionEvent) {
                if (editable) {
                    saveToDisk()
                }
            }
        }
        saveAction.registerCustomShortcutSet(saveShortcut, jsonEditor.component, this)
    }

    private fun subscribeToExternalVfsChanges() {
        project.messageBus.connect(this).subscribe(
            VirtualFileManager.VFS_CHANGES,
            object : BulkFileListener {
                override fun after(events: List<VFileEvent>) {
                    if (disposed.get() || savingInProgress.get() || modified) return
                    val touched = events.any { it is VFileContentChangeEvent && it.file == virtualFile }
                    if (touched) {
                        ApplicationManager.getApplication().invokeLater({
                            if (!disposed.get() && !modified) {
                                reloadFromDisk()
                            }
                        }, ModalityState.any())
                    }
                }
            },
        )
    }

    private fun persistSchemaOptions(propPrefix: String) {
        val props = PropertiesComponent.getInstance(project)
        props.setValue("${propPrefix}schema", schemaField.text.trim())
        props.setValue("${propPrefix}type", typeField.text.trim())
    }

    fun reloadFromDisk() {
        if (disposed.get()) return
        val settings = OmniBufSettings.getInstance()
        val options = DecodeOptions(
            cliPath = settings.cliPath,
            schemaPath = schemaField.text.trim(),
            messageType = typeField.text.trim(),
        )
        val maxHexBytes = settings.maxHexBytes

        statusLabel.text = "Decoding..."
        ApplicationManager.getApplication().executeOnPooledThread {
            val bytes = try {
                virtualFile.contentsToByteArray()
            } catch (e: Exception) {
                invokeIfAlive {
                    showError("Failed to read ${virtualFile.name}: ${e.message ?: e.javaClass.simpleName}")
                    statusLabel.text = "Read error"
                }
                return@executeOnPooledThread
            }

            val hexDump = OmniBufHex.formatHexDump(bytes, maxHexBytes)
            val outcome = if (localPath != null && virtualFile.isInLocalFileSystem) {
                OmniBufCli.decodeFile(localPath, options)
            } else {
                OmniBufCli.decodeBytes(bytes, options)
            }

            invokeIfAlive {
                lastLoadedBytes = bytes
                setDocumentTextQuietly(hexDocument, hexDump.text)
                when (outcome) {
                    is DecodeOutcome.Ok -> {
                        hideError()
                        setDocumentTextQuietly(jsonDocument, outcome.json)
                        setModifiedState(false)
                        statusLabel.text = if (editable) {
                            "${bytes.size} B"
                        } else {
                            "Read-only (${bytes.size} B)"
                        }
                    }
                    is DecodeOutcome.Err -> {
                        showError(outcome.message)
                        if (outcome.code == CliErrorCode.ENOENT) {
                            EditorNotifications.getInstance(project).updateNotifications(virtualFile)
                        }
                        statusLabel.text = if (editable) "Decode failed" else "Read-only (decode failed)"
                    }
                }
            }
        }
    }

    fun saveToDisk() {
        if (disposed.get() || !editable || localPath == null) return
        if (!savingInProgress.compareAndSet(false, true)) return

        val settings = OmniBufSettings.getInstance()
        val jsonText = jsonDocument.text
        val options = EncodeOptions(
            cliPath = settings.cliPath,
            schemaPath = schemaField.text.trim(),
            messageType = typeField.text.trim(),
            includeField0 = field0CheckBox.isSelected,
            deterministic = deterministicCheckBox.isSelected,
        )
        val maxHexBytes = settings.maxHexBytes

        saveButton.isEnabled = false
        statusLabel.text = "Encoding..."

        ApplicationManager.getApplication().executeOnPooledThread {
            val outcome = OmniBufCli.encodeAndSaveAtomically(jsonText, localPath, options)
            val hexDump = if (outcome is EncodeOutcome.Ok) {
                OmniBufHex.formatHexDump(outcome.bytes, maxHexBytes)
            } else {
                null
            }

            invokeIfAlive {
                savingInProgress.set(false)
                when (outcome) {
                    is EncodeOutcome.Ok -> {
                        hideError()
                        lastLoadedBytes = outcome.bytes
                        if (hexDump != null) {
                            setDocumentTextQuietly(hexDocument, hexDump.text)
                        }
                        VfsUtil.markDirtyAndRefresh(true, false, false, virtualFile)
                        setModifiedState(false)
                        statusLabel.text = "Saved (${outcome.bytes.size} B)"
                    }
                    is EncodeOutcome.Err -> {
                        showError("Save aborted (original .obuf file untouched): ${outcome.message}")
                        saveButton.isEnabled = modified
                        statusLabel.text = "Save failed"
                        if (outcome.code == CliErrorCode.ENOENT) {
                            EditorNotifications.getInstance(project).updateNotifications(virtualFile)
                        }
                    }
                }
            }
        }
    }

    private fun runJqQuery() {
        val query = jqField.text.trim()
        if (query.isEmpty()) {
            hideJqPreview()
            return
        }

        val settings = OmniBufSettings.getInstance()
        val options = QueryOptions(
            cliPath = settings.cliPath,
            query = query,
            schemaPath = schemaField.text.trim(),
            messageType = typeField.text.trim(),
        )
        val snapshotBytes = lastLoadedBytes

        jqRunButton.isEnabled = false
        statusLabel.text = "Running jq..."

        ApplicationManager.getApplication().executeOnPooledThread {
            val outcome = if (localPath != null && virtualFile.isInLocalFileSystem) {
                OmniBufCli.queryFile(localPath, options)
            } else {
                OmniBufCli.queryBytes(snapshotBytes, options)
            }

            invokeIfAlive {
                jqRunButton.isEnabled = true
                when (outcome) {
                    is QueryOutcome.Ok -> {
                        hideError()
                        setDocumentTextQuietly(jqDocument, outcome.output)
                        verticalSplitter.secondComponent = jqPreviewContainer
                        verticalSplitter.revalidate()
                        verticalSplitter.repaint()
                        jqClearButton.isEnabled = true
                        statusLabel.text = if (modified) "Modified" else "${lastLoadedBytes.size} B"
                    }
                    is QueryOutcome.Err -> {
                        showError("jq query failed: ${outcome.message}")
                        statusLabel.text = "jq failed"
                    }
                }
            }
        }
    }

    private fun hideJqPreview() {
        verticalSplitter.secondComponent = null
        verticalSplitter.revalidate()
        verticalSplitter.repaint()
        jqClearButton.isEnabled = false
    }

    private fun setDocumentTextQuietly(document: Document, rawText: String) {
        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
        suppressingDocumentEvents.set(true)
        try {
            CommandProcessor.getInstance().runUndoTransparentAction {
                ApplicationManager.getApplication().runWriteAction {
                    document.setText(normalized)
                }
            }
        } finally {
            suppressingDocumentEvents.set(false)
        }
    }

    private fun setModifiedState(newValue: Boolean) {
        val old = modified
        modified = newValue
        saveButton.isEnabled = editable && newValue && !savingInProgress.get()
        if (newValue && editable) {
            statusLabel.text = "Modified"
        }
        if (old != newValue) {
            propertyChangeSupport.firePropertyChange(PROP_MODIFIED, old, newValue)
        }
    }

    private fun showError(message: String) {
        errorLabel.text = message.replace('\n', ' ')
        errorLabel.toolTipText = message
        errorBanner.isVisible = true
        rootPanel.revalidate()
        rootPanel.repaint()
    }

    private fun hideError() {
        errorBanner.isVisible = false
        errorLabel.text = ""
        errorLabel.toolTipText = null
    }

    private fun invokeIfAlive(block: () -> Unit) {
        ApplicationManager.getApplication().invokeLater({
            if (!disposed.get() && !project.isDisposed) {
                block()
            }
        }, ModalityState.any())
    }

    override fun getComponent(): JComponent = rootPanel

    override fun getPreferredFocusedComponent(): JComponent = jsonEditor.contentComponent

    override fun getName(): String = "OmniBuf"

    override fun setState(state: FileEditorState) {}

    override fun isModified(): Boolean = modified

    override fun isValid(): Boolean = virtualFile.isValid

    override fun addPropertyChangeListener(listener: PropertyChangeListener) {
        propertyChangeSupport.addPropertyChangeListener(listener)
    }

    override fun removePropertyChangeListener(listener: PropertyChangeListener) {
        propertyChangeSupport.removePropertyChangeListener(listener)
    }

    override fun getFile(): VirtualFile = virtualFile

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        val factory = EditorFactory.getInstance()
        if (!jsonEditor.isDisposed) factory.releaseEditor(jsonEditor)
        if (!hexEditor.isDisposed) factory.releaseEditor(hexEditor)
        if (!jqEditor.isDisposed) factory.releaseEditor(jqEditor)
    }

    companion object {
        private const val PROP_MODIFIED: String = "modified"
    }
}
