package com.nexoracloud.app.transfer

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DownloadStorageManager
import com.nexoracloud.app.util.copyToDownloads
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class ArchivePartItem(
    val name: String,
    val partNumber: Int,
    val sizeBytes: Long,
    val uri: Uri? = null,
    val file: File? = null,
)

data class ArchiveGroupCandidate(
    val id: String,
    val baseName: String,
    val detectedExt: String,
    val parts: List<ArchivePartItem>,
    val totalBytes: Long,
    val isSplit: Boolean,
)

data class ArchiveMergeExtractResult(
    val archiveName: String,
    val mergedUri: String,
    val extractedFolderLabel: String,
    val extractedFileCount: Int,
    val isZipExtracted: Boolean,
    val needsExternalApp: Boolean,
    val ext: String,
)

object SmartArchiveManager {

    private data class SplitMatch(
        val baseName: String,
        val ext: String,
        val partNumber: Int,
        val isSplit: Boolean,
    )

    private val patternNumeric = Regex(
        "^(.+?)\\.(?:(zip|7z|rar|tar|gz)\\.)?(\\d{3})(?:\\.mp4|\\.mkv|\\.dat)?$",
        RegexOption.IGNORE_CASE,
    )
    private val patternPartRar = Regex("^(.+?)\\.part(\\d+)\\.rar$", RegexOption.IGNORE_CASE)
    private val patternRarPart = Regex("^(.+?)\\.rar\\.part(\\d+)$", RegexOption.IGNORE_CASE)
    private val patternSingleZip = Regex("^(.+?)\\.zip(?:\\.mp4|\\.mkv|\\.dat)?$", RegexOption.IGNORE_CASE)

    private fun parseArchiveCandidate(name: String): SplitMatch? {
        patternNumeric.matchEntire(name)?.let { m ->
            val base = m.groupValues[1]
            val innerExt = m.groupValues[2].lowercase(Locale.ROOT).ifEmpty { "zip" }
            val num = m.groupValues[3].toIntOrNull() ?: return null
            return SplitMatch(baseName = base, ext = innerExt, partNumber = num, isSplit = true)
        }
        patternPartRar.matchEntire(name)?.let { m ->
            val num = m.groupValues[2].toIntOrNull() ?: return null
            return SplitMatch(baseName = m.groupValues[1], ext = "rar", partNumber = num, isSplit = true)
        }
        patternRarPart.matchEntire(name)?.let { m ->
            val num = m.groupValues[2].toIntOrNull() ?: return null
            return SplitMatch(baseName = m.groupValues[1], ext = "rar", partNumber = num, isSplit = true)
        }
        patternSingleZip.matchEntire(name)?.let { m ->
            return SplitMatch(baseName = m.groupValues[1], ext = "zip", partNumber = 1, isSplit = false)
        }
        return null
    }

