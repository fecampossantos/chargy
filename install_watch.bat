@echo off
setlocal EnableDelayedExpansion

set APK_PATH=chargy-watch.apk
if not exist "%APK_PATH%" set APK_PATH=app\build\outputs\apk\debug\app-debug.apk

if not exist "%APK_PATH%" (
    echo Error: APK not found. Run gradlew.bat assembleDebug first.
    exit /b 1
)

if not "%~1"=="" (
    echo "%~1" | findstr /C:":" >nul
    if !errorlevel! equ 0 (
        echo Connecting to Galaxy Watch at %~1...
        adb connect %~1
    )
    set ADB_TARGET=-s "%~1"
    goto :do_install
)

:: Use transport_id (-t) from "adb devices -l", immune to spaces in mDNS names like "(2)" and "offline" entries
set WATCH_TID=
set FIRST_TID=

for /f "skip=1 delims=" %%L in ('adb devices -l') do (
    set "LINE=%%L"
    echo "!LINE!" | findstr /R /C:" device " >nul
    if !errorlevel! equ 0 (
        for %%T in (!LINE!) do (
            set "TOK=%%T"
            if "!TOK:~0,13!"=="transport_id:" (
                set "TID=!TOK:~13!"
                if "!FIRST_TID!"=="" set "FIRST_TID=!TID!"
                echo "!LINE!" | findstr /I "SM_R watch fresh" >nul
                if !errorlevel! equ 0 set "WATCH_TID=!TID!"
            )
        )
    )
)

:: If no online device is found, restart the ADB mDNS server once
if "!WATCH_TID!"=="" if "!FIRST_TID!"=="" (
    echo Restarting ADB mDNS server to clear offline connections...
    adb kill-server >nul 2>&1
    adb start-server >nul 2>&1
    timeout /t 4 /nobreak >nul
    for /f "skip=1 delims=" %%L in ('adb devices -l') do (
        set "LINE=%%L"
        echo "!LINE!" | findstr /R /C:" device " >nul
        if !errorlevel! equ 0 (
            for %%T in (!LINE!) do (
                set "TOK=%%T"
                if "!TOK:~0,13!"=="transport_id:" (
                    set "TID=!TOK:~13!"
                    if "!FIRST_TID!"=="" set "FIRST_TID=!TID!"
                    echo "!LINE!" | findstr /I "SM_R watch fresh" >nul
                    if !errorlevel! equ 0 set "WATCH_TID=!TID!"
                )
            )
        )
    )
)

if not "!WATCH_TID!"=="" (
    set ADB_TARGET=-t !WATCH_TID!
) else if not "!FIRST_TID!"=="" (
    set ADB_TARGET=-t !FIRST_TID!
) else (
    echo Error: No online device found in "adb devices -l".
    adb devices -l
    exit /b 1
)

:do_install
for /f "delims=" %%M in ('adb %ADB_TARGET% shell getprop ro.product.model 2^>nul') do set DEVICE_MODEL=%%M
echo Installing on device: !DEVICE_MODEL! (%ADB_TARGET%)

echo [1/4] Installing Chargy with microphone, body sensors, and notification permissions (-g)...
adb %ADB_TARGET% install -r -g "%APK_PATH%"
if errorlevel 1 (
    echo Signature changed from previous build - removing old APK and reinstalling cleanly...
    adb %ADB_TARGET% uninstall com.chargy.pet >nul 2>&1
    adb %ADB_TARGET% install -r -g "%APK_PATH%"
    if errorlevel 1 exit /b 1
)

echo [2/4] Granting screen overlay permission (auto-open when placed on charger)...
adb %ADB_TARGET% shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow

echo [3/4] Adding battery optimization exemption for the charger monitor...
adb %ADB_TARGET% shell cmd deviceidle whitelist +com.chargy.pet >nul 2>&1

echo [4/4] Waking up Chargy on the watch...
adb %ADB_TARGET% shell am force-stop com.chargy.pet >nul 2>&1
adb %ADB_TARGET% shell am start -n com.chargy.pet/.PetActivity

echo.
echo Done! Place your Samsung Galaxy Watch on the charger to watch Chargy wake up automatically.
endlocal
