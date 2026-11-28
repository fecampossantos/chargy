# Chargy 👀⚡

A minimalist, **super-expressive** virtual pet crafted for the round AMOLED displays of **Samsung Galaxy Watch (Wear OS)**.

As soon as your watch touches its magnetic charging puck, **Chargy** automatically wakes up on top of the stock One UI Watch screen: just two luminous, lifelike eyes that respond to **petting**, **taps**, **voice/questions**, and **physical watch motion** with 60 fps spring-damper physics and real-time formant vocal synthesis (*humming* — 100% offline).

---

## Quick Download (Pre-built APK)

The repository includes a signed APK ready for sideloading at the project root:
- **[`chargy-watch.apk`](./chargy-watch.apk)** (~850 KB, Wear OS / Android 8.0+)

---

## Features & Interactions

### 1. Automatic Charging Mode on Galaxy Watch
- **Auto-wake ("Mm-Hiii~!!")**: Detects `ACTION_POWER_CONNECTED` via a lightweight background service, wakes the display on top of Samsung's brief charging ring, and greets you with a cheerful *"Hiii~!"* as its eyes pop open.
- **100% Full Battery**: Upon reaching full charge, the eyes turn bright mint green, dance, and sing a celebratory fanfare.
- **Doze Mode & AMOLED Protection**:
  - Pure `#000000` background (zero power draw on black pixels) + **subtle anti-*burn-in* pixel orbit** (imperceptible Lissajous curve drift).
  - After ~28s without interaction while charging, Chargy lets out a cozy sigh and drifts into **sleepy doze mode** with heavy, slowly breathing eyelids and dimmed screen brightness to keep the watch cool — waking up instantly upon hearing your voice or feeling a touch.
- **Farewell ("Bye-byyye~!")**: Both when **lifting the watch off the charger** and when closing via the **Back button**, Chargy waves its eyes goodbye and plays a signature farewell vocalization before exiting.

### 2. Touch & Screen Petting (Swipe-to-dismiss disabled)
- **Continuous petting**: Gently stroke your finger back and forth across the screen — the eyes lean into your finger, melt into warm aquamarine happy crescents (`◠ ◠`), purr with melodic humming + subtle micro-haptics, and let out a blissful sigh when you finish.
- **Single tap outside the eyes**: Quick, curious *saccade* glance toward the tapped spot + cute *"hm?"* / *"oh?"* chirps (6 variations).
- **Direct poke on the left or right eye**: Quick surprised wink on that specific eye (*"eep!"*, *"oops!"*, *"ouch!"* with distinct pitch timbres for each side).
- **4+ rapid pokes in a row**: Gets playfully grumpy (`\ /`, coral-amber glow, and a grumbled *"hm-hmph!"* protest).
- **Double tap**: Bouncy jumps of joy with varied giggles and melodies.
- **Finger hold**: Focuses intently on your finger (going slightly cross-eyed when held near the center!) with a fascinated *"oooooh~?"*.

### 3. Voice & Question Detection (100% Offline)
- While you speak, the eyes listen attentively (one eye slightly wider with a curious head tilt), pulsing in real time with your voice volume.
- **Questions** (rising fundamental frequency `f0` contour at the end of a phrase detected via autocorrelation): Makes an inquisitive thinking expression (`🤨`) and replies with varied pondering/confirming intonations (*"Hmmmm... uh-huh!"*, *"Huuuh~? mm-hm!"*, etc.).
- **Excited speech vs. calm chat**: Replies matching your syllabic rhythm and energy level, with **automatic acoustic echo suppression** against the watch's own speaker.

