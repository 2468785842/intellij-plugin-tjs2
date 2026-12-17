package org.github.tjs2.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CiallangVersionTest {
    @Test
    fun parsesReleaseAndPrereleaseVersions() {
        assertEquals("0.1.0", CiallangVersion.parse("v0.1.0")?.toString())
        assertEquals("0.1.0-preview.5", CiallangVersion.parse("0.1.0-preview.5")?.toString())
        assertNull(CiallangVersion.parse("0.1"))
        assertNull(CiallangVersion.parse("nightly"))
    }

    @Test
    fun ordersPrereleasesBeforeStableReleases() {
        assertTrue(CiallangVersion.parse("0.1.0-preview.5")!! < CiallangVersion.parse("0.1.0")!!)
        assertTrue(CiallangVersion.parse("0.1.0-preview.2")!! < CiallangVersion.parse("0.1.0-preview.10")!!)
        assertTrue(CiallangVersion.parse("0.1.0-preview.1")!! < CiallangVersion.parse("0.1.0-preview.1.1")!!)
        assertTrue(CiallangVersion.parse("0.2.0")!! > CiallangVersion.parse("0.1.9")!!)
    }
}
