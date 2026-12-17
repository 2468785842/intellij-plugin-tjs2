package org.github.tjs2.sdk

import org.github.tjs2.CiallangBundle
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile

class CiallangSdkException(message: String, cause: Throwable? = null) : Exception(message, cause)

object CiallangArchive {
    const val MAX_ARCHIVE_BYTES: Long = 256L * 1024 * 1024
    const val MAX_EXTRACTED_BYTES: Long = 512L * 1024 * 1024
    private const val MAX_ENTRIES = 10_000
    private const val BUFFER_SIZE = 64 * 1024
    private val checksumPattern =
        Regex("""(?m)^([a-fA-F0-9]{64})[ \t]+\*?([^\r\n]+?)\s*$""")

    fun verifyChecksum(
        archive: Path,
        checksumText: String,
        expectedName: String,
        checkCanceled: () -> Unit = {},
    ) {
        val match = checksumPattern.find(checksumText)
            ?: throw CiallangSdkException(CiallangBundle.message("archive.invalidChecksumFile"))
        val expectedHash = match.groupValues[1].lowercase()
        val fileName = match.groupValues[2].trim()
        if (fileName != expectedName) {
            throw CiallangSdkException(
                CiallangBundle.message("archive.checksumNameMismatch", fileName, expectedName),
            )
        }
        val actualHash = sha256(archive, checkCanceled)
        if (actualHash != expectedHash) {
            throw CiallangSdkException(CiallangBundle.message("archive.checksumFailed"))
        }
    }

    fun sha256(file: Path, checkCanceled: () -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                checkCanceled()
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    fun extract(
        archive: Path,
        destination: Path,
        platform: CiallangPlatform,
        checkCanceled: () -> Unit = {},
    ) {
        Files.createDirectories(destination)
        if (platform.isWindows) {
            extractZip(archive, destination, checkCanceled)
        } else {
            extractTarGz(archive, destination, checkCanceled)
            makeExecutable(destination)
        }
    }

    fun moveAtomically(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target)
        }
    }

    private fun extractZip(archive: Path, destination: Path, checkCanceled: () -> Unit) {
        var entries = 0
        var total = 0L
        val root = destination.toAbsolutePath().normalize()
        ZipFile(archive.toFile()).use { zip ->
            val enumeration = zip.entries()
            while (enumeration.hasMoreElements()) {
                checkCanceled()
                if (++entries > MAX_ENTRIES) {
                    throw CiallangSdkException(CiallangBundle.message("archive.tooManyEntries"))
                }
                val entry = enumeration.nextElement()
                val target = safeTarget(root, entry.name)
                if (entry.isDirectory) {
                    Files.createDirectories(target)
                    continue
                }
                Files.createDirectories(target.parent)
                zip.getInputStream(entry).use { input ->
                    total = writeLimited(input, target, total, checkCanceled)
                }
            }
        }
    }

    private fun extractTarGz(archive: Path, destination: Path, checkCanceled: () -> Unit) {
        var entries = 0
        var total = 0L
        val root = destination.toAbsolutePath().normalize()
        GZIPInputStream(Files.newInputStream(archive)).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
                while (true) {
                    checkCanceled()
                    val entry = tar.nextEntry ?: break
                    if (++entries > MAX_ENTRIES) {
                        throw CiallangSdkException(CiallangBundle.message("archive.tooManyEntries"))
                    }
                    val target = safeTarget(root, entry.name)
                    if (entry.isDirectory) {
                        Files.createDirectories(target)
                        continue
                    }
                    if (entry.isSymbolicLink || entry.isLink || entry.isCharacterDevice ||
                        entry.isBlockDevice || entry.isFIFO || !entry.isFile
                    ) {
                        throw CiallangSdkException(CiallangBundle.message("archive.unsupportedEntry"))
                    }
                    if (entry.size > MAX_EXTRACTED_BYTES) {
                        throw CiallangSdkException(CiallangBundle.message("archive.tooLarge"))
                    }
                    Files.createDirectories(target.parent)
                    total = writeLimited(tar, target, total, checkCanceled)
                }
            }
        }
    }

    private fun writeLimited(
        input: InputStream,
        target: Path,
        alreadyWritten: Long,
        checkCanceled: () -> Unit,
    ): Long {
        var total = alreadyWritten
        Files.newOutputStream(target).use { output ->
            total = copyLimited(input, output, total, checkCanceled)
        }
        return total
    }

    private fun copyLimited(
        input: InputStream,
        output: OutputStream,
        alreadyWritten: Long,
        checkCanceled: () -> Unit,
    ): Long {
        var total = alreadyWritten
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            checkCanceled()
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_EXTRACTED_BYTES) {
                throw CiallangSdkException(CiallangBundle.message("archive.tooLarge"))
            }
            output.write(buffer, 0, read)
        }
        return total
    }

    private fun safeTarget(root: Path, name: String): Path {
        if (name.isEmpty() || name.contains('\u0000') || name.contains('\\') || name.contains(':')) {
            throw CiallangSdkException(CiallangBundle.message("archive.unsafePath", name))
        }
        if (name.startsWith('/')) {
            throw CiallangSdkException(CiallangBundle.message("archive.unsafePath", name))
        }
        val relative = Path.of(name)
        if (relative.isAbsolute || relative.any { it.toString() == ".." }) {
            throw CiallangSdkException(CiallangBundle.message("archive.unsafePath", name))
        }
        val target = root.resolve(relative).normalize()
        if (!target.startsWith(root)) {
            throw CiallangSdkException(CiallangBundle.message("archive.unsafePath", name))
        }
        return target
    }

    private fun makeExecutable(destination: Path) {
        try {
            Files.walk(destination, 4).use { paths ->
                paths.filter { Files.isRegularFile(it) }
                    .filter { it.parent?.fileName?.toString() == "bin" }
                    .filter { it.fileName.toString() == "cial-lsp" || it.fileName.toString() == "cial-fmt" }
                    .forEach { file ->
                        try {
                            val permissions = Files.getPosixFilePermissions(file).toMutableSet()
                            permissions += PosixFilePermission.OWNER_EXECUTE
                            permissions += PosixFilePermission.GROUP_EXECUTE
                            permissions += PosixFilePermission.OTHERS_EXECUTE
                            Files.setPosixFilePermissions(file, permissions)
                        } catch (_: UnsupportedOperationException) {
                            // Windows and non-POSIX file systems do not expose POSIX permissions.
                        }
                    }
            }
        } catch (_: java.io.IOException) {
            // The LSP server can still be started on systems that preserve the archive mode already.
        }
    }
}
