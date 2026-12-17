package org.github.tjs2.sdk

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.EditorNotificationPanel
import com.intellij.ui.EditorNotifications
import org.github.tjs2.CiallangBundle

class CiallangMissingSdkNotificationProvider : EditorNotifications.Provider<EditorNotificationPanel>() {
    override fun getKey(): Key<EditorNotificationPanel> = KEY

    override fun createNotificationPanel(
        file: VirtualFile,
        fileEditor: FileEditor,
        project: Project,
    ): EditorNotificationPanel? {
        if (project.isDisposed || !CiallangSdkPromptPolicy.isTjsFile(file.name)) return null

        val service = CiallangSdkService.getInstance()
        if (!service.shouldShowMissingSdkPrompt()) return null

        return EditorNotificationPanel(EditorNotificationPanel.Status.Warning).apply {
            text = CiallangBundle.message("banner.missingSdk.text")
            createActionLabel(CiallangBundle.message("banner.missingSdk.download")) {
                CiallangDownloadSdkAction.trigger(project)
                CiallangMissingSdkNotificationProvider.refresh(project)
            }
            createActionLabel(CiallangBundle.message("banner.missingSdk.cancel")) {
                service.dismissMissingSdkPrompt(project, remember = false)
            }
            createActionLabel(CiallangBundle.message("banner.missingSdk.dontShowAgain")) {
                service.dismissMissingSdkPrompt(project, remember = true)
            }
        }
    }

    companion object {
        private val KEY: Key<EditorNotificationPanel> =
            Key.create("CiallangMissingSdkNotification")

        fun refresh(project: Project?) {
            if (project == null) return
            ApplicationManager.getApplication().invokeLater({
                if (!project.isDisposed) {
                    EditorNotifications.getInstance(project).updateAllNotifications()
                }
            }, ModalityState.any())
        }
    }
}
