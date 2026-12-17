package org.github.tjs2.sdk

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.util.net.HttpConfigurable
import org.github.tjs2.CiallangBundle
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Duration

data class CiallangReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val size: Long,
)

data class CiallangRelease(
    val version: CiallangVersion,
    val prerelease: Boolean,
    val assets: List<CiallangReleaseAsset>,
)

data class CiallangReleaseCandidate(
    val version: CiallangVersion,
    val prerelease: Boolean,
    val archive: CiallangReleaseAsset,
    val checksum: CiallangReleaseAsset,
)

class CiallangReleaseClient(
    private val httpClient: HttpClient = defaultHttpClient(),
    private val tokenProvider: () -> String? = {
        System.getenv("GITHUB_TOKEN")?.takeIf { it.isNotBlank() }
            ?: System.getenv("GH_TOKEN")?.takeIf { it.isNotBlank() }
    },
) {
    private val gson = Gson()

    fun latestRelease(
        channel: CiallangChannel,
        target: CiallangTarget,
        indicator: ProgressIndicator? = null,
    ): CiallangReleaseCandidate {
        indicator?.text = CiallangBundle.message("release.querying")
        val releases = fetchReleases()
        var best: CiallangReleaseCandidate? = null
        for (release in releases) {
            if (release.prerelease && channel == CiallangChannel.STABLE) continue
            val assetName = target.archiveName(release.version.toString())
            val archive = release.assets.firstOrNull { it.name == assetName } ?: continue
            val checksum = release.assets.firstOrNull { it.name == "$assetName.sha256" } ?: continue
            val candidate = CiallangReleaseCandidate(release.version, release.prerelease, archive, checksum)
            if (best == null || candidate.version > best.version) best = candidate
        }
        return best ?: throw CiallangSdkException(
            CiallangBundle.message(
                "release.noneFound",
                "${target.platform.buildInfoSystem}/${target.arch.assetKey}",
                channel.displayName,
            ),
        )
    }

    fun readChecksum(asset: CiallangReleaseAsset, checkCanceled: () -> Unit = {}): String {
        val uri = validateDownloadUri(asset.downloadUrl, asset.name)
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", userAgent())
            .header("Accept", "text/plain")
            .GET()
            .build()
        return try {
            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { input ->
                if (response.statusCode() != 200) {
                    throw CiallangSdkException(
                        CiallangBundle.message("release.checksumHttp", response.statusCode()),
                    )
                }
                val bytes = readLimited(input, 4096, checkCanceled)
                String(bytes, StandardCharsets.UTF_8)
            }
        } catch (e: CiallangSdkException) {
            throw e
        } catch (e: IOException) {
            throw CiallangSdkException(
                CiallangBundle.message("release.checksumFailed", e.message ?: e.javaClass.simpleName),
                e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ProcessCanceledException(e)
        }
    }

    fun download(
        asset: CiallangReleaseAsset,
        destination: Path,
        indicator: ProgressIndicator? = null,
        checkCanceled: () -> Unit = {},
    ) {
        if (asset.size > CiallangArchive.MAX_ARCHIVE_BYTES) {
            throw CiallangSdkException(CiallangBundle.message("release.archiveTooLarge"))
        }
        val uri = validateDownloadUri(asset.downloadUrl, asset.name)
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofMinutes(5))
            .header("User-Agent", userAgent())
            .header("Accept", "application/octet-stream")
            .GET()
            .build()
        indicator?.text = CiallangBundle.message("release.downloading", asset.name)
        indicator?.isIndeterminate = false
        try {
            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { input ->
                if (response.statusCode() != 200) {
                    throw CiallangSdkException(
                        CiallangBundle.message("release.downloadHttp", response.statusCode()),
                    )
                }
                val total = response.headers().firstValueAsLong("Content-Length").orElse(asset.size)
                if (total > CiallangArchive.MAX_ARCHIVE_BYTES) {
                    throw CiallangSdkException(CiallangBundle.message("release.archiveTooLarge"))
                }
                Files.createDirectories(destination.parent)
                Files.newOutputStream(
                    destination,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE,
                ).use { output ->
                    var written = 0L
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCanceled()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > CiallangArchive.MAX_ARCHIVE_BYTES) {
                            throw CiallangSdkException(CiallangBundle.message("release.archiveTooLarge"))
                        }
                        output.write(buffer, 0, read)
                        indicator?.fraction = (written.toDouble() / total.coerceAtLeast(1L).toDouble())
                    }
                }
            }
        } catch (e: CiallangSdkException) {
            throw e
        } catch (e: IOException) {
            throw CiallangSdkException(
                CiallangBundle.message("release.downloadFailed", e.message ?: e.javaClass.simpleName),
                e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ProcessCanceledException(e)
        }
    }

    private fun fetchReleases(): List<CiallangRelease> {
        val uri = URI.create("https://api.github.com/repos/2468785842/Ciallang/releases?per_page=100")
        val builder = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", userAgent())
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .GET()
        tokenProvider()?.let { builder.header("Authorization", "Bearer $it") }
        val response = try {
            httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        } catch (e: IOException) {
            throw CiallangSdkException(
                CiallangBundle.message("release.connectFailed", e.message ?: e.javaClass.simpleName),
                e,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ProcessCanceledException(e)
        }
        if (response.statusCode() != 200) {
            val reason = when (response.statusCode()) {
                401, 403, 429 -> CiallangBundle.message("release.rateLimit")
                404 -> CiallangBundle.message("release.notFound")
                else -> CiallangBundle.message("release.apiHttp", response.statusCode())
            }
            throw CiallangSdkException(reason)
        }
        val parsed = try {
            gson.fromJson(response.body(), Array<ApiRelease>::class.java)?.toList() ?: emptyList()
        } catch (e: JsonParseException) {
            throw CiallangSdkException(CiallangBundle.message("release.parseFailed"), e)
        }
        return parsed.mapNotNull { api ->
            if (api.draft) return@mapNotNull null
            val version = CiallangVersion.parse(api.tag_name ?: "") ?: return@mapNotNull null
            CiallangRelease(
                version = version,
                prerelease = api.prerelease,
                assets = (api.assets ?: emptyList()).mapNotNull { asset ->
                    val name = asset.name ?: return@mapNotNull null
                    val url = asset.browser_download_url ?: return@mapNotNull null
                    CiallangReleaseAsset(name, url, asset.size ?: 0L)
                },
            )
        }
    }

    private fun validateDownloadUri(url: String, name: String): URI {
        val uri = try {
            URI.create(url)
        } catch (e: IllegalArgumentException) {
            throw CiallangSdkException(CiallangBundle.message("release.invalidAssetUrl", name), e)
        }
        val host = uri.host?.lowercase().orEmpty()
        val allowed = uri.scheme == "https" &&
            (host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com"))
        if (!allowed) throw CiallangSdkException(CiallangBundle.message("release.untrustedAssetUrl"))
        return uri
    }

    private fun readLimited(input: java.io.InputStream, limit: Int, checkCanceled: () -> Unit): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        var total = 0
        while (true) {
            checkCanceled()
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) throw CiallangSdkException(CiallangBundle.message("release.checksumTooLarge"))
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun userAgent(): String = "Ciallang-IntelliJ/1.1.0"

    private data class ApiRelease(
        val tag_name: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<ApiAsset>? = null,
    )

    private data class ApiAsset(
        val name: String? = null,
        val browser_download_url: String? = null,
        val size: Long? = null,
    )

    companion object {
        fun defaultHttpClient(): HttpClient {
            val builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL)
            try {
                // Respect the HTTP proxy configured in Settings | Appearance & Behavior |
                // System Settings | HTTP Proxy instead of only JVM system properties.
                builder.proxy(HttpConfigurable.getInstance().getOnlyBySettingsSelector())
            } catch (_: Throwable) {
                // Running outside an IDE application (for example a plain JUnit process) falls
                // back to the JVM default ProxySelector.
            }
            return builder.build()
        }
    }
}
