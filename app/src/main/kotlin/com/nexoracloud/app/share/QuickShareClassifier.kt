package com.nexoracloud.app.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.data.MagicBytesInspector
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class ClassifiedShareItem(
    val id: String = UUID.randomUUID().toString(),
    val stemName: String,
    val extension: String,
    val detectedKindLabel: String,
    val algorithmReason: String,
    val isCodeOrText: Boolean,
    val isDisguisedArchive: Boolean,
    val rawText: String? = null,
    val sourceUri: Uri? = null,
    val sizeBytes: Long = 0L,
    val mime: String = "application/octet-stream",
    val suggestedExtensions: List<String> = emptyList(),
) {
    val fullFileName: String
        get() {
            val cleanStem = stemName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "nexora_berkas" }
            val cleanExt = extension.trim().trimStart('.').lowercase(Locale.ROOT)
            return if (cleanExt.isBlank()) cleanStem else "$cleanStem.$cleanExt"
        }
}

data class QuickSharePayload(
    val id: String = UUID.randomUUID().toString(),
    val items: List<ClassifiedShareItem>,
)

object QuickShareBus {
    private val _pending = MutableStateFlow<QuickSharePayload?>(null)
    val pending = _pending.asStateFlow()

    fun dismiss() {
        _pending.value = null
    }

    suspend fun ingestIntent(ctx: Context, intent: Intent?): Boolean {
        val act = intent?.action ?: return false
        if (act != Intent.ACTION_SEND && act != Intent.ACTION_SEND_MULTIPLE) return false

        val items = withContext(Dispatchers.IO) {
            when (act) {
                Intent.ACTION_SEND -> {
                    val streamUri = getParcelableUri(intent, Intent.EXTRA_STREAM)
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    val declaredMime = intent.type.orEmpty()
                    buildList {
                        if (streamUri != null) {
                            add(QuickShareClassifier.classifyUri(ctx, streamUri, declaredMime, subject))
                        }
                        if (!sharedText.isNullOrBlank() && (streamUri == null || sharedText.trim().length > 12)) {
                            add(QuickShareClassifier.classifyTextSnippet(sharedText, subject))
                        }
                    }
                }
                Intent.ACTION_SEND_MULTIPLE -> {
                    val uris = getParcelableUriList(intent, Intent.EXTRA_STREAM)
                    val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
                    val declaredMime = intent.type.orEmpty()
                    buildList {
                        uris.forEach { u ->
                            add(QuickShareClassifier.classifyUri(ctx, u, declaredMime, subject))
                        }
                        if (uris.isEmpty() && !sharedText.isNullOrBlank()) {
                            add(QuickShareClassifier.classifyTextSnippet(sharedText, subject))
                        }
                    }
                }
                else -> emptyList()
            }
        }

        if (items.isEmpty()) return false
        _pending.value = QuickSharePayload(items = items)
        return true
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUri(intent: Intent, key: String): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            intent.getParcelableExtra(key)
        }

    @Suppress("DEPRECATION")
    private fun getParcelableUriList(intent: Intent, key: String): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java).orEmpty()
        } else {
            intent.getParcelableArrayListExtra<Uri>(key).orEmpty()
        }
}

object QuickShareClassifier {

    private val codeExtSuggestions = listOf("txt", "xml", "html", "json", "kt", "java", "py", "js", "sql", "sh", "yaml", "md")

