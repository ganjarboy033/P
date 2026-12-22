# Nexora Cloud — Native (`v8.0.0-native`)

Aplikasi galeri & penyimpanan cloud multi-sumber berbasis **Kotlin + Jetpack Compose + Material Design 3** dengan Glass UI dan dukungan mode Terang/Gelap (`com.nexoracloud.app`).

## Fitur Utama

### 1. Galeri Terpadu & Nexora Cosmic Storage Orbit
- **Sumber Terintegrasi**: Beralih mulus antara **Lokal**, **Google Drive**, **GitHub**, dan **Telegram Cloud** (serta integrasi **Google Photos**) dengan menekan lama tab **Foto** atau mengetuk ikon sumber di dalam kolom pencarian.
- **Tata Letak Konsisten 4 Tab**: Tab **Foto**, **Aman**, **Album**, dan **Cari** tersedia di seluruh sumber (Lokal maupun Cloud) dengan placeholder pencarian adaptif (`Cari di Nexora Cloud`, `Cari di Google Drive`, `Cari di GitHub`, `Cari di Telegram Cloud`).
- **Aksi Batch & Konfirmasi Geser (Slide-to-Delete)**: Seleksi banyak file di tab/partisi mana pun dengan tombol Hapus permanen yang dilindungi modal konfirmasi geser dari kiri ke kanan.
- **Skeleton Shimmer**: Animasi memuat bertuliskan **NEXORA CLOUD** yang mengikuti tema aktif saat mengambil indeks media cloud.

### 2. Autentikasi Google OAuth Instan, Telegram & Multi-Channel
- **Google Account Picker + Custom OAuth**: Login instan ke Google Drive & Google Photos lewat pemilih akun Google resmi, token auto-refresh (`oauth_auto_refresh`), konfigurasi `Client ID / Secret / Redirect URI` kustom di Setelan, serta dukungan input token manual.
- **Zero Pre-Auth Leak & Wajib OTP Telegram**: Rilis bersih tanpa sesi atau kredensial bawaan developer; login wajib melalui `API ID` + `API Hash` -> **Nomor Telepon (`WaitPhoneNumber`)** -> **Kode OTP (`WaitCode`)** -> **2FA (`WaitPassword`, jika aktif)** hingga `Ready`, dengan tombol dinamis **"Logout Akun [Nama / +62xxx]"**.
- **Multi-Channel Baca & Tulis Fleksibel**: Filter **Tujuan Unggah (Tulis)** & daftar centang multi-channel untuk menggabungkan beberapa channel Telegram sekaligus lengkap dengan lencana nama channel asal serta pemindai universal berbasis validasi **Magic Bytes**.

### 3. Transfer Latar Belakang Anti-Kill & Retry Otomatis
- **Hybrid Foreground Service + WorkManager**: Upload & download lintas cloud tetap berjalan hingga selesai walau layar mati atau aplikasi disapu dari Recent Apps, lengkap dengan notifikasi progres persisten (bar progres, persentase, kecepatan, tombol Jeda/Lanjutkan/Batal) yang tersinkron dengan layar Transfer.
- **Auto-Retry HTTP & OAuth**: Koneksi gagal otomatis dicoba ulang 3x dengan *exponential backoff*, disertai banner pengecualian hemat baterai & MIUI/HyperOS Autostart.

### 4. Brankas "Aman" Multi-Partisi, Debug RAM & Feature Switches
- **Safe Folder Multi-Partisi**: Partisi terpisah untuk **Lokal**, **Google Drive**, **Google Photos**, **GitHub**, **Telegram**, dan **Lainnya** dengan sistem **Master PIN** atau **Sandi Berbeda per Partisi**, serta isolasi total dari galeri utama via *Safe Registry* terenkripsi.
- **Enkripsi Portabel Ringan**: Media lokal menggunakan **XOR Header Obfuscation** (`.nxenc`) atau **ZIP Store berpassword** agar cepat & mudah didekripsi di luar aplikasi, sementara media cloud diisolasi tanpa mengunduh/mengunggah ulang file asli.
- **Debug RAM Monitor & Sakelar Fitur ON/OFF**: Pantau penggunaan RAM real-time (Java Heap, Native PSS, Sistem, GC) beserta Mini RAM HUD mengambang, dan kendalikan seluruh modul utama melalui sakelar ON/OFF persisten di Pengaturan.
- **Tema Glass UI, Backup & Tentang Aplikasi**: 8 paket tema Glass UI, Auto-Backup terjadwal, ekspor/impor `.nexora`, serta kartu profil pengembang **GANDZAR** bergaya frosted glass.

## Cara Build

1. **Siapkan TDLib prebuilt** (otomatis dijalankan oleh task Gradle `preBuild` / `fetchTdlib`):
   ```bash
   ./scripts/fetch-tdlib.sh
   ```
2. **Build APK Release / Debug**:
   ```bash
   ./gradlew assembleRelease
   ```
   Output APK berada di `app/build/outputs/apk/release/app-release.apk` (atau `app/build/outputs/apk/debug/app-debug.apk` untuk `assembleDebug`).
3. **CI / GitHub Actions**: Workflow tersedia di `.github/workflows/build.yml`.

## Catatan Penting
- Token akses OAuth Google Drive & Google Photos bersifat sementara (±1 jam).
- API Google Photos Library v1 tidak mendukung penghapusan media jarak jauh (aksi *Pindah* ke cloud lain tidak tersedia dari Google Photos, gunakan *Salin*).
- GitHub Contents API membatasi ukuran unggahan langsung hingga ±25 MB per berkas.
- Pemulihan file dari Brankas ke galeri media perangkat membutuhkan Android 10+.
