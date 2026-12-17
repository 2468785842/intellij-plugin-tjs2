package org.github.tjs2.textmate

import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.jetbrains.plugins.textmate.TextMateServiceImpl
import java.nio.file.Files

class CiallangTextMateBundleTest {
    @Test
    fun packageJsonDeclaresTjsAndDeclarationFiles() {
        val packageJson = JsonParser.parseString(resource("textmate/package.json")).asJsonObject
        val contributes = packageJson.getAsJsonObject("contributes")
        val language = contributes.getAsJsonArray("languages").single().asJsonObject
        assertEquals("ciallang", language.get("id").asString)
        val extensions = language.getAsJsonArray("extensions").map { it.asString }
        assertTrue(".tjs" in extensions)
        assertTrue(".d.tjs" in extensions)
        val patterns = language.getAsJsonArray("filenamePatterns").map { it.asString }
        assertTrue("*.d.tjs" in patterns)

        val grammar = contributes.getAsJsonArray("grammars").single().asJsonObject
        assertEquals("source.ciallang", grammar.get("scopeName").asString)
        val grammarPath = grammar.get("path").asString.removePrefix("./")
        val tmLanguage = JsonParser.parseString(resource("textmate/$grammarPath")).asJsonObject
        assertEquals("source.ciallang", tmLanguage.get("scopeName").asString)
        assertNotNull(resource("textmate/language-configuration.json"))
    }

    @Test
    fun languageConfigurationUsesIntelliJCompatibleCommentFormat() {
        val languageConfiguration =
            JsonParser.parseString(resource("textmate/language-configuration.json")).asJsonObject
        val comments = languageConfiguration.getAsJsonObject("comments")

        // IntelliJ's VSCodeExtensionComments expects a string, not VS Code's object form.
        assertTrue(comments.get("lineComment").isJsonPrimitive)
        assertTrue(comments.getAsJsonPrimitive("lineComment").isString)
        assertEquals("//", comments.get("lineComment").asString)
        assertTrue(comments.getAsJsonArray("blockComment").all { it.isJsonPrimitive && it.asJsonPrimitive.isString })
    }

    @Test
    fun extractsBundleForTextMatePlugin() {
        val bundles = CiallangTextMateBundleProvider().getBundles()
        assertEquals(1, bundles.size)
        val bundlePath = bundles.single().path
        assertTrue(Files.isRegularFile(bundlePath.resolve("package.json")))
        assertTrue(Files.isRegularFile(bundlePath.resolve("language-configuration.json")))
        assertTrue(Files.isRegularFile(bundlePath.resolve("syntaxes/ciallang.tmLanguage.json")))
    }

    @Test
    fun intelliJTextMateReaderAcceptsExtractedBundle() {
        val bundlePath = CiallangTextMateBundleProvider().getBundles().single().path
        val service = TextMateServiceImpl(CoroutineScope(Dispatchers.Unconfined))
        val reader = service.readBundle(bundlePath)
        assertNotNull(reader)
        assertTrue(reader!!.readGrammars().toList().isNotEmpty())
        assertTrue(reader.readPreferences().toList().isNotEmpty())
    }

    private fun resource(path: String): String {
        val stream = javaClass.classLoader.getResourceAsStream(path)
            ?: error("Missing test resource: $path")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
