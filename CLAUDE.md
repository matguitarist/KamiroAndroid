# Kamiro for Android

A file explorer for the owner's Pixel: Kamiro for Mac's words and habits, the look of a current Pixel app. Kotlin, Jetpack Compose, Material 3, Android 13+ (min SDK 33), in `android/`. Personal, sideloaded. The Mac app is another repo, `~/Developer/macos/Kamiro`: shared words, rules and test cases, not code.

@~/.claude/project-layout.md

## Where things are
- `docs/BRIEF.md`: what it is. `docs/STORIES.md`: the backlog and the source of the "Kamiro Android" project in Slipway.
- `docs/GLOSSARY.md`: one name per thing, in English and French. `docs/research/file-explorers.md`: decisions and measurements. `docs/FIXLOG.md`: past bugs and their rules.
- Code: `android/app/src/main/kotlin/io/github/matguitarist/kamiro/`
  - `model/`: rules with no Android in them (order, kinds, paths), all unit tested
  - `data/`: reading folders, Android's file index, watching for changes, storage, settings
  - `system/`: handing files to other apps
  - `ui/`: screens; `KamiroRoot.kt` has the navigation and its motion
- AndroidLib gives the language choice, reduced motion, accent-blind search (`:shell`) and the log (`:log`).

## Build and check (android-verify)
```zsh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21 PATH=/opt/homebrew/opt/openjdk@21/bin:$PATH
cd android && ./gradlew -q :app:assembleDebug -PtestCopy && ./gradlew -q :app:testDebugUnitTest
```
- Packages: `io.github.matguitarist.kamiro` (release), `.debug`, `.test`. The `daily` build type is a `.test` built like a release: judge speed on it, never on debug (debug drops frames that daily doesn't).
- `tools/seed-tree.sh` makes the sample folder `Kamiro-seed` on the Pixel 7 Pro (3 to 4 minutes; `remove` takes it away).
- `tools/snap-android.sh [pages]` takes screenshots (NIGHT, LANG_TAG, SCALE). One run at a time: two at once undo each other's settings.
- `tools/test-android.py` uses the test copy with real taps, about 4 minutes. `tools/bench-android.sh` times the ways to read a folder.

## Rules
- Tests and checks never move, rename or delete a real file: a temporary folder on the JVM, `Kamiro-seed` on the phone.
- What's shown in a folder comes from the storage. Android's index only fills the wait on big folders.
- Every string in `values/` and `values-fr/` (vous, French spacing); `StringsTest` checks both.
- No network before S-045, no ads, no analytics.
- Done: it builds without warnings, unit tests pass, and the screen was seen on the Pixel 7 Pro in light and dark, and in French when text changed.
