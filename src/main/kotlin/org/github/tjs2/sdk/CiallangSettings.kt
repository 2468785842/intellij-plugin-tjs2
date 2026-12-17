package org.github.tjs2.sdk

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import org.github.tjs2.CiallangBundle

enum class CiallangChannel(val key: String) {
    STABLE("stable"),
    PRERELEASE("prerelease");

    val displayName: String get() = CiallangBundle.message("channel.$key")

    override fun toString(): String = displayName

    companion object {
        fun fromKey(value: String?): CiallangChannel =
            entries.firstOrNull { it.key == value } ?: STABLE
    }
}

@State(
    name = "CiallangSettings",
    storages = [Storage("tjs2-ciallang.xml")],
)
class CiallangSettings : PersistentStateComponent<CiallangSettings.State> {
    data class State(
        var sdkPath: String = "",
        var autoDownload: Boolean = false,
        var autoUpdate: Boolean = true,
        var channel: String = CiallangChannel.STABLE.key,
        var formattingEnabled: Boolean = true,
        var indentWidth: Int = 4,
        var showSdkDownloadPrompt: Boolean = true,
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state.copy()
    }

    val channel: CiallangChannel get() = CiallangChannel.fromKey(state.channel)

    companion object {
        fun getInstance(): CiallangSettings =
            ApplicationManager.getApplication().getService(CiallangSettings::class.java)
    }
}
