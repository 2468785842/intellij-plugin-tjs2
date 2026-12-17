package org.github.tjs2.sdk

enum class CiallangPlatform(
    val buildInfoSystem: String,
    val assetSystem: String,
    val archiveExtension: String,
) {
    WINDOWS("Windows", "windows", "zip"),
    LINUX("Linux", "linux", "tar.gz"),
    MACOS("MacOS", "macos", "tar.gz");

    val isWindows: Boolean get() = this == WINDOWS

    companion object {
        fun fromBuildInfo(value: String): CiallangPlatform? =
            entries.firstOrNull { it.buildInfoSystem.equals(value, ignoreCase = true) }
    }
}

enum class CiallangArch(val assetKey: String) {
    X64("x64"),
    ARM64("arm64");

    companion object {
        fun fromKey(value: String): CiallangArch? = when (value.lowercase()) {
            "x64", "x86_64", "amd64" -> X64
            "arm64", "aarch64" -> ARM64
            else -> null
        }
    }
}

data class CiallangTarget(val platform: CiallangPlatform, val arch: CiallangArch) {
    val assetSuffix: String get() = "${platform.assetSystem}-${arch.assetKey}"

    fun packageName(version: String): String = "ciallang-$version-$assetSuffix"

    fun archiveName(version: String): String = "${packageName(version)}.${platform.archiveExtension}"

    fun executableName(tool: String): String = if (platform.isWindows) "$tool.exe" else tool

    companion object {
        fun detect(osName: String?, osArch: String?): CiallangTarget? {
            val name = osName.orEmpty().lowercase()
            val platform = when {
                "win" in name -> CiallangPlatform.WINDOWS
                "mac" in name || "darwin" in name -> CiallangPlatform.MACOS
                "linux" in name -> CiallangPlatform.LINUX
                else -> return null
            }
            val arch = CiallangArch.fromKey(osArch.orEmpty()) ?: return null
            return CiallangTarget(platform, arch)
        }

        fun current(): CiallangTarget? =
            detect(System.getProperty("os.name"), System.getProperty("os.arch"))
    }
}
