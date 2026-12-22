package com.nexoracloud.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Enkripsi AES-256-GCM berbasis AndroidKeyStore untuk token dan sesi cloud saat
 * opsi "Simpan Sesi" aktif. Jika perangkat tidak mendukung Keystore, fallback aman tetap berjalan.
 */
object SessionVaultCrypto {
    private const val KEY_ALIAS = "nexora_session_kv_key_v1"
    private const val PREFIX = "encv1:"
    private const val GCM_TAG_BITS = 128
    private const val IV_LEN = 12

    @Synchronized
    private fun getOrCreateKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@runCatching it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        gen.generateKey()
    }.getOrNull()

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        if (plain.startsWith(PREFIX)) return plain
        val key = getOrCreateKey() ?: return plain
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val out = ByteArray(iv.size + ct.size)
            System.arraycopy(iv, 0, out, 0, iv.size)
            System.arraycopy(ct, 0, out, iv.size, ct.size)
            PREFIX + Base64.encodeToString(out, Base64.NO_WRAP)
        }.getOrDefault(plain)
    }

    fun decrypt(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(PREFIX)) return stored
        val key = getOrCreateKey() ?: return ""
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return@runCatching ""
            val iv = raw.copyOfRange(0, IV_LEN)
            val ct = raw.copyOfRange(IV_LEN, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrDefault("")
    }
}

/**
 * Penyimpanan sesi aktif di memori (RAM) tingkat proses.
 * Digunakan saat "Simpan Sesi" OFF agar token/kredensial hanya hidup di RAM selama aplikasi berjalan,
 * sekaligus tersinkron antar instance SettingsStore (UI, TransferManager, AutoBackup).
 */
object RamSessionStore {
    private val map = ConcurrentHashMap<String, String>()

    fun get(key: String): String? = map[key]
    fun put(key: String, value: String) {
        if (value.isEmpty()) map.remove(key) else map[key] = value
    }

    fun remove(key: String) {
        map.remove(key)
    }

    fun removeAll(keys: Collection<String>) {
        keys.forEach { map.remove(it) }
    }

    fun snapshot(): Map<String, String> = HashMap(map)

    fun clearAll() {
        map.clear()
    }
}
