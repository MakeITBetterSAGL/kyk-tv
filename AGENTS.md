# KYK TV

- Develop directly on `main`. Publish verified stable GitHub releases when explicitly requested.
- Read `docs/PROJECT.md` before changing scope or architecture.
- Use Kotlin, Jetpack Compose for phone and Compose for TV controls, Media3, Retrofit/OkHttp and Android Keystore. Use Room when adding persistent catalog or viewing data.
- Keep the Android minimum at API 26 and the application ID at `app.kyktv.player` unless the project requirements change.
- Keep user-facing text in Italian. Verify touch and D-pad navigation when devices are available.
- Never commit credentials, signing keys, IPTV playlists or streams. Avoid logging account details and full provider URLs. Prefer HTTPS and warn before sign-in when an HTTP provider is explicitly configured. Keep HTTPS accounts on HTTPS, including media requests.
- Run `./gradlew testDebugUnitTest lintDebug assembleDebug` with JDK 17 and Android SDK 35. Report device and provider checks separately.
