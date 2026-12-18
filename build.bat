@echo off
title Build rust-maker-app (Rust Maker Browser - WebView2)
cd /d %~dp0
echo Mengompilasi aplikasi Windows (WebView2)...
where cargo >nul 2>nul
if errorlevel 1 goto NOCARGO
cargo build --release
if errorlevel 1 goto FAIL
if not exist dist mkdir dist
copy /Y "target\release\browser.exe" "dist\rust-maker-browser.exe" >nul
echo.
echo SELESAI! Aplikasi browser kamu ada di:  dist\rust-maker-browser.exe
echo Browser dibuka dengan Microsoft Edge WebView2.
echo.
start "" "dist"
pause
exit /b 0

:NOCARGO
echo.
echo ============================================================
echo  Rust belum terinstall di komputer ini.
echo  1. Buka https://rustup.rs di browser
echo  2. Unduh dan jalankan rustup-init.exe
echo  3. Klik build.bat ini lagi setelah selesai install
echo ============================================================
echo.
pause
exit /b 1

:FAIL
echo.
echo BUILD GAGAL. Baca pesan error merah di atas untuk detailnya.
echo.
pause
exit /b 1
