package org.github.tjs2.sdk

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.vfs.VirtualFile

class CiallangEditorListener : FileEditorManagerListener {
    override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
        triggerIfTjs(source.project, file)
    }

    override fun selectionChanged(event: FileEditorManagerEvent) {
        event.newFile?.let { triggerIfTjs(event.manager.project, it) }
    }

    private fun triggerIfTjs(project: com.intellij.openapi.project.Project, file: VirtualFile) {
        if (!file.extension.equals("tjs", ignoreCase = true)) return
        CiallangSdkService.getInstance().maybeAutoUpdate(project)
    }
}
