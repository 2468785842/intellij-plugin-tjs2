package org.github.tjs2.textmate

import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.Logger
import org.jetbrains.plugins.textmate.api.TextMateBundleProvider
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Extracts the bundled Ciallang VS Code-style TextMate bundle to the IDE system directory and
 * registers it with the TextMate plugin. The bundle resources live inside the plugin jar, while
 * the TextMate plugin requires a filesystem path for its bundle reader.
 */
class CiallangTextMateBundleProvider : TextMateBundleProvider {
    override fun getBundles(): List<TextMateBundleProvider.PluginBundle> {
        val bundlePath = extractBundle() ?: return emptyList()
        return listOf(TextMateBundleProvider.PluginBundle("Ciallang", bundlePath))
    }

    private fun extractBundle(): Path? {
        val bundlePath = Path.of(PathManager.getSystemPath(), "tjs2", "textmate-bundle")
        return try {
            for (resource in BUNDLE_RESOURCES) {
                val bytes = javaClass.classLoader.getResourceAsStream("textmate/$resource")
                    ?.use { it.readBytes() }
                    ?: throw IOException("Missing Ciallang TextMate resource: textmate/$resource")
                val target = bundlePath.resolve(resource)
                if (Files.isRegularFile(target) && Files.readAllBytes(target).contentEquals(bytes)) {
                    continue
                }
                Files.createDirectories(target.parent)
                val temporary = Files.createTempFile(target.parent, target.fileName.toString(), ".tmp")
                try {
                    Files.write(temporary, bytes)
                    try {
                        Files.move(
                            temporary,
                            target,
                            StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE,
                        )
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
                    }
                } finally {
                    Files.deleteIfExists(temporary)
                }
            }
            bundlePath
        } catch (e: IOException) {
            LOG.warn("Failed to extract the Ciallang TextMate bundle", e)
            null
        } catch (e: RuntimeException) {
            LOG.warn("Failed to extract the Ciallang TextMate bundle", e)
            null
        }
    }

    companion object {
        private val LOG = Logger.getInstance(CiallangTextMateBundleProvider::class.java)
        private val BUNDLE_RESOURCES = listOf(
            "package.json",
            "language-configuration.json",
            "syntaxes/ciallang.tmLanguage.json",
        )
    }
}
