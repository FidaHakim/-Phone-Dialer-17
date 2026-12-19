# Contributing to Phone

Thank you for your interest in contributing to **Phone**! Whether you are fixing an OEM lockscreen quirk, improving Pure Voice DSP quality, or refining Jetpack Compose screens, your contributions are appreciated.

## Before You Start

- **Proposals First:** For substantial new features, architectural changes, or major UI redesigns, please open a GitHub issue to discuss your proposal before writing code.
- **Direct Fixes:** Bug fixes, unit tests, OEM compatibility tweaks (e.g., Infinix XOS, ColorOS, OneUI), and documentation updates can be submitted directly via a pull request.
- **Branching Workflow:** Branch off the active development or `main` branch using a descriptive branch name (e.g., `fix/infinix-lockscreen-wake` or `feat/local-video-bitrate`).

## Development Environment

To build and test the Android project locally, you will need:

- **JDK:** Java 17 or higher (Eclipse Temurin 17 recommended)
- **Android SDK:** `compileSdk 36` and `targetSdk 36` (`minSdk 24`)
- **Build System:** Bundled Gradle Wrapper (`./gradlew`)

## Building & Testing

Run these checks from the repository root before submitting a pull request:

```bash
# Compile the debug APK
./gradlew assembleDebug

# Run all JVM and Robolectric tests
./gradlew :app:testDebugUnitTest
```

## Coding & UI Standards

- **Kotlin & Jetpack Compose:** Use Material Design 3 components, centralized theming (`Theme.kt`), and `StateFlow` / `ViewModel` state management.
- **Accessibility & Testing:** Ensure interactive controls reserve at least `48.dp` touch targets, provide non-null `contentDescription` values where meaningful, and attach `Modifier.testTag("snake_case_name")` to primary interactive controls.
- **Robolectric Tests:** Pin `@Config(sdk = [36])` on Robolectric test classes and avoid emulator-only instrumentation tests (`androidTest`).
- **Secrets & Privacy:** Never commit `.env` files, keystores, or hardcoded API keys. Follow `.env.example` conventions for any configuration placeholders.
