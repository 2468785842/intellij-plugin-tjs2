package org.github.tjs2.sdk

internal object CiallangSdkPromptPolicy {
    fun shouldShow(
        lookup: SdkLookup,
        autoDownload: Boolean,
        promptEnabled: Boolean,
        dismissedForSession: Boolean,
        updateInProgress: Boolean,
    ): Boolean =
        lookup == SdkLookup.NotInstalled &&
            !autoDownload &&
            promptEnabled &&
            !dismissedForSession &&
            !updateInProgress

    fun isTjsFile(fileName: String): Boolean =
        fileName.endsWith(".tjs", ignoreCase = true)
}
