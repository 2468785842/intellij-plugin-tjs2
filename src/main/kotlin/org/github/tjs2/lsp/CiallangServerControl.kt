package org.github.tjs2.lsp

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.redhat.devtools.lsp4ij.LanguageServerManager
import org.github.tjs2.CiallangBundle
import org.github.tjs2.sdk.CiallangNotifications

object CiallangServerControl {
    fun restart(project: Project) {
        ApplicationManager.getApplication().invokeLater({
            try {
                LanguageServerManager.getInstance(project).start(
                    "ciallang",
                    LanguageServerManager.StartOptions().setForceRestart(true),
                )
            } catch (e: RuntimeException) {
                CiallangNotifications.error(
                    project,
                    CiallangBundle.message("title.restartFailed"),
                    e.message ?: e.javaClass.simpleName,
                )
            }
        }, ModalityState.any())
    }
}
