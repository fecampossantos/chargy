#!/usr/bin/env bash
set -euo pipefail

APK_PATH="chargy-watch.apk"
if [ ! -f "$APK_PATH" ]; then
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
fi

if [ ! -f "$APK_PATH" ]; then
    echo "Erro: APK nao encontrado. Rode ./gradlew assembleDebug primeiro."
    exit 1
fi

TARGET_SERIAL=""

if [ "${1:-}" != "" ]; then
    if [[ "$1" == *:* ]]; then
        echo "Conectando ao Galaxy Watch em $1..."
        adb connect "$1"
    fi
    TARGET_SERIAL="$1"
fi

# Escolhe automaticamente o relogio online (ignorando entradas 'offline' e preferindo Wear OS)
if [ -z "$TARGET_SERIAL" ]; then
    FIRST_ONLINE=""
    WATCH_SERIAL=""
    while read -r serial state _; do
        if [ "$state" = "device" ]; then
            [ -z "$FIRST_ONLINE" ] && FIRST_ONLINE="$serial"
            chars=$(adb -s "$serial" shell getprop ro.build.characteristics 2>/dev/null | tr -d '\r' || true)
            if [[ "$chars" == *watch* ]]; then
                WATCH_SERIAL="$serial"
                break
            fi
        fi
    done < <(adb devices | tail -n +2)

    if [ -n "$WATCH_SERIAL" ]; then
        TARGET_SERIAL="$WATCH_SERIAL"
    else
        TARGET_SERIAL="$FIRST_ONLINE"
    fi
fi

if [ -z "$TARGET_SERIAL" ]; then
    echo "Erro: Nenhum dispositivo online encontrado em 'adb devices'."
    adb devices
    exit 1
fi

echo "Usando dispositivo: $TARGET_SERIAL"

echo "[1/4] Instalando Chargy com permissoes de microfone e notificacao (-g)..."
adb -s "$TARGET_SERIAL" install -r -g "$APK_PATH"

echo "[2/4] Liberando sobreposicao de tela (auto-abrir ao colocar no carregador)..."
adb -s "$TARGET_SERIAL" shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow || true

echo "[3/4] Adicionando excecao de economia de bateria para o monitor do carregador..."
adb -s "$TARGET_SERIAL" shell cmd deviceidle whitelist +com.chargy.pet >/dev/null 2>&1 || true

echo "[4/4] Acordando o Chargy no relogio..."
adb -s "$TARGET_SERIAL" shell am start -n com.chargy.pet/.PetActivity

echo ""
echo "Pronto! Coloque seu Samsung Galaxy Watch no carregador para ver o Chargy despertar sozinho."
