package com.nexoracloud.app.data.vault

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.ui.graphics.vector.ImageVector
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.cloud.DriveApi
import com.nexoracloud.app.data.cloud.DropboxApi
import com.nexoracloud.app.data.cloud.DropboxAuthManager
import com.nexoracloud.app.data.cloud.FtpConfig
import com.nexoracloud.app.data.cloud.GitHubApi
import com.nexoracloud.app.data.cloud.NexoraNetBridge
import com.nexoracloud.app.data.cloud.S3Api
import com.nexoracloud.app.data.cloud.S3Config
import com.nexoracloud.app.data.cloud.WebDavApi
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class SafePartition(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val source: GallerySource? = null,
) {
    LOCAL("local", "Lokal", Icons.Rounded.PhoneAndroid, GallerySource.LOCAL),
    GOOGLE_DRIVE("gdrive", "Google Drive", Icons.Rounded.Workspaces, GallerySource.GOOGLE_DRIVE),
    GITHUB("github", "GitHub", Icons.Rounded.Code, GallerySource.GITHUB),
    TELEGRAM("telegram", "Telegram", Icons.AutoMirrored.Rounded.Send, GallerySource.TELEGRAM),
    WEBDAV("webdav", "WebDAV", Icons.Rounded.Language, GallerySource.WEBDAV),
    FTP_SFTP("ftp", "FTP / SFTP", Icons.Rounded.Dns, GallerySource.FTP_SFTP),
    S3("s3", "S3 / R2", Icons.Rounded.Storage, GallerySource.S3),
    DROPBOX("dropbox", "Dropbox", Icons.Rounded.Inventory2, GallerySource.DROPBOX),
    OTHER("other", "Lainnya", Icons.Rounded.Storage, null),
}

data class SafeEntry(
    val id: String,
    val partition: SafePartition,
    val remoteId: String,
    val name: String,
    val folder: String,
    val mime: String,
    val sizeBytes: Long,
    val dateMs: Long,
    val addedAt: Long,
    val isVideo: Boolean,
    val thumbUrl: String = "",
    val sha: String = "",
    val chatId: Long = 0L,
    val messageId: Long = 0L,
    val fileId: Int = 0,
    val originChatTitle: String = "",
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val localEncryptedFile: String = "",
    val localFormat: PortableFormat = PortableFormat.NXENC_XOR,
    val localMediaStoreId: Long = 0L,
) {
    fun toCloudMediaItem(): CloudMediaItem = CloudMediaItem(
        source = partition.source ?: GallerySource.LOCAL,
        id = remoteId.ifBlank { id },
        name = name,
        folder = folder,
        mime = mime,
        sizeBytes = sizeBytes,
        dateMs = dateMs,
        isVideo = isVideo,
        isVault = true,
        thumbUrl = thumbUrl,
        sha = sha,
        messageId = messageId,
        fileId = fileId,
        chatId = chatId,
        durationMs = durationMs,
        width = width,
        height = height,
        originChatTitle = originChatTitle,
    )
}

/**
 * Arsitektur Multi-Partisi Aman ("Safe Registry"):
 * - Lokal: berkas dipindah ke `filesDir/safe_local/` dalam format portabel (.nxenc XOR-1024 atau ZIP Store berpassword).
 * - Cloud (Drive, GitHub, Telegram, WebDAV, FTP/SFTP, S3/R2, Dropbox, Lainnya): TIDAK mengunduh atau mengunggah ulang file di server;
 *   cukup mencatat ID & metadata berkas di indeks lokal terenkripsi (`safe_registry.enc`) lalu menyembunyikan ID tersebut
 *   dari seluruh tab galeri utama (Foto, Video, Album, Cari) sehingga eksklusif hanya tampil di halaman Aman.
 */
class SafeRegistryStore(context: Context) {
    private val ctx = context.applicationContext
    private val sp = ctx.getSharedPreferences("nexora_safe_security", Context.MODE_PRIVATE)
    private val rootDir = File(ctx.filesDir, "safe_local").also { it.mkdirs() }
    private val registryFile = File(ctx.filesDir, "safe_registry.enc")

