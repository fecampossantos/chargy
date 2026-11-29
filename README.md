# Chargy 👀⚡

A minimalist, **super-expressive** virtual pet crafted for the round AMOLED displays of **Samsung Galaxy Watch (Wear OS)**.

As soon as your watch touches its magnetic charging puck — or whenever you open him manually — **Chargy** wakes up on pure `#000000` AMOLED black: two luminous, lifelike vector eyes powered by 60 fps spring-damper physics and real-time 48 kHz two-formant vocal synthesis (*humming* — 100% offline).

---

## Quick Download (Pre-built APK)

The repository includes a signed APK ready for sideloading at the project root:
- **[`chargy-watch.apk`](./chargy-watch.apk)** (Wear OS / Android 8.0+)

---

## Complete Feature List

### 1. Energy & Automatic Charging Lifecycle
- **Auto-Wake on Magnetic Charger**: Detects `ACTION_POWER_CONNECTED` via a lightweight background watcher service (toggleable anytime in **Settings**), wakes the screen over Samsung's charging ring, and greets you automatically.
- **Manual Launch Anytime**: Open Chargy from your watch app drawer or directly from the Watch Face Complication whenever you want to play with him on your wrist.
- **Time-of-Day Contextual Greetings**:
  - **Morning (`06:00–09:30`)**: Wakes up with a big slow stretch and yawn (*"uuu-aaaaah-mmm... hii!"*).
  - **Daytime**: Greets you with his signature cheerful *"Mm-Hiii~!!"*.
  - **Quiet Night Hours (`23:00–06:00`)**: Opens with heavy, sleepy eyelids, dimmed glow, and a soft whispered greeting so it never disturbs a dark bedroom.
- **Low-Battery "Energy Hunger" (`< 20%`) & `"Nom-Nom"` Charger Feeding**:
  - When opened manually off-charger below 20% battery, Chargy looks tired and hungry with droopy warm-amber eyelids and lets out a sleepy sigh.
  - The instant the magnetic charger snaps on, Chargy eagerly munches incoming power (*"nom-nom-nom-aaah~!"*) with happy chewing squints.
- **On-Demand Minimal Orbital Battery Ring**: Tapping outside the eyes (or hitting 25% / 50% / 75% / 100% milestones) briefly reveals a razor-thin circular battery progress arc and `% ⚡` badge before fading back to `#000000`.
- **Floating Luminous Charging Sparks**: Subtle energy particles drift upward from the bottom charging edge and get absorbed into Chargy's eyes while charging.
- **Cute Wireless Thermal Alert (`>= 39.5 °C`)**: Monitors `BatteryManager.EXTRA_TEMPERATURE` — if the wireless puck gets warm, Chargy blushes coral-red, pants gently, lets out a warm *"pheeew~"*, and displays a minimal vector sweat drop.
- **100% Full Battery Celebration**: Upon reaching full charge, the eyes turn bright mint green, bounce in a happy dance with star sparkles (`✦`), and sing a celebratory fanfare (*"ta-da-da-daaaa~!"*).
- **Sleepy Doze Mode & AMOLED Protection**:
  - Pure `#000000` background (zero power draw on black pixels) + imperceptible Lissajous **anti-*burn-in* pixel orbit**.
  - Configurable idle timeout (`15s` / `30s` / `60s` / `Never`): Chargy sighs cozily, dims display brightness, and breathes slowly with heavy eyelids — waking instantly on touch or voice.
- **Signature Farewell (`"Bye-byyye~!"`)**: Waves side-to-side and sings an affectionate goodbye both when lifted off the charger and when closed via the Back button.
- **Optional Android `DreamService` Screensaver**: Can also be selected as an Android system charging dock screensaver.

