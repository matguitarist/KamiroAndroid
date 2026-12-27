# File explorers on Android

Research for Kamiro for Android. Done 2026-12-26.
Question: what makes the best local file explorer on a Pixel, and which of Kamiro for Mac's habits belong in it? It decides what goes in 1.0.
[V] verified in a source, [K] from knowledge, [U] unverified, test first.

Limits of this research: opinions come mostly from roundups and store listings, often by competing apps. No Reddit thread could be read, and no source calls Solid Explorer's look outdated: that is the owner's own judgment. The apps weren't opened side by side.

## Findings
- "All files access" opens shared storage and the whole `MediaStore.Files` index, but not other apps' folders in `Android/data`. [V](https://developer.android.com/training/data-storage/manage-all-files)
- The index covers files that aren't media: on the test phone (Pixel 7 Pro, Android 17) it lists an APK, a JSON, text files and entries with no type beside pictures and videos. A name query from adb took 1.0 s, most of it probably starting the `content` command. [V] probe of 2026-12-26; the time inside an app is [U].
- Hidden folders and those with a `.nomedia` file are left out of the index. [K]
- Every access to shared storage goes through a layer (FUSE) that makes many small operations slower; Android 12 and later bring reads and writes close to direct access. [V](https://source.android.com/docs/core/storage/scoped)
- A `dataSync` foreground service may run 6 hours in 24, and the count starts again when the person opens the app. Android suggests other tools for long work, and doesn't say which type fits a local copy. [V](https://developer.android.com/develop/background-work/services/fgs/timeout)
- `FileObserver` watches one folder, not what's under it. [K] That is enough for the folder on screen.
- MediaStore has a trash of its own (30 days), made for photos and videos; nothing found says it takes other files. [V](https://www.xda-developers.com/android-11-hidden-recycle-bin-trashed-photos-videos/) [U] for other files.
- SMB in Java: Total Commander's author uses smbj for SMB2 and SMB3 and finds it slower than native code; jcifs-ng is LGPL with partial SMB3. [V](https://ghisler.ch/board/viewtopic.php?p=462387) Their upkeep in 2026: [U].
- Material 3 has a floating toolbar made for actions on a selection. Whether it's out of its experimental state in the version we'd use: [U]. [V](https://developer.android.com/reference/kotlin/androidx/compose/material3/HorizontalFloatingToolbar.composable)

## Likes and dislikes
| App | People like | People dislike | Sources |
| --- | --- | --- | --- |
| Solid Explorer | Two panes with drag and drop; storage and folder breakdowns; still updated (December 2026) | Paid after 14 days; storage analyzer lists only large files; its look (owner) | androidauthority.com/file-manager-explorer-apps-android-279800, chrome-stats.com/d/pl.solidexplorer2 |
| Material Files | Free, open source, no ads; clean; SMB and SFTP | No two panes on phones; no cloud accounts; sparse for beginners | androidauthority.com/files-by-google-alternative-3584023, alternativeto.net/software/material-files |
| MiXplorer | Does everything; very adjustable | Too much for most people; best version is outside the Play Store | phonearena.com id177450, android.gadgethacks.com |
| FX File Explorer | Clean and easy; useful for free | Slow SMB; extras paid | ghacks.net/?p=153271, androidauthority.com/file-manager-explorer-apps-android-279800 |
| Files by Google | Modern look, big thumbnails | No folder sizes or total of a selection without detours; few features | xdaforums.com/t/…4713588, 9to5google.com/2025/08/18/files-m3-expressive-redesign |

Patterns: people want a clean app that still does the real work. The clean ones lack features (Files by Google), the complete ones are heavy (MiXplorer) or look old (Solid Explorer). Our chance: a current Pixel look with folder sizes, real cut and paste, Undo and fast search.

## Feature matrix
From knowledge [K] except where the table above gives a source; check a cell before relying on it.

| Feature | Solid Explorer | Material Files | Files by Google | Kamiro for Mac | Version one? |
| --- | --- | --- | --- | --- | --- |
| List and icons with thumbnails | ✓ | ✓ | ✓ | ✓ | yes (S-003, S-025) |
| Path you can tap and type | ~ | ~ | – | ✓ | yes (S-005) |
| Home with recents and pins | ~ | – | ✓ | ✓ | yes (S-006, S-023, S-034) |
| Cut and paste across several folders | ✓ | ✓ | – | ✓ | yes (S-011) |
| Transfer you can stop, conflicts | ✓ | ✓ | ~ | ✓ | yes (S-012, S-013) |
| Trash | ✓ | – | ✓ | ✓ | yes (S-016, S-017) |
| Undo | – | – | ~ | ✓ | yes (S-018) |
| Search the whole phone, with filters | ✓ | ~ | ✓ | ✓ | yes (S-020, S-021) |
| Previews in the app | ✓ | ~ | ~ | ✓ | yes (S-027, S-028) |
| Folder sizes | ✓ | – | – | ✓ | yes (S-030) |
| Zip | ✓ | ✓ | ~ | ✓ | yes (S-031 to S-033) |
| Rename several items | ✓ | – | – | ✓ | yes (S-035) |
| Disk usage | ✓ | – | ~ | ✓ | yes (S-037) |
| SD card and USB drives | ✓ | ✓ | ✓ | ✓ | yes (S-039) |
| SMB | ✓ | ✓ | – | ✓ | 1.1 (S-045 to S-047) |
| Two panes | ✓ | – | – | Later | 1.1, wide screens (S-048) |
| RAR and 7z | ✓ | ✓ | – | – | Later |
| Cloud accounts, SFTP, FTP | ✓ | ~ | ~ | – | Dropped |

## Decisions
1. Local first, server in 1.1, because the owner uses local files nearly all the time and SMB rarely (owner, 2026-12-26).
2. Cut, Copy and Paste with a bar that follows from folder to folder, instead of two panes on the phone: the Mac app's words, and one column fits a phone held upright. Planned test: S-011 in daily use.
3. "All files access" rather than Android's folder picker, because a picker opens one folder at a time and has no index [V](https://developer.android.com/training/data-storage/manage-all-files).
4. Search, recents and kinds read Android's index first, then walk the folders it leaves out. Planned test: 200 ms to the first results on the Pixel 7 Pro (S-020).
5. Our own trash folder on each storage, since a move there is a rename and it takes any file. Planned test: a trashed photo leaves the gallery and comes back (S-016).
6. Transfers run in a `dataSync` foreground service started by the person's tap [V](https://developer.android.com/develop/background-work/services/fgs/timeout). Planned test: 5 GB with the screen off (S-012).
7. A folder is read with `Files.newDirectoryStream` and `readAttributes` (one question per file, and it says why a folder can't be read). When that takes more than 80 ms the first time, Android's index fills the wait, and the storage's own answer replaces it. Measured below.
8. `Android/data` stays closed; Shizuku is in Later, because of its setup after each restart [K].

## Measured: reading 10,000 files (2026-12-26)
Pixel 7 Pro, Android 17, debug build, shared storage, four rounds (`tools/bench-android.sh`). The numbers move a lot from round to round.

| Way | Time |
| --- | --- |
| Names only | 400 to 1,130 ms |
| `listFiles`, three questions per file | 640 to 1,360 ms |
| `list`, then `Os.stat` | 1,000 to 1,360 ms |
| `list`, then `Os.stat` on 8 threads | 720 to 1,170 ms |
| `newDirectoryStream`, then `readAttributes` | 760 to 1,140 ms |
| Android's index (MediaStore), one query | 54 to 123 ms |

The names alone take most of the time, so no way of reading the storage meets 500 ms, and threads don't help. In the app: first rows after about 240 ms from the index, the storage's reading after about 640 ms. Files made over adb aren't in the index until a scan. In the `daily` build, flinging through the 10,000 rows drops no frame and a cold start takes 230 to 290 ms.

## Measured: moving (2026-12-26)
Pixel 7 Pro, in Kamiro: a rename costs about 8 ms per file, because Android updates its media index each time (0.4 ms from the shell, which skips it). A folder is one rename whatever it holds. Copying runs at about 250 MB/s: 5 GB in 20 s.

## Lessons from Kamiro for Mac (its docs/FIXLOG.md)
Each is in an acceptance line, so the bug isn't made twice.
- What Replace moves out of the way comes back unless the new file arrived (S-013).
- A batch says what it did and what failed; Undo goes on past an item that can't go back (S-018).
- "/" in a name is refused before it becomes a path (S-014).
- Storage without a trash says the file will be gone for good (S-039, S-047).
- Repeated changes never restart the reading under way (S-009); folder sizes are spaced by what they cost (S-030).
- A refresh sorts with everything known, sizes included (S-008).
- Compress drops a file's extension, not a folder's dots (S-033).
- A state that tests switch off (no access) gets its own snapshot (S-002).

## Open questions
- How fast is a name search in the index from inside an app? Measure in S-020.
- Is the floating toolbar stable in the Material 3 version at the time of S-010? If not, draw it from a `Surface`.
- Can an app eject a USB drive on Android 17, or only open the system's page? Try in S-039.
- smbj or jcifs-ng against the Unraid server: speed and upkeep, before S-045.
