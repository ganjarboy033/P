# Nexora Cloud ID (v10.0.0)

Nexora Cloud ID adalah aplikasi Android canggih berbasis Kotlin dan Jetpack Compose dengan antarmuka Material Design 3 (Lavender Photos UI) yang dirancang untuk manajemen galeri multi-cloud terpadu, penyimpanan aman terenkripsi, dan transfer file lintas cloud secara real-time.

---

## 🌟 Fitur Utama (v10.0.0)

### 1. Manajemen Multi-Cloud Terpadu
- **Telegram (TDLib):** Akses penuh ke cloud Telegram (Saved Messages/Chat Cloud) dengan login cepat via QR Code atau Nomor Telepon + OTP + 2FA.
- **Google Drive:** Jelajahi, unggah, unduh, dan kelola file & folder langsung di Google Drive Anda dengan autentikasi OAuth resmi & manajemen scope otomatis.
- **Google Photos:** Integrasi dengan Google Photos Picker API resmi (`photospicker.googleapis.com`) dan scope khusus (`photospicker.mediaitems.readonly`, `photoslibrary.appendonly`) untuk galeri foto dan video tanpa error HTTP 403.
- **GitHub Storage:** Sinkronisasi file dan galeri langsung ke repository GitHub pilihan Anda menggunakan Personal Access Token (PAT) atau GitHub OAuth.

### 2. Sesi & Kemanan Tingkat Lanjut (Session Vault)
- **Isolasi Sesi Per Penyedia Cloud:** Setiap layanan cloud (Telegram, Google Drive, Google Photos, GitHub) memiliki status koneksi dan token yang terisolasi independen.
- **Toggle "Simpan Sesi" (ON/OFF):** 
  - **ON (Default):** Menyimpan kredensial dan token secara aman dan terenkripsi menggunakan **AndroidKeyStore (AES-256-GCM)** sehingga pengguna tidak perlu login ulang setiap membuka aplikasi.
  - **OFF:** Menjaga privasi penuh dengan menyimpan sesi hanya di memori aktif (RAM) selama aplikasi berjalan, otomatis bersih saat aplikasi ditutup.
- **Tombol Logout & Hapus Sesi Eksplisit:** Memungkinkan pemutusan koneksi per layanan cloud dengan satu ketukan.

### 3. Galeri Pintar & Multi-Sumber
- Tampilan grid responsif dengan pratinjau media berkecepatan tinggi menggunakan Coil.
- Filter otomatis berdasarkan kategori media (Foto, Video, Audio, Dokumen).
- Pencarian cerdas, urutkan berdasarkan ukuran/tanggal, dan mode seleksi massal.

### 4. Vault & Brankas Aman Terenkripsi
- Brankas file lokal dengan enkripsi lapis baja untuk menyembunyikan dan mengamankan file sensitif.
- Dukungan autentikasi Biometrik (Sidik Jari / Face Unlock).

### 5. Transfer Lintas Cloud & Auto Backup
- Transfer file antar cloud (misal: Google Drive ke Telegram, atau Telegram ke GitHub) secara asinkron di latar belakang menggunakan Foreground Service (`WorkManager`).
- Penjadwalan Auto-Backup otomatis untuk memastikan data Anda selalu aman.

### 6. Mode Debug & Pemantauan RAM Real-Time
- Panel Debug lengkap untuk memantau status jaringan, log aplikasi, versi SDK, dan **penggunaan memori RAM** secara real-time.

---

## 🚀 Panduan Memulai & Instalasi
1. Clone repository:
   ```bash
   git clone https://github.com/ganjarboy033/NEXSORA-CLOUD-ID.git
   ```
2. Buka proyek di Android Studio (Koala / Ladybug atau versi terbaru).
3. Pastikan NDK dan SDK 35 terinstal.
4. Jalankan perintah `./scripts/fetch-tdlib.sh` jika diperlukan untuk mengunduh pustaka TDLib ARM64.
5. Build dan jalankan aplikasi pada perangkat Android atau Emulator (Min SDK 26, Target SDK 35).

---
© 2026 Nexora Cloud ID Team. All rights reserved.
