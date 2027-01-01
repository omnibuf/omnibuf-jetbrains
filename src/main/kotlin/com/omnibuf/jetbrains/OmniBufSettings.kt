package com.omnibuf.jetbrains

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@Service(Service.Level.APP)
@State(
    name = "OmniBufSettings",
    storages = [Storage("omnibuf.xml")],
)
class OmniBufSettings : PersistentStateComponent<OmniBufSettings.State> {
    data class State(
        var cliPath: String = "omnibuf",
        var defaultField0: Boolean = true,
        var defaultDeterministic: Boolean = false,
        var showHexByDefault: Boolean = false,
        var defaultSchemaPath: String = "",
        var defaultMessageType: String = "",
        var maxHexBytes: Int = OmniBufHex.DEFAULT_MAX_BYTES,
    )

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state.copy(
            cliPath = state.cliPath.trim().ifEmpty { "omnibuf" },
            maxHexBytes = state.maxHexBytes.coerceIn(16, OmniBufCli.MAX_CLI_BUFFER_BYTES),
        )
    }

    var cliPath: String
        get() = myState.cliPath
        set(value) {
            myState.cliPath = value.trim().ifEmpty { "omnibuf" }
        }

    var defaultField0: Boolean
        get() = myState.defaultField0
        set(value) {
            myState.defaultField0 = value
        }

    var defaultDeterministic: Boolean
        get() = myState.defaultDeterministic
        set(value) {
            myState.defaultDeterministic = value
        }

    var showHexByDefault: Boolean
        get() = myState.showHexByDefault
        set(value) {
            myState.showHexByDefault = value
        }

    var defaultSchemaPath: String
        get() = myState.defaultSchemaPath
        set(value) {
            myState.defaultSchemaPath = value.trim()
        }

    var defaultMessageType: String
        get() = myState.defaultMessageType
        set(value) {
            myState.defaultMessageType = value.trim()
        }

    var maxHexBytes: Int
        get() = myState.maxHexBytes
        set(value) {
            myState.maxHexBytes = value.coerceIn(16, OmniBufCli.MAX_CLI_BUFFER_BYTES)
        }

    companion object {
        fun getInstance(): OmniBufSettings =
            ApplicationManager.getApplication().getService(OmniBufSettings::class.java)
    }
}
