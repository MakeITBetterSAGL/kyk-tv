# KYK TV

KYK TV is an IPTV player for Android phones, Android TV, and Google TV. It requires Android 8.0 or later and an authorized Xtream-compatible provider account. The app does not include channels, subscriptions, or playlists.

## Install

Download the signed APK from [GitHub Releases](https://github.com/MakeITBetterSAGL/kyk-tv/releases/latest). Open **Settings → About** in the app to check the installed version and look for updates.

Android checks the signing certificate when updating an installed app. If you previously installed a debug build signed with a different key, use **Receive settings by QR** after installing the official app to restore preferences from another device.

## Features

- Browse live channels, films, and series. Film and series detail pages show the artwork, plot, reviews, and trailer supplied by the provider.
- Use live favorites, per-channel program guides, channel name filters, and three-column film and series galleries.
- Browse categories above, alongside, or in an accordion. Selecting a category in the accordion puts its heading at the top, with its channels directly below.
- Pair devices on the same local network to configure a provider from a phone or transfer settings during setup.
- Change the app language, theme, font, interface scale, and text size.

## Build from source

Install JDK 17 and Android SDK 35. Use the Gradle wrapper, or run the Windows equivalent with gradlew.bat.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The debug APK is generated at app/build/outputs/apk/debug/app-debug.apk. Release APKs must be signed with the project production key. Signing keys and provider credentials must stay outside version control.

See [the project documentation](docs/PROJECT.md) for architecture and acceptance criteria.
