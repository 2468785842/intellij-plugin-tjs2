package org.github.tjs2.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CiallangTargetTest {
    @Test
    fun detectsSupportedPlatformsAndArchitectures() {
        assertEquals(
            CiallangTarget(CiallangPlatform.WINDOWS, CiallangArch.X64),
            CiallangTarget.detect("Windows 11", "amd64"),
        )
        assertEquals(
            CiallangTarget(CiallangPlatform.MACOS, CiallangArch.ARM64),
            CiallangTarget.detect("Mac OS X", "aarch64"),
        )
        assertEquals(
            CiallangTarget(CiallangPlatform.LINUX, CiallangArch.X64),
            CiallangTarget.detect("Linux", "x86_64"),
        )
        assertNull(CiallangTarget.detect("FreeBSD", "x86_64"))
        assertNull(CiallangTarget.detect("Linux", "riscv64"))
    }

    @Test
    fun buildsOfficialAssetNames() {
        val target = CiallangTarget(CiallangPlatform.WINDOWS, CiallangArch.X64)
        assertEquals("ciallang-0.1.0-windows-x64", target.packageName("0.1.0"))
        assertEquals("ciallang-0.1.0-windows-x64.zip", target.archiveName("0.1.0"))
        assertEquals("cial-lsp.exe", target.executableName("cial-lsp"))

        val mac = CiallangTarget(CiallangPlatform.MACOS, CiallangArch.ARM64)
        assertEquals("ciallang-0.1.0-macos-arm64.tar.gz", mac.archiveName("0.1.0"))
        assertEquals("cial-fmt", mac.executableName("cial-fmt"))
    }
}