    suspend fun scanDownloadArchives(ctx: Context): List<ArchiveGroupCandidate> = withContext(Dispatchers.IO) {
        val rawFiles = ArrayList<Triple<String, Long, Pair<Uri?, File?>>>()
        val seenKeys = HashSet<String>()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val proj = arrayOf(
                MediaStore.Downloads._ID,
                MediaStore.Downloads.DISPLAY_NAME,
                MediaStore.Downloads.SIZE,
                MediaStore.Downloads.RELATIVE_PATH,
            )
            runCatching {
                ctx.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    proj,
                    "${MediaStore.Downloads.RELATIVE_PATH} LIKE ?",
                    arrayOf("%Nexora Cloud%"),
                    "${MediaStore.Downloads.DATE_MODIFIED} DESC",
                )?.use { c ->
                    val iId = c.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                    val iName = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                    val iSize = c.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                    while (c.moveToNext()) {
                        val id = c.getLong(iId)
                        val name = c.getString(iName) ?: continue
                        val size = c.getLong(iSize)
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                        if (seenKeys.add("$name:$size")) {
                            rawFiles += Triple(name, size, uri to null)
                        }
                    }
                }
            }
        }

        @Suppress("DEPRECATION")
        val legacyDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Nexora Cloud",
        )
        if (legacyDir.isDirectory) {
            legacyDir.listFiles()?.forEach { f ->
                if (f.isFile && seenKeys.add("${f.name}:${f.length()}")) {
                    rawFiles += Triple(f.name, f.length(), null to f)
                }
            }
        }

        val customTree = SettingsStore(ctx).downloadTreeUri
        if (customTree.isNotBlank()) {
            runCatching {
                DocumentFile.fromTreeUri(ctx, Uri.parse(customTree))?.listFiles()?.forEach { doc ->
                    if (doc.isFile) {
                        val nm = doc.name.orEmpty()
                        val sz = doc.length()
                        if (nm.isNotBlank() && seenKeys.add("$nm:$sz")) {
                            rawFiles += Triple(nm, sz, doc.uri to null)
                        }
                    }
                }
            }
        }

        val groups = LinkedHashMap<String, MutableList<Pair<SplitMatch, ArchivePartItem>>>()
        rawFiles.forEach { (name, size, ref) ->
            val parsed = parseArchiveCandidate(name) ?: return@forEach
            val key = "${parsed.baseName.lowercase(Locale.ROOT)}|${parsed.isSplit}"
            val part = ArchivePartItem(
                name = name,
                partNumber = parsed.partNumber,
                sizeBytes = size,
                uri = ref.first,
                file = ref.second,
            )
            groups.getOrPut(key) { ArrayList() }.add(parsed to part)
        }

        groups.entries.mapNotNull { (key, list) ->
            val sortedParts = list.sortedBy { it.second.partNumber }.map { it.second }
            if (sortedParts.isEmpty()) return@mapNotNull null
            val firstMeta = list.first().first
            if (firstMeta.isSplit || firstMeta.ext == "zip") {
                val detected = detectHeaderExt(ctx, sortedParts.first()) ?: firstMeta.ext
                ArchiveGroupCandidate(
                    id = key,
                    baseName = firstMeta.baseName,
                    detectedExt = detected,
                    parts = sortedParts,
                    totalBytes = sortedParts.sumOf { it.sizeBytes },
                    isSplit = firstMeta.isSplit && sortedParts.size >= 2,
                )
            } else null
        }.sortedWith(compareByDescending<ArchiveGroupCandidate> { it.isSplit }.thenByDescending { it.parts.size })
    }

    private fun openPartInput(ctx: Context, part: ArchivePartItem): InputStream? =
        part.uri?.let { ctx.contentResolver.openInputStream(it) } ?: part.file?.takeIf { it.isFile }?.inputStream()

    private fun detectHeaderExt(ctx: Context, part: ArchivePartItem): String? = runCatching {
        openPartInput(ctx, part)?.use { input ->
            val h = ByteArray(8)
            val n = input.read(h)
            if (n < 4) return null
            val b0 = h[0].toInt() and 0xFF
            val b1 = h[1].toInt() and 0xFF
            val b2 = h[2].toInt() and 0xFF
            val b3 = h[3].toInt() and 0xFF
            when {
                b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05) -> "zip"
                b0 == 0x37 && b1 == 0x7A && b2 == 0xBC && b3 == 0xAF -> "7z"
                b0 == 0x52 && b1 == 0x61 && b2 == 0x72 && b3 == 0x21 -> "rar"
                b0 == 0x1F && b1 == 0x8B -> "gz"
                else -> null
            }
        }
    }.getOrNull()

    suspend fun mergeAndExtract(
        ctx: Context,
        group: ArchiveGroupCandidate,
        onProgress: (String, Float) -> Unit,
    ): ArchiveMergeExtractResult = withContext(Dispatchers.IO) {
        val safeBase = group.baseName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "NexoraArchive" }
        val ext = detectHeaderExt(ctx, group.parts.first()) ?: group.detectedExt.ifBlank { "zip" }
        val workDir = File(ctx.cacheDir, "smart_archive_work").apply { mkdirs() }
        val mergedFile = File(workDir, "$safeBase.$ext")
        if (mergedFile.exists()) mergedFile.delete()

        val totalBytes = group.totalBytes.coerceAtLeast(1L)
        var copiedBytes = 0L
        val buf = ByteArray(65536)

        try {
            FileOutputStream(mergedFile).use { out ->
                group.parts.forEachIndexed { idx, part ->
                    onProgress("Menggabung bagian ${idx + 1}/${group.parts.size}…", (copiedBytes.toFloat() / totalBytes * 0.55f))
                    openPartInput(ctx, part)?.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            copiedBytes += n
                            onProgress(
                                "Menggabung bagian ${idx + 1}/${group.parts.size}…",
                                (copiedBytes.toFloat() / totalBytes * 0.55f).coerceIn(0f, 0.55f),
                            )
                        }
                    } ?: throw IllegalStateException("Tidak dapat membaca bagian ${part.name}")
                }
            }

            val destLabel = DownloadStorageManager.currentLocationLabel(SettingsStore(ctx))
            onProgress("Menyimpan arsip utuh ke $destLabel…", 0.6f)
            val mergedUri = copyToDownloads(
                ctx = ctx,
                src = mergedFile,
                fileName = "$safeBase.$ext",
                mimeType = mimeFromName("archive.$ext"),
                notifyDisguisedArchive = false,
            )

            if (ext != "zip") {
                onProgress("Arsip .$ext siap dibuka", 1f)
                return@withContext ArchiveMergeExtractResult(
                    archiveName = "$safeBase.$ext",
                    mergedUri = mergedUri,
                    extractedFolderLabel = "$destLabel/$safeBase.$ext",
                    extractedFileCount = 0,
                    isZipExtracted = false,
                    needsExternalApp = true,
                    ext = ext,
                )
            }

            var extractedCount = 0
            val stageExtractRoot = File(workDir, "extract_${System.currentTimeMillis()}").apply { mkdirs() }
            val stageRootCanonical = stageExtractRoot.canonicalPath

            try {
                ZipInputStream(BufferedInputStream(mergedFile.inputStream())).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val relName = entry.name.trimStart('/')
                        if (relName.isNotEmpty() && !entry.isDirectory) {
                            val checkTarget = File(stageExtractRoot, relName)
                            if (!checkTarget.canonicalPath.startsWith(stageRootCanonical + File.separator)) {
                                throw SecurityException("Jalur ZIP tidak aman: ${entry.name}")
                            }
                            extractedCount++
                            onProgress(
                                "Mengekstrak $relName ($extractedCount)…",
                                (0.62f + (extractedCount.coerceAtMost(100) / 100f) * 0.36f).coerceAtMost(0.98f),
                            )
                            writeExtractedEntryToDownloads(ctx, safeBase, relName, zis, buf)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } finally {
                stageExtractRoot.deleteRecursively()
            }

            onProgress("Ekstrak selesai ($extractedCount berkas)", 1f)
            val finalLabel = DownloadStorageManager.currentLocationLabel(SettingsStore(ctx))
            ArchiveMergeExtractResult(
                archiveName = "$safeBase.zip",
                mergedUri = mergedUri,
                extractedFolderLabel = "$finalLabel/$safeBase/",
                extractedFileCount = extractedCount,
                isZipExtracted = true,
                needsExternalApp = false,
                ext = "zip",
            )
        } finally {
            mergedFile.delete()
        }
    }

    private fun writeExtractedEntryToDownloads(
        ctx: Context,
        archiveFolder: String,
        entryRelPath: String,
        zis: ZipInputStream,
        buf: ByteArray,
    ) {
        val cleanSegments = entryRelPath.replace('\\', '/').split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
        if (cleanSegments.isEmpty()) return
        val fileName = cleanSegments.last()
        val subDirs = cleanSegments.dropLast(1).joinToString("/")
        val mime = mimeFromName(fileName)

        val customTree = SettingsStore(ctx).downloadTreeUri
        if (customTree.isNotBlank()) {
            val tmpExtract = File(ctx.cacheDir, "smart_extract_entry_${System.nanoTime()}").apply {
                FileOutputStream(this).use { out ->
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            try {
                val combinedSub = listOf(archiveFolder, subDirs).filter { it.isNotBlank() }.joinToString("/")
                DownloadStorageManager.saveToDestination(
                    ctx = ctx,
                    src = tmpExtract,
                    fileName = fileName,
                    mimeType = mime,
                    subDirs = combinedSub,
                    overrideTreeUri = customTree,
                )
                return
            } finally {
                tmpExtract.delete()
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = buildString {
                append(Environment.DIRECTORY_DOWNLOADS).append("/Nexora Cloud/").append(archiveFolder)
                if (subDirs.isNotEmpty()) append('/').append(subDirs)
            }
            val cv = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
            if (uri != null) {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    while (true) {
                        val n = zis.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                return
            }
        }

        @Suppress("DEPRECATION")
        val targetDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "Nexora Cloud/$archiveFolder" + if (subDirs.isNotEmpty()) "/$subDirs" else "",
        ).apply { mkdirs() }
        FileOutputStream(File(targetDir, fileName)).use { out ->
            while (true) {
                val n = zis.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
    }
}
