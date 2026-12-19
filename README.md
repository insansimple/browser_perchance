# RustBrowser — Android

Browser Android lengkap berbasis Kotlin + Android WebView, hasil perubahan
dari browser Windows Rust Maker (WebView2/tao/wry). Shell-nya file yang
sama, `browser.html`: tab ala Chrome (bisa tambah, tutup, dan
drag-reorder), URL bar dengan overlay saran/bookmark/riwayat, tombol
beranda di toolbar (navigasi lain di menu titik tiga), panel unduhan, serta situs internal
`rustbrowser.app` dengan halaman `/`, `/output`, dan `/newtab`.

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

## Fitur

- **Tab tersimpan otomatis** — tab (termasuk riwayat back/forward per tab),
  bookmark, riwayat omnibox, daftar unduhan, mesin telusur pilihan, dan
  mode desktop dipersistensikan lewat bridge `hostStore`
  (SharedPreferences), jadi masih ada setelah aplikasi ditutup/dibuka lagi.
- **Omnibox pintar** — ketik URL langsung membuka situsnya; ketik kata
  biasa langsung mencari di web. Kata khusus `output` dan `newtab`
  membuka halaman internal. Bisa pilih mesin telusur Google /
  DuckDuckGo / Bing di menu ⋮. Navigasi overlay dengan keyboard
  (↑/↓ + Enter) juga bisa.
- **Menu ⋮ lengkap**: kembali, maju, muat ulang, bookmark halaman ini,
  tab baru, mode desktop (user-agent desktop,
  tersimpan), cari di halaman (Ctrl+F), perbesar/perkecil halaman,
  bagikan halaman, salin URL, buka di browser lain, bersihkan daftar
  unduhan, bersihkan riwayat & bookmark, tutup semua tab.
- **Shortcut keyboard fisik**: Ctrl+L (fokus URL bar), Ctrl+T (tab baru),
  Ctrl+R (reload), Ctrl+W (tutup tab), Ctrl+F (cari di halaman),
  Ctrl++ / Ctrl+− (zoom).
- Tombol Back HP mengikuti riwayat tab (bukan langsung keluar aplikasi).
- `window.open` / tautan target "_blank" dibuka di tab yang sama.
- Upload file dari situs (file chooser Android).
- Unduhan jaringan lewat DownloadManager (muncul di notifikasi sistem
  dan folder `Downloads`, tercatat di panel Unduhan browser).
- Unduhan `blob:`/`data:` disimpan lewat MediaStore ke folder Downloads.
- Tautan non-HTTP (`tel:`, `mailto:`, `intent:`, market, dll.) diteruskan
  ke aplikasi terkait.
- URL `localhost` / IP privat pengembangan dibuka lewat HTTP, situs publik
  lewat HTTPS. Cleartext diizinkan hanya untuk host di
  `network_security_config.xml` (localhost, 10.0.2.2, 10.0.3.2, router
  192.168.0.1/1.1 — tambahkan IP LAN Anda sendiri di sana bila perlu);
  konten campuran ditolak.
- Halaman error bawaan (dengan tombol Muat ulang) bila situs tidak
  terjangkau / sertifikat SSL invalid.
- Situs eksternal hanya diberi bridge unduhan `hostDl` yang tergerbang:
  panggilan dari JavaScript situs hanya diterima bila sebelumnya ada
  peristiwa unduhan blob nyata dari WebView untuk URL yang sama (sekali
  pakai, kedaluwarsa 60 detik, maks. ~25 MB); bridge kontrol browser
  (`ipc`, `hostStore`) hanya ada di shell.
- Shell dilayani dari origin HTTPS virtual
  (`https://appassets.androidplatform.net/assets/browser.html` lewat
  `shouldInterceptRequest`), jadi WebView shell tidak memerlukan akses
  file universal. Backup aplikasi dimatikan (`allowBackup=false`) dan
  receiver selesai-unduh tidak exported.
- Bila renderer WebView mati (mis. situs berat kehabisan memori),
  WebView yang bersangkutan dibuat ulang otomatis
  (`onRenderProcessGone`) dan halaman dimuat ulang.
- Minimum Android 7.0 (API 24). Situs HTTP biasa tetap boleh dibuka
  hanya bila host-nya terdaftar di `network_security_config.xml`.

