package com.nexoracloud.app.data.cloud

import android.content.Context
import android.net.Uri
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpProgressMonitor
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Properties

data class FtpConfig(
    val protocol: String, // "FTP" | "FTPS" | "SFTP"
    val host: String,
    val port: Int,
    val username: String,
    val password: String,
    val privateKeyPem: String = "",
    val rootDir: String = "/",
    val passiveMode: Boolean = true,
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && username.isNotBlank() && (password.isNotBlank() || privateKeyPem.isNotBlank())

    companion object {
        fun fromSettings(s: SettingsStore): FtpConfig {
            val proto = s.str("ftp_protocol", "SFTP").uppercase().ifBlank { "SFTP" }
            val defaultPort = if (proto == "SFTP") 22 else 21
            return FtpConfig(
                protocol = proto,
                host = s.str("ftp_host").trim(),
                port = s.str("ftp_port", defaultPort.toString()).toIntOrNull() ?: defaultPort,
                username = s.str("ftp_user").trim(),
                password = s.str("ftp_pass"),
                privateKeyPem = s.str("ftp_private_key").trim(),
                rootDir = s.str("ftp_root", "/").trim().ifBlank { "/" },
                passiveMode = s.bool("ftp_passive", true),
            )
        }
    }
}

/**
 * Bridge soket TCP/SSH native Kotlin untuk protokol FTP, FTPS (Explicit TLS), dan SFTP.
 * Menggunakan Apache Commons Net + mwiede JSch sehingga kebal batas browser/CORS.
 */
object NexoraNetBridge {

    private fun normalizeDir(dir: String): String {
        val clean = "/" + dir.trim().trim('/')
        return if (clean == "/") "/" else clean
    }

    private fun joinRemote(dir: String, name: String): String {
        val d = normalizeDir(dir).trimEnd('/')
        val n = name.trim('/')
        return if (n.isEmpty()) (d.ifEmpty { "/" }) else "$d/$n"
    }

    private fun openSftp(cfg: FtpConfig): Pair<Session, ChannelSftp> {
        val jsch = JSch()
        if (cfg.privateKeyPem.isNotBlank()) {
            val keyBytes = cfg.privateKeyPem.toByteArray(Charsets.UTF_8)
            val passBytes = cfg.password.takeIf { it.isNotBlank() }?.toByteArray(Charsets.UTF_8)
            jsch.addIdentity("nexora_key", keyBytes, null, passBytes)
        }
        val session = jsch.getSession(cfg.username, cfg.host, cfg.port)
        if (cfg.privateKeyPem.isBlank()) {
            session.setPassword(cfg.password)
        }
        val props = Properties().apply {
            put("StrictHostKeyChecking", "no")
            put("PreferredAuthentications", "publickey,password,keyboard-interactive")
        }
        session.setConfig(props)
        session.connect(25_000)
        val ch = session.openChannel("sftp") as ChannelSftp
        ch.connect(25_000)
        return session to ch
    }

    private fun openFtp(cfg: FtpConfig): FTPClient {
        val client: FTPClient = if (cfg.protocol.equals("FTPS", ignoreCase = true)) {
            FTPSClient("TLS", false)
        } else {
            FTPClient()
        }
        client.controlEncoding = "UTF-8"
        client.connectTimeout = 25_000
        client.defaultTimeout = 60_000
        client.connect(cfg.host, cfg.port)
        if (!FTPReply.isPositiveCompletion(client.replyCode)) {
            client.disconnect()
            throw IOException("Server FTP menolak koneksi (kode ${client.replyCode})")
        }
        if (!client.login(cfg.username, cfg.password)) {
            client.disconnect()
            throw IOException("Login ${cfg.protocol} ditolak untuk pengguna ${cfg.username}")
        }
        if (client is FTPSClient) {
            client.execPBSZ(0)
            client.execPROT("P")
        }
        client.setFileType(FTP.BINARY_FILE_TYPE)
        if (cfg.passiveMode) client.enterLocalPassiveMode() else client.enterLocalActiveMode()
        return client
    }

