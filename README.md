# Kamiro for Android

A file explorer for Android with the habits of [Kamiro for Mac](https://github.com/matguitarist/Kamiro) and the look of a current Pixel app. Your files, no account, no ads, nothing sent anywhere.

In 0.2: browse the phone's storage, tap or type a path, sort, open and share files. Select, cut, copy and paste from several folders, rename, make folders, and undo. Deleted items wait 30 days in the trash. Long copies go on with the screen off. English and French, light and dark, in your wallpaper's colors or one you choose.

Android 13 or later. Next: search (docs/STORIES.md).

## Build
Needs [AndroidLib](https://github.com/matguitarist/AndroidLib) in `../libraries/AndroidLib` and JDK 21.

```zsh
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest
```