### 4. Physical Motion Sensors (Accelerometer & Gyroscope)
- **Continuous Weight & Inertia**: Tilting your wrist makes the eyes subtly follow gravity as if they had real physical weight inside the watch glass.
- **Shake the watch → Dizzy / Queasy**: The eyes turn **queasy green**, spin in counter-rotating circular orbits while swapping sizes, twist their eyelids, and let out a wobbly seasick *"wooo-waaa-bleeegh~"* followed by a cute recovery head-shake.
- **Slow gentle rocking → Lullaby**: Cradling the watch slowly from side to side turns the eyes calm lilac, making the eyelids progressively heavier while humming soft lullaby melodies until Chargy drifts off to sleep!
- **Quick spin & Upside-down**: Goes *"wheeee~!"* on quick flat wrist spins and looks wide-eyed in surprise (*"whoaaa-huh?!"*) when held upside-down.

---

## How to Install on Samsung Galaxy Watch (Sideload via Wireless ADB)

Galaxy Watch (Wear OS) devices install APKs over **Wireless Debugging**:

### Step 1 — Pair and connect your watch over Wi-Fi
1. On your Galaxy Watch, open **Settings → About watch → Software information** and tap **Software version** **7 times** until *Developer options* is enabled.
2. Go back to **Settings → Developer options**, enable **ADB debugging**, and open **Wireless debugging** (connected to the same Wi-Fi network as your PC).
3. Tap **Pair new device** and run in your terminal:
   ```bash
   adb pair WATCH_IP:PAIRING_PORT
   ```
   *(Enter the 6-digit pairing code shown on the watch).*
4. If the watch does not appear automatically in `adb devices -l`, connect using the main port shown on the *Wireless debugging* screen:
   ```bash
   adb connect WATCH_IP:MAIN_PORT
   ```

### Step 2 — Run the automatic installer

**On Windows (CMD / PowerShell):**
```bat
install_watch.bat
```

**On Linux / WSL / macOS:**
```bash
./install_watch.sh
```

The scripts install [`chargy-watch.apk`](./chargy-watch.apk) and automatically configure:
- Microphone and notification permissions (`adb install -r -g`)
- Display over other apps so Chargy wakes automatically on top of the charging screen (`SYSTEM_ALERT_WINDOW`)
- Battery optimization whitelist exemption for the background charger monitor (`deviceidle whitelist`)

<details>
<summary><b>Manual ADB commands (optional)</b></summary>

```bash
adb install -r -g chargy-watch.apk
adb shell appops set com.chargy.pet SYSTEM_ALERT_WINDOW allow
adb shell cmd deviceidle whitelist +com.chargy.pet
adb shell am start -n com.chargy.pet/.PetActivity
```
</details>

---

## Project Architecture

```text
chargy/
├── chargy-watch.apk                 # Pre-built signed APK ready for sideloading
├── install_watch.bat                # Automated ADB installer (Windows)
├── install_watch.sh                 # Automated ADB installer (Linux/macOS/WSL)
└── app/src/main/
    ├── AndroidManifest.xml          # Wear OS permissions, specialUse service & receivers
    └── java/com/chargy/pet/
        ├── PetActivity.kt           # Full-screen AMOLED activity, charge lifecycle & sensors
        ├── ChargingWatcherService.kt# Dynamic magnetic charger connect/disconnect monitor
        ├── BootReceiver.kt          # Auto-start after watch boot or APK update
        ├── ChargingDreamService.kt  # Optional Android DreamService screensaver
        ├── audio/
        │   ├── HummingSynthesizer.kt# 48kHz MODE_STATIC 2-formant DSP vocal synthesizer
        │   └── VoiceListener.kt     # Adaptive VAD + autocorrelation pitch tracker (questions)
        ├── sensor/
        │   └── MotionAnalyzer.kt    # Accelerometer/gyroscope (dizzy, lullaby, spin, inertia)
        └── ui/
            ├── EyeRig.kt            # Damped spring physics rig & emotional state machine
            └── PetView.kt           # 60fps vector boolean renderer (Path.Op.DIFFERENCE) + gestures
```

---

## Building from Source

Requirements: **JDK 17+** and **Android SDK (API 35)**.

```bash
./gradlew assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk chargy-watch.apk
```
