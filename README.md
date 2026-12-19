# RustBrowser — Android

Browser Android berbasis Kotlin + Android WebView, kelanjutan dari browser
Windows Rust Maker (WebView2/tao/wry) di branch `desktop-windows`.

Shell browser (`browser.html` + `shell.css` + `shell.js`) dimuat di WebView
atas yang melayang sebagai overlay; situs eksternal dimuat **top-level**
(bukan iframe, karena Google dkk. menolak embed) di WebView **per tab** di
bawah toolbar. Situs internal `rustbrowser.app` melayani halaman `/`,
`/output`, `/newtab`, `/bookmarks`, `/history`, dan `/settings`.

Lisensi: MIT (lihat `LICENSE`).

## Fitur

- **WebView per tab** (maks. 6 hidup, LRU dihancurkan) — pindah tab tidak
  lagi memuat ulang halaman: scroll, isi form, dan state SPA tetap ada.
  Riwayat asli WebView adalah sumber kebenaran untuk halaman eksternal;
  judul tab dan favicon diambil dari callback WebView.
- **Tab lengkap**: tambah/tutup/drag-reorder, daftar tab dengan pencarian,
  duplikat tab, buka kembali tab tertutup (Ctrl+Shift+T), tab samaran
  (tidak disimpan; cookie/cache tetap berbagi profil aplikasi), tutup semua.
- **Tab & data tersimpan otomatis** — tab (riwayat per tab maks. 50),
  bookmark (URL + judul), riwayat omnibox (maks. 100), unduhan, mesin
  telusur, mode desktop, tema, zoom teks, dan preferensi pemblokir iklan.
- **Toolbar**: kembali / maju / muat-ulang / berhenti di toolbar, URL bar
  dengan overlay saran (bookmark + riwayat), panel unduhan dengan badge.
- **Halaman internal**: Beranda, Output, Tab Baru (dengan kotak cari yang
  berfungsi), Bookmark (bisa hapus), Riwayat (bisa hapus & bersihkan),
  Pengaturan (mesin telusur, tema terang/gelap/otomatis, mode desktop,
  pemblokir iklan, mode gelap halaman, zoom teks, bersihkan
  cookie/cache/penyimpanan situs, jadikan browser default).
- **Panel unduhan lengkap**: progres %, batal, coba lagi, buka berkas
  (FileProvider), bagikan berkas, hapus berkas. Unduhan jaringan lewat
  DownloadManager; `blob:`/`data:` lewat MediaStore ke folder Downloads.
- **Menu ⋮**: navigasi, bookmark, beranda, daftar tab, tab baru/samaran,
  buka kembali, duplikat, mode desktop, **mode baca**, cari di halaman,
  zoom halaman, **cetak/simpan PDF**, **simpan halaman (.html)**, bagikan,
  salin URL, buka di browser lain, pengaturan, bersihkan cookie/cache,
  bersihkan riwayat & bookmark, tutup semua tab.
- **Shortcut fisik**: Ctrl+L, Ctrl+T, Ctrl+R, Ctrl+W, Ctrl+D (bookmark),
  Ctrl+F, Ctrl+Tab / Ctrl+Shift+Tab, Ctrl+Shift+T, Ctrl++ / Ctrl+−.
- **Bisa jadi browser default**: membuka tautan `http/https` dari aplikasi
  lain (VIEW/BROWSABLE) dan menerima teks yang dibagikan (SEND).
- **Prompt izin situs**: kamera/mikrofon, lokasi, dan HTTP auth ditanyakan
  lewat dialog (izin runtime Android diminta bila perlu).
- **Pemblokir iklan/pelacak** daftar statis bawaan (bisa dimatikan di
  Pengaturan) — hanya untuk subresource, tidak memblokir navigasi utama.
- **Tema shell terang/gelap/otomatis** mengikuti `prefers-color-scheme`;
  UI statis diterjemahkan ke Bahasa Inggris bila bahasa perangkat Inggris.
- Upload file dari situs (file chooser dengan ActivityResultContracts),
  tautan non-HTTP (`tel:`, `mailto:`, `intent:`, market, dll.) diteruskan
  ke aplikasi terkait (intent dibangun ulang tanpa extras).
- Cleartext hanya untuk host di `network_security_config.xml`
  (localhost, 10.0.2.2/10.0.3.2, 192.168.0.1/1.1 — tambahkan IP LAN Anda);
  konten campuran ditolak; sertifikat SSL invalid diblokir.
- Situs eksternal hanya diberi bridge unduhan `hostDl` yang tergerbang
  (peristiwa unduhan nyata, sekali pakai, kedaluwarsa 60 detik,
  maks. ~25 MB). Shell dilayani dari origin HTTPS virtual
  (`WebViewAssetLoader`) tanpa akses file universal; `allowBackup=false`;
  receiver unduh `NOT_EXPORTED`; renderer WebView yang mati dibuat ulang
  otomatis (`onRenderProcessGone`).
- Minimum Android 7.0 (API 24); target/compile SDK 36.

## Cara memasang (tanpa build sendiri)

1. Buka tab **Actions** di repo ini, pilih run workflow
   **Build Android APK** terbaru yang berstatus sukses.
2. Bagian **Artifacts** → unduh `rustbrowser-android-debug`.
3. Ekstrak ZIP-nya, kirim `app-debug.apk` ke HP, lalu ketuk untuk memasang
   (izinkan "install dari sumber tidak dikenal" bila diminta).
   APK debug langsung bisa dipasang; APK release butuh signing
   (lihat bawah) agar bisa dipasang.

## Build sendiri