    fun classifyTextSnippet(rawText: String, subject: String? = null): ClassifiedShareItem {
        val text = rawText.trim()
        val lower = text.lowercase(Locale.ROOT)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseSubject = subject?.trim()?.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            ?.take(36)
            ?.takeIf { it.isNotBlank() }

        var detectedExt = "txt"
        var kindLabel = "Catatan Teks (.txt)"
        var reason = "Teks polos / catatan — disarankan .txt (dapat diubah ke .xml / .html / kode lainnya)"
        var defaultStem = baseSubject ?: "catatan_$ts"

        when {
            lower.startsWith("<!doctype html") || "<html" in lower || ("<body" in lower && "</body>" in lower) || ("<div" in lower && "</div>" in lower) -> {
                detectedExt = "html"
                kindLabel = "Kode / Halaman HTML"
                reason = "Terdeteksi struktur markup HTML (tag <!DOCTYPE>/<html>/<div>)"
                defaultStem = baseSubject ?: "halaman_$ts"
            }
            lower.startsWith("<?xml") || "<manifest" in lower || "<resources>" in lower || "<svg" in lower || "xmlns:android=" in lower ||
                Regex("^<[a-zA-Z_][\\w:-]*(?:\\s+[^>]*)?>[\\s\\S]*</[a-zA-Z_][\\w:-]*>$").matches(text) -> {
                detectedExt = "xml"
                kindLabel = "Dokumen XML"
                reason = "Terdeteksi struktur tag XML / layout / manifest Android"
                defaultStem = baseSubject ?: "dokumen_$ts"
            }
            (text.startsWith("{") && runCatching { JSONObject(text) }.isSuccess) ||
                (text.startsWith("[") && runCatching { JSONArray(text) }.isSuccess) -> {
                detectedExt = "json"
                kindLabel = "Data JSON"
                reason = "Terdeteksi dan tervalidasi sebagai objek/array JSON"
                defaultStem = baseSubject ?: "data_$ts"
            }
            ("fun " in text && ("val " in text || "var " in text || "class " in text)) || "@Composable" in text || "data class " in text -> {
                detectedExt = "kt"
                kindLabel = "Kode Kotlin"
                reason = "Terdeteksi kata kunci fungsi/deklarasi Kotlin"
                defaultStem = baseSubject ?: "kode_$ts"
            }
            "public class " in text || "import java." in text || "System.out.print" in text -> {
                detectedExt = "java"
                kindLabel = "Kode Java"
                reason = "Terdeteksi kelas atau import paket Java"
                defaultStem = baseSubject ?: "Main_$ts"
            }
            lower.startsWith("#!/usr/bin/env python") || (Regex("(?m)^def\\s+\\w+\\(.*\\):").containsMatchIn(text)) ||
                ("import " in lower && "print(" in lower && ";" !in text) -> {
                detectedExt = "py"
                kindLabel = "Skrip Python"
                reason = "Terdeteksi definisi fungsi/sintaks Python"
                defaultStem = baseSubject ?: "skrip_$ts"
            }
            lower.startsWith("#!/bin/") || Regex("(?m)^(sudo |apt |chmod |mkdir |curl |wget )").containsMatchIn(lower) -> {
                detectedExt = "sh"
                kindLabel = "Skrip Shell"
                reason = "Terdeteksi baris perintah Bash/Shell"
                defaultStem = baseSubject ?: "script_$ts"
            }
            Regex("(?is)\\b(SELECT\\s+.+\\s+FROM|CREATE\\s+TABLE|INSERT\\s+INTO|ALTER\\s+TABLE)\\b").containsMatchIn(text) -> {
                detectedExt = "sql"
                kindLabel = "Kueri SQL"
                reason = "Terdeteksi perintah basis data SQL"
                defaultStem = baseSubject ?: "query_$ts"
            }
            ("function " in text && "{" in text) || ("const " in text && "=>" in text) || "console.log(" in text -> {
                detectedExt = "js"
                kindLabel = "Kode JavaScript"
                reason = "Terdeteksi sintaks fungsi / arrow-function JavaScript"
                defaultStem = baseSubject ?: "script_$ts"
            }
            Regex("(?m)^#{1,3}\\s+.+").containsMatchIn(text) || "```" in text -> {
                detectedExt = "md"
                kindLabel = "Dokumen Markdown"
                reason = "Terdeteksi format heading atau blok kode Markdown"
                defaultStem = baseSubject ?: "dokumen_$ts"
            }
            Regex("(?m)^[a-zA-Z0-9_-]+:\\s+.+").findAll(text).count() >= 3 && "{" !in text -> {
                detectedExt = "yaml"
                kindLabel = "Konfigurasi YAML"
                reason = "Terdeteksi pasangan kunci:nilai gaya YAML"
                defaultStem = baseSubject ?: "config_$ts"
            }
            text.startsWith("http://") || text.startsWith("https://") -> {
                val host = runCatching { Uri.parse(text).host }.getOrNull()?.removePrefix("www.")
                detectedExt = "txt"
                kindLabel = "Tautan URL (.txt)"
                reason = "Tautan web dibagikan — dikonversi aman sebagai berkas .txt"
                defaultStem = baseSubject ?: ("tautan_${host ?: ts}")
            }
        }

        val suggestions = (listOf(detectedExt, "txt") + codeExtSuggestions).distinct()
        val bytes = text.toByteArray(Charsets.UTF_8)
        return ClassifiedShareItem(
            stemName = defaultStem,
            extension = detectedExt,
            detectedKindLabel = kindLabel,
            algorithmReason = reason,
            isCodeOrText = true,
            isDisguisedArchive = false,
            rawText = text,
            sizeBytes = bytes.size.toLong(),
            mime = mimeFromName("file.$detectedExt"),
            suggestedExtensions = suggestions,
        )
    }