### 2. Touch & Screen Petting Interactions
- **Continuous Screen Petting** *(swipe-to-dismiss disabled on Pet screen)*: Gently stroke back and forth across the screen — the eyes lean into your finger, melt into warm happy crescents (`◠ ◠`), purr with 6 melodic humming variations + subtle micro-haptics, and let out a blissful sigh after a long cuddle.
- **Single Tap Curious Glance**: Tapping outside the eyes triggers a rapid, lifelike *saccade* glance toward your finger with 6 cute *"hm?"* / *"oh?"* chirps.
- **Direct Left or Right Eye Poke**: Poking a specific eye makes that eye wink in surprise (*"eep!"*, *"oops!"*, *"ouch!"*, *"hey!"*) with distinct pitch timbres for left vs. right.
- **Grumpy Protest on 4+ Rapid Pokes**: Poking the eyes 4+ times in a row makes Chargy playfully grumpy (`\ /` angled brows, coral-amber glow, strong haptic thump, and a grumbled *"hm-hmph!"*).
- **Double-Tap Joy**: Bouncy jumps of joy with 4 distinct giggles and musical arpeggios.
- **Long-Press Finger Hold**: Focuses intently on your held finger — going adorably cross-eyed near the center of the screen — with a fascinated *"oooooh~?"*.

### 3. Voice, Questions & "Sing-Along" Melody Imitation (100% Offline DSP)
- **Live Attentive Listening**: While you speak, Chargy tilts his head curiously with one eye slightly wider, pulsing in real time with your voice amplitude.
- **Question Intonation Detection**: Tracks fundamental frequency (`f0`) via autocorrelation — rising pitch at the end of a spoken phrase triggers an inquisitive thinking expression (`🤨`) and 6 pondering/confirming replies (*"Hmmmm... uh-huh!"*, *"Huuuh~? mm-hm!"*).
- **"Sing-Along" Melody & Whistle Imitation**: Hum, sing, or whistle 2–6 clear notes (`95 Hz – 1850 Hz`) — Chargy extracts your musical note contour via parabolic autocorrelation, transposes it cleanly into his vocal register while preserving exact musical intervals, and sings your melody right back (*"lu-la-liii~"*)!
- **Energy-Matched Conversational Replies**: Matches your syllable count and energy (enthusiastic cheers when you speak excitedly vs. soft, gentle hums when you whisper).
- **Automatic Acoustic Echo Suppression**: Suppresses microphone input while Chargy is vocalizing (plus acoustic tail cooldown) so he never triggers on his own speaker.

### 4. Physical Motion Sensors (Accelerometer & Gyroscope)
- **Continuous Weight & Gravity Inertia**: Tilting your wrist makes the eyes naturally slide and roll as if suspended with real physical weight inside the watch glass.
- **Shake Watch → Dizzy / Queasy**: Vigorous shaking turns the eyes **queasy green**, spinning them in counter-rotating orbits with mismatched pulsing scales, crooked wavy eyelids, and a seasick *"wooo-waaa-bleeegh~"* — followed by a cute head-shake recovery (*"brrr-hm!"*).
- **Slow Gentle Cradling → Lullaby Sleep**: Rocking the watch slowly from side to side turns the eyes calm lilac, making the eyelids progressively heavier while humming 4 soft lullaby motifs until Chargy drifts off to sleep.
- **Quick Flat Spin & Upside-Down Hold**: Goes *"wheeee~!"* on quick flat wrist spins and looks wide-eyed in surprise (*"whoaaa-huh?!"*) when held upside-down.
- **Nightstand 90° Sideways Dock Mode**: Resting the watch on its side (`±90°`) on a bedside stand smoothly rotates Chargy's eyes and touch coordinates upright to face you in bed, displaying a minimal `HH:mm` digital nightstand clock on tap.

### 5. Galaxy Watch Exclusive Hardware (Rotary Bezel, Light & Wrist BPM)
- **Rotary Bezel / Digital Crown Tracking**: Turning the Galaxy Watch physical or touch bezel slowly makes Chargy's eyes curiously track around the circular rim with subtle ticks and chirps.
- **Rapid Bezel Spin → Tickle & Hypnosis**: Spinning the bezel quickly triggers bubbly tickle giggles and playful counter-swirling hypnosis eyes!
- **Ambient Light Reactions (`TYPE_LIGHT`)**:
  - Subtle pupil dilation in dark rooms.
  - **Sudden Darkness**: Turning off the room lights triggers wide-eyed night-vision surprise (*"oooooh~?!"*).
  - **Sudden Bright Light**: Turning on a bright light makes Chargy squint dazzled (*"eep-mm!"*) before adapting.
- **Wrist Heart-Rate Sync (`TYPE_HEART_RATE`)**: When opened manually off-charger on your wrist (`BODY_SENSORS`), Chargy syncs his breathing rhythm and subtle systolic glow pulse to your live BPM (adding an energetic warm aura during elevated post-workout heart rates, and automatically turning the PPG sensor off when placed on the charger).

