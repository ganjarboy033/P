package com.nexoracloud.app.data.sync

import android.content.Context
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.index.NexoraIndexDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

data class CopyLocation(
    val source: GallerySource,
    val itemKey: String,
    val localItem: MediaItem? = null,
    val cloudItem: CloudMediaItem? = null,
    val detail: String = "",
)

enum class SyncCategory(val label: String) {
    SAFE_IN_CLOUD("Sudah Aman di Cloud"),
    INTERNAL_DUPLICATE("Duplikat Internal"),
    UNBACKED_UP("Belum Ter-backup"),
}

data class SyncedFileEntry(
    val entryId: String,
    val primaryName: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val sha256: String,
    val matchMethod: String,
    val category: SyncCategory,
    val locations: List<CopyLocation>,
) {
    val hasLocal: Boolean get() = locations.any { it.source == GallerySource.LOCAL && it.localItem != null }
    val cloudLocations: List<CopyLocation> get() = locations.filter { it.source != GallerySource.LOCAL && it.cloudItem != null }
    val hasCloud: Boolean get() = cloudLocations.isNotEmpty()
    val distinctSources: List<GallerySource> get() = locations.map { it.source }.distinct()
    val previewLocal: MediaItem? get() = locations.firstNotNullOfOrNull { it.localItem }
    val previewCloud: CloudMediaItem? get() = locations.firstNotNullOfOrNull { it.cloudItem }
    val isSingleCopy: Boolean get() = locations.size <= 1

    fun locationSummary(): String {
        val names = distinctSources.map {
            if (it == GallerySource.LOCAL) "Penyimpanan Lokal" else "${it.displayName} Cloud"
        }
        return when (names.size) {
            0 -> "Tidak diketahui"
            1 -> names.first() + if (locations.size > 1) " (${locations.size} salinan)" else ""
            2 -> "${names[0]} dan ${names[1]}"
            else -> names.dropLast(1).joinToString(", ") + ", dan ${names.last()}"
        }
    }
}

enum class SafeDeleteTarget(val label: String) {
    LOCAL_ONLY("Hapus di Lokal Saja (Pertahankan Cloud)"),
    CLOUD_ONLY("Hapus di Cloud Saja"),
    ALL_LOCATIONS("Hapus di Semua Lokasi"),
}

data class SafeDeleteExecutionResult(
    val cloudDeletedCount: Int = 0,
    val cloudFailedCount: Int = 0,
    val pendingLocalItems: List<MediaItem> = emptyList(),
)

object CrossCloudSyncEngine {

    fun normalizeFileName(name: String): String {
        val lower = name.trim().lowercase(Locale.ROOT)
        val dot = lower.lastIndexOf('.')
        val stem = if (dot > 0) lower.substring(0, dot) else lower
        val ext = if (dot > 0) lower.substring(dot) else ""
        val cleanedStem = stem.replace(Regex("\\s*\\(\\d+\\)$"), "").trim()
        return "$cleanedStem$ext"
    }

    private fun computeSha256(ctx: Context, m: MediaItem): String? {
        Graph.indexDb.getCachedSha256(m.id, m.size, m.dateMs)?.let { return it }
        val hash = runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            ctx.contentResolver.openInputStream(m.uri)?.use { input ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            } ?: return null
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull() ?: return null
        runCatching { Graph.indexDb.saveSha256(m.id, m.size, m.dateMs, hash) }
        return hash
    }

    private fun collectLoadedCloudItems(): List<CloudMediaItem> {
        val out = ArrayList<CloudMediaItem>()
        GallerySource.entries.filter { it != GallerySource.LOCAL }.forEach { src ->
            val hidden = Graph.safeRegistry.hiddenCloudIds(src)
            val st = CloudGalleryStore.stateOf(src)
            st.items.forEach { item ->
                if (item.id !in hidden) out += item
            }
        }
        return out
    }