    suspend fun testConnection(cfg: FtpConfig): String = withContext(Dispatchers.IO) {
        require(cfg.host.isNotBlank() && cfg.username.isNotBlank()) { "Host dan Username wajib diisi." }
        val t0 = System.currentTimeMillis()
        if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
            val (session, sftp) = openSftp(cfg)
            try {
                val root = normalizeDir(cfg.rootDir)
                val ls = sftp.ls(root)
                val count = ls.count { e ->
                    val entry = e as ChannelSftp.LsEntry
                    entry.filename != "." && entry.filename != ".."
                }
                DebugLogger.auth("OK", "SFTP terhubung ke ${cfg.host}:${cfg.port} ($count entri)")
                "OK: SFTP terhubung (${cfg.host}:${cfg.port}, ${System.currentTimeMillis() - t0} ms · $count entri di $root)"
            } finally {
                runCatching { sftp.disconnect() }
                runCatching { session.disconnect() }
            }
        } else {
            val ftp = openFtp(cfg)
            try {
                val root = normalizeDir(cfg.rootDir)
                val files = ftp.listFiles(root)
                DebugLogger.auth("OK", "${cfg.protocol} terhubung ke ${cfg.host}:${cfg.port} (${files.size} entri)")
                "OK: ${cfg.protocol} terhubung (${cfg.host}:${cfg.port}, ${System.currentTimeMillis() - t0} ms · ${files.size} entri di $root)"
            } finally {
                runCatching { ftp.logout() }
                runCatching { ftp.disconnect() }
            }
        }
    }

    suspend fun listFiles(cfg: FtpConfig): List<RemoteFile> = withContext(Dispatchers.IO) {
        if (!cfg.isConfigured) return@withContext emptyList()
        val out = ArrayList<RemoteFile>()
        val root = normalizeDir(cfg.rootDir)

        if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
            val (session, sftp) = openSftp(cfg)
            try {
                fun walk(dir: String, depth: Int) {
                    if (out.size >= 800 || depth > 2) return
                    val entries = runCatching { sftp.ls(dir) }.getOrNull() ?: return
                    for (raw in entries) {
                        val entry = raw as? ChannelSftp.LsEntry ?: continue
                        val name = entry.filename ?: continue
                        if (name == "." || name == ".." || name.startsWith(".")) continue
                        val fullPath = joinRemote(dir, name)
                        val attrs: SftpATTRS = entry.attrs ?: continue
                        if (attrs.isDir) {
                            walk(fullPath, depth + 1)
                        } else if (!attrs.isLink) {
                            val relFolder = fullPath.substringBeforeLast('/').removePrefix(root.trimEnd('/')).trim('/')
                            out += RemoteFile(
                                source = "ftp",
                                id = fullPath,
                                name = name,
                                folder = relFolder,
                                sizeBytes = attrs.size,
                                mime = mimeFromName(name),
                                dateMs = attrs.mTime.toLong() * 1000L,
                            )
                        }
                    }
                }
                walk(root, 0)
            } finally {
                runCatching { sftp.disconnect() }
                runCatching { session.disconnect() }
            }
        } else {
            val ftp = openFtp(cfg)
            try {
                fun walk(dir: String, depth: Int) {
                    if (out.size >= 800 || depth > 2) return
                    val entries = runCatching { ftp.listFiles(dir) }.getOrNull() ?: return
                    for (f in entries) {
                        val name = f.name ?: continue
                        if (name == "." || name == ".." || name.startsWith(".")) continue
                        val fullPath = joinRemote(dir, name)
                        if (f.isDirectory) {
                            walk(fullPath, depth + 1)
                        } else if (f.isFile) {
                            val relFolder = fullPath.substringBeforeLast('/').removePrefix(root.trimEnd('/')).trim('/')
                            val ts = f.timestamp?.timeInMillis ?: System.currentTimeMillis()
                            out += RemoteFile(
                                source = "ftp",
                                id = fullPath,
                                name = name,
                                folder = relFolder,
                                sizeBytes = f.size,
                                mime = mimeFromName(name),
                                dateMs = ts,
                            )
                        }
                    }
                }
                walk(root, 0)
            } finally {
                runCatching { ftp.logout() }
                runCatching { ftp.disconnect() }
            }
        }
        out
    }

    private fun ensureSftpDir(sftp: ChannelSftp, path: String) {
        val segs = path.split('/').filter { it.isNotBlank() }
        var cur = ""
        for (seg in segs) {
            cur = "$cur/$seg"
            val exists = runCatching { sftp.stat(cur) }.isSuccess
            if (!exists) {
                runCatching { sftp.mkdir(cur) }
            }
        }
    }

    private fun ensureFtpDir(ftp: FTPClient, path: String) {
        val segs = path.split('/').filter { it.isNotBlank() }
        var cur = ""
        for (seg in segs) {
            cur = "$cur/$seg"
            if (!ftp.changeWorkingDirectory(cur)) {
                ftp.makeDirectory(cur)
                ftp.changeWorkingDirectory(cur)
            }
        }
    }

    suspend fun upload(
        ctx: Context,
        cfg: FtpConfig,
        uri: Uri,
        name: String,
        targetSubfolder: String,
        size: Long,
        onProgress: (done: Long, total: Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi ${cfg.protocol} belum lengkap." }
        val targetDir = listOf(normalizeDir(cfg.rootDir).trim('/'), targetSubfolder.trim('/'))
            .filter { it.isNotBlank() }
            .joinToString("/", prefix = "/")
        val remotePath = joinRemote(targetDir, name)
        val total = if (size > 0L) size else 1L

        val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Tidak dapat membuka berkas lokal.")
        input.use { stream ->
            var sent = 0L
            val counted = object : FilterInputStream(stream) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) {
                        sent += n
                        onProgress(sent, maxOf(total, sent))
                    }
                    return n
                }
            }
            if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
                val (session, sftp) = openSftp(cfg)
                try {
                    ensureSftpDir(sftp, targetDir)
                    sftp.put(counted, remotePath, ChannelSftp.OVERWRITE)
                } finally {
                    runCatching { sftp.disconnect() }
                    runCatching { session.disconnect() }
                }
            } else {
                val ftp = openFtp(cfg)
                try {
                    ensureFtpDir(ftp, targetDir)
                    val ok = ftp.storeFile(remotePath, counted)
                    if (!ok) throw IOException("Unggah ${cfg.protocol} gagal: ${ftp.replyString.orEmpty().trim()}")
                } finally {
                    runCatching { ftp.logout() }
                    runCatching { ftp.disconnect() }
                }
            }
        }
        remotePath
    }

    suspend fun download(
        cfg: FtpConfig,
        remotePath: String,
        dest: File,
        onProgress: (Long, Long) -> Unit,
        bufferBytes: Int = 256 * 1024,
        onTelemetry: ((com.nexoracloud.app.transfer.TurboTelemetry) -> Unit)? = null,
    ) = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi ${cfg.protocol} belum lengkap." }
        onTelemetry?.invoke(com.nexoracloud.app.transfer.TurboTelemetry("${cfg.protocol.uppercase()} Stream", 1))
        if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
            val (session, sftp) = openSftp(cfg)
            try {
                val total = runCatching { sftp.stat(remotePath).size }.getOrDefault(0L)
                val monitor = object : SftpProgressMonitor {
                    var done = 0L
                    override fun init(op: Int, src: String?, dst: String?, max: Long) {}
                    override fun count(count: Long): Boolean {
                        done += count
                        onProgress(done, if (total > 0L) total else done)
                        return true
                    }
                    override fun end() {}
                }
                java.io.BufferedOutputStream(FileOutputStream(dest), bufferBytes.coerceIn(64 * 1024, 512 * 1024)).use { out ->
                    sftp.get(remotePath, out, monitor)
                }
            } finally {
                runCatching { sftp.disconnect() }
                runCatching { session.disconnect() }
            }
        } else {
            val ftp = openFtp(cfg)
            try {
                val safeBuf = bufferBytes.coerceIn(64 * 1024, 512 * 1024)
                ftp.bufferSize = safeBuf
                val remoteInput: InputStream = ftp.retrieveFileStream(remotePath)
                    ?: throw IOException("Gagal membuka aliran unduhan ${cfg.protocol}: ${ftp.replyString}")
                remoteInput.use { inp ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(safeBuf)
                        var done = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, done)
                        }
                    }
                }
                ftp.completePendingCommand()
            } finally {
                runCatching { ftp.logout() }
                runCatching { ftp.disconnect() }
            }
        }
    }

    suspend fun delete(cfg: FtpConfig, remotePath: String) = withContext(Dispatchers.IO) {
        require(cfg.isConfigured) { "Konfigurasi ${cfg.protocol} belum lengkap." }
        if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
            val (session, sftp) = openSftp(cfg)
            try {
                sftp.rm(remotePath)
            } finally {
                runCatching { sftp.disconnect() }
                runCatching { session.disconnect() }
            }
        } else {
            val ftp = openFtp(cfg)
            try {
                if (!ftp.deleteFile(remotePath)) {
                    throw IOException("Gagal menghapus berkas ${cfg.protocol}: ${ftp.replyString}")
                }
            } finally {
                runCatching { ftp.logout() }
                runCatching { ftp.disconnect() }
            }
        }
    }

    suspend fun fetchHeaderBytes(cfg: FtpConfig, remotePath: String, byteCount: Int = 32): ByteArray? =
        withContext(Dispatchers.IO) {
            if (!cfg.isConfigured) return@withContext null
            runCatching {
                if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
                    val (session, sftp) = openSftp(cfg)
                    try {
                        sftp.get(remotePath).use { inp ->
                            val buf = ByteArray(byteCount)
                            var r = 0
                            while (r < byteCount) {
                                val n = inp.read(buf, r, byteCount - r)
                                if (n <= 0) break
                                r += n
                            }
                            if (r > 0) buf.copyOf(r) else null
                        }
                    } finally {
                        runCatching { sftp.disconnect() }
                        runCatching { session.disconnect() }
                    }
                } else {
                    val ftp = openFtp(cfg)
                    try {
                        val inp = ftp.retrieveFileStream(remotePath) ?: return@runCatching null
                        val out = inp.use { stream ->
                            val buf = ByteArray(byteCount)
                            var r = 0
                            while (r < byteCount) {
                                val n = stream.read(buf, r, byteCount - r)
                                if (n <= 0) break
                                r += n
                            }
                            if (r > 0) buf.copyOf(r) else null
                        }
                        runCatching { ftp.abort() }
                        out
                    } finally {
                        runCatching { ftp.logout() }
                        runCatching { ftp.disconnect() }
                    }
                }
            }.getOrNull()
        }

    suspend fun fetchBytes(cfg: FtpConfig, remotePath: String, maxBytes: Int = 3 * 1024 * 1024): ByteArray? =
        withContext(Dispatchers.IO) {
            if (!cfg.isConfigured) return@withContext null
            runCatching {
                fun readLimited(inp: InputStream): ByteArray? {
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    var total = 0
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > maxBytes) return null
                        baos.write(buf, 0, n)
                    }
                    return baos.toByteArray()
                }
                if (cfg.protocol.equals("SFTP", ignoreCase = true)) {
                    val (session, sftp) = openSftp(cfg)
                    try {
                        val st = runCatching { sftp.stat(remotePath) }.getOrNull()
                        if (st != null && st.size > maxBytes) return@runCatching null
                        sftp.get(remotePath).use { readLimited(it) }
                    } finally {
                        runCatching { sftp.disconnect() }
                        runCatching { session.disconnect() }
                    }
                } else {
                    val ftp = openFtp(cfg)
                    try {
                        val inp = ftp.retrieveFileStream(remotePath) ?: return@runCatching null
                        val data = inp.use { readLimited(it) }
                        runCatching { ftp.completePendingCommand() }
                        data
                    } finally {
                        runCatching { ftp.logout() }
                        runCatching { ftp.disconnect() }
                    }
                }
            }.getOrNull()
        }
}
