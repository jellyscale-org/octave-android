# Octave for Android TV

## Needs

- The tools `mise.toml` pins, including Temurin 25 (Robolectric needs Java 21 or later for API 36); see the root README
- Android SDK platform `android-37.1` and build tools 36.0.0, found through `ANDROID_HOME`
- Rust 1.95.0 (`rustup`) with targets `aarch64-linux-android`, `armv7-linux-androideabi`, and (for debug/emulator builds) `x86_64-linux-android`
- `unzip`, and `readelf` from binutils, which the release checks and the build for Google Play run

`.github/workflows/android.yml` runs the lint, unit tests, builds and release checks. `.github/workflows/publish-android-tv.yml` publishes to Google Play (below).

## Commands

Run from the repository root, each command through `mise exec --` so that it uses the pinned tools:

- `mise exec -- ./gradlew check`: lint and unit tests
- `mise exec -- ./gradlew assembleDebug`: debug APK, in `app-tv/build/outputs/apk/debug/`
- `mise exec -- ./gradlew assembleRelease`: unsigned release APK, ARM only
- `mise exec -- ./gradlew :app-tv:assembleDogfood`: unsigned dogfood APK, `app-tv/build/outputs/apk/dogfood/app-tv-dogfood-unsigned.apk`

After a dependency change, refresh the checksums, review the diff, and commit it:

```sh
mise exec -- ./gradlew --write-verification-metadata sha256 check assembleDebug assembleRelease :app-tv:bundleRelease :app-tv:packageReleaseUniversalApk assembleDogfood assembleLab assembleDebugAndroidTest assembleNonMinifiedRelease assembleBenchmarkRelease
```

Skip `clean` here so Gradle preserves its build cache; run `clean` only when resetting corrupted build state. The checksums cover Linux's `aapt2` only: a macOS or Windows build needs its own added.

## IDs

| Build | Application ID | Name on the TV |
| --- | --- | --- |
| `release`, uploaded to Google Play | `cloud.jellyscale.octave` | Octave |
| `dogfood` | `cloud.jellyscale.octave.dogfood` | Octave Dev, with a DEV banner |
| `debug`, `nonMinifiedRelease`, `benchmarkRelease` | `cloud.jellyscale.octave.dogfood` | Octave |
| `lab` | `cloud.jellyscale.octave.dogfood.lab` | Octave lab |

`dogfood` is release under the dogfood ID and name, for a TV that runs `main`: it installs beside the app from Google Play, which has another ID and signer. It has its own sign-in and settings.

## Release checks and installing

Run from the repository root:

- `app-tv/scripts/check-release-apk.sh`: checks the release APK just built; CI runs it
- `app-tv/scripts/check-release-bundle.sh`: after `mise exec -- ./gradlew :app-tv:bundleRelease :app-tv:packageReleaseUniversalApk`, checks the bundle through the APK bundletool makes from it; CI runs it
- `app-tv/scripts/test-build-play-bundle.sh`, `app-tv/scripts/test-upload-signing.sh`, `app-tv/scripts/test-publish-play-bundle.sh` and `.github/scripts/test-check-publish-needed.sh`: test what the build for Google Play, the upload key and the publish workflow's scripts refuse; CI runs them
- `app-tv/scripts/install.sh <serial> <apk>`: the only way to install; a physical device must be a TV and the APK signed, not with a debug key, and not debuggable

Never run Gradle's `installDebug`, `installLab` or `connected*AndroidTest` while any device that is not an emulator is attached: they install on every attached device, past the guard. Every connected Gradle command must start with `ANDROID_SERIAL=emulator-NNNN`, using your own emulator's serial, so it cannot target another device. Never run a connected task without it.

The release APK is unsigned. Keep the signing key outside every checkout and sign a copy with the SDK's `apksigner`, never with the upload key.

## Uploading to Google Play

