package org.github.tjs2.sdk

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import org.github.tjs2.CiallangBundle
import org.github.tjs2.lsp.CiallangServerControl
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException

class CiallangDownloadSdkAction : AnAction() {
    override fun actionPerformed(event: AnActionEvent) {
        trigger(event.project)
    }

    companion object {
        fun trigger(project: Project?): CompletableFuture<SdkUpdateResult> {
            val future = CiallangSdkService.getInstance().checkForUpdatesNow(project)
            future.whenComplete { result, error ->
                try {
                    when {
                        error != null -> {
                            val cause = if (error is CompletionException) error.cause ?: error else error
                            if (cause is com.intellij.openapi.progress.ProcessCanceledException) return@whenComplete
                            if (cause is java.util.concurrent.CancellationException) return@whenComplete
                            CiallangNotifications.error(
                                project,
                                CiallangBundle.message("title.sdkDownloadFailed"),
                                cause.message ?: cause.javaClass.simpleName,
                            )
                        }
                        result is SdkUpdateResult.UpToDate ->
                            CiallangNotifications.info(
                                project,
                                CiallangBundle.message("title.sdk"),
                                CiallangBundle.message("notification.upToDate", result.sdk.version),
                            )
                        result is SdkUpdateResult.Disabled ->
                            CiallangNotifications.warning(project, CiallangBundle.message("title.sdk"), result.message)
                        result is SdkUpdateResult.Unsupported ->
                            CiallangNotifications.error(
                                project,
                                CiallangBundle.message("title.sdkUnavailable"),
                                result.message,
                                settings = false,
                            )
                        result is SdkUpdateResult.Failed ->
                            CiallangNotifications.error(
                                project,
                                CiallangBundle.message("title.sdkDownloadFailed"),
                                result.message,
                            )
                        result is SdkUpdateResult.Installed -> {
                            if (project != null && result.previousVersion == null) {
                                CiallangServerControl.restart(project)
                            }
                        }
                    }
                } finally {
                    CiallangMissingSdkNotificationProvider.refresh(project)
                }
            }
            return future
        }
    }
}

object CiallangActionProjects {
    fun active(): Project? =
        ProjectManager.getInstance().openProjects.firstOrNull { !it.isDisposed && !it.isDefault }
}
