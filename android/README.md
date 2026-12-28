# Ledger for Android

A native app (Kotlin, Jetpack Compose) for the same Google Sheet the web app uses. No server: the phone talks to the Google Sheets API with the Google account on it.

- **core** the sums, ported from the web app's `logic.js`, `brain.js`, `forecast.js`, `insights.js`
- **data** reading and writing the sheet. An entry is saved on the phone first and sent as one request with its balance change; the row is noted before sending, so a lost answer never writes it twice
- **ui**, **widget** the screens, the home screen widget, the Quick Settings tile

## Build

`./gradlew :app:assembleRelease` with an Android SDK (platform 35). For a signed build put `keystore.properties` here (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). It and the key are git-ignored and must stay out of the repository. An update installs over the old app only when signed with the same key.

`./release.sh "What is new"` builds the signed app and puts it with `latest.json` in `/app`, which GitHub Pages serves next to the web app. The installed app checks that file when it is opened, downloads the new version, compares its SHA-256 and hands it to Android, which only accepts the same signing key.

Google has to know the app: in the web app's Google Cloud project, create an OAuth client of type Android with package `io.github.ahadgitit.ledger` and the SHA-1 of the signing key (the app shows both under Settings, Google setup).

## Test

`./gradlew :app:testDebugUnitTest` runs on a made-up sheet. `LEDGER_FIXTURE` and `LEDGER_GOLDEN` add a comparison with the web app's own answers, `LEDGER_SHOTS` with `-Proborazzi.test.record=true` writes pictures of the screens.

Fonts: Inter and JetBrains Mono, both under the SIL Open Font License (`licenses`).
