package org.github.tjs2.sdk

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
import com.intellij.openapi.application.PathManager
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

data class SdkBuildInfo(
    val schema_version: Int = 0,
    val version: String = "",
    val package_name: String = "",
    val system: String = "",
    val architecture: String = "",
    val lsp: String = "",
    val formatter: String = "",
)

data class CurrentSdkMarker(
    val version: String = "",
    val packageName: String = "",
    val platform: String = "",
    val arch: String = "",
)

data class CiallangSdk(
    val root: Path,
    val version: String,
    val target: CiallangTarget,
    val custom: Boolean,
) {
    val serverPath: Path get() = root.resolve("bin").resolve(target.executableName("cial-lsp"))
    val formatterPath: Path get() = root.resolve("bin").resolve(target.executableName("cial-fmt"))
    val declarationsPath: Path get() = root.resolve("share").resolve("ciallang").resolve("declarations")
}

private val sdkGson: Gson = GsonBuilder().setPrettyPrinting().create()

fun readSdkBuildInfo(root: Path): SdkBuildInfo? {
    val file = root.resolve("build-info.json")
    if (!Files.isRegularFile(file)) return null
    return try {
        Files.newBufferedReader(file, StandardCharsets.UTF_8).use { reader ->
            sdkGson.fromJson(reader, SdkBuildInfo::class.java)
        }
    } catch (_: IOException) {
        null
    } catch (_: JsonSyntaxException) {
        null
    }
}

/**
 * Reads and validates an SDK directory. When [expectedTarget] is given, the build-info platform and
 * architecture must match it. When [expectedVersion] or [expectedPackageName] is given, those fields
 * are also checked exactly.
 */
fun readCiallangSdk(
    root: Path,
    expectedTarget: CiallangTarget? = null,
    expectedVersion: String? = null,
    expectedPackageName: String? = null,
    custom: Boolean = false,
): CiallangSdk? {
    val normalizedRoot = root.toAbsolutePath().normalize()
    if (!Files.isDirectory(normalizedRoot)) return null
    val info = readSdkBuildInfo(normalizedRoot) ?: return null
    val version = CiallangVersion.parse(info.version) ?: return null
    val platform = CiallangPlatform.fromBuildInfo(info.system) ?: return null
    val arch = CiallangArch.fromKey(info.architecture) ?: return null
    val target = CiallangTarget(platform, arch)
    if (expectedTarget != null && target != expectedTarget) return null
    if (expectedVersion != null && version.toString() != expectedVersion) return null
    if (expectedPackageName != null && info.package_name != expectedPackageName) return null

    val sdk = CiallangSdk(normalizedRoot, version.toString(), target, custom)
    if (!Files.isRegularFile(sdk.serverPath)) return null
    if (!Files.isRegularFile(sdk.formatterPath)) return null
    if (!Files.isRegularFile(sdk.declarationsPath.resolve("Array.d.tjs"))) return null
    return sdk
}

class CiallangSdkStore(val root: Path = defaultSdkRoot()) {
    private val markerFile: Path = root.resolve("current.json")
    private val gson: Gson = sdkGson

    fun loadManagedSdk(): CiallangSdk? {
        val target = CiallangTarget.current() ?: return null
        val marker = readMarker()
        if (marker != null) {
            val directory = root.resolve(marker.packageName).normalize()
            if (directory.startsWith(root.toAbsolutePath().normalize())) {
                val sdk = readCiallangSdk(
                    root = directory,
                    expectedTarget = target,
                    expectedVersion = marker.version,
                    expectedPackageName = marker.packageName,
                )
                if (sdk != null) return sdk
            }
        }
        return scanForBestSdk(target)
    }

    fun saveActive(sdk: CiallangSdk) {
        Files.createDirectories(root)
        val marker = CurrentSdkMarker(
            version = sdk.version,
            packageName = sdk.root.fileName.toString(),
            platform = sdk.target.platform.assetSystem,
            arch = sdk.target.arch.assetKey,
        )
        val temporary = Files.createTempFile(root, ".current-", ".json")
        try {
            Files.writeString(
                temporary,
                gson.toJson(marker),
                StandardCharsets.UTF_8,
                StandardOpenOption.TRUNCATE_EXISTING,
            )
            moveReplacing(temporary, markerFile)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    fun installDirectory(packageName: String): Path =
        root.resolve(packageName).toAbsolutePath().normalize()

    private fun readMarker(): CurrentSdkMarker? {
        if (!Files.isRegularFile(markerFile)) return null
        return try {
            Files.newBufferedReader(markerFile, StandardCharsets.UTF_8).use { reader ->
                gson.fromJson(reader, CurrentSdkMarker::class.java)
            }
        } catch (_: IOException) {
            null
        } catch (_: JsonSyntaxException) {
            null
        }
    }

    private fun scanForBestSdk(target: CiallangTarget): CiallangSdk? {
        if (!Files.isDirectory(root)) return null
        val candidates = mutableListOf<CiallangSdk>()
        try {
            Files.newDirectoryStream(root).use { entries ->
                for (entry in entries) {
                    if (!Files.isDirectory(entry)) continue
                    val sdk = readCiallangSdk(entry, expectedTarget = target) ?: continue
                    candidates += sdk
                }
            }
        } catch (_: IOException) {
            return null
        }
        return candidates.maxByOrNull { CiallangVersion.parse(it.version) ?: CiallangVersion(0, 0, 0) }
    }

    companion object {
        fun defaultSdkRoot(): Path = Path.of(PathManager.getSystemPath(), "tjs2-sdk")
    }
}

private fun moveReplacing(source: Path, target: Path) {
    try {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
}
