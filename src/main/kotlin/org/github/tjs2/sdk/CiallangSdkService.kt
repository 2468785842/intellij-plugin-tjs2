package org.github.tjs2.sdk

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.ProgressManager
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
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
    private val lastNotifiedVersion = AtomicReference<String?>(null)

    val managedSdkRoot: Path get() = store.root

    fun lookupCurrentSdk(): SdkLookup {
        val custom = settings.state.sdkPath.trim()
        val target = CiallangTarget.current()
        if (custom.isNotEmpty()) {
            val rawPath = try {
                Path.of(custom)
            } catch (e: RuntimeException) {
                return SdkLookup.InvalidCustom(Path.of("."), "路径格式无效")
            }
            if (!rawPath.isAbsolute) {
                return SdkLookup.InvalidCustom(rawPath, "SDK 路径必须为绝对路径")
            }
            val path = rawPath.normalize()
            if (target == null) {
                return SdkLookup.UnsupportedPlatform("当前系统或架构不受 Ciallang SDK 自动下载支持")
            }
            val sdk = readCiallangSdk(path, expectedTarget = target, custom = true)
            return if (sdk != null) {
                SdkLookup.Ready(sdk)
            } else {
                SdkLookup.InvalidCustom(
                    path,
                    "目录中缺少匹配当前平台的 bin/cial-lsp、bin/cial-fmt、系统声明或 build-info.json",
                )
            }
        }
        if (target == null) {
            return SdkLookup.UnsupportedPlatform(
                "当前系统或架构不受 Ciallang SDK 自动下载支持；请在 Ciallang 设置中指定已有 SDK 路径"
            )
        }
        val sdk = store.loadManagedSdk()
        return if (sdk != null) SdkLookup.Ready(sdk) else SdkLookup.NotInstalled
    }

    fun installedVersionDescription(): String = when (val lookup = lookupCurrentSdk()) {
        is SdkLookup.Ready -> lookup.sdk.version + if (lookup.sdk.custom) "（自定义路径）" else "（自动安装）"
        is SdkLookup.InvalidCustom -> "自定义 SDK 路径无效"
        is SdkLookup.UnsupportedPlatform -> "当前平台不支持自动下载"
        SdkLookup.NotInstalled -> "未安装"
    }

    fun resetAutoCheck() {
        autoCheckAttempted.set(false)
    }

    /**
     * Called by the language server connection provider. It never checks for a newer version
     * when an installed SDK already exists, so starting the server does not wait for the network.
     */
    fun ensureSdkForServerStart(project: Project?): CiallangSdk {
        when (val lookup = lookupCurrentSdk()) {
            is SdkLookup.Ready -> return lookup.sdk
            is SdkLookup.InvalidCustom -> throw CiallangSdkException(
                "自定义 Ciallang SDK 路径无效：${lookup.path}。${lookup.reason}。请在 Ciallang 设置中修正路径。"
            )
            is SdkLookup.UnsupportedPlatform -> throw CiallangSdkException(lookup.message)
            SdkLookup.NotInstalled -> Unit
        }
        if (!settings.state.autoDownload) {
            throw CiallangSdkException(
                "未安装 Ciallang SDK，且已关闭自动下载。请运行 Tools | 下载/更新 Ciallang SDK，" +
                    "或在 Settings | Languages & Frameworks | Ciallang 中设置 SDK 路径。"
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
                CiallangNotifications.error(project, "Ciallang SDK 更新失败", message)
            } else if (result is SdkUpdateResult.Failed) {
                CiallangNotifications.error(project, "Ciallang SDK 更新失败", result.message)
            } else if (result is SdkUpdateResult.Unsupported) {
                CiallangNotifications.error(project, "Ciallang SDK 不可用", result.message, settings = false)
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
            val future = runTask(project, "Ciallang SDK") { indicator ->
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
                "自定义 Ciallang SDK 路径无效：${lookup.path}。${lookup.reason}。"
            )
            is SdkLookup.UnsupportedPlatform -> return SdkUpdateResult.Unsupported(lookup.message)
            SdkLookup.NotInstalled -> current = null
        }

        if (current?.custom == true) {
            return SdkUpdateResult.Disabled("当前使用自定义 Ciallang SDK 路径，自动下载/更新已停用。")
        }
        if (current == null) {
            if (!ensurePresent) return SdkUpdateResult.Disabled("未安装 Ciallang SDK。")
        } else if (!forceCheck && !settings.state.autoUpdate) {
            return SdkUpdateResult.UpToDate(current, current.version)
        }

        val target = CiallangTarget.current()
            ?: return SdkUpdateResult.Unsupported("当前系统或架构不受 Ciallang SDK 自动下载支持。")
        val channel = settings.channel
        val candidate = try {
            client.latestRelease(channel, target, indicator)
        } catch (e: CiallangSdkException) {
            return SdkUpdateResult.Failed(e.message ?: "无法查询 Ciallang 发布", e)
        }

        val currentVersion = current?.let { CiallangVersion.parse(it.version) }
        if (currentVersion != null && currentVersion >= candidate.version) {
            indicator.text = "Ciallang SDK ${current.version} 已是最新"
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
            indicator.text = "正在校验 Ciallang SDK $version"
            val checksum = client.readChecksum(candidate.checksum) { indicator.checkCanceled() }
            CiallangArchive.verifyChecksum(archive, checksum, candidate.archive.name) {
                indicator.checkCanceled()
            }

            indicator.text = "正在解压 Ciallang SDK $version"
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
                "下载的 Ciallang SDK 不完整，或缺少 cial-lsp、cial-fmt、系统声明"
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
                                "无法替换目录 $finalDirectory；如果 Ciallang 语言服务器正在使用它，请关闭 IDE 后重试"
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
                ) ?: throw CiallangSdkException("Ciallang SDK 安装后校验失败")
                store.saveActive(verified)
                verified
            }
            indicator.text = "Ciallang SDK $version 已安装"
            notifyInstalledOnce(project, installed, previousVersion)
            return SdkUpdateResult.Installed(installed, previousVersion)
        } catch (e: ProcessCanceledException) {
            throw e
        } catch (e: CiallangSdkException) {
            return SdkUpdateResult.Failed(e.message ?: "Ciallang SDK 安装失败", e)
        } catch (e: IOException) {
            return SdkUpdateResult.Failed("Ciallang SDK 安装失败：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: RuntimeException) {
            return SdkUpdateResult.Failed("Ciallang SDK 安装失败：${e.message ?: e.javaClass.simpleName}", e)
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
            throw CiallangSdkException("下载 Ciallang SDK 被中断", e)
        } catch (e: CancellationException) {
            throw CiallangSdkException("下载 Ciallang SDK 已取消", e)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is CiallangSdkException) throw cause
            throw CiallangSdkException(cause?.message ?: "下载 Ciallang SDK 失败", cause)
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
