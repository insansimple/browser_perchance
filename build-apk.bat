@echo off
title Build Rust Maker Browser (Android APK)
cd /d %~dp0
echo Mengompilasi APK Android (debug)...
where java >nul 2>nul
if errorlevel 1 goto NOJAVA
call gradlew.bat assembleDebug
if errorlevel 1 goto FAIL
if not exist dist mkdir dist
copy /Y "app\build\outputs\apk\debug\app-debug.apk" "dist\rust-maker-browser.apk" >nul
echo.
echo SELESAI! APK ada di: dist\rust-maker-browser.apk
echo Kirim file itu ke HP Android, lalu ketuk untuk memasangnya.
echo.
start "" "dist"
pause
exit /b 0

:NOJAVA
echo.
echo ============================================================
echo  Java / JDK belum terinstall di komputer ini.
echo  Opsi termudah: install Android Studio (sudah termasuk JDK):
echo  https://developer.android.com/studio
echo  Atau install Temurin JDK 17 dari https://adoptium.net
echo  lalu jalankan file ini lagi.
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
