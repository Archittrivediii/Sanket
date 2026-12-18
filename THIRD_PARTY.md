# Third-party software

Every library, model and tool used by Sanket. Add a row in the same commit that adds the dependency.

## In the app

| Name | Version | Licence | Used for |
| --- | --- | --- | --- |
| [Kotlin standard library](https://kotlinlang.org) | 2.5.0 | Apache 2.0 | Language runtime |
| [Jetpack Compose](https://developer.android.com/jetpack/compose) with Material 3 | BOM 2026.12.00 | Apache 2.0 | Screens |
| [AndroidX Activity Compose](https://developer.android.com/jetpack/androidx/releases/activity) | 1.13.0 | Apache 2.0 | Hosting Compose screens |
| [AndroidX Room](https://developer.android.com/jetpack/androidx/releases/room) | 2.8.5 | Apache 2.0 | Saving messages on the phone |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | 1.11.0 | Apache 2.0 | Background work and message streams |
| [Bouncy Castle](https://www.bouncycastle.org) `bcprov-jdk18on` | 1.87 | Bouncy Castle Licence (MIT style) | Ed25519 signatures |
| [AndroidX CameraX](https://developer.android.com/jetpack/androidx/releases/camera) `camera-camera2`, `camera-lifecycle`, `camera-view` | 1.7.0 | Apache 2.0 | Camera preview for scanning enrolment QR codes |
| [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) `litertlm-android` | 0.21.0 | Apache 2.0 | Running the AI model on the phone |
| [ZXing](https://github.com/zxing/zxing) `core` | 3.5.4 | Apache 2.0 | Making and reading QR codes, in the app and in `:tools` |

These also bring in other AndroidX, Kotlin and kotlinx libraries, Media3, LiteRT, Gson, Guava ListenableFuture, JSpecify and JetBrains annotations, all Apache 2.0.

## Build and test only

| Name | Version | Licence | Used for |
| --- | --- | --- | --- |
| [Gradle](https://gradle.org) | 9.9.4 | Apache 2.0 | Build; its wrapper is in this repository |
| [Android Gradle plugin](https://developer.android.com/build) | 9.5.3 | Apache 2.0 | Android build |
| [Kotlin Gradle and Compose compiler plugins](https://kotlinlang.org) | 2.5.0 | Apache 2.0 | Compiling Kotlin |
| [Kotlin Symbol Processing](https://github.com/google/ksp) | 2.3.16 | Apache 2.0 | Generates the Room code |
| [JUnit](https://junit.org) | 6.1.3 | EPL 2.0 | Unit tests |

## Models

| Name | File | Licence | Used for |
| --- | --- | --- | --- |
| [Gemma 3 1B instruction-tuned](https://huggingface.co/litert-community/Gemma3-1B-IT), 4-bit, by Google | `gemma3-1b-it-int4.litertlm`, 584 MB | [Gemma Terms of Use](https://ai.google.dev/gemma/terms) and [Prohibited Use Policy](https://ai.google.dev/gemma/prohibited_use_policy) | Suggesting SOS details the rules missed. Packed inside the APK; never committed |

Gemma is provided under and subject to the Gemma Terms of Use found at ai.google.dev/gemma/terms. The app shows this notice on its Setup screen. Anyone who passes the APK on must keep the notice and the use restrictions.
