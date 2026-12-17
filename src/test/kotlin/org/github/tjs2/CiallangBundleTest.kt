package org.github.tjs2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Properties

class CiallangBundleTest {
    private val locales = listOf(
        "en" to "CiallangBundle.properties",
        "zh_CN" to "CiallangBundle_zh_CN.properties",
        "ja" to "CiallangBundle_ja.properties",
        "ko" to "CiallangBundle_ko.properties",
    )

    @Test
    fun allLocalesDefineTheSameKeys() {
        val bundles = locales.associate { (locale, file) -> locale to load(file) }
        val englishBundle = bundles.getValue("en")
        val englishKeys = englishBundle.keys
        for ((locale, bundle) in bundles) {
            assertEquals("scope keys for $locale", englishKeys, bundle.keys)
            for ((key, value) in bundle) {
                assertTrue("$locale key $key is blank", value.isNotBlank())
                assertEquals(
                    "$locale key $key has mismatched MessageFormat placeholders",
                    placeholders(englishBundle.getValue(key)),
                    placeholders(value),
                )
            }
        }
    }

    @Test
    fun nonEnglishResourcesAreLoadedAsUtf8() {
        assertEquals("下载/更新 Ciallang SDK", load("CiallangBundle_zh_CN.properties").getValue("action.Ciallang.DownloadSdk.text"))
        assertEquals("Ciallang SDK のダウンロード/更新", load("CiallangBundle_ja.properties").getValue("action.Ciallang.DownloadSdk.text"))
        assertEquals("Ciallang SDK 다운로드/업데이트", load("CiallangBundle_ko.properties").getValue("action.Ciallang.DownloadSdk.text"))
    }

    private fun load(file: String): Map<String, String> {
        val stream = javaClass.getResourceAsStream("/messages/$file")
            ?: error("Missing resource /messages/$file")
        val properties = Properties()
        stream.use { input ->
            InputStreamReader(input, StandardCharsets.UTF_8).use { reader ->
                properties.load(reader)
            }
        }
        return properties.stringPropertyNames().associateWith { properties.getProperty(it) }
    }

    private fun placeholders(value: String): Set<Int> =
        Regex("""\{(\d+)}""").findAll(value).map { it.groupValues[1].toInt() }.toSet()
}
