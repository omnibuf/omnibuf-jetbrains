package com.omnibuf.jetbrains

import com.intellij.openapi.fileTypes.FileType
import javax.swing.Icon

object OmniBufFileType : FileType {
    override fun getName(): String = "OmniBuf"

    override fun getDescription(): String = "OmniBuf binary message"

    override fun getDefaultExtension(): String = "obuf"

    override fun getIcon(): Icon = OmniBufIcons.File

    override fun isBinary(): Boolean = true
}
