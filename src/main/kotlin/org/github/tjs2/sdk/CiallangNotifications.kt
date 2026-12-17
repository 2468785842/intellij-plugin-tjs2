package org.github.tjs2.sdk

import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import org.github.tjs2.CiallangBundle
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
                notification.addAction(NotificationAction.createSimple(CiallangBundle.message("notification.openSettings")) {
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
                    CiallangBundle.message("title.sdk"),
                    if (previousVersion == null) {
                        CiallangBundle.message("notification.installed", version)
                    } else {
                        CiallangBundle.message("notification.updated", previousVersion, version)
                    },
                    NotificationType.INFORMATION,
                )
            if (previousVersion != null && project != null) {
                notification.addAction(NotificationAction.createSimple(CiallangBundle.message("notification.restartServer")) {
                    CiallangServerControl.restart(project)
                })
            }
            notification.notify(project)
        }, ModalityState.any())
    }

    fun missingSdkSettingsHint(project: Project?) {
        ApplicationManager.getApplication().invokeLater({
            val notification = NotificationGroupManager.getInstance()
                .getNotificationGroup(GROUP_ID)
                .createNotification(
                    CiallangBundle.message("title.sdkNotInstalled"),
                    CiallangBundle.message("notification.missingSdk.guide"),
                    NotificationType.WARNING,
                )
            notification.addAction(NotificationAction.createSimple(CiallangBundle.message("notification.openSettings")) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, CiallangConfigurable::class.java)
            })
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
