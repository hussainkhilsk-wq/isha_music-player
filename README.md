# RustGlass Music

Offline Android music player with a Kotlin/Jetpack Compose interface and a Rust audio core using Symphonia for decoding and Oboe/AAudio for output.

The GitHub Actions workflow builds an arm64 debug APK and publishes `RustGlass-Music-arm64-offline`. Locally, install JDK 17, Android SDK 35, NDK 27.0.12077973, Rust's `aarch64-linux-android` target, Gradle and `cargo-ndk`, then run:

```sh
cd rust-core && cargo ndk -t arm64-v8a -o ../android-app/app/src/main/jniLibs build --release
cd ../android-app && gradle wrapper --gradle-version 8.9 && ./gradlew assembleDebug
```

The app reads the Android audio library or files explicitly selected through the system picker. It does not request Internet access. Music is decoded and played locally; the app does not copy or upload tracks. Format support depends on the enabled Symphonia codecs.
