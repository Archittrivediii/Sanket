# Sanket

Sanket is a native Android app that carries an SOS from phone to phone over Bluetooth, with no SIM signal, Wi-Fi, internet or satellite link. It is an entry for Round 2 of the iQOO Builders Cup.

**Status:** project setup and a range-test app, which sends and receives between two real phones at a desk. Range is not measured yet. The message format and urgency rules are written and tested in `:core`. A test SOS has been sent in both directions between a Motorola G85 and a OnePlus 10R at close range, using a debug-only check screen. Relaying is written and tested with simulated phones only, and is not in the app yet. The main Sanket screen is still a placeholder.

## Modules

| Module | Contains |
| --- | --- |
| `:core` | Message format, relay rules, urgency, text rules and signatures. Pure Kotlin, no Android. |
| `:mesh` | Bluetooth sending and scanning, and the background service |
| `:app` | The Sanket app, `org.sanket.app` |
| `:rangetest` | Throwaway range-test app, `org.sanket.rangetest` |

## Build

You need:

- A JDK, version 17 or later (checked with 26)
- The Android SDK with `platforms;android-37.2` and `build-tools;37.0.0`

Set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=/path/to/Android/sdk`. Then run:

```
./gradlew test assembleDebug
```

The APKs are written to `app/build/outputs/apk/debug/` and `rangetest/build/outputs/apk/debug/`. The apps need Android 12 or later.

## Documents

Start with the [overview](docs/00-overview.md). Progress is tracked in the [build plan](docs/04-build-plan.md). Credits are in [THIRD_PARTY.md](THIRD_PARTY.md).
