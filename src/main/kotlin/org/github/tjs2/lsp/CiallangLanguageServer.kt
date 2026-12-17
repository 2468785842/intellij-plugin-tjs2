package org.github.tjs2.lsp

import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.openapi.project.Project
import com.redhat.devtools.lsp4ij.server.CannotStartProcessException
import com.redhat.devtools.lsp4ij.server.OSProcessStreamConnectionProvider
import org.github.tjs2.CiallangBundle
import org.github.tjs2.sdk.CiallangSdkException
import org.github.tjs2.sdk.CiallangSdkService
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

class CiallangLanguageServer(private val project: Project) : OSProcessStreamConnectionProvider() {
    override fun start() {
        val sdk = try {
            CiallangSdkService.getInstance().ensureSdkForServerStart(project)
        } catch (e: CiallangSdkException) {
            throw CannotStartProcessException(e.message ?: CiallangBundle.message("lsp.startFailed"))
        }

        val commandLine = GeneralCommandLine(sdk.serverPath.toString())
            .withCharset(StandardCharsets.UTF_8)
        project.basePath?.let { basePath ->
            val path = Path.of(basePath)
            if (Files.isDirectory(path)) {
                commandLine.withWorkingDirectory(path)
            }
        }
        setCommandLine(commandLine)
        super.start()
    }
}