    private val _entries = MutableStateFlow(loadRegistry())
    val entries: StateFlow<List<SafeEntry>> = _entries.asStateFlow()

    // PIN terbuka di memori sesi aktif (null saat terkunci)
    private var unlockedMasterPin: String? = null
    private val unlockedPartitionPins = HashMap<SafePartition, String>()
    private val _unlockedPartitions = MutableStateFlow<Set<SafePartition>>(emptySet())
    val unlockedPartitions: StateFlow<Set<SafePartition>> = _unlockedPartitions.asStateFlow()

    companion object {
        private const val KS_ALIAS = "nexora_safe_registry_key"
        private const val KEY_PER_PARTITION = "use_per_partition_pin"
        private const val KEY_BIOMETRIC = "biometric_unlock"
        private const val KEY_PORTABLE_FORMAT = "portable_format"
        private const val KEY_MASTER_HASH = "pin_master_hash"
        private const val KEY_MASTER_SALT = "pin_master_salt"
    }

    var usePerPartitionPin: Boolean
        get() = sp.getBoolean(KEY_PER_PARTITION, false)
        set(value) { sp.edit().putBoolean(KEY_PER_PARTITION, value).apply() }

    var biometricUnlockEnabled: Boolean
        get() = sp.getBoolean(KEY_BIOMETRIC, true)
        set(value) { sp.edit().putBoolean(KEY_BIOMETRIC, value).apply() }

    var portableFormat: PortableFormat
        get() = runCatching { PortableFormat.valueOf(sp.getString(KEY_PORTABLE_FORMAT, PortableFormat.NXENC_XOR.name)!!) }
            .getOrDefault(PortableFormat.NXENC_XOR)
        set(value) { sp.edit().putString(KEY_PORTABLE_FORMAT, value.name).apply() }

    private fun hashKey(partition: SafePartition?) = if (!usePerPartitionPin || partition == null) KEY_MASTER_HASH else "pin_${partition.id}_hash"
    private fun saltKey(partition: SafePartition?) = if (!usePerPartitionPin || partition == null) KEY_MASTER_SALT else "pin_${partition.id}_salt"

    fun hasPinConfigured(partition: SafePartition): Boolean {
        if (!sp.getString(hashKey(partition), null).isNullOrBlank()) return true
        // Jika mode per-partisi aktif tapi partisi belum punya sandi khusus, fallback cek master jika ada
        return !sp.getString(KEY_MASTER_HASH, null).isNullOrBlank()
    }

    fun hasMasterPinConfigured(): Boolean = !sp.getString(KEY_MASTER_HASH, null).isNullOrBlank()