Butuh JDK 17 dan Android SDK 36. Cara termudah: buka folder ini di
**Android Studio**, tunggu Gradle sync, lalu Run / Build → Build APK.
Lewat terminal:

    gradlew.bat assembleDebug     (Windows)
    ./gradlew assembleDebug       (Linux/macOS)
    ./gradlew testDebugUnitTest   (unit test Urls & FileNames)

Hasilnya: `app\build\outputs\apk\debug\app-debug.apk`.
Di Windows, klik dua kali `build-apk.bat` — APK akan disalin ke
folder `dist\RustBrowser.apk`.

## Build otomatis GitHub Actions

Workflow `.github/workflows/build-android.yml` berjalan di
`ubuntu-latest` setiap push ke `main` (dan bisa dijalankan manual dari
tab Actions): memasang Java 17, memasang komponen Android SDK 36
(`platforms;android-36` + `build-tools;36.0.0` via sdkmanager),
menjalankan unit test dan `assembleDebug`/`assembleRelease`, lalu
mengunggah kedua APK sebagai artifact (`rustbrowser-android-debug` dan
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

Untuk build lokal, buat file `keystore.properties` di root project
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
        -> host Android: WebView per tab, IPC, bridge, unduhan, dialog izin,
           print/save/reader, clear data
    app/src/main/java/app/rustmaker/browser/Clients.kt
        -> WebViewClient/WebChromeClient per tab (navigasi, judul, favicon,
           izin situs, HTTP auth, popup, file chooser)
    app/src/main/java/app/rustmaker/browser/Urls.kt / FileNames.kt
        -> util murni (resolusi URL, sanitasi nama berkas) + unit test
    app/src/main/assets/browser.html   -> struktur shell
    app/src/main/assets/shell.css      -> gaya shell (+ tema terang)
    app/src/main/assets/shell.js       -> logika shell (tab, omnibox,
           menu, panel, halaman internal, unduhan, i18n)
    app/src/main/res/       -> layout, tema, ikon launcher adaptif,
           network_security_config, file_paths (FileProvider)
    app/build.gradle.kts    -> konfigurasi aplikasi + signing opsional
    build-apk.bat           -> build APK sekali klik di Windows
    .github/workflows/build-android.yml -> test + build APK otomatis di GitHub

## Catatan / batasan

- Maksimum 6 WebView tab hidup bersamaan; tab yang lebih lama
  dihancurkan dan halamannya dimuat ulang dari URL terakhir saat dibuka
  lagi (scroll/form hilang untuk tab yang sudah dihancurkan itu).
- Tab samaran tidak disimpan dan WebView-nya dihancurkan saat ditutup,
  tetapi cookie/cache WebView bersifat global per aplikasi — menutup tab
  samaran membersihkan WebView-nya, namun isolasi cookie per profil
  seperti Chrome incognito tidak tersedia di WebView standar.
- Pemblokir iklan memakai daftar domain statis bawaan yang konservatif,
  bukan filter list yang diperbarui pengguna.
- Belum ada: pull-to-refresh, Custom Tabs provider, sinkronisasi akun,
  dan daftar filter iklan kustom.
- Overlay omnibox/panel/menu berada di WebView shell yang melayang
  transparan di atas konten; saat situs eksternal aktif shell setinggi
  toolbar dan diperluas sementara sampai bawah panel yang terbuka, lalu
  dikembalikan — konten tidak dimuat ulang dan tidak bergeser.

## Riwayat

v1.2.0 (branch `p0-hardening`, belum dirilis ke `main`): semua prioritas
perbaikan — WebView per tab (tidak ada lagi reload saat pindah tab) dengan
riwayat native sebagai sumber kebenaran, judul/favicon dari WebView;
tombol back/forward/reload-stop di toolbar; daftar tab, buka kembali &
duplikat tab, tab samaran; halaman Bookmark/Riwayat/Pengaturan; panel
unduhan dengan progres/batal/retry/buka/bagikan/hapus; bersihkan
cookie/cache/storage yang sesungguhnya; bisa menjadi browser default
(VIEW/SEND); prompt izin kamera/mikrofon/lokasi & HTTP auth; cetak,
simpan halaman, mode baca; pemblokir iklan statis, zoom teks, mode gelap
halaman; tema terang/gelap shell dan i18n UI statis; migrasi AndroidX
(ComponentActivity, ActivityResultContracts, WebViewAssetLoader,
FileProvider) dan target SDK 36; shell dipecah ke `shell.css`/`shell.js`;
util URL/nama berkas diekstrak + unit test; ikon launcher adaptif;
lisensi MIT. Ditambah pengerasan keamanan v1.1.5 di bawah.

v1.1.5 (branch `p0-hardening`): pengerasan keamanan — bridge unduhan
tergerbang pending, shell dari origin HTTPS virtual tanpa akses file
universal, cleartext hanya localhost/host dev, `allowBackup=false`,
`intent://` dibangun ulang tanpa extras, receiver unduh `NOT_EXPORTED`,
pemulihan renderer WebView yang mati.

v1.1.4: perbaikan bagian atas halaman yang terpotong di balik toolbar
sejak overlay 1.1.3 — konten diberi margin atas tetap setinggi tab
strip + toolbar.

v1.1.3: menu titik tiga kini overlay murni di atas konten (FrameLayout).

v1.1.2: perbaikan menu/panel tidak terlihat saat situs eksternal aktif —
shell diperluas sementara selagi panel terbuka.

Repo ini adalah kelanjutan dari versi desktop (Rust + WebView2) yang
diarsipkan di branch `desktop-windows`. Nama aplikasi sebelumnya
"Rust Maker Browser", sekarang **RustBrowser** (v1.2.0). ID aplikasi
(`app.rustmaker.browser`) sengaja tidak diganti agar APK baru bisa
mengupdate APK lama.
