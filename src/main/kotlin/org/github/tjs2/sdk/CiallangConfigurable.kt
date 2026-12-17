package org.github.tjs2.sdk

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.ui.JBIntSpinner
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.FormBuilder
import org.github.tjs2.lsp.CiallangServerControl
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JPanel

class CiallangConfigurable : Configurable {
    private var panel: JPanel? = null
    private val sdkPathField = TextFieldWithBrowseButton()
    private val autoDownloadCheck = JBCheckBox("首次需要时自动下载缺失的 Ciallang SDK")
    private val autoUpdateCheck = JBCheckBox("每个 IDE 会话首次打开 TJS 文件时检查并安装更新")
    private val channelCombo = JComboBox(CiallangChannel.entries.toTypedArray())
    private val formattingEnabledCheck = JBCheckBox("启用 cial-fmt 代码格式化（Reformat Code）")
    private val indentWidthSpinner = JBIntSpinner(4, 1, 16)
    private val statusLabel = JBLabel()

    override fun getDisplayName(): String = "Ciallang"

    override fun createComponent(): JComponent {
        panel?.let { return it }

        sdkPathField.addBrowseFolderListener(
            null,
            FileChooserDescriptorFactory.createSingleFolderDescriptor(),
        )

        val downloadButton = JButton("下载/更新 SDK")
        downloadButton.addActionListener {
            apply()
            val project = CiallangActionProjects.active()
            statusLabel.text = "正在检查 Ciallang SDK…"
            val future = CiallangDownloadSdkAction.trigger(project)
            future.whenComplete { _, _ ->
                ApplicationManager.getApplication().invokeLater({
                    statusLabel.text = statusText()
                }, ModalityState.any())
            }
        }
        val restartButton = JButton("重启语言服务器")
        restartButton.addActionListener {
            val project = CiallangActionProjects.active()
            if (project == null) {
                CiallangNotifications.warning(null, "Ciallang", "请先打开一个项目。")
            } else {
                CiallangServerControl.restart(project)
            }
        }
        val buttonPanel = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            add(downloadButton)
            add(restartButton)
        }

        val form = FormBuilder.createFormBuilder()
            .addComponent(JBLabel("<html><b>Ciallang SDK</b></html>"))
            .addLabeledComponent("SDK 路径：", sdkPathField)
            .addComponent(JBLabel("留空时使用自动安装的 SDK。手动路径需为绝对路径，并包含 bin/cial-lsp、bin/cial-fmt 与系统声明。"))
            .addComponent(autoDownloadCheck)
            .addComponent(autoUpdateCheck)
            .addLabeledComponent("更新通道：", channelCombo)
            .addVerticalGap(12)
            .addComponent(JBLabel("<html><b>格式化</b></html>"))
            .addComponent(formattingEnabledCheck)
            .addLabeledComponent("缩进宽度（空格）：", indentWidthSpinner)
            .addComponent(JBLabel("cial-fmt 仅支持空格缩进与整文件格式化；格式化失败会在通知中显示其诊断。"))
            .addVerticalGap(12)
            .addComponent(statusLabel)
            .addComponent(buttonPanel)
            .addComponentFillVertically(JPanel(), 0)
            .panel
        panel = form
        reset()
        return form
    }

    override fun isModified(): Boolean {
        val state = CiallangSettings.getInstance().state
        return sdkPathField.text.trim() != state.sdkPath ||
            autoDownloadCheck.isSelected != state.autoDownload ||
            autoUpdateCheck.isSelected != state.autoUpdate ||
            selectedChannel().key != state.channel ||
            formattingEnabledCheck.isSelected != state.formattingEnabled ||
            indentWidthSpinner.number != state.indentWidth
    }

    override fun apply() {
        val state = CiallangSettings.getInstance().state
        state.sdkPath = sdkPathField.text.trim()
        state.autoDownload = autoDownloadCheck.isSelected
        state.autoUpdate = autoUpdateCheck.isSelected
        state.channel = selectedChannel().key
        state.formattingEnabled = formattingEnabledCheck.isSelected
        state.indentWidth = indentWidthSpinner.number
        CiallangSdkService.getInstance().resetAutoCheck()
        statusLabel.text = statusText()
    }

    override fun reset() {
        val state = CiallangSettings.getInstance().state
        sdkPathField.text = state.sdkPath
        autoDownloadCheck.isSelected = state.autoDownload
        autoUpdateCheck.isSelected = state.autoUpdate
        channelCombo.selectedItem = CiallangChannel.fromKey(state.channel)
        formattingEnabledCheck.isSelected = state.formattingEnabled
        indentWidthSpinner.number = state.indentWidth.coerceIn(1, 16)
        statusLabel.text = statusText()
    }

    private fun selectedChannel(): CiallangChannel =
        channelCombo.selectedItem as? CiallangChannel ?: CiallangChannel.STABLE

    private fun statusText(): String {
        val service = CiallangSdkService.getInstance()
        return "当前 SDK：${service.installedVersionDescription()}　　自动安装目录：${service.managedSdkRoot}"
    }
}
