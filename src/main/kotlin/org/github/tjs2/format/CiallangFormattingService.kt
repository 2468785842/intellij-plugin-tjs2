package org.github.tjs2.format

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.process.CapturingProcessAdapter
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessEvent
import com.intellij.formatting.service.AsyncDocumentFormattingService
import com.intellij.formatting.service.AsyncFormattingRequest
import com.intellij.formatting.service.FormattingService
import com.intellij.psi.PsiFile
import org.github.tjs2.TJS2File
import org.github.tjs2.sdk.CiallangSdkService
import org.github.tjs2.sdk.CiallangSettings
import org.github.tjs2.sdk.SdkLookup
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class CiallangFormattingService : AsyncDocumentFormattingService() {
    override fun canFormat(file: PsiFile): Boolean =
        file is TJS2File && CiallangSettings.getInstance().state.formattingEnabled

    override fun getFeatures(): Set<FormattingService.Feature> = emptySet()

    override fun getNotificationGroupId(): String = "Ciallang"

    override fun getName(): String = "Ciallang Formatter"

    override fun getTimeout(): Duration = FORMAT_TIMEOUT

    override fun createFormattingTask(request: AsyncFormattingRequest): FormattingTask? {
        val project = request.context.project
        val service = CiallangSdkService.getInstance()
        val sdk = when (val lookup = service.lookupCurrentSdk()) {
            is SdkLookup.Ready -> lookup.sdk
            is SdkLookup.InvalidCustom -> return errorTask(
                request,
                "自定义 SDK 路径无效：${lookup.path}。${lookup.reason}。",
            )
            is SdkLookup.UnsupportedPlatform -> return errorTask(request, lookup.message)
            SdkLookup.NotInstalled -> {
                if (CiallangSettings.getInstance().state.autoDownload) {
                    service.checkForUpdatesNow(project)
                    return errorTask(
                        request,
                        "Ciallang SDK 尚未安装，已开始下载；下载完成后请重试格式化。",
                    )
                } else {
                    return errorTask(
                        request,
                        "未安装 Ciallang SDK，且已关闭自动下载。请在 Ciallang 设置中指定 SDK 路径。",
                    )
                }
            }
        }

        val indentWidth = CiallangSettings.getInstance().state.indentWidth.coerceIn(1, 16)
        val commandLine = GeneralCommandLine(sdk.formatterPath.toString())
            .withParameters("--indent-width", indentWidth.toString())
            .withCharset(StandardCharsets.UTF_8)
        project.basePath?.let { basePath ->
            try {
                commandLine.withWorkingDirectory(Path.of(basePath))
            } catch (_: RuntimeException) {
                // The project base path may have been removed; the formatter reads from stdin.
            }
        }

        return FormattingTaskImpl(request, commandLine, FORMAT_TIMEOUT)
    }

    private fun errorTask(request: AsyncFormattingRequest, message: String): FormattingTask =
        object : FormattingTask {
            override fun run() {
                // AsyncDocumentFormattingService ignores request.onError() before the task is
                // RUNNING, so deferred errors must be reported from run().
                request.onError("Ciallang 格式化", message)
            }

            override fun cancel(): Boolean = true

            override fun isRunUnderProgress(): Boolean = false
        }

    private class FormattingTaskImpl(
        private val request: AsyncFormattingRequest,
        private val commandLine: GeneralCommandLine,
        private val timeout: Duration,
    ) : FormattingTask {
        private val completed = AtomicBoolean(false)
        private val canceled = AtomicBoolean(false)
        private var handler: OSProcessHandler? = null

        @Volatile
        private var watchdog: ScheduledFuture<*>? = null

        override fun run() {
            if (canceled.get()) return
            val processHandler = try {
                OSProcessHandler(commandLine)
            } catch (e: ExecutionException) {
                if (completed.compareAndSet(false, true)) {
                    request.onError("Ciallang 格式化", "无法启动 cial-fmt：${e.message ?: e.javaClass.simpleName}")
                }
                return
            }
            synchronized(this) {
                if (canceled.get()) {
                    processHandler.destroyProcess()
                    return
                }
                handler = processHandler
            }
            processHandler.addProcessListener(object : CapturingProcessAdapter() {
                override fun processTerminated(event: ProcessEvent) {
                    if (!completed.compareAndSet(false, true)) return
                    if (canceled.get()) return
                    val output = output
                    if (event.exitCode == 0) {
                        request.onTextReady(output.stdout)
                    } else {
                        val detail = output.stderr.trim().ifEmpty {
                            "cial-fmt 退出码 ${event.exitCode}"
                        }
                        request.onError("Ciallang 格式化", detail.take(4000))
                    }
                }
            })
            processHandler.startNotify()
            watchdog = TIMEOUT_SCHEDULER.schedule({
                if (completed.compareAndSet(false, true)) {
                    processHandler.destroyProcess()
                    request.onError(
                        "Ciallang 格式化",
                        "cial-fmt 超过 ${timeout.seconds} 秒未返回，已终止。",
                    )
                }
            }, timeout.toMillis(), TimeUnit.MILLISECONDS)

            // Writing stdin on the formatting worker thread can block before the framework's
            // timeout starts, so write it on a separate daemon thread and let run() return.
            Thread({
                try {
                    processHandler.processInput.use { input ->
                        input.write(request.documentText.toByteArray(StandardCharsets.UTF_8))
                    }
                } catch (e: IOException) {
                    processHandler.destroyProcess()
                    if (completed.compareAndSet(false, true) && !canceled.get()) {
                        request.onError("Ciallang 格式化", "写入 cial-fmt 输入失败：${e.message ?: "I/O 错误"}")
                    }
                }
            }, "Ciallang Formatter Input").apply {
                isDaemon = true
                start()
            }
        }

        override fun cancel(): Boolean {
            if (canceled.compareAndSet(false, true)) {
                if (completed.compareAndSet(false, true)) {
                    watchdog?.cancel(false)
                    synchronized(this) { handler?.destroyProcess() }
                }
            }
            return true
        }

        override fun isRunUnderProgress(): Boolean = true
    }

    companion object {
        private val FORMAT_TIMEOUT: Duration = Duration.ofSeconds(120)
        private val TIMEOUT_SCHEDULER: ScheduledExecutorService =
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "Ciallang Formatter Timeout").apply { isDaemon = true }
            }
    }
}