    private fun pbkdf2(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 10_000, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    fun setPin(partition: SafePartition?, pin: String) {
        require(pin.length >= 4) { "PIN/sandi minimal 4 karakter." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(pin, salt)
        sp.edit()
            .putString(hashKey(partition), hash)
            .putString(saltKey(partition), Base64.encodeToString(salt, Base64.NO_WRAP))
            .apply()
        if (!usePerPartitionPin || partition == null) {
            unlockedMasterPin = pin
            _unlockedPartitions.value = SafePartition.entries.toSet()
        } else {
            unlockedPartitionPins[partition] = pin
            _unlockedPartitions.value = _unlockedPartitions.value + partition
        }
        DebugLogger.safe("OK", "Sandi Aman diperbarui (${if (!usePerPartitionPin || partition == null) "Master" else partition.title})")
    }

    fun verifyAndUnlock(partition: SafePartition, pin: String): Boolean {
        val hKey = hashKey(partition)
        val sKey = saltKey(partition)
        val storedHash = sp.getString(hKey, null) ?: sp.getString(KEY_MASTER_HASH, null)
        val storedSalt = sp.getString(sKey, null) ?: sp.getString(KEY_MASTER_SALT, null)
        if (storedHash.isNullOrBlank() || storedSalt.isNullOrBlank()) return false
        val ok = pbkdf2(pin, Base64.decode(storedSalt, Base64.NO_WRAP)) == storedHash
        if (ok) {
            if (!usePerPartitionPin) {
                unlockedMasterPin = pin
                _unlockedPartitions.value = SafePartition.entries.toSet()
            } else {
                unlockedPartitionPins[partition] = pin
                _unlockedPartitions.value = _unlockedPartitions.value + partition
            }
            DebugLogger.safe("OK", "Partisi Aman terbuka: ${partition.title}")
        } else {
            DebugLogger.safe("WARN", "Verifikasi PIN Aman gagal untuk ${partition.title}")
        }
        return ok
    }

    fun unlockWithBiometric(partition: SafePartition) {
        if (!usePerPartitionPin) {
            _unlockedPartitions.value = SafePartition.entries.toSet()
        } else {
            _unlockedPartitions.value = _unlockedPartitions.value + partition
        }
        DebugLogger.safe("OK", "Partisi Aman dibuka via Biometrik (${partition.title})")
    }

    fun isUnlocked(partition: SafePartition): Boolean = partition in _unlockedPartitions.value

    fun activePinFor(partition: SafePartition): String =
        unlockedPartitionPins[partition] ?: unlockedMasterPin ?: "nexora-safe"

    fun lock(partition: SafePartition? = null) {
        if (partition == null || !usePerPartitionPin) {
            unlockedMasterPin = null
            unlockedPartitionPins.clear()
            _unlockedPartitions.value = emptySet()
        } else {
            unlockedPartitionPins.remove(partition)
            _unlockedPartitions.value = _unlockedPartitions.value - partition
        }
        File(ctx.cacheDir, "safe_tmp").deleteRecursively()
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KS_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private fun loadRegistry(): List<SafeEntry> {
        if (!registryFile.isFile || registryFile.length() <= 12L) return emptyList()
        return runCatching {
            val raw = registryFile.readBytes()
            val iv = raw.copyOfRange(0, 12)
            val ct = raw.copyOfRange(12, raw.size)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
            }
            val json = String(c.doFinal(ct), Charsets.UTF_8)
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val part = runCatching { SafePartition.valueOf(o.optString("p", "LOCAL")) }.getOrDefault(SafePartition.LOCAL)
                val fmt = runCatching { PortableFormat.valueOf(o.optString("lf", PortableFormat.NXENC_XOR.name)) }.getOrDefault(PortableFormat.NXENC_XOR)
                SafeEntry(
                    id = o.optString("id"),
                    partition = part,
                    remoteId = o.optString("rid"),
                    name = o.optString("n"),
                    folder = o.optString("f"),
                    mime = o.optString("m"),
                    sizeBytes = o.optLong("sz"),
                    dateMs = o.optLong("dt"),
                    addedAt = o.optLong("at"),
                    isVideo = o.optBoolean("v"),
                    thumbUrl = o.optString("tu"),
                    sha = o.optString("sha"),
                    chatId = o.optLong("cid"),
                    messageId = o.optLong("mid"),
                    fileId = o.optInt("fid"),
                    originChatTitle = o.optString("oct"),
                    durationMs = o.optLong("dur"),
                    width = o.optInt("w"),
                    height = o.optInt("h"),
                    localEncryptedFile = o.optString("lef"),
                    localFormat = fmt,
                    localMediaStoreId = o.optLong("lmid"),
                )
            }
        }.getOrElse {
            DebugLogger.safe("WARN", "Gagal membaca Safe Registry terenkripsi: ${it.message}")
            emptyList()
        }
    }

    @Synchronized
    private fun saveRegistry(list: List<SafeEntry>) {
        _entries.value = list
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("p", e.partition.name)
                    .put("rid", e.remoteId)
                    .put("n", e.name)
                    .put("f", e.folder)
                    .put("m", e.mime)
                    .put("sz", e.sizeBytes)
                    .put("dt", e.dateMs)
                    .put("at", e.addedAt)
                    .put("v", e.isVideo)
                    .put("tu", e.thumbUrl)
                    .put("sha", e.sha)
                    .put("cid", e.chatId)
                    .put("mid", e.messageId)
                    .put("fid", e.fileId)
                    .put("oct", e.originChatTitle)
                    .put("dur", e.durationMs)
                    .put("w", e.width)
                    .put("h", e.height)
                    .put("lef", e.localEncryptedFile)
                    .put("lf", e.localFormat.name)
                    .put("lmid", e.localMediaStoreId),
            )
        }
        val plain = arr.toString().toByteArray(Charsets.UTF_8)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, keystoreKey()) }
        val ct = c.doFinal(plain)
        val tmp = File(ctx.filesDir, "safe_registry.enc.tmp")
        tmp.outputStream().use { out ->
            out.write(c.iv)
            out.write(ct)
        }
        if (!tmp.renameTo(registryFile)) {
            tmp.copyTo(registryFile, overwrite = true)
            tmp.delete()
        }
    }

    // --- Kueri isolasi cepat untuk galeri utama ---

    fun entriesFor(partition: SafePartition): List<SafeEntry> = _entries.value.filter { it.partition == partition }

    fun hiddenLocalIds(): Set<Long> =
        _entries.value.asSequence().filter { it.partition == SafePartition.LOCAL && it.localMediaStoreId > 0L }.map { it.localMediaStoreId }.toSet()

    fun hiddenCloudIds(source: GallerySource): Set<String> {
        val part = when (source) {
            GallerySource.GOOGLE_DRIVE -> SafePartition.GOOGLE_DRIVE
            GallerySource.GITHUB -> SafePartition.GITHUB
            GallerySource.TELEGRAM -> SafePartition.TELEGRAM
            GallerySource.WEBDAV -> SafePartition.WEBDAV
            GallerySource.FTP_SFTP -> SafePartition.FTP_SFTP
            GallerySource.S3 -> SafePartition.S3
            GallerySource.DROPBOX -> SafePartition.DROPBOX
            GallerySource.LOCAL -> return emptySet()
        }
        return _entries.value.asSequence().filter { it.partition == part }.flatMap { e ->
            sequenceOf(e.remoteId, if (e.chatId != 0L && e.messageId != 0L) "${e.chatId}:${e.messageId}" else "")
        }.filter { it.isNotBlank() }.toSet()
    }

    // --- Proteksi Cloud (Zero-Download / Safe Registry) ---

    fun protectCloudItems(items: List<CloudMediaItem>): Int {
        if (items.isEmpty()) return 0
        val current = _entries.value.toMutableList()
        val existingKeys = current.map { "${it.partition.id}:${it.remoteId}" }.toHashSet()
        var added = 0
        val now = System.currentTimeMillis()
        for (item in items) {
            val part = when (item.source) {
                GallerySource.GOOGLE_DRIVE -> SafePartition.GOOGLE_DRIVE
                GallerySource.GITHUB -> SafePartition.GITHUB
                GallerySource.TELEGRAM -> SafePartition.TELEGRAM
                GallerySource.WEBDAV -> SafePartition.WEBDAV
                GallerySource.FTP_SFTP -> SafePartition.FTP_SFTP
                GallerySource.S3 -> SafePartition.S3
                GallerySource.DROPBOX -> SafePartition.DROPBOX
                GallerySource.LOCAL -> SafePartition.OTHER
            }
            val key = "${part.id}:${item.id}"
            if (key in existingKeys) continue
            existingKeys += key
            current.add(
                0,
                SafeEntry(
                    id = UUID.randomUUID().toString(),
                    partition = part,
                    remoteId = item.id,
                    name = item.name,
                    folder = item.folder,
                    mime = item.mime,
                    sizeBytes = item.sizeBytes,
                    dateMs = item.dateMs,
                    addedAt = now,
                    isVideo = item.isVideo,
                    thumbUrl = item.thumbUrl,
                    sha = item.sha,
                    chatId = item.chatId,
                    messageId = item.messageId,
                    fileId = item.fileId,
                    originChatTitle = item.originChatTitle,
                    durationMs = item.durationMs,
                    width = item.width,
                    height = item.height,
                ),
            )
            added++
        }
        if (added > 0) {
            saveRegistry(current)
            DebugLogger.safe("OK", "$added item cloud disembunyikan ke Safe Registry")
        }
        return added
    }

    /** Mengeluarkan item cloud dari Aman cukup menghapusnya dari Safe Registry agar tampil normal kembali. */
    fun restoreCloudEntries(entryIds: Set<String>): Int {
        val before = _entries.value.size
        val next = _entries.value.filterNot { it.id in entryIds && it.partition != SafePartition.LOCAL }
        val removed = before - next.size
        if (removed > 0) {
            saveRegistry(next)
            DebugLogger.safe("OK", "$removed item cloud dikembalikan dari Aman ke galeri utama")
        }
        return removed
    }

    // --- Proteksi Lokal (XOR-1024 .nxenc atau Store ZIP) ---

    suspend fun protectLocalMedia(item: MediaItem, format: PortableFormat = portableFormat): SafeEntry = withContext(Dispatchers.IO) {
        val pin = activePinFor(SafePartition.LOCAL)
        val entryId = UUID.randomUUID().toString()
        val encFile = File(rootDir, "$entryId.${format.ext}")
        val tmp = File(rootDir, "$entryId.stage")
        try {
            if (format == PortableFormat.NXENC_XOR) {
                ctx.contentResolver.openInputStream(item.uri)?.use { inp ->
                    encFile.outputStream().use { out -> PortableCryptoEngine.encryptXor1024(inp, out, pin) }
                } ?: throw IOException("Tidak dapat membaca media lokal")
            } else {
                ctx.contentResolver.openInputStream(item.uri)?.use { inp ->
                    tmp.outputStream().use { out -> inp.copyTo(out) }
                } ?: throw IOException("Tidak dapat membaca media lokal")
                PortableCryptoEngine.encryptStoreZip(tmp, item.name, encFile, pin)
            }
        } finally {
            tmp.delete()
        }
        val entry = SafeEntry(
            id = entryId,
            partition = SafePartition.LOCAL,
            remoteId = item.uri.toString(),
            name = item.name,
            folder = item.bucket,
            mime = item.mime.ifEmpty { mimeFromName(item.name) },
            sizeBytes = item.size,
            dateMs = item.dateMs,
            addedAt = System.currentTimeMillis(),
            isVideo = item.isVideo,
            durationMs = item.durationMs,
            width = item.width,
            height = item.height,
            localEncryptedFile = encFile.absolutePath,
            localFormat = format,
            localMediaStoreId = item.id,
        )
        saveRegistry(listOf(entry) + _entries.value)
        DebugLogger.safe("OK", "Media lokal dipindah ke Aman (${format.ext}): ${item.name}")
        entry
    }

    suspend fun protectLocalUri(uri: Uri, name: String, mime: String, size: Long, format: PortableFormat = portableFormat): SafeEntry =
        withContext(Dispatchers.IO) {
            val pin = activePinFor(SafePartition.LOCAL)
            val entryId = UUID.randomUUID().toString()
            val encFile = File(rootDir, "$entryId.${format.ext}")
            val tmp = File(rootDir, "$entryId.stage")
            try {
                if (format == PortableFormat.NXENC_XOR) {
                    ctx.contentResolver.openInputStream(uri)?.use { inp ->
                        encFile.outputStream().use { out -> PortableCryptoEngine.encryptXor1024(inp, out, pin) }
                    } ?: throw IOException("Tidak dapat membuka berkas")
                } else {
                    ctx.contentResolver.openInputStream(uri)?.use { inp ->
                        tmp.outputStream().use { out -> inp.copyTo(out) }
                    } ?: throw IOException("Tidak dapat membuka berkas")
                    PortableCryptoEngine.encryptStoreZip(tmp, name, encFile, pin)
                }
            } finally {
                tmp.delete()
            }
            val safeMime = mime.ifEmpty { mimeFromName(name) }
            val entry = SafeEntry(
                id = entryId,
                partition = SafePartition.LOCAL,
                remoteId = uri.toString(),
                name = name,
                folder = "Impor Lokal",
                mime = safeMime,
                sizeBytes = size,
                dateMs = System.currentTimeMillis(),
                addedAt = System.currentTimeMillis(),
                isVideo = safeMime.startsWith("video/"),
                localEncryptedFile = encFile.absolutePath,
                localFormat = format,
            )
            saveRegistry(listOf(entry) + _entries.value)
            DebugLogger.safe("OK", "Berkas dienkripsi ke Aman Lokal (${format.ext}): $name")
            entry
        }

    suspend fun decryptLocalToTemp(entry: SafeEntry): File = withContext(Dispatchers.IO) {
        val enc = File(entry.localEncryptedFile)
        if (!enc.isFile) throw IOException("Berkas terenkripsi lokal tidak ditemukan")
        val tmpDir = File(ctx.cacheDir, "safe_tmp").also { it.mkdirs() }
        val out = File(tmpDir, "${entry.id}_${entry.name}")
        if (out.isFile && out.length() > 0L) return@withContext out
        val pin = activePinFor(entry.partition)
        PortableCryptoEngine.decryptAuto(enc, out, pin)
        out
    }

    suspend fun localThumbnail(entry: SafeEntry, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val dec = decryptLocalToTemp(entry)
            if (entry.isVideo) {
                val r = MediaMetadataRetriever()
                try { r.setDataSource(dec.absolutePath); r.getFrameAtTime(0) } finally { r.release() }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(dec.absolutePath, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
                BitmapFactory.decodeFile(dec.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()
    }

    suspend fun restoreLocalEntry(entry: SafeEntry): String = withContext(Dispatchers.IO) {
        val dec = decryptLocalToTemp(entry)
        val mime = entry.mime.ifEmpty { mimeFromName(entry.name) }
        val isImg = mime.startsWith("image/")
        val isVid = mime.startsWith("video/")
        if (Build.VERSION.SDK_INT < 29) throw IOException("Pemulihan ke galeri butuh Android 10+")
        val (collection, rel) = when {
            isVid -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Nexora"
            isImg -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/Nexora"
            else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/Nexora"
        }
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, entry.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
        }
        val uri = ctx.contentResolver.insert(collection, cv) ?: throw IOException("Gagal menulis media ke galeri")
        dec.inputStream().use { inp ->
            (ctx.contentResolver.openOutputStream(uri) ?: throw IOException("Gagal membuka output MediaStore")).use { out ->
                inp.copyTo(out)
            }
        }
        File(entry.localEncryptedFile).delete()
        saveRegistry(_entries.value.filterNot { it.id == entry.id })
        DebugLogger.safe("OK", "Media lokal dipulihkan ke $rel: ${entry.name}")
        uri.toString()
    }

    suspend fun deleteEntries(entries: List<SafeEntry>, settings: SettingsStore): Int = withContext(Dispatchers.IO) {
        val ids = entries.map { it.id }.toSet()
        var deleted = 0
        for (e in entries) {
            runCatching {
                when (e.partition) {
                    SafePartition.LOCAL, SafePartition.OTHER -> {
                        if (e.localEncryptedFile.isNotBlank()) File(e.localEncryptedFile).delete()
                    }
                    SafePartition.GOOGLE_DRIVE -> {
                        val tok = settings.str("gdrive_token")
                        if (tok.isNotBlank()) DriveApi.delete(tok, e.remoteId)
                    }
                    SafePartition.GITHUB -> {
                        val tok = settings.str("gh_token")
                        val repo = settings.str("gh_repo")
                        val br = settings.str("gh_branch", "main").ifEmpty { "main" }
                        if (tok.isNotBlank() && repo.contains('/')) GitHubApi.delete(repo, br, tok, e.remoteId, e.sha)
                    }
                    SafePartition.TELEGRAM -> {
                        if (e.chatId != 0L && e.messageId != 0L) Graph.td.deleteMessages(e.chatId, listOf(e.messageId))
                    }
                    SafePartition.WEBDAV -> {
                        WebDavApi.delete(
                            settings.str("webdav_url"),
                            settings.str("webdav_user"),
                            settings.str("webdav_pass"),
                            e.remoteId,
                        )
                    }
                    SafePartition.FTP_SFTP -> {
                        NexoraNetBridge.delete(FtpConfig.fromSettings(settings), e.remoteId)
                    }
                    SafePartition.S3 -> {
                        S3Api.delete(S3Config.fromSettings(settings), e.remoteId)
                    }
                    SafePartition.DROPBOX -> {
                        DropboxAuthManager.withFreshToken(settings) { tok ->
                            DropboxApi.delete(tok, e.remoteId)
                        }
                    }
                }
                deleted++
            }.onFailure {
                DebugLogger.safe("WARN", "Gagal hapus item Aman ${e.name}: ${it.message}")
            }
        }
        saveRegistry(_entries.value.filterNot { it.id in ids })
        DebugLogger.safe("INFO", "$deleted item dihapus dari brankas Aman")
        deleted
    }

    fun exportConfigJson(): JSONObject {
        val arr = JSONArray()
        _entries.value.forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("partition", e.partition.name)
                    .put("remoteId", e.remoteId)
                    .put("name", e.name)
                    .put("folder", e.folder)
                    .put("mime", e.mime)
                    .put("sizeBytes", e.sizeBytes)
                    .put("dateMs", e.dateMs)
                    .put("addedAt", e.addedAt)
                    .put("isVideo", e.isVideo)
                    .put("thumbUrl", e.thumbUrl)
                    .put("sha", e.sha)
                    .put("chatId", e.chatId)
                    .put("messageId", e.messageId)
                    .put("fileId", e.fileId)
                    .put("originChatTitle", e.originChatTitle),
            )
        }
        return JSONObject()
            .put("usePerPartitionPin", usePerPartitionPin)
            .put("biometricUnlockEnabled", biometricUnlockEnabled)
            .put("portableFormat", portableFormat.name)
            .put("registryCount", _entries.value.size)
            .put("registry", arr)
    }

    fun importConfigJson(obj: JSONObject) {
        if (obj.has("usePerPartitionPin")) usePerPartitionPin = obj.optBoolean("usePerPartitionPin", false)
        if (obj.has("biometricUnlockEnabled")) biometricUnlockEnabled = obj.optBoolean("biometricUnlockEnabled", true)
        runCatching {
            if (obj.has("portableFormat")) portableFormat = PortableFormat.valueOf(obj.optString("portableFormat"))
        }
        val arr = obj.optJSONArray("registry") ?: return
        val existingIds = _entries.value.map { "${it.partition.id}:${it.remoteId}" }.toHashSet()
        val merged = _entries.value.toMutableList()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val part = runCatching { SafePartition.valueOf(o.optString("partition")) }.getOrNull() ?: continue
            if (part == SafePartition.LOCAL) continue // berkas lokal tidak ada di file JSON
            val rid = o.optString("remoteId")
            val key = "${part.id}:$rid"
            if (key in existingIds) continue
            existingIds += key
            merged += SafeEntry(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                partition = part,
                remoteId = rid,
                name = o.optString("name"),
                folder = o.optString("folder"),
                mime = o.optString("mime"),
                sizeBytes = o.optLong("sizeBytes"),
                dateMs = o.optLong("dateMs"),
                addedAt = o.optLong("addedAt"),
                isVideo = o.optBoolean("isVideo"),
                thumbUrl = o.optString("thumbUrl"),
                sha = o.optString("sha"),
                chatId = o.optLong("chatId"),
                messageId = o.optLong("messageId"),
                fileId = o.optInt("fileId"),
                originChatTitle = o.optString("originChatTitle"),
            )
        }
        saveRegistry(merged)
    }

    fun clearAll() {
        lock(null)
        rootDir.deleteRecursively()
        rootDir.mkdirs()
        registryFile.delete()
        _entries.value = emptyList()
        sp.edit().clear().apply()
        File(ctx.cacheDir, "safe_tmp").deleteRecursively()
        DebugLogger.safe("WARN", "Seluruh Safe Registry & berkas lokal Aman telah dihapus")
    }
}
