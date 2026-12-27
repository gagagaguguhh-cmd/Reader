# Reader

Offline manga, webtoon, and local ZIP comic reader for Android (Jetpack Compose) with parallel downloads, pattern lock privacy, smart download filters, and storage management.

## Features

- Offline manga, webtoon, and local ZIP comic reading
- Parallel chapter downloader with foreground service
- Built-in browser and optional Firebase cloud bookmark sync
- Pattern lock privacy and storage manager

## Getting Started

**Prerequisites:** [Android Studio](https://developer.android.com/studio)

1. Open the project in Android Studio and let Gradle sync.
2. *(Optional)* To enable Firebase Auth / Cloud Sync, copy `app/google-services.json.example` to `app/google-services.json` and fill in your own Firebase project configuration. The app still builds without it.
3. *(Optional)* Copy `.env.example` to `.env` if you need any local environment variables.
4. For local debug builds, configure or adjust `signingConfigs` in `app/build.gradle.kts` to use your own keystore.
5. Run the app on an emulator or physical device.

## Security Notes

Never commit `app/google-services.json`, `.env`, or keystore files (`*.jks`, `*.keystore`) to a public repository. These paths are already listed in `.gitignore`.