The upload key is the publisher's. It is never committed or printed, and never put on a command line, in an artifact or in a cache. Besides the publisher's own copy, GitHub holds one as a secret of the environment `google-play`, which only `main` can use, for the publish workflow; only the step that signs reads it. Anyone who can merge to `main` can add or change a workflow that reads it, so review every change to the workflows and their scripts with that in mind. Google Play signs what testers install with its own app signing key (Play App Signing), so a lost or leaked upload key can be reset in Play Console.

### Make the upload key, once

From the repository root, so that `mise` supplies the pinned Java's `keytool`, make the key in a folder outside every checkout:

```sh
mkdir -m 700 ~/octave-upload-key
mise exec -- keytool -genkeypair -keystore ~/octave-upload-key/upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=Octave upload'
```

`keytool` asks twice for a password of at least six characters. Use plain ASCII with no backslash and no space at either end: the build reads it from a properties file, where a backslash starts an escape, other characters are read as Latin-1 and spaces at the ends are dropped. In the same folder, write `upload.properties` with that password twice:

```properties
storeFile=upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

Make both files readable by you alone, and back them up somewhere private:

```sh
chmod 600 ~/octave-upload-key/upload.jks ~/octave-upload-key/upload.properties
```

This key signs the bundle for Google Play and nothing else. Never sign the dogfood build, or any other development build, with it.

### Build the bundle

From a clean checkout of the latest `main` (not a shallow clone), with `ANDROID_HOME` set:

```sh
OCTAVE_UPLOAD_SIGNING_PROPERTIES="$HOME/octave-upload-key/upload.properties" mise exec -- app-tv/scripts/build-play-bundle.sh
```

It prints where the bundle is, `app-tv/build/outputs/play/octave-tv-<version code>.aab`, and the signing certificate's SHA-256. It leaves no bundle when the key or the version code is missing or wrong, or when a release check fails.

The version code is ten times the number of commits on `main` up to the one built, plus 1 for Android TV; a phone app sharing this ID takes another last digit. Google Play takes a code once only and at most 2100000000.

### Upload the first time

These steps follow Google's help pages and have not been tried in Play Console.

1. In Play Console, click Create app. It asks for the package name: enter `cloud.jellyscale.octave`, fill in the rest of the form, accept the declarations, including the Play App Signing terms, and create the app. A package name is permanent once a bundle is uploaded and is never reused.
2. Under Test and release (some Google pages say Setup), Advanced settings, Form factors, click Add form factor, choose Android TV and upload a TV screenshot. Play also requires a TV banner, 1280 by 720 pixels without transparency, to publish a TV app.
3. Google recommends a dedicated release track for Android TV, which keeps a later phone app's releases apart. It cannot be changed once saved, so decide before uploading. To use one, click Manage for Android TV on the same tab, choose Use a dedicated release track for Android TV, opt in to Android TV and save. Opting in sends the app to Android TV quality review and needs TV screenshots on every store listing.
4. Under Test and release, Testing, Internal testing, click Create new release and upload the bundle. Keep Play App Signing's default, a key Google generates. Click Next and roll out the release. The help pages do not say how this page offers a dedicated Android TV track.
5. On the Testers tab, make an email list of up to 100 testers, select it, add a feedback address, copy the link and save. The link shows only once the release is published and can take a few hours to work.
6. Each tester opens the link with the Google account their TV uses and accepts. Searching Google Play does not find a test app, so they install from the app's Google Play page: on a phone, the arrow beside Install, then the TV; on a computer, Install, then the TV. Google describes this for apps in general, not for test apps.

The build's printed SHA-256 matches the one under Upload key certificate in Play Console (Protected with Play, then Play Store distribution or Play Store protection, then Play app signing).

### Upload again

Once `main` has at least one more commit, pull it, run the same command and upload the new bundle to a new release on the same track. Testers get it as an update.

### Publish from GitHub Actions

`publish-android-tv.yml` runs automatically on `main` after `android.yml` succeeds on a push to `main`, and can still be started by hand on `main`. Its first job (`check`, no secret) confirms the event and commit are on `main`, skips only when every file changed since the newest ancestor `publish-android-tv.yml` run on `main` that actually published or genuinely skipped is outside the shipped Android TV app (publishing when unsure), and confirms `ci.yml` succeeded for that commit; a run started by hand on `main` skips the diff check and always builds and attempts to publish. The `build` job builds and checks the unsigned bundle with no secret, and the `publish` job signs that bundle and puts it on the internal testing track. That job signs in to Google as the workflow itself (Workload Identity Federation): no Google key is made or stored. It publishes nothing, and passes, when Google Play already holds this version code or a newer one, so runs that overlap end with the newest. Every call is made once; a failed run is red, says why and is run again by hand. When the workflow cannot publish, build and upload by hand, as above.

It needs the app in Play Console with a first bundle uploaded by hand (Upload the first time, above): Google's API can neither make an app nor take its first upload. Then set it up once, in this order. These steps follow Google's and GitHub's documentation and have not been tried.

**1. Google Cloud.** With the [`gcloud` CLI](https://cloud.google.com/sdk/docs/install), signed in as yourself, in a project of your own (`gcloud projects create <project id>` makes one):

```sh
PROJECT=<project id>
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com --project "$PROJECT"
gcloud iam service-accounts create play-publisher --project "$PROJECT"
gcloud iam workload-identity-pools create github --project "$PROJECT" --location global
gcloud iam workload-identity-pools providers create-oidc octave-android --project "$PROJECT" --location global --workload-identity-pool github --issuer-uri https://token.actions.githubusercontent.com --attribute-mapping google.subject=assertion.sub --attribute-condition "assertion.repository_id == '1491521426' && assertion.ref == 'refs/heads/main' && assertion.environment == 'google-play' && assertion.workflow_ref == 'jellyscale-org/octave-android/.github/workflows/publish-android-tv.yml@refs/heads/main'"
NUMBER="$(gcloud projects describe "$PROJECT" --format='value(projectNumber)')"
gcloud iam service-accounts add-iam-policy-binding "play-publisher@$PROJECT.iam.gserviceaccount.com" --project "$PROJECT" --role roles/iam.workloadIdentityUser --member "principal://iam.googleapis.com/projects/$NUMBER/locations/global/workloadIdentityPools/github/subject/repo:jellyscale-org@297717224/octave-android@1491521426:environment:google-play"
```

Give the service account no role in the project and make no key for it.

**2. Play Console.** Under Users and permissions, click Invite new users and enter `play-publisher@<project id>.iam.gserviceaccount.com`. Give it no account permissions. Under App permissions, add Octave alone and tick only Release apps to testing tracks (leave View app information, if Play Console ticks it too). Whether Release apps to testing tracks alone lets the API list tracks and commit an edit is unverified.

**3. GitHub environment.** In the repository's Settings, Environments, make `google-play`. Under Deployment branches and tags choose Selected branches and tags, and add one rule, for the branch `main`. Turn off Allow administrators to bypass configured protection rules, and require no reviewers. Do this before putting the key in.

**4. The key and settings,** from the computer that holds the key. Neither command prints it:

```sh
base64 < ~/octave-upload-key/upload.jks | gh secret set UPLOAD_KEYSTORE_BASE64 --env google-play --repo jellyscale-org/octave-android
sed -n 's/^storePassword=//p' ~/octave-upload-key/upload.properties | gh secret set UPLOAD_KEY_PASSWORD --env google-play --repo jellyscale-org/octave-android
```

Then the three settings that are not secret, as environment variables:

```sh
gh variable set UPLOAD_CERTIFICATE_SHA256 --env google-play --repo jellyscale-org/octave-android --body '<SHA-256 under Upload key certificate in Play Console>'
gh variable set WORKLOAD_IDENTITY_PROVIDER --env google-play --repo jellyscale-org/octave-android --body "projects/$NUMBER/locations/global/workloadIdentityPools/github/providers/octave-android"
gh variable set PLAY_SERVICE_ACCOUNT --env google-play --repo jellyscale-org/octave-android --body "play-publisher@$PROJECT.iam.gserviceaccount.com"
```

**Publish:** under Actions, `publish-android-tv`, Run workflow, on `main`.

If Play Console still shows the app as a draft, Google's API may take only draft releases, and the run fails saying so: upload by hand until it is no longer a draft (what ends that is unverified). A run also fails, saying so, while changes of the app are in review, rather than cancel that review. The workflow publishes to `tv:internal`, the dedicated Android TV internal testing track; Google's [APKs and Tracks page](https://developers.google.com/android-publisher/tracks) says internal testing is `qa` and form factor tracks use `<prefix>:<defaultTrackName>` (so `tv:qa` for Android TV), whereas `edits/tracks` for this app returned `production`, `beta`, `alpha`, `internal`, `tv:beta`, `tv:internal` and `tv:production`, and a run fails, saying so, when `tv:internal` is missing.

## The debug build

The debug build shows invented sample titles (`src/debug/`) and plays a small invented test film. Only it reads these extras; `check-release-apk.sh` fails if any of them reaches release.

- `--es dev.octave.tv.library examples`: titles from a stand-in server made of the pinned contract's example answers (`spec/contract/contract.json`, copied into the debug build's assets). Nothing is sent anywhere.
- `--es dev.octave.tv.home continue`: the sample titles with a Continue watching row and a Resume lead; the sample alone has nothing to continue. `--es dev.octave.tv.home empty` takes Continue watching away from the stand-in server's examples, and `--es dev.octave.tv.home failed` shows Continue watching failing to load, then loading the sample's titles on Try again.
- `--es dev.octave.tv.signin fake`: opens on the sign-in, against a stand-in (`src/debug/kotlin/dev/octave/tv/signin/FakeTvSignIn.kt`) that sends nothing anywhere; each address's first label chooses what it does (its comment lists them).
- `--es dev.octave.tv.signin server`: signs in by approval to a server at `localhost` or `127.0.0.1` only, such as jellyscale's development server, and plays its films. On the emulator, run `adb -s <serial> reverse tcp:8420 tcp:8420`, type `http://localhost:8420` and continue past the plain http warning. Approve the code at Octave Web's `/tv`.