    /**
     * Memicu pemuatan awal sumber cloud yang telah terkonfigurasi tetapi belum dimuat
     * agar pemindaian Cross-Cloud Sync mencakup Telegram, Drive, GitHub, WebDAV, FTP/SFTP, S3, dan Dropbox.
     */
    fun triggerMissingCloudLoads(settings: SettingsStore) {
        if (Graph.td.auth.value.ready) {
            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = false)
        }
        val checks = listOf(
            SettingsStore.PROVIDER_GDRIVE to GallerySource.GOOGLE_DRIVE,
            SettingsStore.PROVIDER_GITHUB to GallerySource.GITHUB,
            SettingsStore.PROVIDER_WEBDAV to GallerySource.WEBDAV,
            SettingsStore.PROVIDER_FTP to GallerySource.FTP_SFTP,
            SettingsStore.PROVIDER_S3 to GallerySource.S3,
            SettingsStore.PROVIDER_DROPBOX to GallerySource.DROPBOX,
        )
        checks.forEach { (prov, src) ->
            if (settings.isProviderConnected(prov)) {
                CloudGalleryStore.load(src, settings, force = false)
            }
        }
    }

    suspend fun scanAll(
        ctx: Context,
        localMedia: List<MediaItem>,
        onProgress: (String) -> Unit = {},
    ): List<SyncedFileEntry> = withContext(Dispatchers.IO) {
        val hiddenLocal = Graph.safeRegistry.hiddenLocalIds()
        val visibleLocal = localMedia.filter { it.id !in hiddenLocal }
        val cloudItems = collectLoadedCloudItems()

        // Hitung ukuran yang muncul >1 kali (lintas lokal + cloud) untuk mempercepat SHA-256 hanya pada kandidat cocok
        val sizeFreq = HashMap<Long, Int>(visibleLocal.size + cloudItems.size)
        visibleLocal.forEach { if (it.size > 0L) sizeFreq[it.size] = (sizeFreq[it.size] ?: 0) + 1 }
        cloudItems.forEach { if (it.sizeBytes > 0L) sizeFreq[it.sizeBytes] = (sizeFreq[it.sizeBytes] ?: 0) + 1 }

        val cloudShaMap = HashMap<String, MutableList<CloudMediaItem>>()
        val cloudSizeNameMap = HashMap<String, MutableList<CloudMediaItem>>()
        cloudItems.forEach { item ->
            if (item.sha.isNotBlank()) {
                cloudShaMap.getOrPut(item.sha.lowercase(Locale.ROOT)) { ArrayList() }.add(item)
            }
            if (item.sizeBytes > 0L) {
                val sn = "${item.sizeBytes}:${normalizeFileName(item.name)}"
                cloudSizeNameMap.getOrPut(sn) { ArrayList() }.add(item)
            }
        }

        val localShas = HashMap<Long, String>(visibleLocal.size)
        val candidates = visibleLocal.filter { (sizeFreq[it.size] ?: 0) > 1 }
        candidates.forEachIndexed { idx, m ->
            if (idx % 12 == 0) onProgress("Menghitung SHA-256 lokal (${idx + 1}/${candidates.size})…")
            computeSha256(ctx, m)?.let { localShas[m.id] = it }
        }
        // Tambahkan hash yang sudah ter-cache untuk sisa file lokal
        visibleLocal.forEach { m ->
            if (m.id !in localShas) {
                Graph.indexDb.getCachedSha256(m.id, m.size, m.dateMs)?.let { localShas[m.id] = it }
            }
        }

        onProgress("Mencocokkan file lintas penyimpanan…")

        val shaGroups = LinkedHashMap<String, MutableList<CopyLocation>>()
        val remainingLocal = ArrayList<MediaItem>()
        val matchedCloudKeys = HashSet<String>()

        visibleLocal.forEach { m ->
            val sha = localShas[m.id]?.lowercase(Locale.ROOT).orEmpty()
            val loc = CopyLocation(
                source = GallerySource.LOCAL,
                itemKey = NexoraIndexDb.localItemKey(m.id),
                localItem = m,
                detail = m.bucket,
            )
            if (sha.isNotBlank() && sha.length >= 16) {
                val list = shaGroups.getOrPut("sha:$sha") { ArrayList() }
                list += loc
                cloudShaMap[sha]?.forEach { c ->
                    val cKey = NexoraIndexDb.cloudItemKey(c.source, c.id)
                    if (matchedCloudKeys.add(cKey)) {
                        list += CopyLocation(c.source, cKey, cloudItem = c, detail = c.folder)
                    }
                }
            } else {
                remainingLocal += m
            }
        }

        // Tangani cloud items dengan SHA yang belum terhubung ke lokal (mis. duplikat cloud atau single cloud)
        cloudItems.forEach { c ->
            val cKey = NexoraIndexDb.cloudItemKey(c.source, c.id)
            if (cKey in matchedCloudKeys) return@forEach
            val sha = c.sha.trim().lowercase(Locale.ROOT)
            if (sha.isNotBlank() && sha.length >= 16 && shaGroups.containsKey("sha:$sha")) {
                matchedCloudKeys.add(cKey)
                shaGroups["sha:$sha"]?.add(CopyLocation(c.source, cKey, cloudItem = c, detail = c.folder))
            }
        }

        // Pengelompokan berbasis (SizeBytes + Normalized Filename) untuk cloud tanpa SHA (WebDAV/FTP/S3/dll) & sisa item
        val sizeNameGroups = LinkedHashMap<String, MutableList<CopyLocation>>()

        // Cek apakah kelompok shaGroup di atas punya jodoh size+name di cloud yang TIDAK punya SHA
        val shaGroupBySnKey = HashMap<String, MutableList<CopyLocation>>()
        shaGroups.values.forEach { locs ->
            val rep = locs.firstOrNull() ?: return@forEach
            val name = rep.localItem?.name ?: rep.cloudItem?.name ?: return@forEach
            val size = rep.localItem?.size ?: rep.cloudItem?.sizeBytes ?: 0L
            if (size > 0L) shaGroupBySnKey["$size:${normalizeFileName(name)}"] = locs
        }

        cloudItems.forEach { c ->
            val cKey = NexoraIndexDb.cloudItemKey(c.source, c.id)
            if (cKey in matchedCloudKeys) return@forEach
            if (c.sizeBytes > 0L) {
                val sn = "${c.sizeBytes}:${normalizeFileName(c.name)}"
                val shaTarget = shaGroupBySnKey[sn]
                if (shaTarget != null && c.sha.isBlank()) {
                    matchedCloudKeys.add(cKey)
                    shaTarget += CopyLocation(c.source, cKey, cloudItem = c, detail = c.folder)
                    return@forEach
                }
                val key = "sn:$sn"
                matchedCloudKeys.add(cKey)
                sizeNameGroups.getOrPut(key) { ArrayList() }.add(CopyLocation(c.source, cKey, cloudItem = c, detail = c.folder))
            } else {
                sizeNameGroups.getOrPut("solo:$cKey") { ArrayList() }.add(CopyLocation(c.source, cKey, cloudItem = c, detail = c.folder))
            }
        }

        remainingLocal.forEach { m ->
            val loc = CopyLocation(GallerySource.LOCAL, NexoraIndexDb.localItemKey(m.id), localItem = m, detail = m.bucket)
            if (m.size > 0L) {
                val sn = "${m.size}:${normalizeFileName(m.name)}"
                val shaTarget = shaGroupBySnKey[sn]
                if (shaTarget != null) {
                    shaTarget += loc
                } else {
                    sizeNameGroups.getOrPut("sn:$sn") { ArrayList() }.add(loc)
                }
            } else {
                sizeNameGroups.getOrPut("solo:${loc.itemKey}") { ArrayList() }.add(loc)
            }
        }

        val allRawGroups = (shaGroups.entries.map { it.key to it.value } + sizeNameGroups.entries.map { it.key to it.value })
        val entries = allRawGroups.mapNotNull { (groupKey, locs) ->
            if (locs.isEmpty()) return@mapNotNull null
            val repLocal = locs.firstNotNullOfOrNull { it.localItem }
            val repCloud = locs.firstNotNullOfOrNull { it.cloudItem }
            val name = repLocal?.name ?: repCloud?.name ?: return@mapNotNull null
            val size = repLocal?.size ?: repCloud?.sizeBytes ?: 0L
            val date = repLocal?.dateMs ?: repCloud?.dateMs ?: 0L
            val sha = repLocal?.let { localShas[it.id] } ?: repCloud?.sha.orEmpty()
            val hasLoc = locs.any { it.source == GallerySource.LOCAL }
            val hasCld = locs.any { it.source != GallerySource.LOCAL }

            val category = when {
                hasLoc && hasCld -> SyncCategory.SAFE_IN_CLOUD
                locs.size > 1 -> SyncCategory.INTERNAL_DUPLICATE
                else -> SyncCategory.UNBACKED_UP
            }
            val method = when {
                locs.size <= 1 -> "Tunggal"
                groupKey.startsWith("sha:") && sha.isNotBlank() -> "SHA-256"
                else -> "Ukuran + Nama"
            }
            SyncedFileEntry(
                entryId = groupKey,
                primaryName = name,
                sizeBytes = size,
                dateMs = date,
                sha256 = sha,
                matchMethod = method,
                category = category,
                locations = locs,
            )
        }

        entries.sortedWith(
            compareBy<SyncedFileEntry> {
                when (it.category) {
                    SyncCategory.SAFE_IN_CLOUD -> 0
                    SyncCategory.INTERNAL_DUPLICATE -> 1
                    SyncCategory.UNBACKED_UP -> 2
                }
            }.thenByDescending { it.dateMs },
        )
    }

    /** Resolusi cepat lokasi salinan cloud untuk item lokal yang akan dihapus dari Galeri/Viewer. */
    suspend fun resolveForLocalItems(
        ctx: Context,
        localItems: List<MediaItem>,
    ): List<SyncedFileEntry> = withContext(Dispatchers.IO) {
        val cloudItems = collectLoadedCloudItems()
        val cloudBySha = HashMap<String, MutableList<CloudMediaItem>>()
        val cloudBySn = HashMap<String, MutableList<CloudMediaItem>>()
        cloudItems.forEach { c ->
            if (c.sha.isNotBlank()) cloudBySha.getOrPut(c.sha.lowercase(Locale.ROOT)) { ArrayList() }.add(c)
            if (c.sizeBytes > 0L) cloudBySn.getOrPut("${c.sizeBytes}:${normalizeFileName(c.name)}") { ArrayList() }.add(c)
        }

        localItems.map { m ->
            val locs = ArrayList<CopyLocation>()
            locs += CopyLocation(GallerySource.LOCAL, NexoraIndexDb.localItemKey(m.id), localItem = m, detail = m.bucket)
            val cachedSha = Graph.indexDb.getCachedSha256(m.id, m.size, m.dateMs)
                ?: if (cloudBySha.isNotEmpty() && cloudItems.any { it.sizeBytes == m.size }) computeSha256(ctx, m) else null
            val seenCloud = HashSet<String>()
            var matchedBy = "Tunggal"
            if (!cachedSha.isNullOrBlank()) {
                cloudBySha[cachedSha.lowercase(Locale.ROOT)]?.forEach { c ->
                    val k = NexoraIndexDb.cloudItemKey(c.source, c.id)
                    if (seenCloud.add(k)) {
                        locs += CopyLocation(c.source, k, cloudItem = c, detail = c.folder)
                        matchedBy = "SHA-256"
                    }
                }
            }
            if (m.size > 0L) {
                cloudBySn["${m.size}:${normalizeFileName(m.name)}"]?.forEach { c ->
                    val k = NexoraIndexDb.cloudItemKey(c.source, c.id)
                    if (seenCloud.add(k)) {
                        locs += CopyLocation(c.source, k, cloudItem = c, detail = c.folder)
                        if (matchedBy == "Tunggal") matchedBy = "Ukuran + Nama"
                    }
                }
            }
            val hasCld = locs.any { it.source != GallerySource.LOCAL }
            SyncedFileEntry(
                entryId = NexoraIndexDb.localItemKey(m.id),
                primaryName = m.name,
                sizeBytes = m.size,
                dateMs = m.dateMs,
                sha256 = cachedSha.orEmpty(),
                matchMethod = matchedBy,
                category = if (hasCld) SyncCategory.SAFE_IN_CLOUD else SyncCategory.UNBACKED_UP,
                locations = locs,
            )
        }
    }

    /** Resolusi cepat lokasi lokal/cloud lain untuk item cloud yang akan dihapus dari Galeri Cloud/Viewer. */
    suspend fun resolveForCloudItems(
        ctx: Context,
        localMedia: List<MediaItem>,
        cloudItems: List<CloudMediaItem>,
    ): List<SyncedFileEntry> = withContext(Dispatchers.IO) {
        val resolvedLocal = if (localMedia.isNotEmpty()) localMedia
        else if (com.nexoracloud.app.data.hasMediaAccess(ctx)) com.nexoracloud.app.data.MediaRepository.load(ctx)
        else emptyList()
        val allCloud = collectLoadedCloudItems()
        val localBySn = HashMap<String, MutableList<MediaItem>>()
        resolvedLocal.forEach { m ->
            if (m.size > 0L) localBySn.getOrPut("${m.size}:${normalizeFileName(m.name)}") { ArrayList() }.add(m)
        }
        val localBySha = HashMap<String, MutableList<MediaItem>>()
        if (cloudItems.any { it.sha.isNotBlank() }) {
            resolvedLocal.forEach { m ->
                Graph.indexDb.getCachedSha256(m.id, m.size, m.dateMs)?.let { sha ->
                    localBySha.getOrPut(sha.lowercase(Locale.ROOT)) { ArrayList() }.add(m)
                }
            }
        }

        cloudItems.map { item ->
            val cKey = NexoraIndexDb.cloudItemKey(item.source, item.id)
            val locs = ArrayList<CopyLocation>()
            locs += CopyLocation(item.source, cKey, cloudItem = item, detail = item.folder)
            val seenLocal = HashSet<Long>()
            var method = "Tunggal"

            if (item.sha.isNotBlank()) {
                localBySha[item.sha.lowercase(Locale.ROOT)]?.forEach { m ->
                    if (seenLocal.add(m.id)) {
                        locs += CopyLocation(GallerySource.LOCAL, NexoraIndexDb.localItemKey(m.id), localItem = m, detail = m.bucket)
                        method = "SHA-256"
                    }
                }
            }
            if (item.sizeBytes > 0L) {
                val sn = "${item.sizeBytes}:${normalizeFileName(item.name)}"
                localBySn[sn]?.forEach { m ->
                    if (seenLocal.add(m.id)) {
                        val sha = computeSha256(ctx, m)
                        if (item.sha.isBlank() || sha == null || sha.equals(item.sha, ignoreCase = true)) {
                            locs += CopyLocation(GallerySource.LOCAL, NexoraIndexDb.localItemKey(m.id), localItem = m, detail = m.bucket)
                            if (method == "Tunggal") method = "Ukuran + Nama"
                        }
                    }
                }
                allCloud.forEach { other ->
                    if (other.source != item.source || other.id != item.id) {
                        val sameSha = item.sha.isNotBlank() && other.sha.equals(item.sha, ignoreCase = true)
                        val sameSn = other.sizeBytes == item.sizeBytes && normalizeFileName(other.name) == normalizeFileName(item.name)
                        if (sameSha || sameSn) {
                            locs += CopyLocation(
                                other.source,
                                NexoraIndexDb.cloudItemKey(other.source, other.id),
                                cloudItem = other,
                                detail = other.folder,
                            )
                            if (method == "Tunggal") method = if (sameSha) "SHA-256" else "Ukuran + Nama"
                        }
                    }
                }
            }

            val hasLoc = locs.any { it.source == GallerySource.LOCAL }
            val hasOtherCloud = locs.count { it.source != GallerySource.LOCAL } > 1
            SyncedFileEntry(
                entryId = cKey,
                primaryName = item.name,
                sizeBytes = item.sizeBytes,
                dateMs = item.dateMs,
                sha256 = item.sha,
                matchMethod = method,
                category = when {
                    hasLoc -> SyncCategory.SAFE_IN_CLOUD
                    hasOtherCloud -> SyncCategory.INTERNAL_DUPLICATE
                    else -> SyncCategory.UNBACKED_UP
                },
                locations = locs,
            )
        }
    }

    /** Mengeksekusi penghapusan cloud langsung, dan mengembalikan daftar item lokal yang perlu dihapus via MediaStore. */
    suspend fun executeCloudAndPrepareLocal(
        ctx: Context,
        settings: SettingsStore,
        entries: List<SyncedFileEntry>,
        target: SafeDeleteTarget,
    ): SafeDeleteExecutionResult = withContext(Dispatchers.IO) {
        var cloudOk = 0
        var cloudFail = 0
        val cloudSeen = HashSet<String>()
        val localPending = LinkedHashMap<Long, MediaItem>()

        if (target == SafeDeleteTarget.CLOUD_ONLY || target == SafeDeleteTarget.ALL_LOCATIONS) {
            entries.forEach { entry ->
                entry.cloudLocations.forEach { loc ->
                    val ci = loc.cloudItem ?: return@forEach
                    val k = "${ci.source.name}:${ci.id}"
                    if (cloudSeen.add(k)) {
                        runCatching { CloudGalleryStore.deleteItem(ctx, settings, ci) }
                            .onSuccess { cloudOk++ }
                            .onFailure { cloudFail++ }
                    }
                }
            }
        }
        if (target == SafeDeleteTarget.LOCAL_ONLY || target == SafeDeleteTarget.ALL_LOCATIONS) {
            entries.forEach { entry ->
                entry.locations.filter { it.source == GallerySource.LOCAL }.forEach { loc ->
                    val li = loc.localItem ?: return@forEach
                    localPending[li.id] = li
                }
            }
        }
        SafeDeleteExecutionResult(
            cloudDeletedCount = cloudOk,
            cloudFailedCount = cloudFail,
            pendingLocalItems = localPending.values.toList(),
        )
    }
}
