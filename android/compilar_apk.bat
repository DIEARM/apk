@echo off
setlocal
cd /d %~dp0

set ANDROID_HOME=C:\\Android\\Sdk
set BT=%ANDROID_HOME%\\build-tools\\34.0.0
set PLATFORM=%ANDROID_HOME%\\platforms\\android-34\\android.jar
set OUT=build\manual
set SRC=app\src\main\java
set RES=app\src\main\res
set MANIFEST=app\src\main\AndroidManifest.xml

echo ============================================================
echo   Zoho TPV Manager - Build manual (aapt2 + javac + d8)
echo ============================================================

if exist %OUT% rmdir /s /q %OUT%
mkdir %OUT%\classes

echo [1/6] aapt2 compile recursos...
%BT%\aapt2.exe compile --dir %RES% -o %OUT%\res.zip
if errorlevel 1 goto err

echo [2/6] aapt2 link...
%BT%\aapt2.exe link -o %OUT%\base.apk -I %PLATFORM% --manifest %MANIFEST% --min-sdk-version 24 --target-sdk-version 34 --version-code 111 --version-name 1.1.1 -A app\src\main\assets %OUT%\res.zip
if errorlevel 1 goto err

echo [3/6] javac...
dir /s /b %SRC%\*.java > %OUT%\sources.txt
javac -d %OUT%\classes -cp %PLATFORM% -source 1.8 -target 1.8 -encoding UTF-8 -nowarn @%OUT%\sources.txt
if errorlevel 1 goto err

echo [4/6] d8 (dex)...
dir /s /b %OUT%\classes\*.class > %OUT%\classes.txt
call %BT%\d8.bat --lib %PLATFORM% --min-api 24 --output %OUT% @%OUT%\classes.txt
if errorlevel 1 goto err

echo [5/6] empaquetar dex + zipalign...
copy /y %OUT%\base.apk %OUT%\unsigned.apk >nul
pushd %OUT%
jar uf unsigned.apk classes.dex
popd
if errorlevel 1 goto err
%BT%\zipalign.exe -f -p 4 %OUT%\unsigned.apk %OUT%\aligned.apk
if errorlevel 1 goto err

echo [6/6] keystore + firma...
if "%ANDROID_KEYSTORE%"=="" goto signing_error
if "%ANDROID_STORE_PASSWORD%"=="" goto signing_error
if "%ANDROID_KEY_ALIAS%"=="" goto signing_error
if "%ANDROID_KEY_PASSWORD%"=="" goto signing_error
call %BT%\apksigner.bat sign --ks "%ANDROID_KEYSTORE%" --ks-pass env:ANDROID_STORE_PASSWORD --ks-key-alias "%ANDROID_KEY_ALIAS%" --key-pass env:ANDROID_KEY_PASSWORD --v1-signing-enabled true --v2-signing-enabled true --out %OUT%\zoho_tpv_manager_signed.apk %OUT%\aligned.apk
if errorlevel 1 goto err

echo.
echo BUILD_OK
echo APK=%OUT%\zoho_tpv_manager_signed.apk
exit /b 0

:err
echo.
echo BUILD_FAILED
exit /b 1

:signing_error
echo Define ANDROID_KEYSTORE, ANDROID_STORE_PASSWORD, ANDROID_KEY_ALIAS y ANDROID_KEY_PASSWORD antes de firmar.
exit /b 1