The test film, `src/debug/assets/test-films/test-film.mkv`, is made from ffmpeg's own sources by `scripts/make-test-film.sh`.

## Format lab

A developer tool for the picture and sound tests: the `lab` build type (`src/lab/`), installed beside the app as `cloud.jellyscale.octave.dogfood.lab`. It is not debuggable, asks for no `INTERNET` permission and is never part of release.

To sign it, set `OCTAVE_SIGNING_PROPERTIES` to the absolute path of a Java properties file outside every checkout that holds `storeFile` (absolute, or relative to the file), `storePassword`, `keyAlias` and `keyPassword`. Then, from the repository root:

- `mise exec -- ./gradlew --no-configuration-cache :app-tv:assembleLab`: APK in `app-tv/build/outputs/apk/lab/`. Without the variable it is unsigned (`app-tv-lab-unsigned.apk`), which no device installs; `install.sh` refuses it on a physical TV. With the variable set, the lab is not packaged if the flag is missing (Gradle's configuration cache, in the checkout, would hold the passwords), if the file is incomplete, or if it or the key is inside a checkout. A wrong password or alias fails with Gradle's own message, which names the key file, so do not post that log.
- `app-tv/scripts/install.sh <serial> app-tv/build/outputs/apk/lab/app-tv-lab.apk`

The launcher shows it as "Octave lab", with a LAB banner.

`scripts/make-grey-card.sh <file>` makes a mid-grey test card, a minute of `#808080` with the time in a corner, to copy into `test-media` and judge the loader over.

Open the lab once, so that it creates its `test-media` folder, then copy files to `/sdcard/Android/data/cloud.jellyscale.octave.dogfood.lab/files/test-media/` and return to it. Select plays a file, then pauses and resumes it; Left and Right seek 10 s; Up shows the facts, then nothing, then the app's mid-film loader over the picture, which never waits in the lab, so the loader can be judged over any frame; Down switches between normal speed and 1.5x; Menu plays the next sound track; Back returns to the list.

While a file plays, the lab shows what the `:player` library reports, updated as it changes, in three columns that fit one screenshot: playback (phase, failure, position, speed played and asked, whether speed can change or decodes passed-through sound, a track or speed switch in progress or failed), picture (format, decoder and whether it is hardware, decoded size, pixel shape, aspect ratio, Dolby Vision profile, range shown, frame rate, display rate, frame-rate match) and sound (format, channels, Atmos, passed through or decoded, decoder, sound tracks with the playing one marked `>`). Anything the player does not report reads "Unknown". The lab adds nothing of its own: the player asks the display for the film's frame rate and reads its HDR itself.

## Test media

`mise exec -- app-tv/scripts/generate-samples.sh` (from the repository root) builds the picture, sound and subtitle samples and checks them with `ffprobe`. It needs Python 3, and `ffmpeg` with libx264, libx265, libsvtav1 and the experimental `dca` encoder. The output, `app-tv/build/test-media/` (about 500 MB), replaced only after a run passes its checks, is ignored by git, and Gradle's `clean` removes it. Never commit these samples; the only media committed is the debug build's small test film (The player).

## Sample artwork

The debug build's invented titles have invented pictures and headshots, in `src/debug/assets/sample-art/`: 16:9 pictures (`b-*.webp`) at 1024 by 576, episode stills (`e-*.webp`) at 480 by 270, posters (`p-*.webp`) at 448 by 672 and headshots (`h-*.webp`) at 304 by 304, as WebP at quality 82.

- **How they were made:** generated with Google's Gemini image model. Google's Gemini API terms say Google claims no ownership of generated content, may generate the same or similar content for others, and leaves responsibility for its use to the user. No picture is meant to show a real film, show, person or brand.
- A poster's lettering names its title, so a poster is only given to the title it names.
- Only the debug build carries them, with the rest of the sample (`src/debug/kotlin/dev/octave/tv/sample/`, `SampleLibrary`); `check-release-apk.sh` fails if any reaches release.

## Tests

The unit tests run on the debug build, so Home, Films and Shows, and the film and show pages they open, show the debug build's invented content (`src/debug/kotlin/dev/octave/tv/sample/`) unless a test's application names its library or sign-in (`LibraryOwner`, `SignInOwner`). `mise exec -- ./gradlew check` runs their remote-control tests on a simulated 1080p TV (Robolectric), which read the drawn pixels where words and focus must be seen.

### Focus gate

`app-tv/scripts/focus-gate.sh [--full|--fast] [--skip-build] <emulator serial>` runs checked single D-pad taps on the real app (`MainActivity`). By default (about 3 to 5 minutes), it runs one scripted smoke walk (`dev.octave.tv.FocusTest#smokeWalk`) with no random taps and expects `OK (1 test)`. `--fast` is kept as an alias for the default smoke walk. Pass `--skip-build` to reuse already-built debug and androidTest APKs instead of invoking Gradle. Pass `--full` to run all three seeds (`firstRun`, `secondRun`, `thirdRun`), each walking the whole scripted tour and then 100 taps at random (742 checked taps per seed), expecting `OK (3 tests)`. Regular PRs rely on fast Compose and unit tests; run the default smoke walk after major navigation or layout rewrites, and run `--full` before release alongside real devices. A walk cut short fails the gate, and the number grows with the walk. Each run first walks the sign-in, its taps checked the same way and counted on top: opened against the stand-in sign-in and walked through every screen it reaches without approving (`SignInWalk`), the address typed as a keyboard types. Then Octave opens afresh for the walk: Home, opened with titles to continue (`dev.octave.tv.home continue`), with the lead's Resume played and left once, its Details opening the lead's page, and a Continue watching card played and left once, Films and Shows, the pages of two films and three shows opened from them, and the player opened from each film's page, paused once it shows its band, and the account menu, opened from the side menu's Account row, and Settings, opened from its own row and walked through every setting, choice and licence, on a 1920 by 1080, 320 dpi Android TV emulator of API 34 or later, at the default text size. The script uninstalls the app and its test APK from that emulator first, so the gate starts at the app's defaults and on the address step, with nothing kept from an earlier install. Held keys and bursts are extra on top, not counted. It fails on wrong, lost, clipped or invisible focus, including a card outside the safe area, a screenshot in which any of the picture ring's four edges is not pink, or a focused card missing either of its lines of words. The ring alone shows which card has focus; a row of the side menu, a quick filter, Sort, Jump to a letter, a letter and a sheet's row must have the ring on all four sides of what is drawn, which must be inside the safe area. A time in the Finish by sheet must be the row the presses lead to, not only a time. On a title's page, Resume or Play, the watched button, More and its sheet, the choice rows and their menus, the seasons, About, the note's sheet, episode rows, the episode menu (held Select and the Menu key) and an episode's page must have the ring on all four sides, inside the safe area. Select on a card opens a page only where the oracles hold a copy of it (`PageOracles`); the gate never presses Select on any other card, and on a Continue watching card, which plays, only in the scripted walk. In the player, the band's buttons, the timeline and the rows of Subtitles and audio must have the ring on all four sides; with nothing on screen the picture holds focus and nothing shows it, by design (`PlayerOracle`). Only the scripted walk presses Select on Resume, Play or Start over: playing, the band hides by itself after five seconds. The gate goes through the quick filters, Sort, the letters and both sheets, but never chooses a time in Finish by: what that leaves depends on the clock, so the Robolectric tests cover it on a fixed evening. An immediate check after each single tap, other than Select and Back, fails if focus disappears. Burst keys are sent back to back with nothing read between them, and are checked after the burst. The script refuses any serial that is not `emulator-NNNN` and any device that does not report itself as an emulator. Start the emulator from a cold boot, drawing with the computer's GPU (`-no-snapshot-load -gpu host`; `-gpu swiftshader_indirect` has crashed the emulator during a run). Instead of waiting 10 minutes after boot, the script waits briefly for Android boot completion (`sys.boot_completed` == `1`) and makes a best-effort attempt to suppress heads-up notifications (`settings put global heads_up_notifications_enabled 0` and `cmd notification set_dnd on`), ignoring failure on emulators that do not support either command. A failed check leaves its screenshot in `app-tv/build/outputs/focus-gate/`. The run goes on on the emulator and writes its report there, so a lost adb connection does not lose it; the script reads until the report is finished, and a report it cannot read fails the gate. It ends with a verdict naming the app's commit and the computer's load. `app-tv/scripts/test-focus-gate.sh` tests what the script makes of a run. A filtered run with extra `am instrument` arguments (such as `-e class dev.octave.tv.FocusTest#firstRun` after the serial, without `--full` or `--fast`) is **not the gate**.

Back on the top bar leaves Octave, so the gate never sends it there, except in Settings, where it returns to the screen Settings was opened from; the Robolectric tests cover leaving.

The expected focus comes from `HomeOracle`, `GridOracle` and `PageOracles`, which hold their own copies of the titles, what has been watched, the orders, tabs and sizes and share nothing with the app: change them when the intended behaviour or the sample content changes, never to match what the app does.

### The focus harness

`app-tv/src/harness/` is a synthetic Home, in the debug, `nonMinifiedRelease` and `benchmarkRelease` builds and never in release. The benchmarks below use it, so their numbers say nothing about the real Home. The profile generator starts `MainActivity`, which in those builds opens on sign-in.

### Baseline Profile and benchmarks

The code is in `app-tv/baselineprofile/`. With only your own emulator attached (these tasks install on every attached device):

- `ANDROID_SERIAL=emulator-NNNN mise exec -- ./gradlew :app-tv:generateReleaseBaselineProfile`: writes `app-tv/src/release/generated/baselineProfiles/`.
- `ANDROID_SERIAL=emulator-NNNN mise exec -- ./gradlew :app-tv:baselineprofile:connectedBenchmarkReleaseAndroidTest -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.enabledRules=Macrobenchmark`: cold start and frame times.

An emulator needs `-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`, and its numbers prove nothing about a device.

## Focus in Compose

The harness shows each of these:

- A lazy list saves only the items on screen when its screen is left. Keep each row's scroll and focused place above the `LazyColumn`.
- A key can arrive before the last one is drawn. Give each card its own `FocusRequester` and ask for the saved place when a row is entered; a requester that moves between cards, as `focusRestorer`'s fallback does, is a frame late. Pin the card at a row's place: a row left before it scrolled there lets that card go, and its requester with it. A screen rebuilt at another text size restores a row's scroll in pixels that may not reach its place, so lay the row out there at once and ask again in the same step: anything waited for lets a key the viewer pressed meanwhile be undone.
- Compose's bring-into-view (`ContentInViewNode`) ignores a request for a card already in view, so the scroll towards the card just left carries on and can hide the focused one; and a spring that trails a key repeated every 50 ms leaves the focused card off screen. Home's rows follow focus with `FocusFollower`, which steps the same spring each frame, as smooth under a held key (`HeldKeyTest`); restarting an animation on each move stutters. Keep the ring in sight, not the card: a large card's ring is round its picture at the card's start, so a card behind the row comes in words first.
- Compose looks for the next card among cards as last laid out. In the grid, when a second Up or Down arrives before a redraw, lay the list out first, synchronously: cancel the glide and call `scrollToItem` without dispatching.
- A list item reused by position is not recomposed by that synchronous layout, so a row changed by a filter or an order keeps its old cards until the next frame. Key each grid row by its titles: a changed row is then a new item, composed as the list lays out, and its first card can take focus in the same step.
- Keep a control that must take focus in the same step as it appears (a sheet's rows, the letters) always composed, and switch it with `focusProperties { canFocus }`, which is read as focus moves; a modifier argument changed by recomposition is a frame late. Let a sheet's focus trap hold only while it is open, or it cancels the move out as it closes.
- A focused item pinned off screen in a lazy list is still a candidate for the next Up or Down. Bring the grid's controls back into view, laid out at once, before asking them for focus, rather than keeping them composed.
- Give every `LazyRow` the full width, or Down from a card far to the right skips a shorter row.
- A screen that replaces another (a title's page opening or closing, a season listed by Down) can take focus only once it is drawn, a frame or two after the press. `MainActivity` holds the presses that arrive meanwhile in `KeyGate`, and the new screen hands them on, in order, once it has focus; Back waits in the same line.
- Compose cuts a node's reported bounds where a node drawn after it overlaps it. A scrolling list's content reaches past the list, so what sits above it is raised (`zIndex`), or a screen reader and the focus gate read its controls cut.

## Performance targets

- Treat every target in this section as provisional: it blocks nothing until measured on a real reference device and agreed by the owner.
- Measure TV speed and memory on release builds on real devices: the Shield TV (high) and a low-memory Google TV box (low).
- TV, high / low: move focus within 100 / 150 ms of a key press (95th percentile); reach a focusable Resume within 1.5 / 2.5 s of a cold start; keep janky frames to 3% / 8% while a key is held through Home.
- TV: use at most 150 MB in total after scrolling through Home.
- Playback at home, median: show the first picture within 1.5 s (original file), 2.5 s (repackaged) or 5 s (re-encoded).
- Playback at home, median: seek within 0.8 s (original file) or 3 s (converted stream, to a part not yet made).
- Switch subtitles within 0.3 s; switch audio with at most 1 s (original) or 2 s (converted) of silence; never restart the picture for either.
