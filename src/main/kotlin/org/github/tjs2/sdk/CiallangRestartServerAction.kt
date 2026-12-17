package org.github.tjs2.sdk

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import org.github.tjs2.CiallangBundle
import org.github.tjs2.lsp.CiallangServerControl

class CiallangRestartServerAction : AnAction() {
    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: CiallangActionProjects.active()
        if (project == null) {
            CiallangNotifications.warning(
                null,
                CiallangBundle.message("title.sdk"),
                CiallangBundle.message("warning.noProject"),
            )
            return
        }
        CiallangServerControl.restart(project)
    }

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabled = (event.project ?: CiallangActionProjects.active()) != null
    }
}
