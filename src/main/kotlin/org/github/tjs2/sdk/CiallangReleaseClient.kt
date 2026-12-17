package org.github.tjs2.sdk

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.intellij.openapi.progress.ProcessCanceledException
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.util.net.HttpConfigurable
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
        indicator?.text = "正在查询 Ciallang 最新发布…"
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
            "没有找到支持 ${target.platform.buildInfoSystem}/${target.arch.assetKey} 的 " +
                "${channel.displayName} Ciallang SDK 发布"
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
                    throw CiallangSdkException("下载 SDK 校验文件失败：HTTP ${response.statusCode()}")
                }
                val bytes = readLimited(input, 4096, checkCanceled)
                String(bytes, StandardCharsets.UTF_8)
            }
        } catch (e: CiallangSdkException) {
            throw e
        } catch (e: IOException) {
            throw CiallangSdkException("无法下载 SDK 校验文件：${e.message ?: e.javaClass.simpleName}", e)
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
            throw CiallangSdkException("SDK 归档大小超出限制")
        }
        val uri = validateDownloadUri(asset.downloadUrl, asset.name)
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofMinutes(5))
            .header("User-Agent", userAgent())
            .header("Accept", "application/octet-stream")
            .GET()
            .build()
        indicator?.text = "正在下载 ${asset.name}"
        indicator?.isIndeterminate = false
        try {
            val response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { input ->
                if (response.statusCode() != 200) {
                    throw CiallangSdkException("下载 SDK 失败：HTTP ${response.statusCode()}")
                }
                val total = response.headers().firstValueAsLong("Content-Length").orElse(asset.size)
                if (total > CiallangArchive.MAX_ARCHIVE_BYTES) {
                    throw CiallangSdkException("SDK 归档大小超出限制")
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
                            throw CiallangSdkException("SDK 归档大小超出限制")
                        }
                        output.write(buffer, 0, read)
                        indicator?.fraction = (written.toDouble() / total.coerceAtLeast(1L).toDouble())
                    }
                }
            }
        } catch (e: CiallangSdkException) {
            throw e
        } catch (e: IOException) {
            throw CiallangSdkException("下载 SDK 失败：${e.message ?: e.javaClass.simpleName}", e)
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
            throw CiallangSdkException("无法连接 GitHub 查询 Ciallang 发布：${e.message ?: e.javaClass.simpleName}", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ProcessCanceledException(e)
        }
        if (response.statusCode() != 200) {
            val reason = when (response.statusCode()) {
                401, 403, 429 -> "GitHub API 访问受限，请稍后重试，或设置 GITHUB_TOKEN/GH_TOKEN"
                404 -> "未找到 Ciallang 仓库或发布"
                else -> "GitHub API 返回 HTTP ${response.statusCode()}"
            }
            throw CiallangSdkException(reason)
        }
        val parsed = try {
            gson.fromJson(response.body(), Array<ApiRelease>::class.java)?.toList() ?: emptyList()
        } catch (e: JsonParseException) {
            throw CiallangSdkException("无法解析 GitHub Release 信息", e)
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
            throw CiallangSdkException("SDK 附件地址无效：$name", e)
        }
        val host = uri.host?.lowercase().orEmpty()
        val allowed = uri.scheme == "https" &&
            (host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com"))
        if (!allowed) throw CiallangSdkException("SDK 附件必须从 GitHub 的 HTTPS 地址下载")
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
            if (total > limit) throw CiallangSdkException("SDK 校验文件过大")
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