### 6. Progressive Bond & Watch Face Complication
- **Progressive Affection / Bond System**: Earns bond points and tracks daily interaction streaks across 4 tiers (*Lv.1 Curious Spark* → *Lv.2 Cozy Buddy* → *Lv.3 Star Companion* → *Lv.4 Soulmate*), unlocking twinkling 4-point vector star sparkles (`✦`) around the eyes, extra double-blinks, and harmonic greeting melodies.
- **Wear OS Watch Face Complication**: Native complication data source (`SMALL_IMAGE`, `SHORT_TEXT`, and `RANGED_VALUE`) rendering Chargy's live themed eyes and battery mood directly on your Galaxy Watch face — tap him on your watch face to open Chargy anytime.

### 7. On-Watch Round AMOLED Settings Screen (`⚙`)
Open Settings via the temporary fade-out `⚙` button at `12h` (tap near the top rim anytime to reveal it), via the persistent notification action, or by long-pressing the Chargy launcher icon:
- **Live 60 fps Mini-Chargy Preview & Bond Progress Card** at the top of the list.
- **7 Eye Color Themes**:
  1. **Ice Cyan** (`#5CF4FF` signature glow)
  2. **Battery Dynamic** (smoothly shifts from Coral-Orange → Warm Amber → Ice Cyan → Emerald Mint with live battery `%`)
  3. **Sakura Pink** (`#FF85C0`)
  4. **Solar Amber** (`#FFD166`)
  5. **Neon Violet** (`#B388FF`)
  6. **Emerald Mint** (`#52FFB8`)
  7. **Crimson Coral** (`#FF6B6B`)
- **Granular Controls** *(Direct-Boot safe)*:
  - *Auto-open on charger* (cleanly starts or stops `ChargingWatcherService` in real time)
  - *Battery ring on tap*
  - *Charging sparks*
  - *Doze timeout* (`15s` / `30s` / `60s` / `Never`)
  - *Humming sound*
  - *Voice & Sing-along*
  - *Purr haptics*
  - *Quiet night hours (`23:00–06:00`)*
  - *Nightstand 90° dock*
  - *Ambient light*
  - *Heart rate sync*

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
- Microphone, body sensors, and notification permissions (`adb install -r -g`)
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
├── chargy-watch.apk                         # Pre-built signed APK ready for sideloading
├── install_watch.bat                        # Automated ADB installer (Windows)
├── install_watch.sh                         # Automated ADB installer (Linux/macOS/WSL)
└── app/src/main/
    ├── AndroidManifest.xml                  # Wear OS permissions, complication, settings & receivers
    └── java/com/chargy/pet/
        ├── PetActivity.kt                   # Full-screen AMOLED activity, lifecycle & sensors
        ├── SettingsActivity.kt              # Round-watch AMOLED Settings UI + live mini-Chargy preview
        ├── ChargingWatcherService.kt        # Dynamic magnetic charger connect/disconnect monitor
        ├── BootReceiver.kt                  # Direct-Boot-aware auto-start receiver
        ├── ChargingDreamService.kt          # Optional Android DreamService screensaver
        ├── complication/
        │   └── ChargyComplicationService.kt # Wear OS Watch Face Complication data source
        ├── prefs/
        │   └── ChargyPrefs.kt               # Device-protected preferences, color themes & Bond system
        ├── audio/
        │   ├── HummingSynthesizer.kt        # 48kHz MODE_STATIC 2-formant DSP vocal & melody synthesizer
        │   └── VoiceListener.kt             # Adaptive VAD + autocorrelation question & melody tracker
        ├── sensor/
        │   ├── MotionAnalyzer.kt            # Accelerometer/gyroscope + 90° Nightstand dock detector
        │   └── EnvironmentSensorManager.kt  # Ambient light reactions & wrist heart-rate BPM sync
        └── ui/
            ├── EyeRig.kt                    # Damped spring physics rig & emotional state machine
            └── PetView.kt                   # 60fps vector renderer, sparks, bezel, HUD & gear UI
```

---

## Building from Source

Requirements: **JDK 17+** and **Android SDK (API 35)**.

```bash
./gradlew assembleRelease
cp app/build/outputs/apk/release/app-release.apk chargy-watch.apk
```
