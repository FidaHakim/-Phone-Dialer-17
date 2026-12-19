<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="112" alt="Phone app icon" />

# Phone

**A fast, modern Android Phone Dialer featuring Live Call Translation, Pure Voice DSP isolation, offline Wi-Fi & Bluetooth Local Calling, and custom Contact Posters.**

[![Developer](https://img.shields.io/badge/Developer-fidahakim-7F52FF?style=for-the-badge&logo=github&logoColor=white)](https://github.com/fidahakim)
[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white)](app/build.gradle.kts)
[![Target SDK](https://img.shields.io/badge/Target%20SDK-36-2E7D32?style=for-the-badge)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)](gradle/libs.versions.toml)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)](app/build.gradle.kts)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

[About](#about-the-app) · [Features](#features) · [Tech Stack](#tech-stack) · [Project Structure](#project-structure) · [Building](#building-from-source) · [Contributing](CONTRIBUTING.md) · [Security](SECURITY.md)

</div>

---

## Developer

Developed with ❤️ by **[fidahakim](https://github.com/fidahakim)**. Contributions, bug reports, and feedback are always welcome!

---

## About the App

**Phone** (`com.sufer.callservice`) is a high-performance, open-source Android dialer built natively with **Kotlin** and **Jetpack Compose (Material 3)**. It is meticulously designed to provide a butter-smooth, lag-free telephony experience while integrating advanced assistive communication features that bridge cellular calls, offline local networking, and real-time AI speech processing without compromising low-end device performance.

---

## Core Features

### 1. Carrier Telephony & Full-Screen Lockscreen Caller ID
- **Default Dialer Integration**: Fully implements Android `InCallService` and `CallScreeningService` to manage outgoing/incoming cellular calls, call waiting, hold, conference merging, DTMF tones, and dynamic audio routing (Earpiece, Speaker, Bluetooth, Wired Headset).
- **Direct Lockscreen Wake on Infinix & All OEMs**: Automatically wakes and launches an isolated full-screen call session (`CallSessionActivity`) directly over the lockscreen. Includes robust Transsion XOS (Infinix / TECNO) and standard Android 10–15 window flag handling, display cutout support (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`), and a post-wake 240ms launch verification retry.
- **WhatsApp-Style Notifications**: Renders `NotificationCompat.CallStyle` incoming banners and ongoing call controls, with quick-reply SMS, ringer silence, speaker pre-toggle, and task cleanup (`finishAndRemoveTask()`) so the dialer never lingers open after a call ends.
- **Lockscreen Readiness & Permissions Guide**: Dedicated setup card in Settings (`Caller ID Display`) with one-tap actions for Full-Screen Intent permissions and OEM lockscreen display settings.

### 2. Offline Local Calling (Wi-Fi LAN & Bluetooth RFCOMM)
- **Zero-Carrier Local Voice & Video Calls**: Connects directly with nearby peers over **Wi-Fi LAN** or falls back automatically to **paired Bluetooth RFCOMM** when Wi-Fi is unavailable (no Wi-Fi Direct dependency).
- **Optional Local Video Calls**: Real-time peer-to-peer video streaming powered by CameraX with front/back camera toggling.
- **Optimized Low-RAM Background Service**: Runs inside an isolated background process (`android:process=":localcall"`) utilizing bounded Looper threads and watchdog keep-alives to maintain a strict **20–40 MB** RAM footprint even when cleared from Recents or with the screen off.

### 3. Assistive Audio Engine & Live Translation
- **Pure Voice Isolation**: 100% on-device STFT digital signal processing (`NoiseReductionEngine`) that cleans background noise and transit sounds during calls.
- **Live Call Translator**: Real-time two-way call translation bridging speech-to-text, public translation endpoints with offline phrase fallback, and spoken audio output with intelligent microphone yielding.
- **AI Call Summaries & Spam Protection**: Post-call AI recap generation and caller risk inspection backed by local Room persistence.

### 4. Customization & Butter-Smooth Performance
- **Custom Contact Posters**: Personalize incoming/in-call full-screen posters using photo galleries, curated gradients, blur effects, and color themes.
- **T9 Smart Dialpad & Fast Scrolling**: Instant indexed T9 contact matching, call log deduplication via `libphonenumber`, and smooth lazy list rendering tuned for high refresh rates and low-end devices.

---

## Tech Stack

| Component | Technology |
| :--- | :--- |
| **Language & Architecture** | Kotlin, Kotlin Coroutines, `StateFlow`, MVVM, Clean Separation |
| **User Interface** | Jetpack Compose, Material Design 3, Navigation Compose, Edge-to-Edge |
| **Telephony & Services** | Android `TelecomManager`, `InCallService`, `CallScreeningService`, `ForegroundService` |
| **Audio & Video DSP** | `AudioRecord` / `AudioTrack` STFT DSP, CameraX (`camera2`, `lifecycle`, `view`) |
| **Persistence & Utils** | Room Database (KSP), Jetpack DataStore Preferences, `libphonenumber` (geocoder & carrier) |
| **Testing Suite** | JUnit 4, Robolectric (SDK 36), Compose UI Test Runner |

---

## Project Structure

```text
app/src/main/java/com/example/
├── MainActivity.kt              # Entry point, T9 dialer tabs & adaptive chrome
├── ai/                          # Live call translation, spam risk & call summary helpers
├── audio/                       # Pure Voice STFT DSP noise reduction, ringback/alerts, call recorder
├── data/                        # Room database, repositories, contact canonicalizer & DataStore settings
├── localcall/                   # Isolated :localcall foreground service, Messenger IPC, LAN/BT engine
├── telecom/                     # InCallService, CallScreeningService, CallStyle notifications, XOS lockscreen helper
└── ui/                          # CallSessionActivity, DialerViewModel, Compose screens, theme & components
```

---

## Building from Source

### Prerequisites
- **JDK**: Java 17 or higher (Eclipse Temurin 17 recommended)
- **Android SDK**: `compileSdk 36` / `targetSdk 36` (`minSdk 24`)
- **Gradle**: Bundled Gradle wrapper (`./gradlew`)

### Build Commands

```bash
# Clone repository
git clone https://github.com/fidahakim/Phone.git
cd Phone

# Compile debug APK
./gradlew assembleDebug

# Run Robolectric & unit tests
./gradlew :app:testDebugUnitTest
```

> **Note:** Keyless public translation APIs are used by default; no proprietary API keys are required to build or run.

---

## Contributing

Contributions, bug reports, and OEM lockscreen compatibility improvements by the community are warmly welcome! Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.

## Security

To report a security issue or vulnerability privately, please review [SECURITY.md](SECURITY.md).

## License

This project is licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE) for details.
