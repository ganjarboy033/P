package com.nexoracloud.app.data.index

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MagicResult
import com.nexoracloud.app.data.MagicStatus
import com.nexoracloud.app.data.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class IndexedMediaRecord(
    val itemKey: String,
    val source: GallerySource,
    val remoteId: String,
    val name: String,
    val normalizedName: String,
    val timeHms: String,
    val timeCompact: String,
    val dateLabel: String,
    val folder: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val sha256: String,
    val labelsText: String,
    val aiTags: String,
    val faceNames: String,
    val city: String,
    val district: String,
    val lat: Double?,
    val lng: Double?,
    val isArchive: Boolean,
    val aiIndexed: Boolean,
)

data class FaceClusterRecord(
    val clusterId: String,
    val displayName: String,
    val avatarPath: String,
    val featureVec: FloatArray,
    val sampleCount: Int,
    val itemKeys: List<String> = emptyList(),
)

data class LocationGroupRecord(
    val city: String,
    val district: String,
    val itemCount: Int,
    val itemKeys: List<String>,
)

data class TagGroupRecord(
    val tag: String,
    val itemCount: Int,
    val itemKeys: List<String>,
)

data class IndexStats(
    val totalIndexed: Int = 0,
    val aiIndexedCount: Int = 0,
    val faceClusterCount: Int = 0,
    val locationCount: Int = 0,
    val dbSizeBytes: Long = 0L,
)

/**
 * Mesin indeks SQLite lokal terpadu untuk Nexora Cloud:
 * - Pencarian instan substring & numerik (mis. "1950", "19:50", potongan nama file)
 * - Indeks metadata caption Telegram (-lbl-, -latlng-), tag AI ML Kit (ID/EN), klaster wajah, dan kota GPS
 * - Cache SHA-256 lokal agar pemindaian Cross-Cloud Sync tetap sangat cepat
 */
class NexoraIndexDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION,
) {
    private val appCtx = context.applicationContext
    private val _indexTick = MutableStateFlow(0)
    val indexTick: StateFlow<Int> = _indexTick.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS media_index (
                item_key TEXT PRIMARY KEY,
                source TEXT NOT NULL,
                remote_id TEXT NOT NULL,
                name TEXT NOT NULL,
                normalized_name TEXT NOT NULL,
                time_hms TEXT NOT NULL,
                time_compact TEXT NOT NULL,
                date_label TEXT NOT NULL,
                folder TEXT NOT NULL,
                mime TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                date_ms INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                labels_text TEXT NOT NULL,
                ai_tags TEXT NOT NULL,
                face_names TEXT NOT NULL,
                city TEXT NOT NULL,
                district TEXT NOT NULL,
                lat REAL,
                lng REAL,
                magic_status TEXT NOT NULL,
                magic_label TEXT NOT NULL,
                is_archive INTEGER NOT NULL DEFAULT 0,
                ai_indexed INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_source ON media_index(source)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_sha ON media_index(sha256)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_size ON media_index(size_bytes)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_media_city ON media_index(city)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ai_tags (
                item_key TEXT NOT NULL,
                tag_key TEXT NOT NULL,
                localized_label TEXT NOT NULL,
                confidence REAL NOT NULL,
                PRIMARY KEY(item_key, tag_key)
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS face_clusters (
                cluster_id TEXT PRIMARY KEY,
                display_name TEXT NOT NULL,
                avatar_path TEXT NOT NULL,
                feature_vec TEXT NOT NULL,
                sample_count INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS face_detections (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                item_key TEXT NOT NULL,
                cluster_id TEXT NOT NULL,
                bounds_json TEXT NOT NULL,
                UNIQUE(item_key, cluster_id)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_face_item ON face_detections(item_key)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_face_cluster ON face_detections(cluster_id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS local_sha_cache (
                local_id INTEGER NOT NULL,
                size_bytes INTEGER NOT NULL,
                date_ms INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                PRIMARY KEY(local_id, size_bytes, date_ms)
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < DB_VERSION) {
            onCreate(db)
        }
    }

    private fun bump() {
        _indexTick.update { it + 1 }
    }

    fun upsertLocalItems(items: List<MediaItem>, magicMap: Map<Long, MagicResult> = emptyMap()) {
        if (items.isEmpty()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            items.forEach { m ->
                val key = localItemKey(m.id)
                val magic = magicMap[m.id]
                val existing = readMetaPreserve(db, key)
                val (hms, compact, dateLbl) = formatTimeTokens(m.dateMs)
                val isArch = isArchiveCandidate(m.name, m.mime, magic)
                val cv = ContentValues().apply {
                    put("item_key", key)
                    put("source", GallerySource.LOCAL.name)
                    put("remote_id", m.id.toString())
                    put("name", m.name)
                    put("normalized_name", normalizeForSearch(m.name))
                    put("time_hms", hms)
                    put("time_compact", compact)
                    put("date_label", dateLbl)
                    put("folder", m.bucket)
                    put("mime", m.mime)
                    put("size_bytes", m.size)
                    put("date_ms", m.dateMs)
                    put("sha256", existing.sha256)
                    put("labels_text", existing.labelsText)
                    put("ai_tags", existing.aiTags)
                    put("face_names", existing.faceNames)
                    put("city", existing.city)
                    put("district", existing.district)
                    if (existing.lat != null) put("lat", existing.lat) else putNull("lat")
                    if (existing.lng != null) put("lng", existing.lng) else putNull("lng")
                    put("magic_status", magic?.status?.name ?: existing.magicStatus)
                    put("magic_label", magic?.detectedLabel ?: existing.magicLabel)
                    put("is_archive", if (isArch) 1 else 0)
                    put("ai_indexed", if (existing.aiIndexed) 1 else 0)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("media_index", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    fun upsertCloudItems(source: GallerySource, items: List<CloudMediaItem>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            items.forEach { item ->
                val key = cloudItemKey(source, item.id)
                val existing = readMetaPreserve(db, key)
                val (hms, compact, dateLbl) = formatTimeTokens(item.dateMs)
                val isArch = isArchiveCandidate(item.name, item.mime, item.magic)
                val mergedLabels = mergeDistinctTokens(existing.labelsText, item.labels.joinToString(" "))
                val latVal = item.lat ?: existing.lat
                val lngVal = item.lng ?: existing.lng
                val cv = ContentValues().apply {
                    put("item_key", key)
                    put("source", source.name)
                    put("remote_id", item.id)
                    put("name", item.name)
                    put("normalized_name", normalizeForSearch(item.name))
                    put("time_hms", hms)
                    put("time_compact", compact)
                    put("date_label", dateLbl)
                    put("folder", listOf(item.folder, item.originChatTitle).filter { it.isNotBlank() }.distinct().joinToString(" • "))
                    put("mime", item.mime)
                    put("size_bytes", item.sizeBytes)
                    put("date_ms", item.dateMs)
                    put("sha256", item.sha.ifBlank { existing.sha256 })
                    put("labels_text", mergedLabels)
                    put("ai_tags", existing.aiTags)
                    put("face_names", existing.faceNames)
                    put("city", existing.city)
                    put("district", existing.district)
                    if (latVal != null) put("lat", latVal) else putNull("lat")
                    if (lngVal != null) put("lng", lngVal) else putNull("lng")
                    put("magic_status", item.magic.status.name)
                    put("magic_label", item.magic.detectedLabel)
                    put("is_archive", if (isArch) 1 else 0)
                    put("ai_indexed", if (existing.aiIndexed) 1 else 0)
                    put("updated_at", now)
                }
                db.insertWithOnConflict("media_index", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    fun removeItems(itemKeys: Collection<String>) {
        if (itemKeys.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            itemKeys.forEach { key ->
                db.delete("media_index", "item_key = ?", arrayOf(key))
                db.delete("ai_tags", "item_key = ?", arrayOf(key))
                db.delete("face_detections", "item_key = ?", arrayOf(key))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    fun search(query: String, sourceFilter: GallerySource? = null, limit: Int = 500): List<IndexedMediaRecord> {
        val tokens = query.trim().lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val db = readableDatabase
        val where = StringBuilder("1=1")
        val args = ArrayList<String>()
        if (sourceFilter != null) {
            where.append(" AND source = ?")
            args += sourceFilter.name
        }
        for (tok in tokens) {
            val cleanTok = tok.replace(":", "").replace("-", "")
            where.append(
                """ AND (
                    LOWER(name) LIKE ? OR
                    LOWER(normalized_name) LIKE ? OR
                    LOWER(time_hms) LIKE ? OR
                    LOWER(time_compact) LIKE ? OR
                    LOWER(date_label) LIKE ? OR
                    LOWER(folder) LIKE ? OR
                    LOWER(labels_text) LIKE ? OR
                    LOWER(ai_tags) LIKE ? OR
                    LOWER(face_names) LIKE ? OR
                    LOWER(city) LIKE ? OR
                    LOWER(district) LIKE ? OR
                    LOWER(magic_label) LIKE ?
                )""".trimIndent(),
            )
            val p = "%$tok%"
            val pc = "%$cleanTok%"
            args += p
            args += pc
            args += p
            args += pc
            args += p
            args += p
            args += p
            args += p
            args += p
            args += p
            args += p
            args += p
        }
        val out = ArrayList<IndexedMediaRecord>()
        db.query(
            "media_index",
            null,
            where.toString(),
            args.toTypedArray(),
            null,
            null,
            "date_ms DESC",
            limit.toString(),
        ).use { c ->
            while (c.moveToNext()) {
                out += cursorToRecord(c)
            }
        }
        return out
    }

    fun matchingKeysForQuery(query: String, sourceFilter: GallerySource? = null): Set<String> =
        search(query, sourceFilter, limit = 1500).mapTo(HashSet()) { it.itemKey }

    fun getCachedSha256(localId: Long, sizeBytes: Long, dateMs: Long): String? {
        readableDatabase.query(
            "local_sha_cache",
            arrayOf("sha256"),
            "local_id = ? AND size_bytes = ? AND date_ms = ?",
            arrayOf(localId.toString(), sizeBytes.toString(), dateMs.toString()),
            null,
            null,
            null,
            "1",
        ).use { c ->
            return if (c.moveToFirst()) c.getString(0) else null
        }
    }

    fun saveSha256(localId: Long, sizeBytes: Long, dateMs: Long, sha256: String) {
        if (sha256.isBlank()) return
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("local_id", localId)
            put("size_bytes", sizeBytes)
            put("date_ms", dateMs)
            put("sha256", sha256)
        }
        db.insertWithOnConflict("local_sha_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        val key = localItemKey(localId)
        val upd = ContentValues().apply { put("sha256", sha256) }
        db.update("media_index", upd, "item_key = ?", arrayOf(key))
    }

    fun updateAiEnrichment(
        itemKey: String,
        tags: List<Triple<String, String, Float>>, // (enKey, localizedTerms, confidence)
        city: String,
        district: String,
        lat: Double?,
        lng: Double?,
    ) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            db.delete("ai_tags", "item_key = ?", arrayOf(itemKey))
            val tagTokens = LinkedHashSet<String>()
            tags.forEach { (enKey, locLabel, conf) ->
                val cvTag = ContentValues().apply {
                    put("item_key", itemKey)
                    put("tag_key", enKey)
                    put("localized_label", locLabel)
                    put("confidence", conf)
                }
                db.insertWithOnConflict("ai_tags", null, cvTag, SQLiteDatabase.CONFLICT_REPLACE)
                tagTokens += enKey
                locLabel.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { tagTokens += it }
            }
            val cv = ContentValues().apply {
                put("ai_tags", tagTokens.joinToString(", "))
                if (city.isNotBlank()) put("city", city)
                if (district.isNotBlank()) put("district", district)
                if (lat != null) put("lat", lat)
                if (lng != null) put("lng", lng)
                put("ai_indexed", 1)
                put("updated_at", now)
            }
            db.update("media_index", cv, "item_key = ?", arrayOf(itemKey))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    fun markAiIndexed(itemKey: String) {
        val cv = ContentValues().apply {
            put("ai_indexed", 1)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("media_index", cv, "item_key = ?", arrayOf(itemKey))
    }

    fun isAiIndexed(itemKey: String): Boolean {
        readableDatabase.query(
            "media_index",
            arrayOf("ai_indexed"),
            "item_key = ?",
            arrayOf(itemKey),
            null,
            null,
            null,
            "1",
        ).use { c ->
            return c.moveToFirst() && c.getInt(0) == 1
        }
    }

    fun getRecord(itemKey: String): IndexedMediaRecord? {
        readableDatabase.query(
            "media_index",
            null,
            "item_key = ?",
            arrayOf(itemKey),
            null,
            null,
            null,
            "1",
        ).use { c ->
            return if (c.moveToFirst()) cursorToRecord(c) else null
        }
    }

    fun upsertFaceDetection(
        itemKey: String,
        clusterId: String,
        defaultName: String,
        avatarPath: String,
        featureVec: FloatArray,
        boundsJson: String,
    ) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            val existingCluster = readableDatabase.query(
                "face_clusters",
                arrayOf("display_name", "avatar_path", "sample_count"),
                "cluster_id = ?",
                arrayOf(clusterId),
                null,
                null,
                null,
                "1",
            ).use { c ->
                if (c.moveToFirst()) Triple(c.getString(0), c.getString(1), c.getInt(2)) else null
            }

            val finalName = existingCluster?.first?.takeIf { it.isNotBlank() } ?: defaultName
            val finalAvatar = existingCluster?.second?.takeIf { it.isNotBlank() && File(it).isFile } ?: avatarPath
            val cvCluster = ContentValues().apply {
                put("cluster_id", clusterId)
                put("display_name", finalName)
                put("avatar_path", finalAvatar)
                put("feature_vec", featureVec.joinToString(",") { "%.4f".format(Locale.US, it) })
                put("sample_count", (existingCluster?.third ?: 0) + 1)
                put("updated_at", now)
            }
            db.insertWithOnConflict("face_clusters", null, cvCluster, SQLiteDatabase.CONFLICT_REPLACE)

            val cvDet = ContentValues().apply {
                put("item_key", itemKey)
                put("cluster_id", clusterId)
                put("bounds_json", boundsJson)
            }
            db.insertWithOnConflict("face_detections", null, cvDet, SQLiteDatabase.CONFLICT_IGNORE)

            refreshItemFaceNames(db, itemKey)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    fun renameFaceCluster(clusterId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply {
                put("display_name", clean)
                put("updated_at", System.currentTimeMillis())
            }
            db.update("face_clusters", cv, "cluster_id = ?", arrayOf(clusterId))

            val affectedKeys = ArrayList<String>()
            db.query(
                "face_detections",
                arrayOf("item_key"),
                "cluster_id = ?",
                arrayOf(clusterId),
                null,
                null,
                null,
            ).use { c ->
                while (c.moveToNext()) affectedKeys += c.getString(0)
            }
            affectedKeys.distinct().forEach { refreshItemFaceNames(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bump()
    }

    private fun refreshItemFaceNames(db: SQLiteDatabase, itemKey: String) {
        val names = ArrayList<String>()
        db.rawQuery(
            """
            SELECT DISTINCT fc.display_name
            FROM face_detections fd
            JOIN face_clusters fc ON fd.cluster_id = fc.cluster_id
            WHERE fd.item_key = ?
            """.trimIndent(),
            arrayOf(itemKey),
        ).use { c ->
            while (c.moveToNext()) {
                val n = c.getString(0)
                if (n.isNotBlank()) names += n
            }
        }
        val cv = ContentValues().apply { put("face_names", names.joinToString(", ")) }
        db.update("media_index", cv, "item_key = ?", arrayOf(itemKey))
    }

    fun getFaceClusters(): List<FaceClusterRecord> {
        val db = readableDatabase
        val keysByCluster = HashMap<String, MutableList<String>>()
        db.query("face_detections", arrayOf("cluster_id", "item_key"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                keysByCluster.getOrPut(c.getString(0)) { ArrayList() }.add(c.getString(1))
            }
        }
        val out = ArrayList<FaceClusterRecord>()
        db.query("face_clusters", null, null, null, null, null, "sample_count DESC, updated_at DESC").use { c ->
            while (c.moveToNext()) {
                val cid = c.getString(c.getColumnIndexOrThrow("cluster_id"))
                val name = c.getString(c.getColumnIndexOrThrow("display_name"))
                val avatar = c.getString(c.getColumnIndexOrThrow("avatar_path"))
                val vecStr = c.getString(c.getColumnIndexOrThrow("feature_vec"))
                val count = c.getInt(c.getColumnIndexOrThrow("sample_count"))
                val vec = vecStr.split(',').mapNotNull { it.toFloatOrNull() }.toFloatArray()
                val itemKeys = keysByCluster[cid].orEmpty().distinct()
                out += FaceClusterRecord(
                    clusterId = cid,
                    displayName = name,
                    avatarPath = avatar,
                    featureVec = vec,
                    sampleCount = maxOf(count, itemKeys.size),
                    itemKeys = itemKeys,
                )
            }
        }
        return out
    }

    fun getLocationsSummary(): List<LocationGroupRecord> {
        val db = readableDatabase
        val grouped = LinkedHashMap<String, Pair<String, MutableList<String>>>()
        db.query(
            "media_index",
            arrayOf("item_key", "city", "district"),
            "city != ''",
            null,
            null,
            null,
            "date_ms DESC",
        ).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0)
                val city = c.getString(1)
                val dist = c.getString(2)
                val entry = grouped.getOrPut(city) { dist to ArrayList() }
                entry.second.add(key)
            }
        }
        return grouped.entries
            .map { (city, pair) -> LocationGroupRecord(city, pair.first, pair.second.size, pair.second) }
            .sortedByDescending { it.itemCount }
    }

    fun getTagsSummary(limit: Int = 32): List<TagGroupRecord> {
        val db = readableDatabase
        val map = LinkedHashMap<String, MutableList<String>>()
        db.query("ai_tags", arrayOf("localized_label", "item_key"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                val primary = c.getString(0).substringBefore(',').trim()
                val key = c.getString(1)
                if (primary.isNotBlank()) {
                    map.getOrPut(primary) { ArrayList() }.add(key)
                }
            }
        }
        return map.entries
            .map { (tag, keys) -> val d = keys.distinct(); TagGroupRecord(tag, d.size, d) }
            .sortedByDescending { it.itemCount }
            .take(limit)
    }

    fun getItemsWithCoordinatesPendingGeocode(limit: Int = 50): List<IndexedMediaRecord> {
        val out = ArrayList<IndexedMediaRecord>()
        readableDatabase.query(
            "media_index",
            null,
            "lat IS NOT NULL AND lng IS NOT NULL AND city = ''",
            null,
            null,
            null,
            "date_ms DESC",
            limit.toString(),
        ).use { c ->
            while (c.moveToNext()) out += cursorToRecord(c)
        }
        return out
    }

    fun stats(): IndexStats {
        val db = readableDatabase
        fun countQuery(sql: String): Int = db.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val dbFile = appCtx.getDatabasePath(DB_NAME)
        return IndexStats(
            totalIndexed = countQuery("SELECT COUNT(*) FROM media_index"),
            aiIndexedCount = countQuery("SELECT COUNT(*) FROM media_index WHERE ai_indexed = 1"),
            faceClusterCount = countQuery("SELECT COUNT(*) FROM face_clusters"),
            locationCount = countQuery("SELECT COUNT(DISTINCT city) FROM media_index WHERE city != ''"),
            dbSizeBytes = if (dbFile.isFile) dbFile.length() else 0L,
        )
    }

    fun clearAiIndex() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("ai_tags", null, null)
            db.delete("face_detections", null, null)
            db.delete("face_clusters", null, null)
            val cv = ContentValues().apply {
                put("ai_tags", "")
                put("face_names", "")
                put("city", "")
                put("district", "")
                put("ai_indexed", 0)
            }
            db.update("media_index", cv, null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        File(appCtx.filesDir, "smart_faces").deleteRecursively()
        bump()
    }

    private data class PreservedMeta(
        val sha256: String = "",
        val labelsText: String = "",
        val aiTags: String = "",
        val faceNames: String = "",
        val city: String = "",
        val district: String = "",
        val lat: Double? = null,
        val lng: Double? = null,
        val magicStatus: String = MagicStatus.PENDING.name,
        val magicLabel: String = "",
        val aiIndexed: Boolean = false,
    )

    private fun readMetaPreserve(db: SQLiteDatabase, key: String): PreservedMeta {
        db.query(
            "media_index",
            arrayOf("sha256", "labels_text", "ai_tags", "face_names", "city", "district", "lat", "lng", "magic_status", "magic_label", "ai_indexed"),
            "item_key = ?",
            arrayOf(key),
            null,
            null,
            null,
            "1",
        ).use { c ->
            if (!c.moveToFirst()) return PreservedMeta()
            return PreservedMeta(
                sha256 = c.getString(0),
                labelsText = c.getString(1),
                aiTags = c.getString(2),
                faceNames = c.getString(3),
                city = c.getString(4),
                district = c.getString(5),
                lat = if (c.isNull(6)) null else c.getDouble(6),
                lng = if (c.isNull(7)) null else c.getDouble(7),
                magicStatus = c.getString(8),
                magicLabel = c.getString(9),
                aiIndexed = c.getInt(10) == 1,
            )
        }
    }

    private fun cursorToRecord(c: android.database.Cursor): IndexedMediaRecord {
        val srcName = c.getString(c.getColumnIndexOrThrow("source"))
        val src = runCatching { GallerySource.valueOf(srcName) }.getOrDefault(GallerySource.LOCAL)
        val iLat = c.getColumnIndexOrThrow("lat")
        val iLng = c.getColumnIndexOrThrow("lng")
        return IndexedMediaRecord(
            itemKey = c.getString(c.getColumnIndexOrThrow("item_key")),
            source = src,
            remoteId = c.getString(c.getColumnIndexOrThrow("remote_id")),
            name = c.getString(c.getColumnIndexOrThrow("name")),
            normalizedName = c.getString(c.getColumnIndexOrThrow("normalized_name")),
            timeHms = c.getString(c.getColumnIndexOrThrow("time_hms")),
            timeCompact = c.getString(c.getColumnIndexOrThrow("time_compact")),
            dateLabel = c.getString(c.getColumnIndexOrThrow("date_label")),
            folder = c.getString(c.getColumnIndexOrThrow("folder")),
            mime = c.getString(c.getColumnIndexOrThrow("mime")),
            sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes")),
            dateMs = c.getLong(c.getColumnIndexOrThrow("date_ms")),
            sha256 = c.getString(c.getColumnIndexOrThrow("sha256")),
            labelsText = c.getString(c.getColumnIndexOrThrow("labels_text")),
            aiTags = c.getString(c.getColumnIndexOrThrow("ai_tags")),
            faceNames = c.getString(c.getColumnIndexOrThrow("face_names")),
            city = c.getString(c.getColumnIndexOrThrow("city")),
            district = c.getString(c.getColumnIndexOrThrow("district")),
            lat = if (c.isNull(iLat)) null else c.getDouble(iLat),
            lng = if (c.isNull(iLng)) null else c.getDouble(iLng),
            isArchive = c.getInt(c.getColumnIndexOrThrow("is_archive")) == 1,
            aiIndexed = c.getInt(c.getColumnIndexOrThrow("ai_indexed")) == 1,
        )
    }

    companion object {
        private const val DB_NAME = "nexora_unified_index.db"
        private const val DB_VERSION = 1

        private val fmtHms = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
        private val fmtCompact = DateTimeFormatter.ofPattern("HHmmss HHmm", Locale.US)
        private val fmtDate = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

        fun localItemKey(id: Long): String = "LOCAL:$id"
        fun cloudItemKey(source: GallerySource, id: String): String = "${source.name}:$id"

        fun normalizeForSearch(raw: String): String {
            val base = raw.lowercase(Locale.ROOT)
            val stripped = base.replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
            val compact = base.replace(Regex("[^a-z0-9]"), "")
            return "$base $stripped $compact"
        }

        fun formatTimeTokens(dateMs: Long): Triple<String, String, String> {
            if (dateMs <= 0L) return Triple("", "", "")
            val zdt = Instant.ofEpochMilli(dateMs).atZone(ZoneId.systemDefault())
            return Triple(
                zdt.toLocalTime().format(fmtHms),
                zdt.toLocalTime().format(fmtCompact),
                zdt.toLocalDate().format(fmtDate),
            )
        }

        private fun mergeDistinctTokens(a: String, b: String): String {
            val parts = (a.split(',', ' ') + b.split(',', ' '))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            return parts.joinToString(", ")
        }

        private fun isArchiveCandidate(name: String, mime: String, magic: MagicResult?): Boolean {
            if (magic?.status == MagicStatus.DISGUISED_FILE || magic?.status == MagicStatus.VERIFIED_DOCUMENT) {
                val lbl = magic.detectedLabel.uppercase(Locale.ROOT)
                if ("ZIP" in lbl || "RAR" in lbl || "7Z" in lbl || "GZIP" in lbl || "ARSIP" in lbl) return true
            }
            val lower = name.lowercase(Locale.ROOT)
            return lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") ||
                lower.contains(".zip.") || lower.contains(".7z.") || lower.contains(".rar.") ||
                mime.contains("zip", true) || mime.contains("rar", true) || mime.contains("7z", true)
        }
    }
}