## Cara memasang (tanpa build sendiri)

1. Buka tab **Actions** di repo ini, pilih run workflow
   **Build Android APK** terbaru yang berstatus sukses.
2. Bagian **Artifacts** → unduh `rustbrowser-android-debug`.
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
folder `dist\RustBrowser.apk`.

## Build otomatis GitHub Actions

Workflow `.github/workflows/build-android.yml` berjalan di
`ubuntu-latest` setiap push ke `main` (dan bisa dijalankan manual dari
tab Actions): memasang Java 17, memasang komponen Android SDK 35
(`platforms;android-35` + `build-tools;35.0.0` via sdkmanager),
menjalankan `assembleDebug` dan `assembleRelease`, lalu mengunggah
kedua APK sebagai artifact (`rustbrowser-android-debug` dan
`rustbrowser-android-release`).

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
        -> host Android: dua WebView, IPC, bridge store/desktop/share/find,
           unduhan, file chooser, popup
    app/src/main/assets/browser.html
        -> shell browser (sama dengan versi desktop, + viewport mobile,
           helper tombol Back, unduhan blob via bridge hostDl, persistensi
           state via hostStore, menu, pencarian web)
    app/src/main/res/       -> layout, tema, ikon launcher per densitas
    app/build.gradle.kts    -> konfigurasi aplikasi + signing opsional
    build-apk.bat           -> build APK sekali klik di Windows
    .github/workflows/build-android.yml -> build APK otomatis di GitHub

## Catatan / batasan

- Satu WebView konten dipakai bersama semua tab, jadi berpindah ke tab
  lain yang berisi situs eksternal akan memuat ulang halamannya
  (tab & riwayatnya tetap tersimpan).
- Overlay omnibox, panel unduhan, dan menu titik tiga berada di WebView
  shell yang melayang sebagai overlay transparan di atas konten
  (FrameLayout); saat situs eksternal aktif shell setinggi toolbar,
  sehingga shell diperluas sementara (IPC `rust-maker-shell:`) sampai
  bawah panel yang terbuka lalu dikembalikan setinggi toolbar. Konten
  eksternal tidak dimuat ulang dan tidak bergeser oleh overlay ini.
- Daftar unduhan yang tersimpan hanya catatan unduhan dari host
  (file-nya sendiri tetap di folder Downloads; unduhan internal
  output/halaman selalu dibuat ulang dari halaman awal).

## Riwayat

v1.1.5 (branch `p0-hardening`, belum dirilis ke `main`): pengerasan
keamanan — bridge unduhan konten tergerbang pending (sekali pakai,
batas ukuran), shell dari origin HTTPS virtual tanpa akses file
universal, cleartext hanya localhost/host dev lewat
`network_security_config.xml`, `allowBackup=false`, intent `intent://`
dibangun ulang tanpa extras dan komponen internal ditolak, receiver
unduh `NOT_EXPORTED`, serta pemulihan otomatis bila renderer WebView
mati. Perombakan WebView per tab (state/scroll/form tidak hilang saat
pindah tab) **belum** termasuk dan direncanakan sebagai tahap berikut.

v1.1.4: perbaikan bagian atas halaman yang terpotong di balik toolbar
sejak overlay 1.1.3 — konten kini diberi margin atas tetap setinggi
tab strip + toolbar, jadi halaman mulai tepat di bawah toolbar dan
tetap tidak bergeser selagi menu/panel terbuka sebagai overlay.

v1.1.3: menu titik tiga kini overlay murni — shell melayang transparan
di atas konten (FrameLayout) sehingga halaman di bawahnya tidak lagi
tergeser ke bawah selagi menu/panel terbuka.

v1.1.2: perbaikan menu titik tiga (dan panel unduhan / overlay omnibox)
tidak terlihat saat situs eksternal seperti google.com aktif — shell
diperluas sementara selagi panel terbuka.

Repo ini adalah kelanjutan dari versi desktop (Rust + WebView2) yang
diarsipkan di branch `desktop-windows`. Nama aplikasi sebelumnya
"Rust Maker Browser", sekarang **RustBrowser** (v1.1.5). ID aplikasi
(`app.rustmaker.browser`) sengaja tidak diganti agar APK baru bisa
mengupdate APK lama.
