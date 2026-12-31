# KYK TV — v1.2.10

## Scope
Native Android phone and Android TV player with adaptive navigation, minimalist dark UI (#101113, accent #A7C7BD), Italian initial locale, and user-provided authorized Xtream-compatible accounts.

## Architecture
Kotlin, Jetpack Compose and TV Compose, Media3, Retrofit/OkHttp, Room, Android Keystore. Proposed application ID: app.kyktv.player. Proposed minimum API: 26.

## Milestones
1. Gradle project, adaptive navigation and CI debug APK.
2. Xtream authentication and encrypted local credentials.
3. Live categories, channel catalog and playback.
4. VOD, series and episodes, per-account category and catalog settings, and fullscreen playback.
5. Settings pages, theme and category layout, and foreground catalog refresh.
6. Catalog search, provider replacement, appearance presets and live quality variants.
7. Room favorites, channel logos, in-player resolution selection and five interface languages.
8. Per-channel Xtream EPG, compact channel tiles, long-press menu and appearance presets.
9. Encrypted live catalog startup cache, channel name filters and accordion navigation.
10. Accordion settings, independent interface and text sizing, and explicit D-pad channel navigation.
11. Settings screens, live channel zapping and encrypted device pairing on the local network.
12. Live playback telemetry, poster grids, movie details and update access.
13. Series details, pinned accordion navigation and public GitHub releases.
14. Device startup option, two-way QR setup, category PIN, subtitles, editable filters and file downloads.
15. TV playback timeline, offline series, download diagnostics, and channel title cleanup.
16. HTTP 206 downloads and in-app installation of stable updates from GitHub.

## Security
Never commit provider credentials or log credential-bearing URLs. Prefer HTTPS. Support HTTP when explicitly configured for a legacy provider and show the transport warning before sign-in. Keep HTTPS accounts on HTTPS, including media requests. No bundled streams or proprietary backend.

## Releases
Include one `Android versionCode: N` line in the GitHub release notes, using the integer code verified in the signed APK. The app compares this value with the installed build code and checks it again against the downloaded APK before starting installation.

## Acceptance
Successful CI build, installation on phone and TV, D-pad navigation, authentication and playback tested with an authorized provider. See the [README](../README.md) for the implemented scope and on-device test steps.
