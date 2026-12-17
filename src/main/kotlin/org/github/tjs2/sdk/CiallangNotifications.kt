package org.github.tjs2.sdk

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import org.github.tjs2.lsp.CiallangServerControl

object CiallangNotifications {
    private const val GROUP_ID = "Ciallang"

    fun info(project: Project?, title: String, content: String) {
        notify(project, title, content, NotificationType.INFORMATION)
    }

    fun warning(project: Project?, title: String, content: String) {
        notify(project, title, content, NotificationType.WARNING)
    }

    fun error(project: Project?, title: String, content: String, settings: Boolean = true) {
        ApplicationManager.getApplication().invokeLater({
            val notification = NotificationGroupManager.getInstance()
                .getNotificationGroup(GROUP_ID)
                .createNotification(title, content, NotificationType.ERROR)
            if (settings) {
                notification.addAction(NotificationAction.createSimple("打开 Ciallang 设置") {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, CiallangConfigurable::class.java)
                })
            }
            notification.notify(project)
        }, ModalityState.any())
    }

    fun installed(project: Project?, version: String, previousVersion: String?) {
        ApplicationManager.getApplication().invokeLater({
            val notification = NotificationGroupManager.getInstance()
                .getNotificationGroup(GROUP_ID)
                .createNotification(
                    "Ciallang SDK",
                    if (previousVersion == null) {
                        "Ciallang SDK $version 已下载、校验并安装。"
                    } else {
                        "Ciallang SDK 已从 $previousVersion 更新到 $version；重启 Ciallang 语言服务器后生效。"
                    },
                    NotificationType.INFORMATION,
                )
            if (previousVersion != null && project != null) {
                notification.addAction(NotificationAction.createSimple("重启语言服务器") {
                    CiallangServerControl.restart(project)
                })
            }
            notification.notify(project)
        }, ModalityState.any())
    }

    private fun notify(project: Project?, title: String, content: String, type: NotificationType) {
        ApplicationManager.getApplication().invokeLater({
            NotificationGroupManager.getInstance()
                .getNotificationGroup(GROUP_ID)
                .createNotification(title, content, type)
                .notify(project)
        }, ModalityState.any())
    }
}
