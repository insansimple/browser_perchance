# Rust Maker Browser — Android

Versi Android dari browser Windows Rust Maker (WebView2/tao/wry).
Shell browser-nya file yang sama persis, `browser.html`: tab ala Chrome
(bisa tambah, tutup, dan drag-reorder), URL bar dengan overlay
saran/bookmark/riwayat, tombol back/forward/reload/home, panel unduhan,
serta situs internal `rust-maker.app` dengan halaman `/`, `/output`,
dan `/newtab`.

Perbedaannya hanya di host-nya:

- **Desktop**: Rust + tao + WebView2 (2 WebView: shell + konten).
- **Android (repo ini)**: Kotlin + Android WebView (juga 2 WebView:
  shell `browser.html` di atas, konten situs eksternal top-level di
  bawah toolbar). Situs eksternal dimuat top-level, bukan iframe,
  karena Google dkk. menolak di-embed lewat `X-Frame-Options`.
- Protokol IPC dari `browser.html` tidak berubah
  (`rust-maker-load:`, `rust-maker-hide:`, `back/forward/reload`) —
  di Android `window.ipc` diimplementasikan sebagai
  `JavascriptInterface` bernama `ipc`.

## Fitur khusus Android

- Tombol Back HP mengikuti riwayat tab (bukan langsung keluar aplikasi).
- `window.open` / tautan target "_blank" dibuka di tab yang sama.
- Upload file dari situs (file chooser Android).
- Unduhan jaringan lewat DownloadManager (muncul di notifikasi sistem
  dan folder `Downloads`, tercatat di panel Unduhan browser).
- Unduhan `blob:`/`data:` disimpan lewat MediaStore ke folder Downloads.
- Tautan non-HTTP (`tel:`, `mailto:`, `intent:`, market, dll.) diteruskan
  ke aplikasi terkait.
- Halaman error bawaan bila situs tidak terjangkau / sertifikat SSL invalid.
- Shortcut keyboard fisik: Ctrl+L (fokus URL bar), Ctrl+T (tab baru),
  Ctrl+R (reload), Ctrl+W (tutup tab).
- Minimum Android 7.0 (API 24). Situs HTTP biasa tetap boleh dibuka.

## Cara memasang (tanpa build sendiri)

1. Buka tab **Actions** di repo ini, pilih run workflow
   **Build Android APK** terbaru yang berstatus sukses.
2. Bagian **Artifacts** → unduh `rust-maker-browser-android-debug`.
3. Ekstrak ZIP-nya, kirim `app-debug.apk` ke HP, lalu ketuk untuk memasang
   (izinkan "install dari sumber tidak dikenal" bila diminta).
   APK debug langsung bisa dipasang; APK release butuh signing
   (lihat bawah) agar bisa dipasang.

## Build sendiri

Butuh JDK 17 dan Android SDK 35. Cara termudah: buka folder ini di
**Android Studio**, tunggu Gradle sync, lalu Run / Build → Build APK.
Lewat terminal:

    gradlew.bat assembleDebug     (Windows)
    ./gradlew assembleDebug       (Linux/macOS)

Hasilnya: `app\build\outputs\apk\debug\app-debug.apk`.
Di Windows, klik dua kali `build-apk.bat` — APK akan disalin ke
folder `dist\rust-maker-browser.apk`.

## Build otomatis GitHub Actions

Workflow `.github/workflows/build-android.yml` berjalan di
`ubuntu-latest` setiap push ke `main` (dan bisa dijalankan manual dari
tab Actions): memasang Java 17 + Android SDK, menjalankan
`assembleDebug` dan `assembleRelease`, lalu mengunggah kedua APK
sebagai artifact.

### Signing release (opsional)

Tanpa secret berikut, APK release berstatus unsigned
(`app-release-unsigned.apk`, tidak bisa dipasang). Untuk menandatangani
secara otomatis, tambahkan secret repo (Settings → Secrets and
variables → Actions):

| Secret | Isi |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | File keystore `.keystore` yang di-base64 |
| `ANDROID_STORE_PASSWORD` | Password keystore |
| `ANDROID_KEY_ALIAS` | Alias key di dalam keystore |
| `ANDROID_KEY_PASSWORD` | Password key tersebut |

Contoh membuat base64 keystore (Linux/macOS/Git Bash):

    base64 -w 0 release.keystore

Di PowerShell:

    [Convert]::ToBase64String([IO.File]::ReadAllBytes("release.keystore"))

Untuk build lokal, buat file `keystore.properties` di folder project
(sudah masuk `.gitignore`, jangan pernah di-commit):

    storeFile=C:\path\release.keystore
    storePassword=...
    keyAlias=...
    keyPassword=...

Keystore yang hilang tidak bisa diganti untuk update aplikasi yang sama
di Play Store — simpan baik-baik dan jangan commit ke repo (sudah
di-ignore: `*.keystore`, `*.jks`, `keystore.properties`, folder `signing/`).

## Struktur project

    app/src/main/java/app/rustmaker/browser/MainActivity.kt
        -> host Android: dua WebView, IPC, unduhan, file chooser, popup
    app/src/main/assets/browser.html
        -> shell browser (sama dengan versi desktop, + viewport mobile,
           helper tombol Back, dan unduhan blob via bridge hostDl)
    app/src/main/res/       -> layout, tema, ikon launcher per densitas
    app/build.gradle.kts    -> konfigurasi aplikasi + signing opsional
    build-apk.bat           -> build APK sekali klik di Windows
    .github/workflows/build-android.yml -> build APK otomatis di GitHub

## Catatan / batasan (sama seperti versi desktop)

- Tab, bookmark, dan riwayat masih disimpan di memori — hilang saat
  aplikasi ditutup. Unduhan yang sudah tersimpan di folder Downloads
  tetap ada.
- Satu WebView konten dipakai bersama semua tab, jadi berpindah ke tab
  lain yang berisi situs eksternal akan memuat ulang halamannya.
- Overlay omnibox dan panel unduhan berada di WebView shell; saat situs
  eksternal aktif WebView shell setinggi toolbar sehingga overlay yang
  menjorok ke bawah bisa terpotong.

## Pindah dari repo versi Windows

Repo ini adalah kelanjutan dari versi desktop (Rust + WebView2).
Sebelum menimpa branch `main` dengan isi repo ini, disarankan membuat
branch/tag arsip, misalnya `desktop-windows`, dari commit terakhir
versi desktop — supaya build `.exe` lama tetap bisa diakses dari
tab Actions.
