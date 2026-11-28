@echo off
setlocal EnableDelayedExpansion

set APK_PATH=chargy-watch.apk
if not exist "%APK_PATH%" set APK_PATH=app\build\outputs\apk\debug\app-debug.apk

if not exist "%APK_PATH%" (
    echo Erro: APK nao encontrado. Rode gradlew.bat assembleDebug primeiro.
    exit /b 1
)

if not "%~1"=="" (
    echo "%~1" | findstr /C:":" >nul
    if !errorlevel! equ 0 (
        echo Conectando ao Galaxy Watch em %~1...
        adb connect %~1
    )
    set ADB_TARGET=-s "%~1"
    goto :do_install
)

:: Usa transport_id (-t) do "adb devices -l", imune a espacos no nome mDNS como "(2)" e entradas "offline"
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

:: Se nao achou nenhum online, reinicia o servidor mDNS do ADB uma vez
if "!WATCH_TID!"=="" if "!FIRST_TID!"=="" (
    echo Reiniciando servidor mDNS do ADB para limpar conexoes offline...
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
    echo Erro: Nenhum dispositivo online encontrado em "adb devices -l".
    adb devices -l
    exit /b 1
)

:do_install
for /f "delims=" %%M in ('adb %ADB_TARGET% shell getprop ro.product.model 2^>nul') do set DEVICE_MODEL=%%M
echo Instalando no dispositivo: !DEVICE_MODEL! (%ADB_TARGET%)

echo [1/4] Instalando Chargy com permissoes de microfone e notificacao (-g)...
adb %ADB_TARGET% install -r -g "%APK_PATH%"
if errorlevel 1 exit /b 1

echo [2/4] Liberando sobreposicao de tela (auto-abrir ao colocar no carregador)...
adb %ADB_TARGET% shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow

echo [3/4] Adicionando excecao de economia de bateria para o monitor do carregador...
adb %ADB_TARGET% shell cmd deviceidle whitelist +com.chargy.pet >nul 2>&1

echo [4/4] Acordando o Chargy no relogio...
adb %ADB_TARGET% shell am force-stop com.chargy.pet >nul 2>&1
adb %ADB_TARGET% shell am start -n com.chargy.pet/.PetActivity

echo.
echo Pronto! Coloque seu Samsung Galaxy Watch no carregador para ver o Chargy despertar sozinho.
endlocal
