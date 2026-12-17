package org.github.tjs2.sdk

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Path

class CiallangSdkPromptPolicyTest {
    @Test
    fun promptsForMissingManagedSdkWhenAutomaticDownloadIsOff() {
        assertTrue(
            CiallangSdkPromptPolicy.shouldShow(
                lookup = SdkLookup.NotInstalled,
                autoDownload = false,
                promptEnabled = true,
                dismissedForSession = false,
                updateInProgress = false,
            ),
        )
    }

    @Test
    fun suppressesPromptWhenAutomaticDownloadOrSuppressionIsChosen() {
        assertFalse(prompt(autoDownload = true))
        assertFalse(prompt(promptEnabled = false))
        assertFalse(prompt(dismissedForSession = true))
        assertFalse(prompt(updateInProgress = true))
    }

    @Test
    fun doesNotPromptForCustomOrUnsupportedSdkStates() {
        assertFalse(
            CiallangSdkPromptPolicy.shouldShow(
                lookup = SdkLookup.InvalidCustom(Path.of("missing-sdk"), "Missing SDK"),
                autoDownload = false,
                promptEnabled = true,
                dismissedForSession = false,
                updateInProgress = false,
            ),
        )
        assertFalse(
            CiallangSdkPromptPolicy.shouldShow(
                lookup = SdkLookup.UnsupportedPlatform("Unsupported"),
                autoDownload = false,
                promptEnabled = true,
                dismissedForSession = false,
                updateInProgress = false,
            ),
        )
    }

    @Test
    fun recognizesTjsAndDeclarationFileNames() {
        assertTrue(CiallangSdkPromptPolicy.isTjsFile("script.tjs"))
        assertTrue(CiallangSdkPromptPolicy.isTjsFile("library.d.tjs"))
        assertTrue(CiallangSdkPromptPolicy.isTjsFile("SCRIPT.TJS"))
        assertFalse(CiallangSdkPromptPolicy.isTjsFile("script.js"))
        assertFalse(CiallangSdkPromptPolicy.isTjsFile("tjs.txt"))
    }

    @Test
    fun freshSettingsAskBeforeDownloadingAndAllowPrompt() {
        val state = CiallangSettings.State()
        assertFalse(state.autoDownload)
        assertTrue(state.showSdkDownloadPrompt)
    }

    private fun prompt(
        autoDownload: Boolean = false,
        promptEnabled: Boolean = true,
        dismissedForSession: Boolean = false,
        updateInProgress: Boolean = false,
    ): Boolean =
        CiallangSdkPromptPolicy.shouldShow(
            lookup = SdkLookup.NotInstalled,
            autoDownload = autoDownload,
            promptEnabled = promptEnabled,
            dismissedForSession = dismissedForSession,
            updateInProgress = updateInProgress,
        )
}
