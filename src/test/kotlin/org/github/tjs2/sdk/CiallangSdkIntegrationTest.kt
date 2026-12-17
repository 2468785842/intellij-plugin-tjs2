package org.github.tjs2.sdk

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Optional network test. Run with CIAL_INTEGRATION=1 to download and verify the current
 * official SDK, then exercise cial-fmt and the cial-lsp initialize handshake.
 */
class CiallangSdkIntegrationTest {
    @Test
    fun downloadsAndRunsTheOfficialSdk() {
        assumeTrue("set CIAL_INTEGRATION=1 to run the real download test", System.getenv("CIAL_INTEGRATION") == "1")
        val target = CiallangTarget.current()
        assumeTrue("current platform is not supported by the release matrix", target != null)
        target ?: return

        val root = Files.createTempDirectory("ciallang-integration")
        try {
            val client = CiallangReleaseClient()
            val candidate = client.latestRelease(CiallangChannel.STABLE, target)
            val archive = root.resolve(candidate.archive.name)
            client.download(candidate.archive, archive)
            CiallangArchive.verifyChecksum(archive, client.readChecksum(candidate.checksum), candidate.archive.name)
            val extracted = root.resolve("extracted")
            CiallangArchive.extract(archive, extracted, target.platform)
            val sdk = readCiallangSdk(
                root = extracted.resolve(target.packageName(candidate.version.toString())),
                expectedTarget = target,
                expectedVersion = candidate.version.toString(),
                expectedPackageName = target.packageName(candidate.version.toString()),
            )
            assertNotNull(sdk)
            sdk ?: return

            val formatted = format(sdk, "var a=1;\n")
            assertEquals("var a = 1;\n", formatted)
            assertNotNull(initialize(sdk))
        } finally {
            Files.walk(root).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }

    private fun format(sdk: CiallangSdk, source: String): String {
        val process = ProcessBuilder(sdk.formatterPath.toString()).start()
        process.outputStream.use { it.write(source.toByteArray(StandardCharsets.UTF_8)) }
        val stdout = process.inputStream.readAllBytes()
        val stderr = process.errorStream.readAllBytes()
        assertTrue("cial-fmt failed: ${String(stderr, StandardCharsets.UTF_8)}", process.waitFor(30, TimeUnit.SECONDS))
        assertEquals(String(stderr, StandardCharsets.UTF_8), 0, process.exitValue())
        return String(stdout, StandardCharsets.UTF_8)
    }

    private fun initialize(sdk: CiallangSdk): Map<*, *>? {
        val process = ProcessBuilder(sdk.serverPath.toString()).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            val payload = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"capabilities":{}}}"""
            val bytes = payload.toByteArray(StandardCharsets.UTF_8)
            process.outputStream.write("Content-Length: ${bytes.size}\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            process.outputStream.write(bytes)
            process.outputStream.flush()

            val input = process.inputStream
            var contentLength = -1
            while (true) {
                val line = readLine(input)
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(':').trim().toInt()
                }
            }
            assertTrue(contentLength > 0)
            val response = String(input.readNBytes(contentLength), StandardCharsets.UTF_8)
            return Gson().fromJson(response, Map::class.java)
        } finally {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }

    private fun readLine(input: java.io.InputStream): String {
        val bytes = mutableListOf<Byte>()
        while (true) {
            val value = input.read()
            if (value < 0) break
            if (value == '\n'.code) break
            if (value != '\r'.code) bytes += value.toByte()
        }
        return String(bytes.toByteArray(), StandardCharsets.US_ASCII)
    }
}
