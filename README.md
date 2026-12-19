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

## Changes in 1.1

- **Settings → Display → Category position** now contains the category layout options.
- **Settings → Startup** can open KYK TV at boot on compatible devices. Android may block background launches, in which case KYK TV can post a notification if allowed.
- **Settings → Provider → Show settings QR code** prepares an encrypted, single-use code. Scan it at first launch on the new device, or enter the pairing code on a TV without a camera. Both devices must be on the same local network. The transfer includes the active provider, portable preferences, and category PIN settings. Select a download folder separately on each device.
- **Settings → Category lock** protects categories with a PIN. An unlocked category remains accessible until the library session ends or its lock settings change.
- **Settings → Playback** sets default subtitle visibility. Select an available subtitle track from the player controls.
- Channel filters can be edited. Playback failures show an error with retry options.
- Download a film, an episode, or a full season from its detail or episode screen. **Settings → Downloads** selects a folder and shows batch progress. The Android folder picker can include removable storage and network folders exposed by an installed document provider. The default on Android 10 and newer is **Downloads/KYK TV**. Downloads support direct video files and continue while the app process is running.
- Eleven additional languages are available for navigation and common controls. Remaining strings fall back to English where available.
- The launcher icon combines the play symbol with the KYK TV wordmark.

## Changes in 1.1.1

- Open **Recent series** in the series catalog and resume the last episode from its detail page. Playback position is saved per provider account.
- Reorder live categories under **Settings → Manage categories → Live**. New categories appear after the saved order.
- On TV, press **OK** or **Up** to show player controls. Left and Right still change live channels while the controls are hidden.
- **Settings → Downloads** offers app storage for devices without a working folder picker. If the selected shared destination cannot be opened, KYK TV saves the video to app storage and can play it from the original film or episode screen.

## Changes in 1.2

- The TV player includes a seek bar for on-demand video. Select the bar and use Left or Right to seek. Focus and selection have separate button colors.
- **Series → Offline series** lists available downloaded episodes. New downloads are indexed after the file is saved.
- Live category rows have compact reorder arrows. **Settings → Hide text from channels** removes configured text from display names.
- Downloads show per-file progress and the reason for a failure. Android 8 and 9 request write access for shared downloads. Newer versions use the system download collection or a folder grant.

## Changes in 1.2.1

- Downloads accept complete HTTP 200 responses and assemble consecutive HTTP 206 ranges before indexing episodes as available offline.
- The remote focus uses a dark version of the theme accent with white text.
- **Settings → About → Download from GitHub** downloads the latest stable signed APK in the app and opens Android’s installer. Android may ask you to authorize KYK TV as an installation source.

## Changes in 1.2.2

- Use the remote Back button or Android’s Back gesture to go back.
- Media and update downloads show the size and transfer speed. Restart an interrupted video download from the same film or episode to resume it when the provider supports byte ranges.

## Build from source

Install JDK 17 and Android SDK 35. Use the Gradle wrapper, or run the Windows equivalent with gradlew.bat.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The debug APK is generated at app/build/outputs/apk/debug/app-debug.apk. Release APKs must be signed with the project production key. Signing keys and provider credentials must stay outside version control.

See [the project documentation](docs/PROJECT.md) for architecture and acceptance criteria.
