# Architecture

## Layout

- One Gradle build: an `app-tv` and an `app-mobile` module, and the libraries they share (`session`, `catalog`, `playback`, `player`, `contract`, `design`).
- `spec/contract/`: the pinned server contract. `spec/cases/`: written rules with test cases.
- Create a module with its first code.
- Keep each app's commands and test setup in a `README.md` in its own module.

## Domains

- Contract: the pinned server contract and how to read it.
- Session (core): the server, who is signed in, the credential, and the signed-in network path.
- Playback (core): one viewing, from Play to stop, its state machine, reports to the server, and reconciliation with Player.
- Player (core): the platform's video engine; it shows the picture and reports what happened.
- Catalog: what the viewer browses, and their place in it as the server gives it.
- Design language: tokens, words and component rules.
- App shell: thin UI shell for the app's screens, navigation, rendering state, and input.
- Distribution: builds, signing and releases.

## Dependency rules

- Depend only this way: App shell to Catalog, Playback and Session; Catalog and Playback to Session; Playback to Player through its interface.
- Keep playback-to-player reconciliation (track switching, restart decisions, recovery, progress reporting, and state machines) in `playback` or a shared coordinator library, so `app-tv` and `app-mobile` stay thin UI shells.
- Session, Playback and Catalog may read Contract; App shell may construct Player and show its picture. Do not import `contract` models directly in `app-tv` or `app-mobile` for domain rules that belong in shared libraries.
- Keep Contract free of requests, platform APIs and credentials.
- Keep pure-Kotlin shared modules (`contract`, `catalog`, and `playback`) free of Android platform dependencies so their rules and state machines run in plain JVM unit tests.
- Let only Session hold the account credential; give other domains no way to read it.
- Fetch public pictures through Session's client, without the credential.
- Treat a temporary picture link like a media link.
- Give Player a media link, track choices and a start position; let it know nothing of accounts or titles, and call no API.
- Let the server decide what continues, what is next, what a viewer may see and how a title plays.
- Construct clients, stores and engines only where the app starts.

## Sharing

- Share no code with the other Octave apps; share only `DESIGN.md`.
- Keep the design language's tokens, words and icons in the `design` library, and the contract's models in the `contract` library.
- Implement every rule in `spec/cases/` and run its cases.
