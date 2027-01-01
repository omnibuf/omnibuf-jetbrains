package com.omnibuf.jetbrains

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileChooser.FileChooserDescriptor
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.EditorNotifications
import com.intellij.ui.JBColor
import com.intellij.ui.JBIntSpinner
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

class OmniBufSettingsConfigurable : Configurable {
    private var rootPanel: JPanel? = null
    private var cliPathField: TextFieldWithBrowseButton? = null
    private var defaultSchemaField: TextFieldWithBrowseButton? = null
    private var defaultTypeField: JBTextField? = null
    private var defaultField0CheckBox: JBCheckBox? = null
    private var defaultDeterministicCheckBox: JBCheckBox? = null
    private var showHexByDefaultCheckBox: JBCheckBox? = null
    private var maxHexBytesSpinner: JBIntSpinner? = null
    private var cliStatusLabel: JBLabel? = null

    override fun getDisplayName(): String = "OmniBuf"

    override fun createComponent(): JComponent {
        val cliField = TextFieldWithBrowseButton().apply {
            val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle("Select omnibuf CLI Executable")
            addBrowseFolderListener(null, descriptor)
        }
        val schemaField = TextFieldWithBrowseButton().apply {
            val descriptor = FileChooserDescriptor(true, false, false, false, false, false)
                .withTitle("Select Default FileDescriptorSet Schema")
                .withFileFilter { file ->
                    val name = file.name.lowercase()
                    name.endsWith(".json") || name.endsWith(".pb") || name.endsWith(".pb.gz")
                }
            addBrowseFolderListener(null, descriptor)
        }
        val typeField = JBTextField().apply {
            emptyText.text = "Optional message type, e.g. demo.PeerUpdate"
        }
        val field0Check = JBCheckBox("Include Field #0 inline field names by default (--field0)")
        val deterministicCheck = JBCheckBox("Deterministic wire encoding by default (--deterministic)")
        val showHexCheck = JBCheckBox("Show read-only hex pane by default")
        val maxHexSpinner = JBIntSpinner(OmniBufHex.DEFAULT_MAX_BYTES, 16, OmniBufCli.MAX_CLI_BUFFER_BYTES, 1024)
        val statusLabel = JBLabel(" ")

        val testButton = JButton("Test CLI").apply {
            addActionListener {
                val configured = cliField.text.trim().ifEmpty { "omnibuf" }
                statusLabel.foreground = JBColor.GRAY
                statusLabel.text = "Checking $configured..."
                ApplicationManager.getApplication().executeOnPooledThread {
                    val outcome = OmniBufCli.version(configured)
                    ApplicationManager.getApplication().invokeLater({
                        when (outcome) {
                            is VersionOutcome.Ok -> {
                                statusLabel.foreground = JBColor(0x1B7F3A, 0x62C970)
                                statusLabel.text = "${outcome.version} (${outcome.resolvedBinary})"
                            }
                            is VersionOutcome.Err -> {
                                statusLabel.foreground = JBColor.RED
                                statusLabel.text = outcome.message
                            }
                        }
                    }, ModalityState.any())
                }
            }
        }

        val testRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            add(testButton)
            add(JBLabel("  "))
            add(statusLabel)
        }

        cliPathField = cliField
        defaultSchemaField = schemaField
        defaultTypeField = typeField
        defaultField0CheckBox = field0Check
        defaultDeterministicCheckBox = deterministicCheck
        showHexByDefaultCheckBox = showHexCheck
        maxHexBytesSpinner = maxHexSpinner
        cliStatusLabel = statusLabel

        val form = FormBuilder.createFormBuilder()
            .addLabeledComponent("CLI executable:", cliField, 1, false)
            .addComponentToRightColumn(testRow, 4)
            .addSeparator(8)
            .addLabeledComponent("Default schema (-s):", schemaField, 1, false)
            .addLabeledComponent("Default message type (-t):", typeField, 1, false)
            .addComponent(field0Check, 6)
            .addComponent(deterministicCheck, 4)
            .addSeparator(8)
            .addComponent(showHexCheck, 4)
            .addLabeledComponent("Max hex bytes:", maxHexSpinner, 4, false)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        val panel = JPanel(BorderLayout()).apply {
            add(form, BorderLayout.CENTER)
        }
        rootPanel = panel
        reset()
        return panel
    }

    override fun isModified(): Boolean {
        val settings = OmniBufSettings.getInstance()
        return (cliPathField?.text?.trim().orEmpty().ifEmpty { "omnibuf" } != settings.cliPath) ||
            (defaultSchemaField?.text?.trim().orEmpty() != settings.defaultSchemaPath) ||
            (defaultTypeField?.text?.trim().orEmpty() != settings.defaultMessageType) ||
            (defaultField0CheckBox?.isSelected != settings.defaultField0) ||
            (defaultDeterministicCheckBox?.isSelected != settings.defaultDeterministic) ||
            (showHexByDefaultCheckBox?.isSelected != settings.showHexByDefault) ||
            (maxHexBytesSpinner?.number != settings.maxHexBytes)
    }

    override fun apply() {
        val settings = OmniBufSettings.getInstance()
        settings.cliPath = cliPathField?.text?.trim().orEmpty().ifEmpty { "omnibuf" }
        settings.defaultSchemaPath = defaultSchemaField?.text?.trim().orEmpty()
        settings.defaultMessageType = defaultTypeField?.text?.trim().orEmpty()
        settings.defaultField0 = defaultField0CheckBox?.isSelected ?: true
        settings.defaultDeterministic = defaultDeterministicCheckBox?.isSelected ?: false
        settings.showHexByDefault = showHexByDefaultCheckBox?.isSelected ?: false
        settings.maxHexBytes = maxHexBytesSpinner?.number ?: OmniBufHex.DEFAULT_MAX_BYTES
        EditorNotifications.updateAll()
    }

    override fun reset() {
        val settings = OmniBufSettings.getInstance()
        cliPathField?.text = settings.cliPath
        defaultSchemaField?.text = settings.defaultSchemaPath
        defaultTypeField?.text = settings.defaultMessageType
        defaultField0CheckBox?.isSelected = settings.defaultField0
        defaultDeterministicCheckBox?.isSelected = settings.defaultDeterministic
        showHexByDefaultCheckBox?.isSelected = settings.showHexByDefault
        maxHexBytesSpinner?.number = settings.maxHexBytes
        cliStatusLabel?.text = " "
    }

    override fun disposeUIResources() {
        rootPanel = null
        cliPathField = null
        defaultSchemaField = null
        defaultTypeField = null
        defaultField0CheckBox = null
        defaultDeterministicCheckBox = null
        showHexByDefaultCheckBox = null
        maxHexBytesSpinner = null
        cliStatusLabel = null
    }
}
