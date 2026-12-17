package org.github.tjs2.sdk

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import org.github.tjs2.lsp.CiallangServerControl

class CiallangRestartServerAction : AnAction() {
    override fun actionPerformed(event: AnActionEvent) {
        val project = event.project ?: CiallangActionProjects.active()
        if (project == null) {
            CiallangNotifications.warning(null, "Ciallang", "请先打开一个项目。")
            return
        }
        CiallangServerControl.restart(project)
    }

    override fun update(event: AnActionEvent) {
        event.presentation.isEnabled = (event.project ?: CiallangActionProjects.active()) != null
    }
}
