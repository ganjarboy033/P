package com.nexoracloud.app.data.vault

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Calendar
import java.util.zip.CRC32

enum class PortableFormat(val label: String, val ext: String, val hint: String) {
    NXENC_XOR(
        label = "XOR 1024-Byte (.nxenc)",
        ext = "nxenc",
        hint = "Super cepat (O(1)) untuk video besar. Mengacak 1024 byte awal + header NXENC01.",
    ),
    STORE_ZIP(
        label = "ZIP Store Berpassword (.zip)",
        ext = "zip",
        hint = "ZIP standar tanpa kompresi (instan), bisa langsung dibuka di MT Manager / ZArchiver / PC.",
    ),
}

/**
 * Mesin enkripsi portabel ringan untuk Nexora Cloud Aman:
 * 1) XOR Header Obfuscation (.nxenc): mengacak <= 1024 byte pertama + header 29 byte ("NXENC01\0").
 * 2) ZIP Standar Store Mode (Method 0 + ZipCrypto PKZIP tradisional): instan tanpa kompresi.
 */
object PortableCryptoEngine {
    private val NXENC_MAGIC = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'E'.code.toByte(), 'N'.code.toByte(), 'C'.code.toByte(), '0'.code.toByte(), '1'.code.toByte(), 0)
    private const val HEADER_XOR_BYTES = 1024

    private val CRC_TABLE = IntArray(256).apply {
        for (i in 0 until 256) {
            var c = i
            repeat(8) { c = if ((c and 1) != 0) (c ushr 1) xor 0xedb88320.toInt() else c ushr 1 }
            this[i] = c
        }
    }

    fun isNxenc(file: File): Boolean {
        if (!file.isFile || file.length() < 29) return false
        return runCatching {
            file.inputStream().use { inp ->
                val head = ByteArray(8)
                inp.read(head) == 8 && head.contentEquals(NXENC_MAGIC)
            }
        }.getOrDefault(false)
    }

    fun isZip(file: File): Boolean {
        if (!file.isFile || file.length() < 30) return false
        return runCatching {
            file.inputStream().use { inp ->
                val h = ByteArray(4)
                inp.read(h) == 4 && h[0] == 0x50.toByte() && h[1] == 0x4B.toByte() && h[2] == 0x03.toByte() && h[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    private fun deriveXorKeystream(pin: String, salt: ByteArray, len: Int): ByteArray {
        val out = ByteArray(len)
        val md = MessageDigest.getInstance("SHA-256")
        val pinBytes = pin.ifEmpty { "nexora-default" }.toByteArray(Charsets.UTF_8)
        var offset = 0
        var counter = 0
        while (offset < len) {
            md.reset()
            md.update(pinBytes)
            md.update(salt)
            md.update(byteArrayOf((counter ushr 24).toByte(), (counter ushr 16).toByte(), (counter ushr 8).toByte(), counter.toByte()))
            val block = md.digest()
            val copy = minOf(block.size, len - offset)
            System.arraycopy(block, 0, out, offset, copy)
            offset += copy
            counter++
        }
        return out
    }

    /** Enkripsi XOR 1024-byte pertama ke format .nxenc (O(1) overhead). */
    fun encryptXor1024(input: InputStream, output: OutputStream, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val firstBuf = ByteArray(HEADER_XOR_BYTES)
        var firstRead = 0
        while (firstRead < HEADER_XOR_BYTES) {
            val n = input.read(firstBuf, firstRead, HEADER_XOR_BYTES - firstRead)
            if (n <= 0) break
            firstRead += n
        }
        val keystream = deriveXorKeystream(pin, salt, firstRead.coerceAtLeast(1))
        for (i in 0 until firstRead) {
            firstBuf[i] = (firstBuf[i].toInt() xor keystream[i].toInt()).toByte()
        }

        val dos = DataOutputStream(BufferedOutputStream(output))
        dos.write(NXENC_MAGIC)
        dos.writeByte(1) // mode 1 = XOR-1024
        dos.writeInt(firstRead)
        dos.write(salt)
        if (firstRead > 0) dos.write(firstBuf, 0, firstRead)

        val streamBuf = ByteArray(65536)
        while (true) {
            val n = input.read(streamBuf)
            if (n <= 0) break
            dos.write(streamBuf, 0, n)
        }
        dos.flush()
    }

    /** Dekripsi file .nxenc ke output stream asli. */
    fun decryptXor1024(input: InputStream, output: OutputStream, pin: String) {
        val dis = DataInputStream(BufferedInputStream(input))
        val magic = ByteArray(8).also { dis.readFully(it) }
        if (!magic.contentEquals(NXENC_MAGIC)) throw IOException("Format berkas .nxenc tidak valid.")
        val mode = dis.readUnsignedByte()
        if (mode != 1) throw IOException("Mode .nxenc tidak didukung ($mode).")
        val encLen = dis.readInt().coerceIn(0, HEADER_XOR_BYTES)
        val salt = ByteArray(16).also { dis.readFully(it) }
        val bos = BufferedOutputStream(output)
        if (encLen > 0) {
            val encHeader = ByteArray(encLen).also { dis.readFully(it) }
            val keystream = deriveXorKeystream(pin, salt, encLen)
            for (i in 0 until encLen) {
                encHeader[i] = (encHeader[i].toInt() xor keystream[i].toInt()).toByte()
            }
            bos.write(encHeader)
        }
        val streamBuf = ByteArray(65536)
        while (true) {
            val n = dis.read(streamBuf)
            if (n <= 0) break
            bos.write(streamBuf, 0, n)
        }
        bos.flush()
    }

    private class ZipCryptoKeys(password: String) {
        private var k0 = 0x12345678L
        private var k1 = 0x23456789L
        private var k2 = 0x34567890L

        init {
            password.toByteArray(Charsets.UTF_8).forEach { updateKeys(it.toInt() and 0xff) }
        }

        private fun crcByte(old: Long, b: Int): Long {
            val idx = ((old.toInt() xor b) and 0xff)
            return ((old ushr 8) and 0x00ffffffL) xor (CRC_TABLE[idx].toLong() and 0xffffffffL)
        }

        fun updateKeys(b: Int) {
            k0 = crcByte(k0, b)
            k1 = ((k1 + (k0 and 0xffL)) * 134775813L + 1L) and 0xffffffffL
            k2 = crcByte(k2, ((k1 ushr 24) and 0xffL).toInt())
        }

        fun keyByte(): Int {
            val t = (k2 or 2L) and 0xffffL
            return (((t * (t xor 1L)) ushr 8) and 0xffL).toInt()
        }

        fun encryptByte(plain: Int): Int {
            val t = keyByte()
            updateKeys(plain and 0xff)
            return (plain xor t) and 0xff
        }

        fun decryptByte(cipher: Int): Int {
            val p = (cipher xor keyByte()) and 0xff
            updateKeys(p)
            return p
        }
    }

    private fun dosDateTime(ms: Long): Pair<Int, Int> {
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val year = (cal.get(Calendar.YEAR) - 1980).coerceAtLeast(0)
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val min = cal.get(Calendar.MINUTE)
        val sec = cal.get(Calendar.SECOND) / 2
        val dosTime = (hour shl 11) or (min shl 5) or sec
        val dosDate = (year shl 9) or (month shl 5) or day
        return dosTime to dosDate
    }

    /**
     * Mengemas file dalam mode ZIP STORE (Method 0 = tanpa kompresi) dengan enkripsi PKZIP ZipCrypto
     * sehingga super cepat untuk video besar dan bisa dibuka di ZArchiver / MT Manager / PC.
     */
    fun encryptStoreZip(sourceFile: File, entryName: String, destZip: File, pin: String) {
        val crc = CRC32()
        val buf = ByteArray(65536)
        sourceFile.inputStream().use { inp ->
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                crc.update(buf, 0, n)
            }
        }
        val crcVal = crc.value
        val plainSize = sourceFile.length()
        val compSize = plainSize + 12L
        val nameBytes = entryName.ifBlank { sourceFile.name }.toByteArray(Charsets.UTF_8)
        val (dosTime, dosDate) = dosDateTime(sourceFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis())

        val keys = ZipCryptoKeys(pin.ifEmpty { "nexora" })
        val encHeader = ByteArray(12).also { SecureRandom().nextBytes(it) }
        encHeader[11] = ((crcVal ushr 24) and 0xffL).toByte()
        for (i in 0 until 12) {
            encHeader[i] = keys.encryptByte(encHeader[i].toInt() and 0xff).toByte()
        }

        destZip.outputStream().buffered().use { out ->
            val lfh = ByteBuffer.allocate(30 + nameBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x04034b50)
                putShort(20) // version needed
                putShort(0x0801.toShort()) // bit 0 encrypted + bit 11 UTF-8
                putShort(0) // method 0 = STORED
                putShort(dosTime.toShort())
                putShort(dosDate.toShort())
                putInt(crcVal.toInt())
                putInt(compSize.toInt())
                putInt(plainSize.toInt())
                putShort(nameBytes.size.toShort())
                putShort(0) // extra len
                put(nameBytes)
            }
            out.write(lfh.array())
            out.write(encHeader)

            sourceFile.inputStream().use { inp ->
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        buf[i] = keys.encryptByte(buf[i].toInt() and 0xff).toByte()
                    }
                    out.write(buf, 0, n)
                }
            }

            val cdOffset = 30L + nameBytes.size + compSize
            val cd = ByteBuffer.allocate(46 + nameBytes.size).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x02014b50)
                putShort(20)
                putShort(20)
                putShort(0x0801.toShort())
                putShort(0)
                putShort(dosTime.toShort())
                putShort(dosDate.toShort())
                putInt(crcVal.toInt())
                putInt(compSize.toInt())
                putInt(plainSize.toInt())
                putShort(nameBytes.size.toShort())
                putShort(0)
                putShort(0)
                putShort(0)
                putShort(0)
                putInt(0)
                putInt(0) // local header offset = 0
                put(nameBytes)
            }
            out.write(cd.array())

            val eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(0x06054b50)
                putShort(0)
                putShort(0)
                putShort(1)
                putShort(1)
                putInt(cd.capacity())
                putInt(cdOffset.toInt())
                putShort(0)
            }
            out.write(eocd.array())
            out.flush()
        }
    }

    /** Mendekripsi ZIP Store berpassword (Method 0 + ZipCrypto) kembali ke berkas asli. */
    fun decryptStoreZip(zipFile: File, destFile: File, pin: String) {
        zipFile.inputStream().buffered().use { inp ->
            val fixed = ByteArray(30)
            if (DataInputStream(inp).let { dis -> runCatching { dis.readFully(fixed) }.isFailure }) {
                throw IOException("Header ZIP rusak")
            }
            val bb = ByteBuffer.wrap(fixed).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.int != 0x04034b50) throw IOException("Bukan berkas ZIP valid")
            bb.short // ver
            val flags = bb.short.toInt() and 0xffff
            val method = bb.short.toInt() and 0xffff
            val dosTime = bb.short.toInt() and 0xffff
            bb.short // dosDate
            val crcVal = bb.int.toLong() and 0xffffffffL
            val compSize = bb.int.toLong() and 0xffffffffL
            bb.int // uncompSize
            val nameLen = bb.short.toInt() and 0xffff
            val extraLen = bb.short.toInt() and 0xffff
            if (method != 0) throw IOException("Hanya ZIP Store Mode (Method 0) yang didukung.")

            val dis = DataInputStream(inp)
            if (nameLen + extraLen > 0) {
                dis.readFully(ByteArray(nameLen + extraLen))
            }

            val encrypted = (flags and 0x0001) != 0
            val keys = ZipCryptoKeys(pin.ifEmpty { "nexora" })
            var payloadLen = compSize
            if (encrypted) {
                if (compSize < 12) throw IOException("Header enkripsi ZIP terlalu pendek")
                val encH = ByteArray(12).also { dis.readFully(it) }
                var check = 0
                for (i in 0 until 12) check = keys.decryptByte(encH[i].toInt() and 0xff)
                val expectedCrcCheck = ((crcVal ushr 24) and 0xffL).toInt()
                val expectedTimeCheck = ((dosTime ushr 8) and 0xff)
                if (check != expectedCrcCheck && check != expectedTimeCheck) {
                    throw IOException("PIN/sandi ZIP salah")
                }
                payloadLen -= 12L
            }

            destFile.outputStream().buffered().use { out ->
                val buf = ByteArray(65536)
                var rem = payloadLen
                while (rem > 0L) {
                    val toRead = minOf(buf.size.toLong(), rem).toInt()
                    val n = dis.read(buf, 0, toRead)
                    if (n <= 0) break
                    if (encrypted) {
                        for (i in 0 until n) {
                            buf[i] = keys.decryptByte(buf[i].toInt() and 0xff).toByte()
                        }
                    }
                    out.write(buf, 0, n)
                    rem -= n
                }
                out.flush()
            }
        }
    }

    /** Mendekripsi berkas eksternal (.nxenc atau .zip Store) secara otomatis ke [destFile]. */
    fun decryptAuto(sourceFile: File, destFile: File, pin: String) {
        when {
            isNxenc(sourceFile) -> sourceFile.inputStream().use { inp ->
                destFile.outputStream().use { out -> decryptXor1024(inp, out, pin) }
            }
            isZip(sourceFile) -> decryptStoreZip(sourceFile, destFile, pin)
            else -> throw IOException("Format file tidak dikenali (bukan .nxenc atau ZIP Store).")
        }
    }

    /** Skrip Python 3 portabel untuk mendekripsi berkas .nxenc di PC / Termux / MT Manager tanpa aplikasi Nexora. */
    fun pythonDecryptSnippet(): String = """
        # Dekripsi manual file .nxenc (Python 3 — tanpa library tambahan)
        import hashlib, struct, sys
        def decrypt_nxenc(path, pin, out_path):
            with open(path, 'rb') as f:
                assert f.read(8) == b'NXENC01\x00'
                mode = f.read(1)[0]
                enc_len = struct.unpack('>I', f.read(4))[0]
                salt = f.read(16)
                header = bytearray(f.read(enc_len))
                ks, ctr = bytearray(), 0
                while len(ks) < enc_len:
                    ks.extend(hashlib.sha256(pin.encode() + salt + struct.pack('>I', ctr)).digest())
                    ctr += 1
                for i in range(enc_len): header[i] ^= ks[i]
                with open(out_path, 'wb') as o:
                    o.write(header)
                    while chunk := f.read(65536): o.write(chunk)
    """.trimIndent()
}
