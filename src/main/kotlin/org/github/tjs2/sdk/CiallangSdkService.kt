package org.github.tjs2.sdk

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import org.github.tjs2.CiallangBundle
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

sealed interface SdkLookup {
    data class Ready(val sdk: CiallangSdk) : SdkLookup
    data object NotInstalled : SdkLookup
    data class InvalidCustom(val path: Path, val reason: String) : SdkLookup
    data class UnsupportedPlatform(val message: String) : SdkLookup
}

sealed interface SdkUpdateResult {
    data class UpToDate(val sdk: CiallangSdk, val latestVersion: String) : SdkUpdateResult
    data class Installed(val sdk: CiallangSdk, val previousVersion: String?) : SdkUpdateResult
    data class Disabled(val message: String) : SdkUpdateResult
    data class Unsupported(val message: String) : SdkUpdateResult
    data class Failed(val message: String, val cause: Throwable? = null) : SdkUpdateResult
}

class CiallangSdkService(
    private val client: CiallangReleaseClient = CiallangReleaseClient(),
    private val store: CiallangSdkStore = CiallangSdkStore(),
) {
    private val settings: CiallangSettings get() = CiallangSettings.getInstance()
    private val updateLock = Any()
    private var updateFuture: CompletableFuture<SdkUpdateResult>? = null
    private val autoCheckAttempted = AtomicBoolean(false)
    private val missingSdkPromptDismissed = AtomicBoolean(false)
    private val lastNotifiedVersion = AtomicReference<String?>(null)

    val managedSdkRoot: Path get() = store.root

    fun lookupCurrentSdk(): SdkLookup {
        val custom = settings.state.sdkPath.trim()
        val target = CiallangTarget.current()
        if (custom.isNotEmpty()) {
            val rawPath = try {
                Path.of(custom)
            } catch (e: RuntimeException) {
                return SdkLookup.InvalidCustom(Path.of("."), CiallangBundle.message("service.sdkPathInvalid"))
            }
            if (!rawPath.isAbsolute) {
                return SdkLookup.InvalidCustom(rawPath, CiallangBundle.message("service.sdkPathMustBeAbsolute"))
            }
            val path = rawPath.normalize()
            if (target == null) {
                return SdkLookup.UnsupportedPlatform(CiallangBundle.message("service.unsupportedPlatform"))
            }
            val sdk = readCiallangSdk(path, expectedTarget = target, custom = true)
            return if (sdk != null) {
                SdkLookup.Ready(sdk)
            } else {
                SdkLookup.InvalidCustom(
                    path,
                    CiallangBundle.message("service.customMissing"),
                )
            }
        }
        if (target == null) {
            return SdkLookup.UnsupportedPlatform(CiallangBundle.message("service.unsupportedPlatformHint"))
        }
        val sdk = store.loadManagedSdk()
        return if (sdk != null) SdkLookup.Ready(sdk) else SdkLookup.NotInstalled
    }

    fun installedVersionDescription(): String = when (val lookup = lookupCurrentSdk()) {
        is SdkLookup.Ready -> lookup.sdk.version + " " + CiallangBundle.message(
            if (lookup.sdk.custom) "status.custom" else "status.managed",
        )
        is SdkLookup.InvalidCustom -> CiallangBundle.message("status.invalidCustom")
        is SdkLookup.UnsupportedPlatform -> CiallangBundle.message("status.unsupported")
        SdkLookup.NotInstalled -> CiallangBundle.message("status.notInstalled")
    }

    fun resetAutoCheck() {
        autoCheckAttempted.set(false)
    }

    fun shouldShowMissingSdkPrompt(): Boolean =
        CiallangSdkPromptPolicy.shouldShow(
            lookup = lookupCurrentSdk(),
            autoDownload = settings.state.autoDownload,
            promptEnabled = settings.state.showSdkDownloadPrompt,
            dismissedForSession = missingSdkPromptDismissed.get(),
            updateInProgress = hasActiveUpdate(),
        )

    fun dismissMissingSdkPrompt(project: Project?, remember: Boolean) {
        missingSdkPromptDismissed.set(true)
        if (remember) {
            settings.state.showSdkDownloadPrompt = false
        }
        CiallangNotifications.missingSdkSettingsHint(project)
        CiallangMissingSdkNotificationProvider.refresh(project)
    }

    private fun hasActiveUpdate(): Boolean =
        synchronized(updateLock) {
            updateFuture?.isDone == false
        }

    /**
     * Called by the language server connection provider. It never checks for a newer version
     * when an installed SDK already exists, so starting the server does not wait for the network.
     */
    fun ensureSdkForServerStart(project: Project?): CiallangSdk {
        when (val lookup = lookupCurrentSdk()) {
            is SdkLookup.Ready -> return lookup.sdk
            is SdkLookup.InvalidCustom -> throw CiallangSdkException(
                CiallangBundle.message("error.invalidCustomPathHint", lookup.path, lookup.reason),
            )
            is SdkLookup.UnsupportedPlatform -> throw CiallangSdkException(lookup.message)
            SdkLookup.NotInstalled -> Unit
        }
        if (!settings.state.autoDownload) {
            throw CiallangSdkException(
                CiallangBundle.message("service.notInstalledAndDisabled"),
            )
        }
        val future = startUpdate(project, forceCheck = true, ensurePresent = true)
        return when (val result = await(future)) {
            is SdkUpdateResult.Installed -> result.sdk
            is SdkUpdateResult.UpToDate -> result.sdk
            is SdkUpdateResult.Unsupported -> throw CiallangSdkException(result.message)
            is SdkUpdateResult.Disabled -> throw CiallangSdkException(result.message)
            is SdkUpdateResult.Failed -> throw CiallangSdkException(result.message, result.cause)
        }
    }

    fun checkForUpdatesNow(project: Project?): CompletableFuture<SdkUpdateResult> =
        startUpdate(project, forceCheck = true, ensurePresent = true)

    /**
     * Runs at most one automatic download/update check per IDE session when a TJS file is opened.
     * The lookup is performed on the calling thread and is cheap (local files only).
     */
    fun maybeAutoUpdate(project: Project?): CompletableFuture<SdkUpdateResult>? {
        if (settings.state.sdkPath.isNotBlank()) return null
        if (!settings.state.autoDownload && !settings.state.autoUpdate) return null
        if (!settings.state.autoDownload && lookupCurrentSdk() == SdkLookup.NotInstalled) {
            CiallangMissingSdkNotificationProvider.refresh(project)
            return null
        }
        // Claim the check before any disk access: open/selection callbacks run on the EDT.
        if (!autoCheckAttempted.compareAndSet(false, true)) return null
        val future = startUpdate(
            project = project,
            forceCheck = false,
            ensurePresent = settings.state.autoDownload,
        )
        future.whenComplete { result, error ->
            if (error != null) {
                if (error is ProcessCanceledException || error is CancellationException) return@whenComplete
                val message = error.cause?.message ?: error.message ?: error.javaClass.simpleName
                CiallangNotifications.error(
                    project,
                    CiallangBundle.message("title.sdkUpdateFailed"),
                    message,
                )
            } else if (result is SdkUpdateResult.Failed) {
                CiallangNotifications.error(
                    project,
                    CiallangBundle.message("title.sdkUpdateFailed"),
                    result.message,
                )
            } else if (result is SdkUpdateResult.Unsupported) {
                CiallangNotifications.error(
                    project,
                    CiallangBundle.message("title.sdkUnavailable"),
                    result.message,
                    settings = false,
                )
            }
        }
        return future
    }

    private fun startUpdate(
        project: Project?,
        forceCheck: Boolean,
        ensurePresent: Boolean,
    ): CompletableFuture<SdkUpdateResult> {
        synchronized(updateLock) {
            updateFuture?.takeIf { !it.isDone }?.let { return it }
            val future = runTask(project, CiallangBundle.message("title.sdk")) { indicator ->
                performUpdate(project, indicator, forceCheck, ensurePresent)
            }
            updateFuture = future
            future.whenComplete { _, _ ->
                synchronized(updateLock) {
                    if (updateFuture === future) updateFuture = null
                }
            }
            return future
        }
    }

    private fun performUpdate(
        project: Project?,
        indicator: ProgressIndicator,
        forceCheck: Boolean,
        ensurePresent: Boolean,
    ): SdkUpdateResult {
        val lookup = lookupCurrentSdk()
        val current: CiallangSdk?
        when (lookup) {
            is SdkLookup.Ready -> current = lookup.sdk
            is SdkLookup.InvalidCustom -> return SdkUpdateResult.Failed(
                CiallangBundle.message("error.invalidCustomPath", lookup.path, lookup.reason),
            )
            is SdkLookup.UnsupportedPlatform -> return SdkUpdateResult.Unsupported(lookup.message)
            SdkLookup.NotInstalled -> current = null
        }

        if (current?.custom == true) {
            return SdkUpdateResult.Disabled(CiallangBundle.message("service.customDownloadDisabled"))
        }
        if (current == null) {
            if (!ensurePresent) return SdkUpdateResult.Disabled(CiallangBundle.message("service.notInstalled"))
        } else if (!forceCheck && !settings.state.autoUpdate) {
            return SdkUpdateResult.UpToDate(current, current.version)
        }

        val target = CiallangTarget.current()
            ?: return SdkUpdateResult.Unsupported(CiallangBundle.message("service.unsupportedPlatform"))
        val channel = settings.channel
        val candidate = try {
            client.latestRelease(channel, target, indicator)
        } catch (e: CiallangSdkException) {
            return SdkUpdateResult.Failed(e.message ?: CiallangBundle.message("service.queryFailed"), e)
        }

        val currentVersion = current?.let { CiallangVersion.parse(it.version) }
        if (currentVersion != null && currentVersion >= candidate.version) {
            indicator.text = CiallangBundle.message("service.upToDate", current.version)
            return SdkUpdateResult.UpToDate(current, candidate.version.toString())
        }

        return installCandidate(
            project = project,
            indicator = indicator,
            candidate = candidate,
            target = target,
            previousVersion = current?.version,
        )
    }

    private fun installCandidate(
        project: Project?,
        indicator: ProgressIndicator,
        candidate: CiallangReleaseCandidate,
        target: CiallangTarget,
        previousVersion: String?,
    ): SdkUpdateResult {
        val version = candidate.version.toString()
        val packageName = target.packageName(version)
        val sdkRoot = store.root
        var temporary: Path? = null
        try {
            Files.createDirectories(sdkRoot)
            temporary = Files.createTempDirectory(sdkRoot, ".tmp-")
            val archive = temporary.resolve(candidate.archive.name)
            indicator.isIndeterminate = false
            indicator.fraction = 0.0
            client.download(candidate.archive, archive, indicator) { indicator.checkCanceled() }

            indicator.isIndeterminate = true
            indicator.text = CiallangBundle.message("service.verify", version)
            val checksum = client.readChecksum(candidate.checksum) { indicator.checkCanceled() }
            CiallangArchive.verifyChecksum(archive, checksum, candidate.archive.name) {
                indicator.checkCanceled()
            }

            indicator.text = CiallangBundle.message("service.extract", version)
            val extractDirectory = temporary.resolve("extract")
            CiallangArchive.extract(archive, extractDirectory, target.platform) {
                indicator.checkCanceled()
            }
            val unpacked = extractDirectory.resolve(packageName)
            val unpackedSdk = readCiallangSdk(
                root = unpacked,
                expectedTarget = target,
                expectedVersion = version,
                expectedPackageName = packageName,
            ) ?: throw CiallangSdkException(
                CiallangBundle.message("service.incomplete"),
            )

            val finalDirectory = store.installDirectory(packageName)
            val installed = withInstallLock(sdkRoot) {
                val existing = if (Files.isDirectory(finalDirectory)) {
                    readCiallangSdk(
                        root = finalDirectory,
                        expectedTarget = target,
                        expectedVersion = version,
                        expectedPackageName = packageName,
                    )
                } else {
                    null
                }
                if (existing == null) {
                    if (Files.exists(finalDirectory)) {
                        deleteRecursively(finalDirectory)
                        if (Files.exists(finalDirectory)) {
                            throw CiallangSdkException(
                                CiallangBundle.message("service.replaceDirectory", finalDirectory),
                            )
                        }
                    }
                    CiallangArchive.moveAtomically(unpackedSdk.root, finalDirectory)
                }
                val verified = readCiallangSdk(
                    root = finalDirectory,
                    expectedTarget = target,
                    expectedVersion = version,
                    expectedPackageName = packageName,
                ) ?: throw CiallangSdkException(CiallangBundle.message("service.installVerifyFailed"))
                store.saveActive(verified)
                verified
            }
            indicator.text = CiallangBundle.message("service.installed", version)
            notifyInstalledOnce(project, installed, previousVersion)
            return SdkUpdateResult.Installed(installed, previousVersion)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: CiallangSdkException) {
            return SdkUpdateResult.Failed(
                e.message ?: CiallangBundle.message("service.installFailed", e.javaClass.simpleName),
                e,
            )
        } catch (e: IOException) {
            return SdkUpdateResult.Failed(
                CiallangBundle.message("service.installFailed", e.message ?: e.javaClass.simpleName),
                e,
            )
        } catch (e: RuntimeException) {
            return SdkUpdateResult.Failed(
                CiallangBundle.message("service.installFailed", e.message ?: e.javaClass.simpleName),
                e,
            )
        } finally {
            temporary?.let {
                try {
                    deleteRecursively(it)
                } catch (_: IOException) {
                    // Temporary directories are best-effort cleanup.
                }
            }
        }
    }

    private fun notifyInstalledOnce(project: Project?, sdk: CiallangSdk, previousVersion: String?) {
        if (lastNotifiedVersion.getAndSet(sdk.version) == sdk.version) return
        try {
            CiallangNotifications.installed(project, sdk.version, previousVersion)
        } catch (_: RuntimeException) {
            // A notification failure must not turn a completed SDK installation into an error.
        }
    }

    private fun await(future: CompletableFuture<SdkUpdateResult>): SdkUpdateResult {
        return try {
            future.get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw CiallangSdkException(CiallangBundle.message("service.downloadInterrupted"), e)
        } catch (e: CancellationException) {
            throw CiallangSdkException(CiallangBundle.message("service.downloadCanceled"), e)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is CiallangSdkException) throw cause
            throw CiallangSdkException(cause?.message ?: CiallangBundle.message("service.downloadFailed"), cause)
        }
    }

    /**
     * Serializes final-directory installation and marker updates between IDE processes that share
     * the same system directory. Download and extraction happen outside the lock.
     */
    private fun <T> withInstallLock(sdkRoot: Path, block: () -> T): T {
        Files.createDirectories(sdkRoot)
        val lockFile = sdkRoot.resolve(".install.lock")
        FileChannel.open(
            lockFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
        ).use { channel ->
            channel.lock().use {
                return block()
            }
        }
    }

    private fun <T> runTask(
        project: Project?,
        title: String,
        block: (ProgressIndicator) -> T,
    ): CompletableFuture<T> {
        val future = CompletableFuture<T>()
        val task = object : Task.Backgroundable(project, title, true) {
            override fun run(indicator: ProgressIndicator) {
                try {
                    future.complete(block(indicator))
                } catch (e: ProcessCanceledException) {
                    future.completeExceptionally(e)
                    throw e
                } catch (e: Throwable) {
                    future.completeExceptionally(e)
                }
            }

            override fun onThrowable(error: Throwable) {
                future.completeExceptionally(error)
            }

            override fun onCancel() {
                future.completeExceptionally(ProcessCanceledException())
            }

            override fun onFinished() {
                if (!future.isDone) {
                    future.completeExceptionally(ProcessCanceledException())
                }
            }
        }
        ProgressManager.getInstance().run(task)
        return future
    }

    private fun deleteRecursively(directory: Path) {
        if (!Files.exists(directory)) return
        Files.walk(directory).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { path ->
                try {
                    Files.deleteIfExists(path)
                } catch (_: IOException) {
                    // If a previous server process still holds a file, leave it for a later retry.
                }
            }
        }
    }

    companion object {
        fun getInstance(): CiallangSdkService =
            ApplicationManager.getApplication().getService(CiallangSdkService::class.java)
    }
}
