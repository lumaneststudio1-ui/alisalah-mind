package com.alisalah.mind.data.ingest

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import com.alisalah.mind.data.local.SourceType
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

data class CopiedVaultFile(
    val localFile: File,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long
)

object FileIngestHelper {

    const val MAX_INLINE_PDF_BYTES = 18 * 1024 * 1024L // 18 MB safe margin under 20 MB
    const val MAX_INLINE_AUDIO_BYTES = 15 * 1024 * 1024L // 15 MB safe margin
    const val MAX_TEXT_READ_BYTES = 4 * 1024 * 1024L // 4 MB plain text cap

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun vaultDir(context: Context): File {
        return File(context.filesDir, "vault").apply { mkdirs() }
    }

    fun copyUriToVault(context: Context, uri: Uri): Result<CopiedVaultFile> = runCatching {
        val resolver = context.contentResolver
        val rawName = queryDisplayName(context, uri)
            ?.replace(Regex("[^\\p{L}\\p{N}._\\- ]"), "_")
            ?.take(80)
            ?.ifBlank { "file" }
            ?: "file_${System.currentTimeMillis()}"
        val mime = resolver.getType(uri).orEmpty().ifBlank { guessMimeFromName(rawName) }
        val ext = rawName.substringAfterLast('.', "").ifBlank { guessExtFromMime(mime) }
        val targetName = if (ext.isNotBlank()) "${UUID.randomUUID().toString().take(8)}.$ext"
        else UUID.randomUUID().toString().take(8)
        val outFile = File(vaultDir(context), targetName)

        resolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("تعذر قراءة الملف المحدد")

        CopiedVaultFile(
            localFile = outFile,
            displayName = rawName,
            mimeType = mime,
            sizeBytes = outFile.length()
        )
    }

    fun classifySourceType(fileName: String, mimeType: String): SourceType {
        val m = mimeType.lowercase()
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when {
            m.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp") ->
                SourceType.IMAGE
            m.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "opus", "aac", "flac", "amr") ->
                SourceType.AUDIO
            else -> SourceType.DOCUMENT
        }
    }

    /**
     * Reads text directly on-device for plain text, markdown, CSV, JSON, HTML, XML, DOCX, XLSX, PPTX.
     * Returns null for binary multimodal files (PDF/image/audio) that should go to AI extraction.
     */
    fun extractLocalTextIfSupported(file: File, fileName: String, mimeType: String): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val m = mimeType.lowercase()
        return runCatching {
            when {
                ext == "docx" || m.contains("wordprocessingml.document") ->
                    file.inputStream().use { OfficeDocExtractor.extractDocx(it) }
                ext == "xlsx" || m.contains("spreadsheetml.sheet") ->
                    file.inputStream().use { OfficeDocExtractor.extractXlsx(it) }
                ext == "pptx" || m.contains("presentationml.presentation") ->
                    file.inputStream().use { OfficeDocExtractor.extractPptx(it) }
                ext in setOf("html", "htm") || m == "text/html" ->
                    WebArticleExtractor.parseHtml(readTextCapped(file), fallbackUrl = fileName).content
                ext in setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "log", "ini", "yaml", "yml", "kt", "java", "py", "js", "ts", "sql", "sh", "css") ||
                    m.startsWith("text/") || m == "application/json" || m == "application/xml" ->
                    readTextCapped(file)
                else -> null
            }
        }.getOrNull()
    }

    fun compressImageForUpload(file: File, maxDim: Int = 1440, quality: Int = 82): ByteArray? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sampleSize = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val currentMax = maxOf(decoded.width, decoded.height)
            val scaled = if (currentMax > maxDim) {
                val ratio = maxDim.toFloat() / currentMax.toFloat()
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else decoded
            val bytes = ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            bytes
        }.getOrNull()
    }

    private fun readTextCapped(file: File): String {
        val len = file.length().coerceAtMost(MAX_TEXT_READ_BYTES).toInt()
        val buf = ByteArray(len)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < len) {
                val r = input.read(buf, offset, len - offset)
                if (r <= 0) break
                offset += r
            }
            return String(buf, 0, offset, Charsets.UTF_8).trim()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun guessMimeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            "txt", "md", "log" -> "text/plain"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "html", "htm" -> "text/html"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "mp3" -> "audio/mp3"
            "m4a" -> "audio/mp4"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "aac" -> "audio/aac"
            else -> "application/octet-stream"
        }
    }

    private fun guessExtFromMime(mime: String): String {
        return when (mime.lowercase()) {
            "application/pdf" -> "pdf"
            "text/plain" -> "txt"
            "text/csv" -> "csv"
            "application/json" -> "json"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            "audio/mp4", "audio/m4a" -> "m4a"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav" -> "wav"
            "audio/ogg" -> "ogg"
            else -> "bin"
        }
    }
}
