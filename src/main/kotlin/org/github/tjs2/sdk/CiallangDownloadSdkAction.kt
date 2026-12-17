package org.github.tjs2.sdk

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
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
                when {
                    error != null -> {
                        val cause = if (error is CompletionException) error.cause ?: error else error
                        if (cause is com.intellij.openapi.progress.ProcessCanceledException) return@whenComplete
                        if (cause is java.util.concurrent.CancellationException) return@whenComplete
                        CiallangNotifications.error(
                            project,
                            "Ciallang SDK 下载失败",
                            cause.message ?: cause.javaClass.simpleName,
                        )
                    }
                    result is SdkUpdateResult.UpToDate ->
                        CiallangNotifications.info(project, "Ciallang SDK", "当前版本 ${result.sdk.version} 已是最新。")
                    result is SdkUpdateResult.Disabled ->
                        CiallangNotifications.warning(project, "Ciallang SDK", result.message)
                    result is SdkUpdateResult.Unsupported ->
                        CiallangNotifications.error(project, "Ciallang SDK 不可用", result.message, settings = false)
                    result is SdkUpdateResult.Failed ->
                        CiallangNotifications.error(project, "Ciallang SDK 下载失败", result.message)
                    result is SdkUpdateResult.Installed -> Unit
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
