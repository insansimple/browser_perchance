# rust-maker-app — Rust Maker Browser (aplikasi browser Windows)

Hasil export ini adalah APLIKASI BROWSER-nya sendiri, bukan sekadar satu halaman.
.exe yang dihasilkan membuka browser ala Chrome yang dibuat dengan Rust +
Microsoft Edge WebView2: lengkap dengan tab (bisa tambah & tutup tab),
URL bar dengan overlay saran/riwayat (omnibox), tombol navigasi
back/forward/reload/home, dan panel unduhan.

Halaman awal browser ini adalah hasil program Rust-mu dari editor Rust Maker
(src\main.rs mencetak ui.html). Di dalam browser, halaman lain bisa dibuka
lewat URL bar; situs rust-maker.app menyediakan / (halaman awalmu),
/output (output mentah program), dan /newtab.

Situs eksternal seperti google.com dibuka top-level oleh host Rust ke
WebView anak kedua di bawah toolbar (bukan iframe), karena Google menolak
di-embed lewat header X-Frame-Options. Di preview editor browser biasa,
google.com tetap tidak bisa tampil di dalam iframe.

## Cara menjalankan di Windows (jadi .exe browser)

1. Install Rust dulu (sekali saja): buka https://rustup.rs lalu unduh & jalankan rustup-init.exe
2. Klik dua kali file **build.bat**
3. Tunggu sampai tertulis SELESAI — aplikasi browser ada di folder **dist** sebagai **rust-maker-browser.exe**
4. Klik dua kali file .exe tersebut. Jendela browser akan terbuka (WebView2).

Catatan: WebView2 Runtime biasanya sudah ada di Windows 11 / Windows 10 terbaru.
Bila jendela kosong, install dari https://developer.microsoft.com/en-us/microsoft-edge/webview2/

## Struktur project

    Cargo.toml           -> pengaturan project & library (tao + wry)
    src\main.rs           -> KODE PROGRAMMU dari editor Rust Maker (cetak halaman awal)
    src\bin\browser.rs   -> host aplikasi browser WebView2 (jangan diubah manual)
    browser.html         -> aplikasi browsernya: tab, URL bar, navigasi, unduhan
    ui.html              -> halaman awal hasil programmu (dibuat saat export)
    build.bat            -> sekali klik jadi .exe browser
    target\              -> hasil kompilasi (dibuat otomatis)
    dist\                -> rust-maker-browser.exe hasil build.bat
    .github/workflows/build-windows.yml -> build otomatis di GitHub (Actions)

## Mengubah aplikasi

Ubah kode di src\main.rs hanya mengubah versi konsolnya (`cargo run`).
Untuk memperbarui halaman awal .exe, buka kembali project-mu di Rust Maker (browser),
edit kodenya, lalu Export Windows lagi — ui.html & browser.html akan dibuat ulang.

## Cara manual (jika suka terminal)

    cargo run                        -> menjalankan src\main.rs (versi konsol)
    cargo run --release --bin browser -> menjalankan aplikasi browsernya
    cargo build --release            -> hasil jadi ada di target\release\
## Pakai GitHub (simpan kode + build .exe otomatis)

Project ini project Rust biasa, jadi bisa disimpan di GitHub:

1. Buat repository baru di GitHub (kosong, tanpa README awal).
2. Extract ZIP ini, lalu di dalam folder project jalankan di terminal:

       git init
       git add .
       git commit -m "Rust Maker Browser"
       git branch -M main
       git remote add origin <URL-REPO-KAMU>
       git push -u origin main

   Atau upload file satu per satu lewat web GitHub (Add file -> Upload files).
   File .gitignore sudah disertakan: folder target dan dist tidak ikut ter-push.
3. Buka repo di GitHub -> tab Actions. Workflow
   .github/workflows/build-windows.yml berjalan di windows-latest, menjalankan
   cargo build --release --bin browser, dan menyimpan hasilnya sebagai artifact.
4. Unduh .exe-nya: tab Actions -> run terbaru -> bagian Artifacts ->
   rust-maker-browser-windows -> rust-maker-browser.exe.

Workflow berjalan otomatis setiap push, dan bisa juga dijalankan manual dari
tab Actions (tombol Run workflow). Cara ini untuk menyimpan kode dan build di
GitHub. Di editor Rust Maker ada tombol GitHub yang bisa push kode, build di
Actions, dan mengunduh .exe langsung tanpa extract/recompile lokal.

