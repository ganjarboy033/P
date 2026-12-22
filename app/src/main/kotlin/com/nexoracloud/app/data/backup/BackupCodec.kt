package com.nexoracloud.app.data.backup

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Format `.nexora` identik dengan versi web: PBKDF2-SHA256 (120.000 iterasi) + AES-256-GCM. */
object BackupCodec {
    private fun deriveKey(pass: String, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(f.generateSecret(PBEKeySpec(pass.toCharArray(), salt, 120_000, 256)).encoded, "AES")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.DEFAULT)

    fun encode(payload: JSONObject, passphrase: String): String {
        val raw = payload.toString(2)
        if (passphrase.isBlank()) return raw
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(raw.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", "nexora-backup-v1").put("encrypted", true)
            .put("kdf", "PBKDF2-SHA256").put("cipher", "AES-256-GCM")
            .put("salt", b64(salt)).put("iv", b64(iv)).put("ciphertext", b64(ct))
            .toString(2)
    }

    fun decode(rawText: String, passphrase: String): JSONObject {
        val parsed = JSONObject(rawText)
        if (!parsed.optBoolean("encrypted", false)) return parsed
        require(passphrase.isNotBlank()) { "File backup terenkripsi. Masukkan passphrase untuk membuka." }
        val salt = unb64(parsed.optString("salt"))
        val iv = unb64(parsed.optString("iv"))
        val ct = unb64(parsed.optString("ciphertext"))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
        val plain = try { cipher.doFinal(ct) } catch (e: Exception) { throw IllegalArgumentException("Passphrase salah atau file rusak.") }
        return JSONObject(String(plain, Charsets.UTF_8))
    }
}
