package com.nexoracloud.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.Graph
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.CloudStatusPill
import com.nexoracloud.app.ui.components.ExpandableAdvancedDrawer
import com.nexoracloud.app.ui.components.GlassField
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.QrCode
import com.nexoracloud.app.ui.components.SaveSessionSwitchRow
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import kotlinx.coroutines.launch

private fun stepOrder(step: String) = when (step) {
    "WaitTdlibParameters" -> 1
    "WaitPhoneNumber" -> 2
    "WaitQr" -> 3
    "WaitCode" -> 3
    "WaitPassword" -> 4
    "WaitRegistration" -> 4
    "Ready" -> 5
    else -> 0
}

private fun stepBadge(step: String) = when (step) {
    "WaitPhoneNumber" -> "Verifikasi Nomor Telepon"
    "WaitCode" -> "Verifikasi Kode OTP"
    "WaitQr" -> "Tautkan Perangkat QR"
    "WaitPassword" -> "Kata Sandi 2 Langkah (2FA)"
    "WaitRegistration" -> "Registrasi Akun Baru"
    "WaitTdlibParameters" -> "Menghubungkan ke server Telegram…"
    "LoggingOut" -> "Keluar & membersihkan sesi…"
    "Ready" -> "Terhubung"
    else -> "Masuk dengan Nomor HP / QR"
}

