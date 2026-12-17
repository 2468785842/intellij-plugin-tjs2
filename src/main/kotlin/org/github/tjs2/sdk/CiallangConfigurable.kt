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
import org.github.tjs2.CiallangBundle
import org.github.tjs2.lsp.CiallangServerControl
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JComponent
import javax.swing.JPanel

class CiallangConfigurable : Configurable {
    private var panel: JPanel? = null
    private val sdkPathField = TextFieldWithBrowseButton()
    private val autoDownloadCheck = JBCheckBox(CiallangBundle.message("settings.autoDownload"))
    private val autoUpdateCheck = JBCheckBox(CiallangBundle.message("settings.autoUpdate"))
    private val channelCombo = JComboBox(CiallangChannel.entries.toTypedArray())
    private val formattingEnabledCheck = JBCheckBox(CiallangBundle.message("settings.formattingEnabled"))
    private val indentWidthSpinner = JBIntSpinner(4, 1, 16)
    private val statusLabel = JBLabel()

    override fun getDisplayName(): String = "Ciallang"

    override fun createComponent(): JComponent {
        panel?.let { return it }

        sdkPathField.addBrowseFolderListener(
            null,
            FileChooserDescriptorFactory.createSingleFolderDescriptor(),
        )

        val downloadButton = JButton(CiallangBundle.message("settings.downloadButton"))
        downloadButton.addActionListener {
            apply()
            val project = CiallangActionProjects.active()
            statusLabel.text = CiallangBundle.message("settings.checking")
            val future = CiallangDownloadSdkAction.trigger(project)
            future.whenComplete { _, _ ->
                ApplicationManager.getApplication().invokeLater({
                    statusLabel.text = statusText()
                }, ModalityState.any())
            }
        }
        val restartButton = JButton(CiallangBundle.message("settings.restartButton"))
        restartButton.addActionListener {
            val project = CiallangActionProjects.active()
            if (project == null) {
                CiallangNotifications.warning(
                    null,
                    CiallangBundle.message("title.sdk"),
                    CiallangBundle.message("warning.noProject"),
                )
            } else {
                CiallangServerControl.restart(project)
            }
        }
        val buttonPanel = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            add(downloadButton)
            add(restartButton)
        }

        val form = FormBuilder.createFormBuilder()
            .addComponent(JBLabel(CiallangBundle.message("settings.sdk.header")))
            .addLabeledComponent(CiallangBundle.message("settings.sdkPath.label"), sdkPathField)
            .addComponent(JBLabel(CiallangBundle.message("settings.sdkPath.hint")))
            .addComponent(autoDownloadCheck)
            .addComponent(autoUpdateCheck)
            .addLabeledComponent(CiallangBundle.message("settings.channel.label"), channelCombo)
            .addVerticalGap(12)
            .addComponent(JBLabel(CiallangBundle.message("settings.formatting.header")))
            .addComponent(formattingEnabledCheck)
            .addLabeledComponent(CiallangBundle.message("settings.indent.label"), indentWidthSpinner)
            .addComponent(JBLabel(CiallangBundle.message("settings.indent.hint")))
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
        CiallangMissingSdkNotificationProvider.refresh(CiallangActionProjects.active())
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
        return CiallangBundle.message("settings.status", service.installedVersionDescription(), service.managedSdkRoot)
    }
}
