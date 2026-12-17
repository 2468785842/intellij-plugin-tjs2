package org.github.tjs2.sdk

import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CiallangArchiveTest {
    @Test
    fun verifiesTheOfficialChecksumFormat() {
        withTempDirectory { root ->
            val archive = root.resolve("ciallang-0.1.0-windows-x64.zip")
            Files.writeString(archive, "payload")
            val hash = CiallangArchive.sha256(archive)
            CiallangArchive.verifyChecksum(
                archive,
                "$hash  ciallang-0.1.0-windows-x64.zip\n",
                "ciallang-0.1.0-windows-x64.zip",
            )
            assertThrows(CiallangSdkException::class.java) {
                CiallangArchive.verifyChecksum(archive, "$hash  other.zip", "ciallang-0.1.0-windows-x64.zip")
            }
            assertThrows(CiallangSdkException::class.java) {
                CiallangArchive.verifyChecksum(archive, "${"0".repeat(64)}  ciallang-0.1.0-windows-x64.zip", "ciallang-0.1.0-windows-x64.zip")
            }
        }
    }

    @Test
    fun extractsAndValidatesAWindowsPackage() {
        withTempDirectory { root ->
            val target = CiallangTarget(CiallangPlatform.WINDOWS, CiallangArch.X64)
            val version = "0.1.0"
            val packageName = target.packageName(version)
            val archive = root.resolve(target.archiveName(version))
            writeZip(archive, packageFiles(packageName, target, version))

            val destination = root.resolve("extracted")
            CiallangArchive.extract(archive, destination, target.platform)
            val sdk = readCiallangSdk(
                root = destination.resolve(packageName),
                expectedTarget = target,
                expectedVersion = version,
                expectedPackageName = packageName,
            )
            assertNotNull(sdk)
            assertEquals(target, sdk!!.target)
            assertTrue(Files.isRegularFile(sdk.serverPath))
            assertTrue(Files.isRegularFile(sdk.formatterPath))
        }
    }

    @Test
    fun extractsAUnixPackage() {
        withTempDirectory { root ->
            val target = CiallangTarget(CiallangPlatform.LINUX, CiallangArch.X64)
            val version = "0.1.0"
            val packageName = target.packageName(version)
            val archive = root.resolve(target.archiveName(version))
            writeTarGz(archive, packageFiles(packageName, target, version))

            val destination = root.resolve("extracted")
            CiallangArchive.extract(archive, destination, target.platform)
            val sdk = readCiallangSdk(
                root = destination.resolve(packageName),
                expectedTarget = target,
                expectedVersion = version,
                expectedPackageName = packageName,
            )
            assertNotNull(sdk)
        }
    }

    @Test
    fun rejectsZipTraversal() {
        withTempDirectory { root ->
            val archive = root.resolve("escape.zip")
            writeZip(archive, mapOf("../escaped.txt" to "bad"))
            assertThrows(CiallangSdkException::class.java) {
                CiallangArchive.extract(archive, root.resolve("extracted"), CiallangPlatform.WINDOWS)
            }
            assertTrue(!Files.exists(root.resolve("escaped.txt")))
        }
    }

    @Test
    fun rejectsTarLinks() {
        withTempDirectory { root ->
            val archive = root.resolve("link.tar.gz")
            GZIPOutputStream(Files.newOutputStream(archive)).use { gzip ->
                TarArchiveOutputStream(gzip).use { tar ->
                    val entry = TarArchiveEntry("ciallang-test/link", TarConstants.LF_SYMLINK)
                    entry.linkName = "../../escape"
                    tar.putArchiveEntry(entry)
                    tar.closeArchiveEntry()
                }
            }
            assertThrows(CiallangSdkException::class.java) {
                CiallangArchive.extract(archive, root.resolve("extracted"), CiallangPlatform.LINUX)
            }
        }
    }

    private fun packageFiles(packageName: String, target: CiallangTarget, version: String): Map<String, String> {
        val buildInfo = """
            {
              "schema_version": 1,
              "version": "$version",
              "package_name": "$packageName",
              "system": "${target.platform.buildInfoSystem}",
              "architecture": "${target.arch.assetKey}",
              "lsp": "ON",
              "formatter": "ON"
            }
        """.trimIndent()
        return mapOf(
            "build-info.json" to buildInfo,
            "bin/${target.executableName("cial-lsp")}" to "lsp",
            "bin/${target.executableName("cial-fmt")}" to "fmt",
            "share/ciallang/declarations/Array.d.tjs" to "/** Array */",
        ).mapKeys { (name, _) -> "$packageName/$name" }
    }

    private fun writeZip(archive: Path, entries: Map<String, String>) {
        ZipOutputStream(Files.newOutputStream(archive)).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(StandardCharsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private fun writeTarGz(archive: Path, entries: Map<String, String>) {
        GZIPOutputStream(Files.newOutputStream(archive)).use { gzip ->
            TarArchiveOutputStream(gzip).use { tar ->
                for ((name, content) in entries) {
                    val bytes = content.toByteArray(StandardCharsets.UTF_8)
                    val entry = TarArchiveEntry(name)
                    entry.size = bytes.size.toLong()
                    tar.putArchiveEntry(entry)
                    tar.write(bytes)
                    tar.closeArchiveEntry()
                }
            }
        }
    }

    private fun withTempDirectory(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("ciallang-sdk-test")
        try {
            block(root)
        } finally {
            Files.walk(root).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