    suspend fun classifyUri(
        ctx: Context,
        uri: Uri,
        declaredMime: String,
        subject: String? = null,
    ): ClassifiedShareItem = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        var rawName = ""
        var size = 0L
        runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val iN = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val iS = c.getColumnIndex(OpenableColumns.SIZE)
                    if (iN >= 0) rawName = c.getString(iN).orEmpty()
                    if (iS >= 0) size = c.getLong(iS)
                }
            }
        }
        if (rawName.isBlank()) {
            rawName = DocumentFile.fromSingleUri(ctx, uri)?.name
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: subject?.takeIf { it.isNotBlank() }
                ?: "berkas_${System.currentTimeMillis()}"
        }
        if (size <= 0L) size = DocumentFile.fromSingleUri(ctx, uri)?.length() ?: 0L

        val resolvedMime = declaredMime.takeIf { it.isNotBlank() && it != "*/*" }
            ?: cr.getType(uri)?.takeIf { it.isNotBlank() }
            ?: mimeFromName(rawName)

        val headBytes = runCatching {
            cr.openInputStream(uri)?.use { inp ->
                val arr = ByteArray(4096)
                val n = inp.read(arr)
                if (n > 0) arr.copyOf(n) else ByteArray(0)
            }
        }.getOrNull() ?: ByteArray(0)

        val magic = MagicBytesInspector.inspectBytes(headBytes, rawName, resolvedMime)
        val isDisguisedArchive = MagicBytesInspector.isDisguisedOrWrappedArchive(rawName, magic)

        val existingExt = rawName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val hasRealExt = existingExt.isNotBlank() && existingExt.length <= 6 && '.' in rawName

        var stem = if (hasRealExt) rawName.substringBeforeLast('.') else rawName
        var finalExt = existingExt
        var kindLabel = magic.detectedLabel.ifBlank { resolvedMime }
        var reason = "Diambil dari berkas bagikan ($rawName)"
        var suggestions = listOfNotNull(finalExt.takeIf { it.isNotBlank() }, "txt", "zip", "pdf", "jpg", "mp4").distinct()
        var isText = false

        // Jika teks/kode atau tanpa ekstensi, uji konten UTF-8 untuk klasifikasi cerdas
        val looksLikeText = resolvedMime.startsWith("text/") ||
            existingExt in setOf("txt", "xml", "html", "htm", "json", "kt", "java", "py", "js", "ts", "sql", "sh", "yaml", "yml", "md", "csv", "log", "")
        if (!isDisguisedArchive && looksLikeText && headBytes.isNotEmpty()) {
            val nonPrintable = headBytes.count { b ->
                val v = b.toInt() and 0xFF
                v < 0x09 || (v in 0x0E..0x1F)
            }
            if (nonPrintable <= headBytes.size / 20) {
                val sampleText = String(headBytes, Charsets.UTF_8)
                val guessed = classifyTextSnippet(sampleText, stem)
                isText = true
                if (!hasRealExt || existingExt == "bin" || existingExt == "dat") {
                    finalExt = guessed.extension
                    kindLabel = guessed.detectedKindLabel
                    reason = "Header bukan biner — ${guessed.algorithmReason}"
                } else {
                    kindLabel = guessed.detectedKindLabel
                    reason = "Ekstensi .$existingExt dipertahankan (${guessed.detectedKindLabel})"
                }
                suggestions = (listOfNotNull(finalExt.takeIf { it.isNotBlank() }) + guessed.suggestedExtensions).distinct()
            }
        } else if (isDisguisedArchive) {
            kindLabel = magic.detectedLabel.ifBlank { "Arsip Tersamar" }
            reason = "Peringatan: Magic bytes terdeteksi arsip tersamar — tidak akan dibuka otomatis"
        } else if (!hasRealExt) {
            finalExt = when {
                "JPEG" in magic.detectedLabel -> "jpg"
                "PNG" in magic.detectedLabel -> "png"
                "GIF" in magic.detectedLabel -> "gif"
                "WEBP" in magic.detectedLabel -> "webp"
                "MP4" in magic.detectedLabel -> "mp4"
                "PDF" in magic.detectedLabel -> "pdf"
                "ZIP" in magic.detectedLabel -> "zip"
                "MP3" in magic.detectedLabel -> "mp3"
                else -> "bin"
            }
            reason = "Ekstensi .$finalExt dideteksi otomatis dari header biner (${magic.detectedLabel.ifBlank { resolvedMime }})"
            suggestions = listOf(finalExt, "txt", "zip", "pdf").distinct()
        }

        ClassifiedShareItem(
            stemName = stem,
            extension = finalExt,
            detectedKindLabel = kindLabel,
            algorithmReason = reason,
            isCodeOrText = isText,
            isDisguisedArchive = isDisguisedArchive,
            sourceUri = uri,
            sizeBytes = size.coerceAtLeast(headBytes.size.toLong()),
            mime = mimeFromName("$stem.$finalExt").ifBlank { resolvedMime },
            suggestedExtensions = suggestions,
        )
    }

    /** Membuat berkas sementara dari potongan teks/kode untuk diunggah atau disimpan ke SD/OTG/Lokal. */
    suspend fun materializeTextItem(ctx: Context, item: ClassifiedShareItem): Uri = withContext(Dispatchers.IO) {
        val text = item.rawText ?: error("Konten teks kosong")
        val stageDir = File(ctx.cacheDir, "quick_share_stage").apply { mkdirs() }
        val file = File(stageDir, item.fullFileName)
        file.writeText(text, Charsets.UTF_8)
        Uri.fromFile(file)
    }
}
