@echo off
setlocal enabledelayedexpansion

set "MANAGER_APK=%~dp0..\releases\zoho_tpv_manager.apk"
set "CONFIG_FILE=%~dp0zoho_tpv_config.json"
set "MANAGER_PACKAGE=com.tpv.zoho.manager"
set "ADMIN_COMPONENT=com.tpv.zoho.manager/.receiver.DeviceAdminReceiver"

echo ============================================================
echo   Zoho TPV Manager - Device Owner setup
echo ============================================================
echo.

rem --- Buscar adb: PATH, Android SDK o MEmu ---
set "ADB="
for %%A in (adb.exe) do if exist "%%~$PATH:A" set "ADB=%%~$PATH:A"
if not defined ADB if exist "C:\Android\Sdk\platform-tools\adb.exe" set "ADB=C:\Android\Sdk\platform-tools\adb.exe"
if not defined ADB if exist "C:\Android\platform-tools\adb.exe" set "ADB=C:\Android\platform-tools\adb.exe"
if not defined ADB if exist "C:\memu\Microvirt\MEmu\adb.exe" set "ADB=C:\memu\Microvirt\MEmu\adb.exe"
if not defined ADB if exist "C:\Program Files\Microvirt\MEmu\adb.exe" set "ADB=C:\Program Files\Microvirt\MEmu\adb.exe"

if not defined ADB (
    echo [ERROR] No se encontro adb.exe.
    echo         Instala Android Platform Tools o abre MEmu.
    exit /b 1
)

"%ADB%" version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] adb no funciona: %ADB%
    exit /b 1
)

set "DEVICE="
for /f "skip=1 tokens=1" %%d in ('"%ADB%" devices') do (
    if not "%%d"=="" (
        set "DEVICE=%%d"
        goto :device_found
    )
)

echo [ERROR] No hay dispositivo conectado por ADB.
exit /b 1

:device_found
echo [OK] Dispositivo: %DEVICE%

if not exist "%MANAGER_APK%" (
    echo [ERROR] No existe %MANAGER_APK%
    exit /b 1
)

echo [INFO] Instalando gestor TPV...
"%ADB%" -s %DEVICE% install -r "%MANAGER_APK%"
if errorlevel 1 exit /b 1

if exist "%CONFIG_FILE%" (
    echo [INFO] Copiando configuracion (opcional)...
    "%ADB%" -s %DEVICE% push "%CONFIG_FILE%" /sdcard/Download/zoho_tpv_config.json >nul 2>&1
)

echo [INFO] Configurando Device Owner...
echo       Esto solo funciona si el dispositivo no tiene cuentas/owner previo.
"%ADB%" -s %DEVICE% shell dpm set-device-owner "%ADMIN_COMPONENT%"
if errorlevel 1 (
    echo [WARN] No se pudo activar Device Owner.
    echo        Para instalacion desatendida, restablece el TPV de fabrica o usa MDM/QR provisioning.
    echo        Sin Device Owner, Android pedira confirmacion manual.
    exit /b 2
)

echo [OK] Device Owner activado.
echo [INFO] Abriendo Zoho TPV Manager...
"%ADB%" -s %DEVICE% shell monkey -p %MANAGER_PACKAGE% -c android.intent.category.LAUNCHER 1 >nul

echo.
echo Listo. El APK incluye Zoho Assist.
echo Al pulsar "INSTALAR ZOHO ASSIST" se instala desde el paquete incluido;
echo no necesita servidor, ni descarga externa, ni configuracion de URL.
exit /b 0