#!/usr/bin/env bash
set -euo pipefail

APK_PATH="chargy-watch.apk"
if [ ! -f "$APK_PATH" ]; then
    APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
fi

if [ ! -f "$APK_PATH" ]; then
    echo "Error: APK not found. Run ./gradlew assembleDebug first."
    exit 1
fi

TARGET_SERIAL=""

if [ "${1:-}" != "" ]; then
    if [[ "$1" == *:* ]]; then
        echo "Connecting to Galaxy Watch at $1..."
        adb connect "$1"
    fi
    TARGET_SERIAL="$1"
fi

# Automatically select an online watch (ignoring 'offline' entries and preferring Wear OS)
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
    echo "Error: No online device found in 'adb devices'."
    adb devices
    exit 1
fi

echo "Using device: $TARGET_SERIAL"

echo "[1/4] Installing Chargy with microphone, body sensors, and notification permissions (-g)..."
if ! adb -s "$TARGET_SERIAL" install -r -g "$APK_PATH"; then
    echo "Signature changed from previous build - removing old APK and reinstalling cleanly..."
    adb -s "$TARGET_SERIAL" uninstall com.chargy.pet >/dev/null 2>&1 || true
    adb -s "$TARGET_SERIAL" install -r -g "$APK_PATH"
fi

echo "[2/4] Granting screen overlay permission (auto-open when placed on charger)..."
adb -s "$TARGET_SERIAL" shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow || true

echo "[3/4] Adding battery optimization exemption for the charger monitor..."
adb -s "$TARGET_SERIAL" shell cmd deviceidle whitelist +com.chargy.pet >/dev/null 2>&1 || true

echo "[4/4] Waking up Chargy on the watch..."
adb -s "$TARGET_SERIAL" shell am start -n com.chargy.pet/.PetActivity

echo ""
echo "Done! Place your Samsung Galaxy Watch on the charger to watch Chargy wake up automatically."
