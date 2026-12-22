package com.nexoracloud.app.data.tdlib

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.util.DebugLogger
import com.nexoracloud.app.util.mimeFromName
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private class SendOutcome(val message: TdApi.Message?, val error: String?)

private data class ParsedCaption(
    val folder: String? = null,
    val file: String? = null,
    val sha256: String = "",
    val labels: List<String> = emptyList(),
    val lat: Double? = null,
    val lng: Double? = null,
)

/**
 * Manajemen TDLib native Kotlin + Coroutine:
 * - Zero pre-auth leak: mulai bersih tanpa sesi developer bawaan
 * - Login wajib nomor telepon -> OTP -> 2FA (jika aktif) -> Ready
 * - Logout eksplisit yang memanggil LogOut(), menunggu Closed, lalu menghapus folder sesi & kredensial
 * - Universal Media Scanner untuk unggahan Nexora, Unlim, maupun Telegram resmi
 */
class TdRepository(context: Context) {
    private val ctx = context.applicationContext
    private val prefs = ctx.getSharedPreferences("nexora_tdlib_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val parametersSent = AtomicBoolean(false)

    private val sendWaiters = ConcurrentHashMap<Long, CompletableDeferred<SendOutcome>>()
    private val earlyOutcomes = ConcurrentHashMap<Long, SendOutcome>()
    private val progress = ConcurrentHashMap<Int, (uploaded: Long, downloaded: Long, total: Long) -> Unit>()

    @Volatile private var client: Client? = null
    @Volatile private var needParameters = false
    @Volatile private var wipeOnClose = false
    @Volatile private var restartOnClose = true
    @Volatile private var logoutWaiter: CompletableDeferred<Unit>? = null
    @Volatile private var onLogoutCleanup: (() -> Unit)? = null
    @Volatile private var cfgApiId = 0
    @Volatile private var cfgApiHash = ""
    @Volatile private var cfgUseTestDc = false

    private val _auth = MutableStateFlow(AuthState(linked = isNativeLinked()))
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    // ---------------------------------------------------------------- util

    private fun isNativeLinked(): Boolean = try {
        Class.forName("org.drinkless.tdlib.Client")
        Class.forName("org.drinkless.tdlib.TdApi")
        System.loadLibrary("tdjni")
        true
    } catch (_: Throwable) {
        false
    }

    private fun dbKey(): ByteArray {
        val saved = prefs.getString("tdlib_db_aes_b64", "") ?: ""
        if (saved.isNotEmpty()) {
            runCatching { Base64.decode(saved, Base64.NO_WRAP) }.getOrNull()?.let { if (it.size == 32) return it }
        }
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString("tdlib_db_aes_b64", Base64.encodeToString(fresh, Base64.NO_WRAP)).apply()
        return fresh
    }

    private fun setState(block: (AuthState) -> AuthState) = _auth.update(block)

    private suspend fun <T : TdApi.Object> call(fn: TdApi.Function<T>, timeoutMs: Long = 45_000): T {
        val active = client ?: throw IllegalStateException("TDLib belum aktif.")
        return withTimeout(timeoutMs) {
            suspendCancellableCoroutine<T> { cont ->
                active.send(fn) { res ->
                    if (res is TdApi.Error) {
                        cont.resumeWithException(IOException("Telegram [${res.code}]: ${res.message}"))
                    } else {
                        @Suppress("UNCHECKED_CAST")
                        cont.resume(res as T)
                    }
                }
            }
        }
    }

    private suspend fun resolveTargetChatId(chatId: Long): Long {
        if (chatId != 0L) return chatId
        val known = _auth.value.selfChatId
        if (known != 0L) return known
        val me = call(TdApi.GetMe(), 30_000)
        val chat = call(TdApi.CreatePrivateChat(me.id, false), 30_000)
        setState { it.copy(selfChatId = chat.id) }
        return chat.id
    }

    // ------------------------------------------------------------- updates

    private fun onUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuthorization(update.authorizationState)
            is TdApi.UpdateFile -> {
                val f = update.file ?: return
                val total = if (f.size > 0L) f.size else f.expectedSize
                val up = f.remote?.uploadedSize ?: 0L
                val down = f.local?.downloadedSize ?: 0L
                progress[f.id]?.invoke(up, down, total)
            }
            is TdApi.UpdateMessageSendSucceeded -> deliver(update.oldMessageId, SendOutcome(update.message, null))
            is TdApi.UpdateMessageSendFailed ->
                deliver(update.oldMessageId, SendOutcome(null, update.error?.message ?: "Telegram menolak unggahan."))
            else -> Unit
        }
    }

    private fun deliver(oldId: Long, outcome: SendOutcome) {
        val waiter = sendWaiters[oldId]
        if (waiter != null) waiter.complete(outcome) else earlyOutcomes[oldId] = outcome
    }

    private fun handleAuthorization(st: TdApi.AuthorizationState) {
        when (st) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                needParameters = true
                DebugLogger.td("INFO", "TDLib: WaitTdlibParameters")
                setState { it.copy(step = "WaitTdlibParameters", error = "") }
                trySendParameters()
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> {
                DebugLogger.td("INFO", "TDLib: WaitPhoneNumber")
                setState { it.copy(step = "WaitPhoneNumber", qrLink = "", error = "") }
            }
            is TdApi.AuthorizationStateWaitCode -> {
                val p = st.codeInfo?.phoneNumber
                DebugLogger.td("INFO", "TDLib: WaitCode (OTP diminta)")
                setState { it.copy(step = "WaitCode", phone = if (!p.isNullOrEmpty()) p else it.phone, error = "") }
            }
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> {
                DebugLogger.td("INFO", "TDLib: WaitQr")
                setState { it.copy(step = "WaitQr", qrLink = st.link ?: "", error = "") }
            }
            is TdApi.AuthorizationStateWaitPassword -> {
                DebugLogger.td("INFO", "TDLib: WaitPassword (2FA)")
                setState { it.copy(step = "WaitPassword", passwordHint = st.passwordHint ?: "", error = "") }
            }
            is TdApi.AuthorizationStateWaitRegistration -> {
                DebugLogger.td("INFO", "TDLib: WaitRegistration")
                setState { it.copy(step = "WaitRegistration", error = "") }
            }
            is TdApi.AuthorizationStateReady -> {
                DebugLogger.td("OK", "TDLib: Ready")
                setState { it.copy(step = "Ready", qrLink = "", error = "") }
                scope.launch {
                    runCatching {
                        val me = call(TdApi.GetMe(), 30_000)
                        val full = "${me.firstName ?: ""} ${me.lastName ?: ""}".trim()
                        val uname = me.usernames?.editableUsername.orEmpty()
                        val rawPhone = me.phoneNumber.orEmpty().trim()
                        val fmtPhone = if (rawPhone.isNotBlank() && !rawPhone.startsWith("+")) "+$rawPhone" else rawPhone
                        val chat = call(TdApi.CreatePrivateChat(me.id, false), 30_000)
                        setState {
                            it.copy(
                                displayName = full.ifEmpty { "Telegram User" },
                                username = if (uname.isNotEmpty()) "@$uname" else "",
                                phone = fmtPhone.ifEmpty { it.phone },
                                selfChatId = chat.id,
                            )
                        }
                    }
                }
            }
            is TdApi.AuthorizationStateLoggingOut -> {
                DebugLogger.td("WARN", "TDLib: LoggingOut")
                setState { it.copy(step = "LoggingOut", error = "") }
            }
            is TdApi.AuthorizationStateClosed -> {
                DebugLogger.td("INFO", "TDLib: Closed")
                onClosed()
            }
            else -> Unit
        }
    }

    private fun onClosed() {
        synchronized(lock) {
            client = null
            needParameters = false
            parametersSent.set(false)
        }
        if (wipeOnClose) {
            wipeOnClose = false
            cfgApiId = 0
            cfgApiHash = ""
            SettingsStore.wipeTelegramDiskState(ctx)
            val cleanup = onLogoutCleanup
            onLogoutCleanup = null
            if (cleanup != null) {
                scope.launch(Dispatchers.Main) { cleanup() }
            }
        }
        logoutWaiter?.complete(Unit)
        logoutWaiter = null
        if (restartOnClose && cfgApiId > 0 && cfgApiHash.length == 32) {
            scope.launch { startInternal() }
        } else {
            setState { AuthState(linked = isNativeLinked(), step = "LoggedOut") }
        }
    }

    private fun trySendParameters() {
        val active = client ?: return
        if (!needParameters || !parametersSent.compareAndSet(false, true)) return
        if (cfgApiId <= 0 || cfgApiHash.trim().length != 32) {
            setState { it.copy(step = "MissingCredentials", error = "API ID atau API Hash Telegram belum valid.") }
            return
        }
        val root = File(ctx.filesDir, "tdlib")
        val suffix = if (cfgUseTestDc) "_test" else ""
        val dbDir = File(root, "db$suffix").also { it.mkdirs() }
        val filesDir = File(root, "files$suffix").also { it.mkdirs() }

        val params = TdApi.SetTdlibParameters()
        params.useTestDc = cfgUseTestDc
        params.databaseDirectory = dbDir.absolutePath
        params.filesDirectory = filesDir.absolutePath
        params.databaseEncryptionKey = dbKey()
        params.useFileDatabase = true
        params.useChatInfoDatabase = true
        params.useMessageDatabase = true
        params.useSecretChats = false
        params.apiId = cfgApiId
        params.apiHash = cfgApiHash.trim()
        params.systemLanguageCode = Locale.getDefault().language
        params.deviceModel = Build.MODEL ?: "Android"
        params.systemVersion = Build.VERSION.RELEASE ?: "14"
        params.applicationVersion = "10.0.0"

        active.send(params) { res ->
            if (res is TdApi.Error) {
                if (res.code == 401 || (res.message ?: "").lowercase(Locale.US).contains("encryption")) {
                    wipeOnClose = true
                    active.send(TdApi.Close()) { }
                } else {
                    setState { it.copy(step = "Error", error = res.message ?: "Gagal SetTdlibParameters") }
                }
            }
        }
    }

    private fun startInternal() {
        synchronized(lock) {
            if (client != null) {
                trySendParameters()
                return
            }
            if (!isNativeLinked()) {
                setState {
                    it.copy(
                        step = "NativeUnavailable",
                        error = "libtdjni.so tidak tersedia untuk ABI perangkat (${Build.SUPPORTED_ABIS.joinToString()}).",
                    )
                }
                return
            }
            needParameters = false
            parametersSent.set(false)
            restartOnClose = true
            try {
                val c = Client.create(Client.ResultHandler { obj -> onUpdate(obj) }, null, null)
                client = c
                val lvl = TdApi.SetLogVerbosityLevel()
                lvl.newVerbosityLevel = 1
                c.send(lvl) { }
            } catch (t: Throwable) {
                client = null
                setState { it.copy(step = "Error", error = t.message ?: t.javaClass.simpleName) }
                return
            }
        }
        trySendParameters()
    }

    // ----------------------------------------------------------- auth API

    /** Menyalakan TDLib dengan kredensial pengguna. */
    fun start(apiId: Int, apiHash: String, useTestDc: Boolean = false, proxy: ProxyConfig? = null) {
        require(apiId > 0 && apiHash.trim().length == 32) {
            "Telegram API ID (angka) & API Hash (32 karakter hex) wajib diisi."
        }
        cfgApiId = apiId
        cfgApiHash = apiHash.trim()
        cfgUseTestDc = useTestDc
        scope.launch {
            startInternal()
            if (proxy != null && proxy.host.isNotBlank() && client != null) {
                runCatching {
                    when (proxy.type) {
                        "socks5" -> call(
                            TdApi.AddProxy(TdApi.Proxy(proxy.host.trim(), proxy.port, TdApi.ProxyTypeSocks5(proxy.user, proxy.pass)), true, "Nexora"),
                            15_000,
                        )
                        "mtproto" -> call(
                            TdApi.AddProxy(TdApi.Proxy(proxy.host.trim(), proxy.port, TdApi.ProxyTypeMtproto(proxy.secret)), true, "Nexora"),
                            15_000,
                        )
                        else -> Unit
                    }
                }
            }
        }
    }

    suspend fun submitPhone(phone: String) {
        require(phone.isNotBlank()) { "Nomor telepon wajib diisi." }
        setState { it.copy(phone = phone.trim(), error = "") }
        call(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null))
    }

    suspend fun submitCode(code: String) {
        require(code.isNotBlank()) { "Kode OTP wajib diisi." }
        setState { it.copy(error = "") }
        call(TdApi.CheckAuthenticationCode(code.trim()))
    }

    suspend fun submitPassword(password: String) {
        require(password.isNotEmpty()) { "Kata sandi 2FA wajib diisi." }
        setState { it.copy(error = "") }
        call(TdApi.CheckAuthenticationPassword(password))
    }

    suspend fun requestQr() {
        call(TdApi.RequestQrCodeAuthentication(longArrayOf()))
    }

    suspend fun registerUser(first: String, last: String) {
        require(first.isNotBlank()) { "Nama depan wajib diisi." }
        call(TdApi.RegisterUser(first.trim(), last.trim(), false))
    }

    suspend fun logout() {
        logoutAndWipe(null)
    }

    /**
     * Logout resmi via TDLib LogOut(), menunggu AuthorizationStateClosed, lalu menghapus permanen
     * seluruh folder sesi TDLib (database_directory & files_directory), kunci DB, & cache/kredensial lokal.
     */
    suspend fun logoutAndWipe(onWiped: (() -> Unit)? = null) {
        val active = synchronized(lock) { client }
        wipeOnClose = true
        restartOnClose = false
        onLogoutCleanup = onWiped
        if (active == null) {
            cfgApiId = 0
            cfgApiHash = ""
            SettingsStore.wipeTelegramDiskState(ctx)
            withContext(Dispatchers.Main) {
                onLogoutCleanup?.invoke()
                onLogoutCleanup = null
            }
            setState { AuthState(linked = isNativeLinked(), step = "LoggedOut") }
            return
        }
        val signal = CompletableDeferred<Unit>()
        logoutWaiter = signal
        try {
            call(TdApi.LogOut(), 30_000)
            withTimeout(20_000) { signal.await() }
        } catch (_: Exception) {
            runCatching { active.send(TdApi.Close()) { } }
            cfgApiId = 0
            cfgApiHash = ""
            SettingsStore.wipeTelegramDiskState(ctx)
            withContext(Dispatchers.Main) {
                onLogoutCleanup?.invoke()
                onLogoutCleanup = null
            }
            setState { AuthState(linked = isNativeLinked(), step = "LoggedOut") }
        } finally {
            logoutWaiter = null
        }
    }

    fun resetSession() {
        scope.launch {
            wipeOnClose = true
            restartOnClose = false
            cfgApiId = 0
            cfgApiHash = ""
            val c = client
            if (c != null) c.send(TdApi.Close()) { } else {
                SettingsStore.wipeTelegramDiskState(ctx)
                setState { AuthState(linked = isNativeLinked(), step = "LoggedOut") }
            }
        }
    }

    // ------------------------------------------------------------- chats

    private suspend fun describeChat(cid: Long): CloudChat? {
        val c = call(TdApi.GetChat(cid), 15_000)
        var type = "channel"
        var canPost = false
        var members = 1
        val topics = ArrayList<String>()
        when (val t = c.type) {
            is TdApi.ChatTypeSupergroup -> {
                val sg = call(TdApi.GetSupergroup(t.supergroupId), 15_000)
                members = sg.memberCount
                val isForum = sg.isForum
                type = if (isForum) "forum" else if (t.isChannel) "channel" else "supergroup"
                when (val st = sg.status) {
                    is TdApi.ChatMemberStatusCreator -> canPost = true
                    is TdApi.ChatMemberStatusAdministrator -> canPost = !t.isChannel || (st.rights?.canPostMessages == true)
                    is TdApi.ChatMemberStatusMember -> canPost = !t.isChannel
                    is TdApi.ChatMemberStatusLeft, is TdApi.ChatMemberStatusBanned -> return null
                    else -> Unit
                }
                if (isForum) {
                    runCatching {
                        val ft = call(TdApi.GetForumTopics(cid, "", 0, 0L, 0, 50), 15_000)
                        ft.topics?.forEach { tp -> tp.info?.name?.let { topics += it } }
                    }
                }
            }
            is TdApi.ChatTypeBasicGroup -> { type = "supergroup"; canPost = true }
            else -> { type = "saved"; canPost = true }
        }
        return CloudChat(
            chatId = c.id,
            realChatId = c.id,
            title = c.title.takeUnless { it.isNullOrEmpty() } ?: "Chat ${c.id}",
            type = type,
            memberCount = members,
            forumTopics = topics,
            canPost = canPost,
        )
    }

    /** Daftar channel/grup & Saved Messages untuk baca (termasuk channel read-only) maupun tulis. */
    suspend fun getChats(limit: Int = 150, writableOnly: Boolean = false): List<CloudChat> {
        val lim = limit.coerceIn(10, 300)
        runCatching { call(TdApi.LoadChats(TdApi.ChatListMain(), lim), 30_000) }
        val chats = call(TdApi.GetChats(TdApi.ChatListMain(), lim), 45_000)
        val selfId = runCatching { resolveTargetChatId(0L) }.getOrDefault(0L)
        val gate = Semaphore(8)
        val rows = coroutineScope {
            chats.chatIds.filter { selfId == 0L || it != selfId }.map { cid ->
                async { gate.withPermit { runCatching { describeChat(cid) }.getOrNull() } }
            }.awaitAll()
        }.filterNotNull().filter { !writableOnly || it.canPost }
        return listOf(CloudChat(0L, selfId, "Saved Messages (Pribadi)", "saved", 1, emptyList(), canPost = true)) + rows
    }

    suspend fun createPrivateChannel(title: String): CloudChat {
        val clean = title.trim().ifEmpty { "Nexora Cloud" }
        val c = call(TdApi.CreateNewSupergroupChat(clean, false, true, "NEXORA CLOUD private storage", null, 0, false))
        return CloudChat(c.id, c.id, c.title, "channel", 1, emptyList(), canPost = true)
    }

    suspend fun searchChat(reference: String): CloudChat {
        val clean = reference.trim()
        require(clean.isNotEmpty()) { "Referensi chat tidak valid." }
        val chat = if (Regex("^-?\\d+$").matches(clean)) {
            call(TdApi.GetChat(clean.toLong()), 30_000)
        } else {
            call(TdApi.SearchPublicChat(clean.replace("https://t.me/", "").replace("@", "")), 30_000)
        }
        return CloudChat(chat.id, chat.id, chat.title, "channel", 1, emptyList(), canPost = true)
    }

    // ----------------------------------------------------------- universal scanner

    private fun parseUniversalCaption(caption: String): ParsedCaption {
        val trimmed = caption.trim()
        if (trimmed.isEmpty()) return ParsedCaption()

        val extractedLabels = LinkedHashSet<String>()
        Regex("-lbl-\\s*(.*?)\\s*-lbl-", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .findAll(trimmed)
            .forEach { m ->
                m.groupValues[1]
                    .split(',', ';', '|', '\n')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { extractedLabels += it }
            }

        var parsedLat: Double? = null
        var parsedLng: Double? = null
        Regex("-latlng\\[\\s*(-?\\d+(?:\\.\\d+)?)\\s*,\\s*(-?\\d+(?:\\.\\d+)?)\\s*]-", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.let { m ->
                val la = m.groupValues[1].toDoubleOrNull()
                val lo = m.groupValues[2].toDoubleOrNull()
                if (la != null && lo != null && la in -90.0..90.0 && lo in -180.0..180.0) {
                    parsedLat = la
                    parsedLng = lo
                }
            }

        // 1) Format JSON (digunakan oleh Unlim atau Nexora/klien cloud lain)
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching {
                val obj = JSONObject(trimmed)
                val folder = sequenceOf("folder", "album", "path", "dir", "directory", "category")
                    .map { obj.optString(it, "") }
                    .firstOrNull { it.isNotBlank() }
                    ?.trim('/')
                val file = sequenceOf("file", "filename", "fileName", "name", "title")
                    .map { obj.optString(it, "") }
                    .firstOrNull { it.isNotBlank() }
                val sha = sequenceOf("sha256", "hash", "sha")
                    .map { obj.optString(it, "") }
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
                val jsonLbl = obj.optString("labels", obj.optString("tags", ""))
                if (jsonLbl.isNotBlank()) {
                    jsonLbl.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { extractedLabels += it }
                }
                if (parsedLat == null && obj.has("lat") && obj.has("lng")) {
                    val la = obj.optDouble("lat", Double.NaN)
                    val lo = obj.optDouble("lng", Double.NaN)
                    if (!la.isNaN() && !lo.isNaN()) {
                        parsedLat = la
                        parsedLng = lo
                    }
                }
                if (folder != null || file != null || sha.isNotEmpty() || extractedLabels.isNotEmpty() || parsedLat != null) {
                    return ParsedCaption(
                        folder = if (folder == "-") "" else folder,
                        file = file,
                        sha256 = sha,
                        labels = extractedLabels.toList(),
                        lat = parsedLat,
                        lng = parsedLng,
                    )
                }
            }
        }

        // 2) Format baris terstruktur Nexora modern & Nexora versi lama / Unlim teks
        var capFolder: String? = null
        var capFile: String? = null
        var capSha = ""
        for (raw in trimmed.split("\n")) {
            val line = raw.trim()
            val low = line.lowercase(Locale.ROOT)
            when {
                low.startsWith("folder:") || low.startsWith("album:") || low.startsWith("path:") || low.startsWith("dir:") -> {
                    val v = line.substringAfter(':').trim().trim('/')
                    capFolder = if (v == "-" || v.equals("root", true)) "" else v
                }
                low.startsWith("file:") || low.startsWith("filename:") || low.startsWith("name:") -> {
                    val v = line.substringAfter(':').trim()
                    if (v.isNotEmpty()) capFile = v
                }
                low.startsWith("sha256:") || low.startsWith("hash:") -> {
                    val v = line.substringAfter(':').trim()
                    if (v.isNotEmpty()) capSha = v
                }
                low.startsWith("label:") || low.startsWith("labels:") || low.startsWith("tag:") || low.startsWith("tags:") -> {
                    val v = line.substringAfter(':').trim()
                    v.split(',', ';', '|').map { it.trim() }.filter { it.isNotEmpty() }.forEach { extractedLabels += it }
                }
            }
        }

        // 3) Kumpulkan semua hashtag (#album_name / #tag) sebagai label dan fallback folder
        Regex("(?:^|\\s)#([A-Za-z0-9_/-]{2,40})").findAll(trimmed).forEach { m ->
            val tag = m.groupValues[1].trim('/')
            if (tag.isNotEmpty()) {
                extractedLabels += tag
                if (capFolder == null) capFolder = tag
            }
        }
        return ParsedCaption(
            folder = capFolder,
            file = capFile,
            sha256 = capSha,
            labels = extractedLabels.toList(),
            lat = parsedLat,
            lng = parsedLng,
        )
    }

    private fun mapMessageToCloudFile(chatId: Long, msg: TdApi.Message): CloudFile? {
        var tdFile: TdApi.File? = null
        var thumbFile: TdApi.File? = null
        var rawName: String? = null
        var rawMime: String? = null
        var caption = ""
        var width = 0
        var height = 0
        var duration = 0
        when (val c = msg.content) {
            is TdApi.MessageDocument -> {
                tdFile = c.document.document
                thumbFile = c.document.thumbnail?.file
                rawName = c.document.fileName
                rawMime = c.document.mimeType
                caption = c.caption?.text.orEmpty()
            }
            is TdApi.MessageVideo -> {
                tdFile = c.video.video
                thumbFile = c.video.thumbnail?.file
                rawName = c.video.fileName
                rawMime = c.video.mimeType?.takeIf { it.isNotEmpty() } ?: "video/mp4"
                width = c.video.width
                height = c.video.height
                duration = c.video.duration
                caption = c.caption?.text.orEmpty()
            }
            is TdApi.MessageAnimation -> {
                tdFile = c.animation.animation
                thumbFile = c.animation.thumbnail?.file
                rawName = c.animation.fileName?.takeIf { it.isNotEmpty() } ?: "animation-${msg.id}.mp4"
                rawMime = c.animation.mimeType?.takeIf { it.isNotEmpty() } ?: "video/mp4"
                width = c.animation.width
                height = c.animation.height
                duration = c.animation.duration
                caption = c.caption?.text.orEmpty()
            }
            is TdApi.MessageAudio -> {
                tdFile = c.audio.audio
                thumbFile = c.audio.albumCoverThumbnail?.file
                val audioTitle = listOf(c.audio.performer, c.audio.title)
                    .filter { !it.isNullOrBlank() }
                    .joinToString(" - ")
                rawName = c.audio.fileName?.takeIf { it.isNotBlank() }
                    ?: if (audioTitle.isNotBlank()) "$audioTitle.mp3" else "audio-${msg.id}.mp3"
                rawMime = c.audio.mimeType?.takeIf { it.isNotEmpty() } ?: "audio/mpeg"
                duration = c.audio.duration
                caption = c.caption?.text.orEmpty()
            }
            is TdApi.MessageVoiceNote -> {
                tdFile = c.voiceNote.voice
                rawName = "voice-${msg.id}.ogg"
                rawMime = c.voiceNote.mimeType?.takeIf { it.isNotEmpty() } ?: "audio/ogg"
                duration = c.voiceNote.duration
                caption = c.caption?.text.orEmpty()
            }
            is TdApi.MessageVideoNote -> {
                tdFile = c.videoNote.video
                thumbFile = c.videoNote.thumbnail?.file
                rawName = "videonote-${msg.id}.mp4"
                rawMime = "video/mp4"
                width = c.videoNote.length
                height = c.videoNote.length
                duration = c.videoNote.duration
            }
            is TdApi.MessagePhoto -> {
                val sizes = c.photo?.sizes
                if (sizes != null && sizes.isNotEmpty()) {
                    val best = sizes.maxByOrNull { it.width.toLong() * it.height }!!
                    tdFile = best.photo; width = best.width; height = best.height
                    thumbFile = sizes.minByOrNull { kotlin.math.abs(it.width - 360) }?.photo ?: best.photo
                }
                rawName = "photo-${msg.id}.jpg"
                rawMime = "image/jpeg"
                caption = c.caption?.text.orEmpty()
            }
            else -> Unit
        }
        val f = tdFile ?: return null

        val parsed = parseUniversalCaption(caption)
        val name = parsed.file?.takeIf { it.isNotEmpty() }
            ?: rawName?.takeIf { it.isNotEmpty() }
            ?: "telegram-file-${msg.id}"
        val guessedMime = rawMime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: mimeFromName(name)
        return CloudFile(
            messageId = msg.id,
            fileId = f.id,
            chatId = chatId,
            name = name,
            mime = guessedMime,
            sizeBytes = if (f.size > 0L) f.size else f.expectedSize,
            dateMs = msg.date * 1000L,
            folder = parsed.folder ?: "",
            sha256 = parsed.sha256,
            width = width,
            height = height,
            durationSec = duration,
            localPath = if (f.local != null && f.local.isDownloadingCompleted) f.local.path else "",
            thumbFileId = thumbFile?.id ?: 0,
            thumbLocalPath = if (thumbFile?.local != null && thumbFile.local.isDownloadingCompleted) thumbFile.local.path else "",
            labels = parsed.labels,
            lat = parsed.lat,
            lng = parsed.lng,
            caption = caption,
        )
    }

    /**
     * Universal Media & Document Scanner:
     * Memindai seluruh dokumen, video, audio, animasi, voice/video note, maupun foto
     * dari Nexora versi terbaru/lama, Unlim, maupun unggahan manual Telegram.
     */
    suspend fun getChatHistory(chatId: Long, limit: Int = 250): List<CloudFile> {
        val maxItems = limit.coerceIn(20, 1000)
        val tdChatId = resolveTargetChatId(chatId)
        val seen = HashSet<Long>()
        val collected = ArrayList<TdApi.Message>()
        var fromId = 0L
        var pages = 0
        while (pages++ < 15 && collected.size < maxItems) {
            val page = call(TdApi.GetChatHistory(tdChatId, fromId, 0, 100, false), 60_000)
            val msgs = page.messages
            if (msgs == null || msgs.isEmpty()) break
            var added = 0
            var minId = Long.MAX_VALUE
            for (m in msgs) {
                if (m.id < minId) minId = m.id
                if (seen.add(m.id)) { collected += m; added++ }
            }
            if (added == 0 || minId == Long.MAX_VALUE) break
            fromId = minId
        }
        return collected.mapNotNull { mapMessageToCloudFile(chatId, it) }
    }

    /**
     * Pencarian langsung ke server Telegram via TDLib searchChatMessages agar berkas lama
     * yang belum sempat ter-scroll tetap ditemukan secara instan.
     */
    suspend fun searchChatMessages(chatId: Long, query: String, limit: Int = 80): List<CloudFile> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty() || _auth.value.ready.not()) return emptyList()
        val tdChatId = resolveTargetChatId(chatId)
        val maxItems = limit.coerceIn(10, 200)
        val seen = HashSet<Long>()
        val out = ArrayList<CloudFile>()
        var fromId = 0L
        var pages = 0
        while (pages++ < 3 && out.size < maxItems) {
            val fn = TdApi.SearchChatMessages().apply {
                this.chatId = tdChatId
                this.topicId = null
                this.query = cleanQuery
                this.senderId = null
                this.fromMessageId = fromId
                this.offset = 0
                this.limit = 50
                this.filter = null
            }
            val found = call(fn, 30_000)
            val msgs = found.messages ?: break
            if (msgs.isEmpty()) break
            var added = 0
            for (m in msgs) {
                if (seen.add(m.id)) {
                    mapMessageToCloudFile(chatId, m)?.let { out += it }
                    added++
                }
            }
            val nextId = found.nextFromMessageId
            if (added == 0 || nextId == 0L || nextId == fromId) break
            fromId = nextId
        }
        return out
    }

    /** Pencarian paralel lintas seluruh channel Telegram yang dicentang pengguna. */
    suspend fun searchAllChannels(
        chatIds: Collection<Long>,
        query: String,
        titleById: Map<Long, String> = emptyMap(),
        defaultChatTitle: String = "Channel",
        perChannelLimit: Int = 60,
    ): List<Pair<String, CloudFile>> = coroutineScope {
        val q = query.trim()
        if (q.isEmpty() || !_auth.value.ready || chatIds.isEmpty()) return@coroutineScope emptyList()
        val sem = Semaphore(3)
        chatIds.distinct().map { cid ->
            async {
                sem.withPermit {
                    val title = titleById[cid] ?: defaultChatTitle
                    runCatching { searchChatMessages(cid, q, perChannelLimit) }
                        .getOrDefault(emptyList())
                        .map { title to it }
                }
            }
        }.awaitAll().flatten()
    }

    // --------------------------------------------------------- transfers

    /** Mengunggah berkas lokal ke channel sebagai dokumen dengan caption format Nexora. */
    suspend fun uploadFile(
        chatId: Long,
        uri: Uri,
        fileName: String,
        folder: String,
        onProgress: (done: Long, total: Long) -> Unit,
    ): UploadResult {
        val stage = File(ctx.cacheDir, "td_upload_stage").also { it.mkdirs() }
        val safeName = fileName.ifEmpty { "file.bin" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val temp = File(stage, "${System.currentTimeMillis()}_$safeName")
        var pendingId = 0L
        var targetChat = 0L
        try {
            targetChat = resolveTargetChatId(chatId)
            val md = MessageDigest.getInstance("SHA-256")
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri).use { input ->
                    if (input == null) throw IOException("Tidak dapat membuka berkas lokal.")
                    FileOutputStream(temp).use { output ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            md.update(buf, 0, n)
                        }
                    }
                }
            }
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            val cleanFolder = folder.trim().trim('/')
            val caption = "NEXORA CLOUD\nFolder: ${cleanFolder.ifEmpty { "/" }}\nFile: $safeName\nSHA256: $sha"

            val doc = TdApi.InputDocument(TdApi.InputFileLocal(temp.absolutePath), null, false)
            val content = TdApi.InputMessageDocument(doc, TdApi.FormattedText(caption, emptyArray<TdApi.TextEntity>()))
            val pending = call(TdApi.SendMessage(targetChat, null, null, null, null, content), 60_000)
            pendingId = pending.id

            val docFileId = (pending.content as? TdApi.MessageDocument)?.document?.document?.id ?: 0
            val waiter = CompletableDeferred<SendOutcome>()
            sendWaiters[pending.id] = waiter
            earlyOutcomes.remove(pending.id)?.let { waiter.complete(it) }
            if (docFileId != 0) progress[docFileId] = { up, _, total -> if (total > 0) onProgress(up, total) }

            val outcome = try {
                withTimeout(2 * 60 * 60 * 1000L) { waiter.await() }
            } finally {
                sendWaiters.remove(pending.id)
                if (docFileId != 0) progress.remove(docFileId)
            }
            if (outcome.error != null) throw IOException(outcome.error)
            val sent = outcome.message
            val finalFileId = (sent?.content as? TdApi.MessageDocument)?.document?.document?.id ?: docFileId
            onProgress(temp.length(), temp.length())
            return UploadResult(sent?.id ?: pending.id, finalFileId, sha, temp.length())
        } catch (e: TimeoutCancellationException) {
            if (pendingId != 0L && targetChat != 0L) {
                withContext(NonCancellable) {
                    runCatching { call(TdApi.DeleteMessages(targetChat, longArrayOf(pendingId), true)) }
                }
            }
            throw IOException("Unggahan Telegram timeout.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            if (pendingId != 0L && targetChat != 0L) {
                withContext(NonCancellable) {
                    runCatching { call(TdApi.DeleteMessages(targetChat, longArrayOf(pendingId), true)) }
                }
            }
            throw e
        } finally {
            temp.delete()
        }
    }

    suspend fun readHeaderBytes(fileId: Int, localPath: String, byteCount: Int = 32): ByteArray? = withContext(Dispatchers.IO) {
        if (localPath.isNotEmpty()) {
            val f = File(localPath)
            if (f.isFile) {
                return@withContext runCatching {
                    f.inputStream().use { input ->
                        val arr = ByteArray(byteCount)
                        val n = input.read(arr)
                        if (n > 0) arr.copyOf(n) else null
                    }
                }.getOrNull()
            }
        }
        if (fileId <= 0) return@withContext null
        runCatching {
            val td = call(TdApi.DownloadFile(fileId, 16, 0L, 64L, true), 15_000)
            val path = td.local?.path.orEmpty()
            if (path.isNotEmpty() && File(path).isFile) {
                File(path).inputStream().use { input ->
                    val arr = ByteArray(byteCount)
                    val n = input.read(arr)
                    if (n > 0) arr.copyOf(n) else null
                }
            } else null
        }.getOrNull()
    }

    suspend fun downloadFile(
        fileId: Int,
        fileName: String,
        mimeType: String,
        saveToDownloads: Boolean,
        overrideTreeUri: String? = null,
        onProgress: (done: Long, total: Long) -> Unit,
    ): DownloadResult {
        require(fileId > 0) { "TDLib fileId tidak valid." }
        progress[fileId] = { _, down, total -> if (total > 0) onProgress(down, total) }
        try {
            val td = call(TdApi.DownloadFile(fileId, 32, 0L, 0L, true), 3_600_000)
            val path = td.local?.path.orEmpty()
            if (path.isEmpty()) throw IOException("Berkas hasil unduhan TDLib belum tersedia di disk.")
            val f = File(path)
            if (!f.isFile) throw IOException("Berkas TDLib tidak ditemukan: $path")
            val saved = if (saveToDownloads) {
                withContext(Dispatchers.IO) {
                    com.nexoracloud.app.util.copyToDownloads(
                        ctx = ctx,
                        src = f,
                        fileName = fileName,
                        mimeType = mimeType,
                        overrideTreeUri = overrideTreeUri,
                    )
                }
            } else ""
            onProgress(f.length(), f.length())
            return DownloadResult(f.absolutePath, saved, f.length())
        } finally {
            progress.remove(fileId)
        }
    }

    suspend fun downloadFile(
        fileId: Int,
        fileName: String,
        mimeType: String,
        saveToDownloads: Boolean,
        onProgress: (done: Long, total: Long) -> Unit,
    ): DownloadResult = downloadFile(fileId, fileName, mimeType, saveToDownloads, null, onProgress)

    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        val tdChat = resolveTargetChatId(chatId)
        call(TdApi.DeleteMessages(tdChat, messageIds.toLongArray(), true))
    }
}
