# Octave for Android

Octave is a client for [jellyscale](https://github.com/jellyscale-org/jellyscale). This repository holds the Android apps, built natively with Kotlin and Jetpack Compose: [Android TV](app-tv/README.md) now, and Android phones and tablets in the same Gradle build.

## Layout

- `app-tv/`: the Android TV app.
- `session/`, `catalog/`, `playback/`, `player/`, `contract/`, `design/`: the libraries the apps share.
- `spec/contract/`: the pinned jellyscale contract ([how to pin a new one](spec/contract/README.md)).
- `spec/cases/`: the behavior rules the apps implement, with their test cases ([rules](spec/cases/README.md)).

## Commands

Run from the repository root, with JDK 21 or later and the Android SDK found through `ANDROID_HOME`:

- `./gradlew check`: lint and unit tests
- `./gradlew assembleDebug`: debug builds

Each app's README has the rest.

## Read next

- [PRODUCT.md](PRODUCT.md): what Octave is
- [DESIGN.md](DESIGN.md): the design philosophy every Octave app shares
- [ARCHITECTURE.md](ARCHITECTURE.md): how this app is built
- [AGENTS.md](AGENTS.md): how the work is done
- [SECURITY.md](SECURITY.md): reporting a vulnerability

## License

Octave is free software under the [GNU General Public License, version 3](LICENSE).
