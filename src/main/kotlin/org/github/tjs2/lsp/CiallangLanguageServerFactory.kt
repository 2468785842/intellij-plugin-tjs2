package org.github.tjs2.lsp

import com.intellij.openapi.project.Project
import com.redhat.devtools.lsp4ij.LanguageServerFactory
import com.redhat.devtools.lsp4ij.LanguageServerEnablementSupport
import com.redhat.devtools.lsp4ij.client.features.LSPClientFeatures
import com.redhat.devtools.lsp4ij.server.StreamConnectionProvider
import org.github.tjs2.sdk.CiallangSettings
import org.github.tjs2.sdk.CiallangSdkStore
import java.nio.file.Files
import java.util.Collections
import java.util.WeakHashMap

class CiallangLanguageServerFactory : LanguageServerFactory, LanguageServerEnablementSupport {
    private val userEnabled = Collections.synchronizedMap(WeakHashMap<Project, Boolean>())

    override fun createConnectionProvider(project: Project): StreamConnectionProvider =
        CiallangLanguageServer(project)

    override fun createClientFeatures(): LSPClientFeatures = LSPClientFeatures()

    override fun isEnabled(project: Project): Boolean {
        val userSetting = synchronized(userEnabled) { userEnabled[project] } ?: true
        if (!userSetting) return false
        val settings = CiallangSettings.getInstance().state
        if (settings.autoDownload || settings.sdkPath.isNotBlank()) return true
        return Files.isRegularFile(CiallangSdkStore.defaultSdkRoot().resolve("current.json"))
    }

    override fun setEnabled(enabled: Boolean, project: Project) {
        synchronized(userEnabled) {
            if (enabled) {
                userEnabled.remove(project)
            } else {
                userEnabled[project] = false
            }
        }
    }
}
