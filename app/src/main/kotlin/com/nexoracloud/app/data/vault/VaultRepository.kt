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
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultItem(val id: String, val name: String, val mime: String, val size: Long, val addedAt: Long) {
    val isVideo: Boolean get() = mime.startsWith("video/")
}

/**
 * Brankas terenkripsi: berkas disalin ke penyimpanan privat app dan dienkripsi AES-256-GCM
 * dengan kunci di Android Keystore (tidak pernah keluar dari perangkat). Dienkripsi per potongan 1 MB
 * agar video besar tidak membebani memori.
 */
class VaultRepository(context: Context) {
    private val ctx = context.applicationContext
    private val dir = File(ctx.filesDir, "vault").also { it.mkdirs() }
    private val indexFile = File(dir, "index.json")
    private val _items = MutableStateFlow(loadIndex())
    val items: StateFlow<List<VaultItem>> = _items.asStateFlow()

    companion object {
        private const val ALIAS = "nexora_vault_key"
        private const val CHUNK = 1 shl 20
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build(),
        )
        return gen.generateKey()
    }

    private fun loadIndex(): List<VaultItem> = runCatching {
        val arr = JSONArray(indexFile.readText())
        (0 until arr.length()).map { val o = arr.getJSONObject(it); VaultItem(o.getString("id"), o.getString("n"), o.optString("m"), o.optLong("s"), o.optLong("t")) }
    }.getOrDefault(emptyList())

    private fun saveIndex(list: List<VaultItem>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("n", it.name).put("m", it.mime).put("s", it.size).put("t", it.addedAt)) }
        indexFile.writeText(arr.toString())
    }

    private fun fileOf(item: VaultItem) = File(dir, "${item.id}.enc")

    private fun encrypt(input: InputStream, output: OutputStream, k: SecretKey) {
        val out = DataOutputStream(output)
        val buf = ByteArray(CHUNK)
        while (true) {
            var n = 0
            while (n < CHUNK) { val r = input.read(buf, n, CHUNK - n); if (r <= 0) break; n += r }
            if (n == 0) break
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
            val ct = c.doFinal(buf, 0, n)
            out.writeInt(ct.size); out.write(c.iv); out.write(ct)
            if (n < CHUNK) break
        }
        out.flush()
    }

    /** Aliran dekripsi malas (lazy) per potongan. */
    private inner class DecryptStream(file: File, private val k: SecretKey) : InputStream() {
        private val src = DataInputStream(file.inputStream().buffered())
        private var cur = ByteArray(0)
        private var pos = 0
        private var eof = false
        private fun fill(): Boolean {
            if (eof) return false
            try {
                val len = src.readInt()
                val iv = ByteArray(12).also { src.readFully(it) }
                val ct = ByteArray(len).also { src.readFully(it) }
                val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, iv)) }
                cur = c.doFinal(ct); pos = 0
                return true
            } catch (e: EOFException) { eof = true; return false }
        }
        override fun read(): Int { if (pos >= cur.size && !fill()) return -1; return cur[pos++].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= cur.size && !fill()) return -1
            val n = minOf(len, cur.size - pos)
            System.arraycopy(cur, pos, b, off, n); pos += n
            return n
        }
        override fun close() = src.close()
    }

    private fun open(item: VaultItem): InputStream = DecryptStream(fileOf(item), key())

    suspend fun add(uri: Uri): VaultItem = withContext(Dispatchers.IO) {
        var name = "file"; var size = 0L
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) { c.getString(0)?.let { name = it }; size = c.getLong(1) }
        }
        val mime = ctx.contentResolver.getType(uri) ?: com.nexoracloud.app.util.mimeFromName(name)
        val item = VaultItem(java.util.UUID.randomUUID().toString(), name, mime, size, System.currentTimeMillis())
        val tmp = File(dir, "${item.id}.tmp")
        try {
            ctx.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().buffered().use { encrypt(i, it, key()) } }
                ?: throw IOException("Tidak dapat membuka berkas.")
            if (!tmp.renameTo(fileOf(item))) throw IOException("Gagal menyimpan berkas terenkripsi.")
        } finally { tmp.delete() }
        saveIndex(listOf(item) + _items.value)
        item
    }

    suspend fun addFile(sourceFile: File, name: String, mime: String): VaultItem = withContext(Dispatchers.IO) {
        val safeMime = mime.ifEmpty { com.nexoracloud.app.util.mimeFromName(name) }
        val item = VaultItem(java.util.UUID.randomUUID().toString(), name, safeMime, sourceFile.length(), System.currentTimeMillis())
        val tmp = File(dir, "${item.id}.tmp")
        try {
            sourceFile.inputStream().use { i -> tmp.outputStream().buffered().use { encrypt(i, it, key()) } }
            if (!tmp.renameTo(fileOf(item))) throw IOException("Gagal menyimpan berkas terenkripsi.")
        } finally { tmp.delete() }
        saveIndex(listOf(item) + _items.value)
        item
    }

    suspend fun delete(item: VaultItem) = withContext(Dispatchers.IO) {
        fileOf(item).delete()
        saveIndex(_items.value.filterNot { it.id == item.id })
    }

    /** Dekripsi ke berkas sementara (cache) untuk pemutaran/pratinjau. */
    suspend fun decryptToCache(item: VaultItem): File = withContext(Dispatchers.IO) {
        val out = File(File(ctx.cacheDir, "vault_tmp").also { it.mkdirs() }, "${item.id}_${item.name}")
        if (!out.exists()) open(item).use { i -> out.outputStream().use { i.copyTo(it) } }
        out
    }

    fun clearCache() { File(ctx.cacheDir, "vault_tmp").deleteRecursively() }

    suspend fun thumbnail(item: VaultItem, px: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (item.isVideo) {
                val f = decryptToCache(item)
                val r = MediaMetadataRetriever()
                try { r.setDataSource(f.absolutePath); r.getFrameAtTime(0) } finally { r.release() }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                open(item).use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
                open(item).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            }
        }.getOrNull()
    }

    /** Mengembalikan berkas ke galeri (Pictures/Nexora atau Movies/Nexora) dan menghapusnya dari brankas. */
    suspend fun restoreToGallery(item: VaultItem): String = withContext(Dispatchers.IO) {
        val collection = if (item.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val rel = (if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/Nexora"
        if (Build.VERSION.SDK_INT < 29) throw IOException("Pemulihan ke galeri butuh Android 10+. Gunakan 'Ekspor' ke Download.")
        val cv = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
        }
        val uri = ctx.contentResolver.insert(collection, cv) ?: throw IOException("Gagal membuat berkas galeri.")
        open(item).use { i -> (ctx.contentResolver.openOutputStream(uri) ?: throw IOException("Gagal menulis berkas.")).use { i.copyTo(it) } }
        delete(item)
        uri.toString()
    }
}
