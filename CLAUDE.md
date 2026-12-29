# Kamiro for Android

A file explorer for the owner's Pixel: Kamiro for Mac's words and habits, the look of a current Pixel app. Kotlin, Jetpack Compose, Material 3, Android 13+ (min SDK 33), in `android/`. Public repo `KamiroAndroid`, MIT; the APK is on its GitHub releases, not on Google Play. The Mac app is another repo, `~/Developer/macos/Kamiro`: shared words, rules and test cases, not code.

@~/.claude/project-layout.md

## Where things are
- `docs/BRIEF.md`: what it is. `docs/STORIES.md`: the backlog and the source of the "Kamiro Android" project in Slipway.
- `docs/GLOSSARY.md`: one name per thing, in English and French. `docs/research/file-explorers.md`: decisions and measurements. `docs/FIXLOG.md`: past bugs and their rules.
- Code: `android/app/src/main/kotlin/io/github/matguitarist/kamiro/`
  - `model/`: rules with no Android in them (order, kinds, paths), all unit tested
  - `data/`: reading folders, Android's file index, watching for changes, storage, drives, settings
  - `files/`: copying, moving, the trash, zips (`ZipBook` reads, `Unpack`, `Pack`), names and Undo. No Android in it; every way it can fail has a unit test
  - `server/`: a small `java.nio` file system over smbj (SMB 2 and 3), so `files/` works on a server as on the phone. A path there is `smb://host/Share/…`: `pathOf(text)` gives the `Path`, never `Paths.get` or `File`. No Android in it
  - `work/`: `FileWork` runs those for the whole app; `TransferService` keeps a long copy going off screen
  - `system/`: handing files to other apps
  - `ui/`: screens; `MediaPreview.kt` is the full-screen preview over a list, `ReadScreen.kt` the page for PDFs and texts; `KamiroRoot.kt` has the navigation and its motion; `Picking.kt` turns the same pages into a file chooser
  - `SaveActivity` (Share › Kamiro), `PickActivity` (an app asks for a file)
- AndroidLib gives the language choice, reduced motion, accent-blind search (`:shell`) and the log (`:log`).

## Build and check (android-verify)
```zsh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21 PATH=/opt/homebrew/opt/openjdk@21/bin:$PATH
cd android && ./gradlew -q :app:assembleDebug -PtestCopy && ./gradlew -q :app:testDebugUnitTest
```
- Packages: `io.github.matguitarist.kamiro` (release), `.debug`, `.test`. The `daily` build type is a `.test` built like a release: judge speed on it, never on debug (debug drops frames that daily doesn't).
- Release (android-release): `:app:assembleRelease`, signed through `android/keystore.properties` (git-ignored) with `~/Library/Developer/Kamiro/kamiro-release.jks`. The key's certificate is in `~/Desktop/Key/README.md`: check it before every install. Shipped APKs stay in `~/Library/Developer/Kamiro/ship/<version>/`, each with its `.dm` of the same name (from `outputs/apk/release/baselineProfiles/0/`).
- Install with the profile: `adb install-multiple -r Kamiro-x.y.z.apk Kamiro-x.y.z.dm`. A plain `adb install` leaves all the code uncompiled until Android gets to it, often the next night, and folders open twice as slowly. `adb shell dumpsys package dexopt` must say `speed-profile`, for a measure on `daily` too: `cmd package compile -m speed-profile` right after an install compiles nothing.
- Publish, only when the owner says so: `release-notes/<version>.md`, the commit and its tag `vX.Y.Z`, then a GitHub release with the signed APK named `Kamiro.apk` (the READMEs link to that name) and its SHA-256 on the notes' last line. Installed copies update from it: the name `Kamiro.apk`, a higher versionCode and the same key are what they check. The notes are shown in the app: English first, then `## Français`. Never a file, a name or an address of the owner's in a picture: the ones in `docs/screenshots/` are made of drawn landscapes on an emulator.
- `tools/seed-tree.sh` makes the sample folder `Kamiro-seed` on the Pixel 7 Pro (3 to 4 minutes; `remove` takes it away).
- `tools/seed-media.sh` adds `Media` (one file of each kind) and `5k` (5,000 photos, 2.5 GB: delete it after use) to `Kamiro-seed`, for previews and thumbnails.
- `tools/test-server.sh start [folder]` starts Samba in Docker on this Mac (OrbStack), for `KAMIRO_SMB=1445 ./gradlew :app:testDebugUnitTest --tests '*Server*'` (skipped without it) and the parts server, far, farbig (2 GB) and fartour (pictures) of `test-android.py`; `far` needs a folder with `Kamiro-seed`'s Media in it. `stop` takes it away. Never the owner's real server.
- `tools/snap-android.sh [pages]` takes screenshots (NIGHT, LANG_TAG, SCALE). One run at a time: two at once undo each other's settings.
- `tools/test-android.py [part…]` uses the test copy with real taps: look, moves, trash, many, share, zips, pins, rename, sending, usage, saving, keys, settings, updates (a pretend GitHub; `NEXT_APK=` a test copy with a higher version is really installed), spoken, drive (a simulated SD card), sides (two folders, the phone on its side), places (the ☰ panel), returns (a list comes back to its place), search, preview, pinch, big (5 GB), browse. All of it takes about 50 minutes: run the parts that changed, one run at a time (two at once break each other). `tour` with SHOTS, LANG_TAG and NIGHT takes pictures of the moving screens. `tools/make_zips.py folder` makes the zips it uses (old names, locked, damaged, a trap). `tools/bench-android.sh` times the ways to read a folder.

## Rules
- Tests and checks never move, rename or delete a real file: a temporary folder on the JVM, `Kamiro-seed` on the phone.
- Nothing writes over an item: Replace and undone copies go to the trash. A copy has a hidden name (`.Kamiro-copy-…`) until it's whole, and an original is deleted only after that. Only the trash page deletes, and it asks.
- A picture is never read bigger than the screen needs (`data/Pictures.kt`); any file can be broken, and its page says so.
- zip4j (approved 2026-12-27) and smbj (approved 2026-12-28) are the only dependencies that aren't AndroidX, Kotlin or AndroidLib. Nothing in a zip lands outside the folder asked for, and what it says about sizes isn't believed.
- What's shown in a folder comes from the storage. Android's index only fills the wait on big folders. A search starts from the index, then lists every folder (`data/PhoneFiles.kt`).
- Every string in `values/` and `values-fr/` (vous, French spacing); `StringsTest` checks both.
- The network is only for the servers the person added, and GitHub for a newer Kamiro (`data/Updates.kt`, once a day at most, can be turned off): no ads, no analytics. Their passwords stay in AndroidLib's `SecretStore`, and are never logged.
- A server can stop answering at any time: nothing on the main thread asks it anything, and "it doesn't answer" is never read as "it's gone". It has no trash: Delete and Replace there are for good and say so. A whole share is never moved or deleted.
- Files handed to Android's readers and other apps go through `data/OpenedFile.kt` and `system/ServerProvider.kt`.
- Done: it builds without warnings, unit tests pass, and the screen was seen on the Pixel 7 Pro in light and dark, and in French when text changed.
