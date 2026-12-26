# Kamiro for Android

A file explorer for Android with the habits of [Kamiro for Mac](https://github.com/matguitarist/Kamiro) and the look of a current Pixel app. Your files, no account, no ads, nothing sent anywhere.

In 0.1: browse the phone's storage, tap or type a path, sort, open files in their apps. Big folders show at once, and a folder updates by itself. English and French, light and dark, in your wallpaper's colors.

Android 13 or later. Next: moving files, then search (docs/STORIES.md).

## Build
Needs [AndroidLib](https://github.com/matguitarist/AndroidLib) in `../libraries/AndroidLib` and JDK 21.

```zsh
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest
```
