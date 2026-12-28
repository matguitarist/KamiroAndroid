# Kamiro for Android

A file explorer for Android with the habits of [Kamiro for Mac](https://github.com/matguitarist/Kamiro) and the look of a current Pixel app. Your files, no account, no ads, nothing sent anywhere.

In 1.0: see what fills your storage, use SD cards and USB drives, save here what other apps share and give them the files they ask for. A lock for the app, a keyboard's shortcuts, and settings for hidden files and the trash.

In any folder, ☰ goes straight to Home, the phone's storage, a drive, a server, a pinned folder or the trash.

Turn the phone on its side for two folders next to each other: drag items from one to the other, or paste on the left or the right.

Add a server of your own network (SMB 2 or 3: Unraid, Windows, a NAS) and use its folders like the phone's: thumbnails, previews, copies both ways. Its password is encrypted by the phone, and Kamiro talks to nothing else.

Also: zips open like folders, come out here or anywhere, and are made with or without a password. Rename several items at once, pin your folders to Home, and send items straight to one. Thumbnails, folders as a list or as icons, each with its own view, and previews of pictures, videos, PDFs, Markdown and text. Properties and folder sizes. Search the whole phone by name, kind, date and size, filter a folder as you type, and see recent files on Home. Browse the phone's storage, tap or type a path, sort, open and share files. Select, cut, copy and paste from several folders, rename, make folders, and undo. Deleted items wait in the trash for 7, 30 or 90 days. Long copies go on with the screen off. English and French, light and dark, in your wallpaper's colors or one you choose.

Android 13 or later. What's next is in docs/STORIES.md.

## Build
Needs [AndroidLib](https://github.com/matguitarist/AndroidLib) in `../libraries/AndroidLib` and JDK 21.

```zsh
cd android && ./gradlew :app:assembleDebug :app:testDebugUnitTest
```
