# Kamiro for Android

> [Version française](README.fr.md)

A file explorer for Android with the habits of [Kamiro for Mac](https://github.com/matguitarist/Kamiro) and the look of a current Pixel app. No account, no ads, no tracking.

**[Download Kamiro](https://github.com/matguitarist/KamiroAndroid/releases/latest/download/Kamiro.apk)** · Android 13 or later.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/home-dark.webp">
  <img src="docs/screenshots/home-light.webp" alt="Home: search, recent files, kinds, pinned folders and storage" width="240">
</picture> <picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/icons-dark.webp">
  <img src="docs/screenshots/icons-light.webp" alt="A folder as icons, with thumbnails" width="240">
</picture> <picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/places-dark.webp">
  <img src="docs/screenshots/places-light.webp" alt="The panel that goes straight to a storage, a server or a pinned folder" width="240">
</picture>

## Features

- **Real cut, copy and paste:** pick items from several folders, paste them where you want, watch the transfer, stop it, undo it. Long copies go on with the screen off.
- **Two folders side by side:** turn the phone on its side and drag from one to the other.
- **Your own server:** Unraid, Windows or a NAS on your network (SMB 2 and 3), used like the phone's folders.
- **Zips open like folders,** come out anywhere, and are made with or without a password.
- **Find things:** search the whole phone by name, kind, date and size, or filter a folder as you type.
- **See things:** thumbnails, previews of pictures, videos, PDFs, Markdown and text, folder sizes, and what fills the storage.
- **An address bar** you can tap or type in, pinned folders, and ☰ to jump to any of them.
- **A trash** that keeps deleted items for 7, 30 or 90 days. A server has none: Kamiro says so, and asks before it deletes there.
- SD cards and USB drives, renaming several items at once, a lock for the app, keyboard shortcuts, light and dark, English and French.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/two-panes-dark.webp">
  <img src="docs/screenshots/two-panes-light.webp" alt="Two folders side by side, with the phone on its side" width="720">
</picture>

## Install

1. Download `Kamiro.apk` on the phone and open it. Android asks once to allow installs from your browser.
2. Open Kamiro and turn on **All files access**. A file explorer can't show your files without it, and they never leave the phone unless you send them somewhere.

Kamiro isn't on Google Play. It asks GitHub once a day at most if there's a new version, says so on Home, and installs it when you ask; you can turn that off in Settings. Apart from that and your own servers, it connects to nothing. Version 1.2.2 doesn't have this yet: get the next one from the [releases page](https://github.com/matguitarist/KamiroAndroid/releases).

Play Protect may say it hasn't seen Kamiro and offer to scan it. In some countries, Android adds steps before it installs an app from outside the Play Store.

Each release gives the APK's SHA-256. The signing certificate's is `67b7f71865aaeeae519719a07bb80e7d47e6d486e2c48b9125fe2047cf7fd79b`.

## Good to know

- It's made and used on Pixels with Android 17, and tested on an Android 13 emulator. Other phones should work, but haven't been tried: [tell me](https://github.com/matguitarist/KamiroAndroid/issues) if something doesn't.
- Android closes `Android/data` and `Android/obb` to every file explorer, this one included.
- No cloud accounts, no FTP, no RAR or 7z.

## Build

Needs JDK 21, the Android SDK, and [AndroidLib](https://github.com/matguitarist/AndroidLib), which Kamiro looks for two folders above `android/`:

```zsh
git clone https://github.com/matguitarist/AndroidLib libraries/AndroidLib
git clone https://github.com/matguitarist/KamiroAndroid Kamiro
cd Kamiro/android && ./gradlew :app:assembleDebug :app:testDebugUnitTest
```

## License

[MIT](LICENSE). The libraries it uses are listed in [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md).