@Composable
fun TelegramLoginScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit, onDone: () -> Unit) {
    val t = Nx.tokens
    val ctx = LocalContext.current
    val auth by Graph.td.auth.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    var apiId by remember(auth.step) { mutableStateOf(settings.apiId) }
    var apiHash by remember(auth.step) { mutableStateOf(settings.apiHash) }
    var phone by remember { mutableStateOf(auth.phone) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var last by remember { mutableStateOf("") }
    var showAdvanced by remember { mutableStateOf(false) }
    var saveSession by remember { mutableStateOf(settings.isSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM)) }
    var pendingPhoneStart by remember { mutableStateOf(false) }
    var pendingQrStart by remember { mutableStateOf(false) }
    var localHint by remember { mutableStateOf<String?>(null) }

    var pxType by remember { mutableStateOf(settings.proxyType) }
    var pxHost by remember { mutableStateOf(settings.proxyHost) }
    var pxPort by remember { mutableStateOf(settings.proxyPort) }
    var pxUser by remember { mutableStateOf(settings.proxyUser) }
    var pxPass by remember { mutableStateOf(settings.proxyPass) }
    var pxSecret by remember { mutableStateOf(settings.proxySecret) }

    LaunchedEffect(auth.step) {
        if (auth.step == "Ready") {
            settings.markTelegramSessionVerified(true)
            onDone()
        } else if (auth.step == "WaitPhoneNumber") {
            if (pendingQrStart) {
                pendingQrStart = false
                runCatching { Graph.td.requestQr() }
                    .onFailure { Toast.makeText(ctx, it.message ?: "Gagal meminta QR", Toast.LENGTH_LONG).show() }
                busy = false
            } else if (pendingPhoneStart && phone.isNotBlank()) {
                pendingPhoneStart = false
                runCatching { Graph.td.submitPhone(phone) }
                    .onFailure { Toast.makeText(ctx, it.message ?: "Gagal mengirim OTP", Toast.LENGTH_LONG).show() }
                busy = false
            }
        }
    }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            busy = true
            localHint = null
            try {
                block()
            } catch (e: Exception) {
                Toast.makeText(ctx, e.message ?: "Terjadi kesalahan", Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    fun startWithPhoneOrQr(useQr: Boolean) {
        val cleanId = apiId.trim()
        val cleanHash = apiHash.trim()
        val idNum = cleanId.toIntOrNull() ?: 0
        if (idNum <= 0 || cleanHash.length != 32) {
            showAdvanced = true
            localHint = "Masukkan API ID & API Hash Telegram Anda (32 karakter) dari my.telegram.org di panel Kustomisasi di bawah agar sesi terenkripsi dapat dimulai."
            return
        }
        if (!useQr && phone.isBlank()) {
            localHint = "Masukkan nomor telepon Telegram lengkap dengan kode negara (contoh: +62812xxxx)."
            return
        }
        localHint = null
        pendingQrStart = useQr
        pendingPhoneStart = !useQr
        busy = true
        scope.launch {
            runCatching {
                settings.markTelegramSessionVerified(false)
                settings.setTelegramCreds(cleanId, cleanHash)
                settings.setProxy(pxType, pxHost, pxPort, pxUser, pxPass, pxSecret)
                Graph.td.start(idNum, cleanHash, proxy = settings.proxyConfig())
            }.onFailure { e ->
                busy = false
                pendingQrStart = false
                pendingPhoneStart = false
                Toast.makeText(ctx, e.message ?: "Gagal memulai TDLib", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Masuk Telegram", onBack)
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = padding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stepBadge(auth.step), color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                CloudStatusPill(connected = auth.ready, label = auth.accountSummary())
            }

            AnimatedContent(
                targetState = auth.step,
                label = "loginStep",
                transitionSpec = {
                    if (t.motion == MotionLevel.OFF) fadeIn() togetherWith fadeOut()
                    else {
                        val fwd = stepOrder(targetState) >= stepOrder(initialState)
                        (slideInHorizontally { if (fwd) it / 3 else -it / 3 } + fadeIn()) togetherWith
                            (slideOutHorizontally { if (fwd) -it / 3 else it / 3 } + fadeOut())
                    }
                },
            ) { step ->
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (step) {
                        "WaitTdlibParameters", "LoggingOut" -> {
                            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                                Row(
                                    Modifier.padding(22.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    CircularProgressIndicator(Modifier.size(26.dp), color = t.accent, strokeWidth = 2.5.dp)
                                    Text(
                                        if (step == "LoggingOut") "Mengakhiri sesi dan menghapus data lokal…" else "Menyiapkan verifikasi nomor telepon…",
                                        color = t.palette.text,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        "WaitPhoneNumber" -> {
                            Intro("Nomor telepon", "Masukkan nomor Telegram Anda dengan kode negara, mis. +62812xxxx.")
                            GlassField(phone, { phone = it }, "Nomor telepon (+62...)", keyboardType = KeyboardType.Phone)
                            PrimaryButton(
                                text = "Kirim kode OTP",
                                onClick = { run { Graph.td.submitPhone(phone) } },
                                modifier = Modifier.testTag("tg_submit_phone"),
                                loading = busy,
                                enabled = phone.isNotBlank(),
                            )
                            PrimaryButton("Masuk dengan kode QR", { run { Graph.td.requestQr() } }, tonal = true, enabled = !busy)
                        }
                        "WaitCode" -> {
                            Intro("Kode verifikasi OTP", "Kode OTP dikirim ke aplikasi Telegram atau SMS untuk ${auth.phone}.")
                            GlassField(code, { code = it }, "Kode OTP", keyboardType = KeyboardType.NumberPassword)
                            PrimaryButton(
                                text = "Verifikasi",
                                onClick = { run { Graph.td.submitCode(code) } },
                                modifier = Modifier.testTag("tg_submit_code"),
                                loading = busy,
                                enabled = code.isNotBlank(),
                            )
                        }
                        "WaitQr" -> {
                            Intro("Pindai dengan HP lain", "Di Telegram HP lain: Pengaturan → Perangkat → Hubungkan perangkat, lalu pindai kode ini.")
                            if (auth.qrLink.isNotEmpty()) {
                                QrCode(auth.qrLink, Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally))
                            }
                            PrimaryButton("Mulai ulang", {
                                settings.clearTelegramAuthData()
                                Graph.td.resetSession()
                            }, tonal = true)
                        }
                        "WaitPassword" -> {
                            Intro("Verifikasi 2 langkah", if (auth.passwordHint.isNotEmpty()) "Petunjuk: ${auth.passwordHint}" else "Masukkan kata sandi 2FA akun Telegram Anda.")
                            GlassField(password, { password = it }, "Kata sandi 2FA", password = true)
                            PrimaryButton(
                                text = "Masuk",
                                onClick = { run { Graph.td.submitPassword(password) } },
                                modifier = Modifier.testTag("tg_submit_password"),
                                loading = busy,
                                enabled = password.isNotEmpty(),
                            )
                        }
                        "WaitRegistration" -> {
                            Intro("Akun baru", "Nomor ini belum terdaftar. Lengkapi nama untuk membuat akun.")
                            GlassField(first, { first = it }, "Nama depan")
                            GlassField(last, { last = it }, "Nama belakang (opsional)")
                            PrimaryButton("Daftar", { run { Graph.td.registerUser(first, last) } }, loading = busy, enabled = first.isNotBlank())
                        }
                        "Ready" -> Intro("Terhubung", "Sesi terverifikasi. Mengalihkan ke Nexora Cloud…")
                        else -> {
                            Intro(
                                "Masuk dengan Nomor Telegram",
                                "Masukkan nomor telepon (+62…) untuk menerima kode OTP atau pindai QR. Parameter teknis berada di panel lipat di bawah.",
                            )
                            GlassField(phone, { phone = it }, "Nomor telepon (+62...)", keyboardType = KeyboardType.Phone)
                            PrimaryButton(
                                text = "Kirim kode OTP",
                                onClick = { startWithPhoneOrQr(useQr = false) },
                                modifier = Modifier.testTag("tg_connect_button"),
                                loading = busy,
                                enabled = phone.isNotBlank(),
                            )
                            PrimaryButton(
                                text = "Masuk dengan kode QR",
                                onClick = { startWithPhoneOrQr(useQr = true) },
                                tonal = true,
                                enabled = !busy,
                            )
                        }
                    }

                    SaveSessionSwitchRow(
                        label = "Simpan Sesi Telegram",
                        subtitle = if (saveSession) "Aktif — sesi TDLib terenkripsi sehingga tidak perlu OTP ulang."
                        else "Nonaktif — RAM/sesi sementara; bersih total saat aplikasi ditutup.",
                        checked = saveSession,
                        testTag = "tg_save_session_switch",
                        onCheckedChange = {
                            saveSession = it
                            settings.setSaveSessionProvider(SettingsStore.PROVIDER_TELEGRAM, it)
                        },
                    )

                    if (step !in setOf("WaitCode", "WaitPassword", "WaitRegistration", "Ready", "LoggingOut")) {
                        ExpandableAdvancedDrawer(
                            title = "Kustomisasi API ID / API Hash / Proxy",
                            expanded = showAdvanced,
                            testTag = "tg_advanced_drawer",
                            onToggle = { showAdvanced = !showAdvanced },
                        ) {
                            Text(
                                "Dapatkan API ID & API Hash pribadi gratis dari my.telegram.org → API development tools.",
                                color = t.palette.muted,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                            )
                            GlassField(apiId, { apiId = it.filter(Char::isDigit) }, "API ID", keyboardType = KeyboardType.Number)
                            GlassField(apiHash, { apiHash = it.trim() }, "API Hash (32 karakter)")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf("none" to "Tanpa Proxy", "socks5" to "SOCKS5", "mtproto" to "MTProto").forEach { (id, label) ->
                                    val sel = pxType == id
                                    Box(
                                        Modifier.weight(1f).height(44.dp).clip(CircleShape)
                                            .background(if (sel) t.accent else t.accent.copy(alpha = 0.12f))
                                            .pressable { pxType = id },
                                        contentAlignment = Alignment.Center,
                                    ) { Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                                }
                            }
                            if (pxType != "none") {
                                GlassField(pxHost, { pxHost = it }, "Host / IP server")
                                GlassField(pxPort, { pxPort = it.filter(Char::isDigit) }, "Port", keyboardType = KeyboardType.Number)
                                if (pxType == "socks5") {
                                    GlassField(pxUser, { pxUser = it }, "Username (opsional)")
                                    GlassField(pxPass, { pxPass = it }, "Password (opsional)", password = true)
                                } else {
                                    GlassField(pxSecret, { pxSecret = it }, "Secret MTProto")
                                }
                            }
                            PrimaryButton(
                                text = "Simpan API & Reset Sesi",
                                onClick = {
                                    settings.setTelegramCreds(apiId, apiHash)
                                    settings.setProxy(pxType, pxHost, pxPort, pxUser, pxPass, pxSecret)
                                    Toast.makeText(ctx, "Konfigurasi TDLib disimpan", Toast.LENGTH_SHORT).show()
                                },
                                tonal = true,
                                enabled = apiId.isNotBlank() && apiHash.length == 32,
                            )
                        }
                    }

                    localHint?.let { hint ->
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Text(hint, color = Color(0xFFF59E0B), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                    if (auth.error.isNotEmpty()) {
                        GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Text(auth.error, color = Color(0xFFDC2626), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Intro(title: String, body: String) {
    val t = Nx.tokens
    Column(Modifier.padding(vertical = 6.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
        Text(body, color = t.palette.muted, fontSize = 14.sp)
    }
}
