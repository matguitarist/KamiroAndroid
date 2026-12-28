# Kamiro for Android
Kamiro on my Pixel: a file explorer for the files on the phone, with the Mac app's words and habits and the look of a current Pixel app. Made for my own use, and public since 1.2.2: the APK is on GitHub, not on Google Play.

## Replaces
Solid Explorer, whose look dates from the first Pixel and the Nexus 9 (owner, 2026-12-26), and Files by Google for everyday use.

## Main jobs
1. **Find a file**: search the whole phone, recent files, pinned folders, or walk there.
2. **Move files**: cut, copy, paste, rename and trash, with progress and Undo, and never lose one.
3. **See what it is**: thumbnails, previews, Properties, folder sizes, what fills the storage.

## Data
- Location: name, path, kind (phone storage, SD card, USB drive, server), free and total space
- Item (read from the storage): name, path, size or folder size, dates, kind, hidden
- Pin: a folder on Home, with its order
- Transfer: what (copy, move, trash, extract, compress), items, destination, progress, undo record
- Trashed item: where it came from, when, size
- View: list or icons, order, icon size; per folder, with a default

## Platforms
Android only here: Kotlin, Jetpack Compose, Material 3, Gradle in `android/`. Min SDK 33, target 37, package `io.github.matguitarist.kamiro` (decided by the agent, as Orchard and Lagoon do). The Mac app stays in `~/Developer/macos/Kamiro`. The two share words, rules and test cases, not code. Checked on the Pixel 7 Pro, used on the Pixel 10 Pro XL.

## Shape
One activity. Home (search, recent files, kinds, Pinned, Locations, Trash), then a screen per folder, with the address bar under the title. A floating bar at the bottom holds the actions on a selection, then what waits to be pasted. Local data, works offline, no accounts, no ads, no analytics.

## System hooks
- "All files access" (`MANAGE_EXTERNAL_STORAGE`), the one permission it can't work without
- Android's file index (MediaStore) for search, recent files and kinds
- A foreground service with a notification for transfers
- The share sheet, both ways; Open with
- AndroidLib: `:shell`, `:log`, `:store`, `:markdown`, then `:discovery` for the server

## Reference
Kamiro for Mac for what things are called and how they behave (its docs/GLOSSARY.md, STORIES.md and FIXLOG.md). Google's own Pixel apps for the look. Solid Explorer for what must still be possible.

## Look
Material 3 as on a current Pixel: content first, thumbnails over folder icons, no colored top bar, no hamburger menu, actions within a thumb's reach, predictive back. Colors from the wallpaper, as the Mac app takes the system's accent (the owner approved it on 2026-12-26, against the house default of a fixed accent); the Mac apps' ten accents are choices in Settings, with the same values. English and French.

## Not in version one
- The server (SMB) and two folders side by side: 1.1, since the server is used rarely (owner, 2026-12-26)
- Cloud accounts, SFTP, FTP, WebDAV
- Other apps' files in `Android/data`, which Android closes to everyone
- RAR and 7z, tabs, converting files, root

Accepted gaps, loved in other apps: Solid Explorer's cloud accounts and MiXplorer's endless options.

## To approve before their story
Two libraries the platform doesn't cover: one for zips with a password (S-031, S-033; zip4j is the likely one) and one for SMB (S-045; smbj is the first to measure).
