package com.omnibuf.jetbrains

import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotificationProvider
import java.awt.datatransfer.StringSelection
import java.util.function.Function
import javax.swing.JComponent

class OmniBufCliNotificationProvider : EditorNotificationProvider, DumbAware {
    override fun collectNotificationData(
        project: Project,
        file: VirtualFile,
    ): Function<in FileEditor, out JComponent?>? {
        if (!isOmniBufFile(file)) {
            return null
        }

        val configuredPath = OmniBufSettings.getInstance().cliPath
        if (OmniBufCli.resolveExecutable(configuredPath) != null) {
            return null
        }

        return Function { fileEditor ->
            EditorNotificationPanel(fileEditor, EditorNotificationPanel.Status.Warning).apply {
                text = "OmniBuf CLI not found (\"$configuredPath\"). Install via: ${OmniBufCli.INSTALL_BREW_CMD}  or  ${OmniBufCli.INSTALL_MISE_CMD}"
                createActionLabel("Copy brew command") {
                    CopyPasteManager.getInstance().setContents(StringSelection(OmniBufCli.INSTALL_BREW_CMD))
                }
                createActionLabel("Copy mise command") {
                    CopyPasteManager.getInstance().setContents(StringSelection(OmniBufCli.INSTALL_MISE_CMD))
                }
                createActionLabel("OmniBuf Settings") {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, OmniBufSettingsConfigurable::class.java)
                }
            }
        }
    }

    internal companion object {
        fun isOmniBufFile(file: VirtualFile): Boolean =
            file.fileType == OmniBufFileType || file.extension.equals("obuf", ignoreCase = true)
    }
}
