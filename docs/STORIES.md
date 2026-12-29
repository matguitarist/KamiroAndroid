# Kamiro for Android: stories

The source for the "Kamiro Android" project in Slipway. Brief: docs/BRIEF.md. Research: docs/research/file-explorers.md. Words: docs/GLOSSARY.md.
One action per story. Every acceptance line names how it's checked:
- [unit] unit test, on a folder tree in a temporary folder
- [snap] screenshot on the Pixel 7 Pro, light and dark, English and French
- [live] on a phone
- [manual] by the owner

Tests and checks never move, rename or delete real files: they work in a folder made for them (`Kamiro-seed`: 40 mixed files, a 10,000-file folder, hidden files, long and accented names).
Stories from M2 on get their UX block (`ux-design`) before they're built.

## M1 Browse (0.1.0)

### S-001 Start Kamiro in its own look
As the user, I open Kamiro and see an app that looks like my Pixel: my wallpaper's colors, edge to edge, light or dark, in English or French.
Screens: home, home-dark
Depends: none
Acceptance:
- [unit] Every string has its French; the release, debug and test copies have their own names and icons (`kotlin-code`, Copies).
- [snap] Colors come from the wallpaper (`dynamicLightColorScheme`, `dynamicDarkColorScheme`); no colored top bar, nothing under the status or gesture bar.
- [live] AndroidLib's `:shell` and `:log` are in: language choice, reduced motion, log viewer with crash record.
UX:
- Flow: launcher icon → Home
- Surface: one activity, a back stack of screens
- Words: "Kamiro", "Home" / « Accueil »
- Access: with Remove animations on, screens fade instead of sliding
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: the app with the wallpaper's colors, English and French, its three copies (release, debug, test) named and striped, and a small Settings page: language, log, version. The icon is the Mac app's folder, to finish in S-043.

### S-002 Allow access to files
As the user, the first time, Kamiro says why it needs my files and takes me to the one switch that allows it.
Screens: access
Depends: S-001
Acceptance:
- [live] Allow opens Kamiro's own page of "All files access"; coming back with it on shows Home at once.
- [live] Turned off later, Kamiro shows this page again and doesn't crash.
- [snap] The page has its own snapshot in both languages (a state that tests skip is a state nobody sees: Kamiro for Mac's banner bug).
UX:
- Flow: first launch → the page → Allow → the system's switch → Back → Home
- Surface: a full screen, only while access is off
- States: still off after coming back: "Kamiro can't see your files yet." / « Kamiro ne voit pas encore vos fichiers. »
- Words: "Allow access to your files", "Allow" / « Autoriser l'accès à vos fichiers », « Autoriser »
- Access: TalkBack reads the title, the reason, then the button
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: the page shows only while access is off, and was walked through Android's real switch: still off says so, on goes to Home at once.

### S-003 See a folder as a list
As the user, I see a folder's items as rows with an icon, the name, the date and the size, folders first.
Screens: browse, browse-dark, browse-empty, browse-10k
Depends: S-002
Acceptance:
- [live] A 10,000-file folder shows its first rows within 500 ms on the Pixel 7 Pro and scrolls without dropped frames. Measure before choosing how to read the folder.
- [unit] Names sort with their numbers in order ("2" before "10"), ignoring case and accents.
- [unit] Hidden items (a leading dot) stay out until Show hidden files is on.
- [snap] Long names cut in the middle, so the extension always shows; rows grow at font scale 1.3.
UX:
- Flow: tap a place or a folder → its list
- Surface: a screen per folder
- States: empty "This folder is empty" / « Ce dossier est vide »; can't read "Android doesn't let apps open this folder." / « Android ne permet pas aux apps d'ouvrir ce dossier. »; loading only past half a second
- Words: second line "Yesterday · 4.2 MB" / « Hier · 4,2 Mo »; folders "12 items" / « 12 éléments »
- Access: a row reads as one: "Report.pdf, PDF, 4.2 megabytes, yesterday"
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: first rows of 10,000 files after about 240 ms (Android's index), then the storage's own reading; no late frame when flinging in the daily build. Thumbnails come with S-025.

### S-004 Go in and back
As the user, I open a folder, and Back shows the one before it, at the row where I was.
Screens: browse
Depends: S-003
Acceptance:
- [live] The back gesture previews the previous folder (predictive back); from the first folder it goes to Home, then leaves the app.
- [live] Each folder in the history keeps its scroll position.
- [live] Turning the phone, or coming back after the system closed Kamiro, shows the same folder.
UX:
- Flow: tap a folder → slides in; swipe back → the folder before, the row I opened still in view
- Surface: the back stack
- Access: the top bar's arrow does the same as the gesture and reads "Back" / « Retour »
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: predictive back with the previous folder behind; the place in the list comes back after Back, a turn of the phone, and Android closing the app.

### S-005 Jump through the address bar
As the user, I see the path as crumbs under the title and tap one to go there, or hold it to copy or type a path.
Screens: browse, address-edit
Depends: S-004
Acceptance:
- [snap] The crumbs scroll sideways and rest on the current folder; the first is "Internal storage", never `/storage/emulated/0`.
- [unit] A typed or pasted path resolves with or without quotes and a `file://` prefix; a file's path opens its folder with the file in view.
- [live] A path that doesn't exist says so under the field and keeps what I typed.
UX:
- Flow: tap a crumb → that folder; hold the bar → Copy path, Go to path… → field with the path selected → Go
- Surface: a row under the title; a menu; then a field in the same place
- States: "No folder at this path." / « Aucun dossier à ce chemin. »
- Words: "Internal storage", "Copy path", "Go to path…" / « Stockage interne », « Copier le chemin », « Aller au chemin… »
- Access: each crumb is 48 dp tall and reads "Go to Documents" / « Aller à Documents »
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: crumbs, Copy path and Go to path… (also in the ⋮ menu, since holding the bar is easy to miss).

### S-006 Start from Home
As the user, Home shows my pinned folders and my storage with the space left.
Screens: home, home-dark
Depends: S-003
Acceptance:
- [snap] Pinned starts with Downloads, Pictures, Documents and Music; folders that don't exist are left out.
- [unit] The free space is the one Android reports for the storage.
- [snap] Nothing scrolls sideways, and the storage row is within a thumb's reach on a 6.8" screen.
UX:
- Flow: launch → Home → tap a pin or the storage → folder
- Surface: the first screen
- States: a pinned folder that's gone is dimmed: "Not there anymore" / « N'existe plus »
- Words: "Pinned", "Locations", "69 GB free of 256 GB" / « Épinglés », « Emplacements », « 69 Go libres sur 256 Go »
- Access: the storage bar reads its numbers
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Pinned and Locations, with the free space Android's Storage page counts. A pin whose folder is gone is left out for now; the dimmed one comes with S-034, when pins are the person's own.

### S-007 Open a file in its app
As the user, I tap a file and it opens in the right app, or I pick another with Open with.
Screens: browse, item-menu
Depends: S-003
Acceptance:
- [live] A PDF, a photo, a video, an APK and a text file open, and the other app can read them (FileProvider).
- [unit] The type comes from the extension, and from the first bytes when there is none.
- [live] A type no app opens offers Open as text and Share.
UX:
- Flow: tap → the default app; hold → Open with… → the system's list
- Surface: another app
- States: "No app opens this kind of file." / « Aucune app n'ouvre ce type de fichier. »
- Words: "Open with…", "Open as text" / « Ouvrir avec… », « Ouvrir comme texte »
- Access: the menu also opens from TalkBack's actions on the row
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: FileProvider, Open with…, Share… and Copy path when holding an item. In 0.2 holding will select, and these move to the selection's menu.

### S-008 Sort a folder
As the user, I sort by name, date, size or kind, either way.
Screens: browse-sort
Depends: S-003
Acceptance:
- [unit] The four orders, both ways, with folders on top or mixed in; equal items fall back to the name.
- [unit] A refresh keeps the order, sizes included (Kamiro for Mac once fell back to names).
UX:
- Flow: the view button → a sheet → tap an order, tap it again to reverse → the list moves behind the sheet
- Surface: bottom sheet (a few choices tied to one control)
- Words: "Sort by", "Name", "Date modified", "Size", "Kind", "Folders on top" / « Trier par », « Nom », « Date de modification », « Taille », « Type », « Dossiers en haut »
- Access: the chosen order says "selected, A to Z", not only an arrow
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: a sheet with the four orders, folders on top and hidden files; one choice for every folder until S-026.

### S-009 See changes made elsewhere
As the user, the folder on screen updates by itself when another app adds, renames or removes a file.
Screens: browse
Depends: S-003
Acceptance:
- [live] A file made with `adb shell touch` shows within a second; scroll and selection stay put.
- [unit] A burst of changes reads the folder once, then once more if something changed meanwhile; it never restarts a reading in progress.
- [live] Pull down refreshes by hand.
UX:
- Flow: change outside → the row appears in its place, no flash
- Surface: the list
- Access: changes the person didn't make aren't announced
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: a new file shows 35 to 50 ms after it's made; pull down to refresh.

## M2 Move files (0.2.0)

### S-010 Select items
As the user, I hold an item to select it, tap or drag over others, and a floating bar at the bottom shows what I can do.
Screens: select, select-dark
Depends: S-003
Acceptance:
- [live] Hold and drag selects a range and scrolls at the edges; Back or ✕ ends the selection.
- [snap] The bar has Cut, Copy, Share, Move to trash and More, each at least 48 dp; the title says "3 selected · 12 MB".
- [unit] Select all takes what the filter shows, not what it hides.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: hold, tap or drag; the top bar has Select all. The size shows when only files are selected: a folder's isn't known without reading it all.

### S-011 Cut, copy and paste
As the user, I cut or copy items, even from several folders, walk to another folder with the bar following me, and paste them all there.
Screens: paste-bar, cut-dimmed
Depends: S-010
Acceptance:
- [unit] Cut then paste moves, copy then paste copies; pasting in the same folder makes "name copy", "name copy 2".
- [snap] Cut items stay dimmed until they're pasted; the bar shows how many items wait, and a tap lists them.
- [unit] Adding from a second folder keeps the first items; ✕ empties the bar and touches no file.
- [live] What waits in the bar is still there after the system closed Kamiro.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: each item keeps its own way, so one paste can move some and copy others. The bar follows to Home too, where it says to open a folder.

### S-012 Watch a transfer and stop it
As the user, a long copy shows its progress and time left, goes on when I leave Kamiro, and stops cleanly.
Screens: transfer, transfer-notification
Depends: S-011
Acceptance:
- [unit] A move on the same storage is a rename; to another it copies, checks the size, then removes the original.
- [unit] Each file is written under a hidden temporary name and renamed once whole; Stop, an error or a full disk leaves the originals and no half file.
- [live] Copying 5 GB goes on with the screen off; killing the app in the middle leaves nothing broken, and the next start says what wasn't copied.
- [unit] Not enough room is said before the first byte.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: 5 GB copied in about 20 s with the screen off; stopped and killed midway, nothing half-made stayed. What's quick (a folder, a name, the trash) doesn't wait for a transfer. There's one storage for now, so moving to another one is only checked by unit tests.

### S-013 Decide on name conflicts
As the user, when a name is taken I choose Replace, Keep both or Skip, for one item or all.
Screens: conflict
Depends: S-012, S-016
Acceptance:
- [unit] Replace sends the old file to the trash, and puts it back if the new one doesn't arrive.
- [unit] An item can't replace itself or a folder it's in; two folders with the same name merge.
- [snap] The sheet shows both items' picture, size and date.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: for two folders, Replace is called Merge, and a name taken inside asks again. Swiping the sheet away stops the transfer.

### S-014 Rename an item
As the user, I rename an item, with the name selected and the extension left alone.
Screens: rename
Depends: S-010
Acceptance:
- [unit] Refuses an empty name, "/", a name that's taken and one over 255 bytes, each with its reason under the field.
- [unit] Changing only the case ("photo" to "Photo") works, though the phone's storage ignores case.
- [live] Changing the extension asks first.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: in the selection's More menu.

### S-015 Make a folder or a file
As the user, I make a new folder, or an empty text or Markdown file, right where I am.
Screens: new-menu
Depends: S-014
Acceptance:
- [unit] When the name is taken, "New folder 2" is suggested.
- [live] The new item scrolls into view, highlighted.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: the + in the top bar: folder, text file, Markdown file.

### S-016 Move to trash
As the user, I move items to the trash, and Undo is right there.
Screens: trash-snackbar
Depends: S-010
Acceptance:
- [unit] The trash is a hidden folder on the same storage, so moving to it is a rename; where each item came from is saved before it moves.
- [live] Trashed photos leave the gallery, and come back to it when put back.
- [unit] No question asked; Undo in the snackbar puts everything back.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: .Kamiro-trash on the phone's storage; debug and test copies have their own. 1,000 files take 8.5 s, nearly all of it Android updating its index.

### S-017 Put back or empty the trash
As the user, I open the trash from Home, put items back where they were, or empty it.
Screens: trash, trash-empty
Depends: S-016
Acceptance:
- [unit] Put back makes the missing folders again and keeps both when the name is taken.
- [unit] Items older than 30 days are deleted when Kamiro opens; the page says how many days are left.
- [live] Empty trash and Delete immediately ask first, name the action and count the items.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Trash is on Home, with the days left and where each item came from.

### S-018 Undo a change
As the user, I undo my last move, copy, rename, new item or trash.
Screens: undo-snackbar
Depends: S-011, S-014, S-015, S-016
Acceptance:
- [unit] Each kind of change has its undo, and a batch undoes as one step.
- [unit] Undo goes on past an item that can't go back and says which one.
- [live] Undo stays in the folder's menu after the snackbar is gone, until Kamiro closes.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: undoing a copy or a new item puts it in the trash, never deletes it.

### S-019 Share files
As the user, I share the selection with any app.
Screens: select
Depends: S-010
Acceptance:
- [live] One photo, several files of different kinds, and an APK arrive in Gmail and Quick Share.
- [unit] A folder can't be shared as it is: the bar offers Compress and share once S-033 is done.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Android's share sheet opens with several files; nothing was sent, so arriving in Gmail and Quick Share is for the owner to try.

## M3 Find (0.3.0)

### S-020 Search all my files
As the user, I type part of a name on Home and see results at once, from the whole phone.
Screens: search, search-none
Depends: S-006
Acceptance:
- [unit] Case and accents don't matter ("ete" finds "Été"), and every word typed must match (AndroidLib's `TextSearch`).
- [live] The first results show within 200 ms from Android's own file index; folders the index leaves out (hidden, `.nomedia`) are read after, and their results join as they come.
- [live] Tapping a result opens it; its menu has Show in folder.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Android's index gives its first 1,000 items in about 0.1 s and all 10,000 in 0.2 to 0.3 s (debug copy); then every folder is listed, about 0.8 s in all, which found 86 items the index didn't have and dropped what was gone. Words find hidden items too. A result is held, then More, Show in folder.

### S-021 Narrow a search
As the user, I narrow results by kind, date and size with chips.
Screens: search-filters
Depends: S-020
Acceptance:
- [unit] Images, Videos, Audio, Documents, Archives, Apps and Folders cover the usual extensions; chips add up.
- [live] Chips work with nothing typed: every video over 100 MB, biggest first.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Date and Size are menus, the seven kinds add up. The latest first, or the largest once a size is chosen; the sort button changes it. Without words, hidden files, caches and folders stay out.

### S-022 Filter this folder
As the user, inside a folder, the same field narrows the list as I type.
Screens: browse-filter
Depends: S-003
Acceptance:
- [live] 10,000 rows filter with no dropped frame.
- [live] One tap widens the same words to the whole phone.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: every letter answers at once, but not without a late frame: one or two per letter over 10,000 files, 24 ms at worst once Android has compiled the app, 60 ms on a copy just installed.

### S-023 See recent files
As the user, Home shows the files that arrived or changed lately, with their pictures.
Screens: home
Depends: S-006
Acceptance:
- [unit] Newest first, 30 days, without hidden files, app caches or the trash.
- [live] A new screenshot or download shows the next time I see Home; See all opens the whole list by day.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: the 12 latest files with their pictures, updated by itself; See all is the search with Last 30 days, cut into days then months. A file counts from the day it arrived, even with an old date of its own.

### S-024 Browse by kind
As the user, Home takes me to all my images, videos, audio, documents, archives or apps, wherever they are.
Screens: home, kind-images
Depends: S-021
Acceptance:
- [live] Each kind opens the search with its chip on, so selecting and sorting work the same.
- [snap] Six tiles in one glance, in both languages, at font scale 1.3.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: six tiles that open the search with their chip on.

## M4 See files (0.4.0)

### S-025 See a folder as icons
As the user, I switch a folder to a grid with real thumbnails and pinch to change their size.
Screens: icons, icons-dark
Depends: S-003
Acceptance:
- [live] Photos, videos, PDFs, APKs and album covers have thumbnails, in the list too, loaded only for what's on screen and kept on disk.
- [live] A folder of 5,000 photos scrolls at 120 Hz on the Pixel 10 Pro XL.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Thumbnails for photos, videos, PDFs, APKs and album covers, in lists, icons, search and Home, kept in the app's cache (300 MB at most). Four sizes, by pinch or by a slider in Sort and view. On the Pixel 7 Pro (120 Hz, optimized copy), a folder of 5,000 photos of 12 megapixels scrolls with 1.2% late frames while its thumbnails are made, 0.4% after. Not measured on the Pixel 10 Pro XL.

### S-026 Remember each folder's view
As the user, each folder keeps its own view, order and size, and I can make one the default.
Screens: browse-sort
Depends: S-008, S-025
Acceptance:
- [unit] Saved per folder with a default for the rest; Pictures starts as icons, others as a list.
- [unit] A folder renamed or moved in Kamiro keeps its view.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Sort and view changes only the folder it's opened in; "Use for the other folders" makes it the default, "Go back to the usual view" undoes it. Folders under DCIM, Pictures and Movies start as icons, the latest first. Hidden files stay one choice for every folder. Searches for images or videos show icons too.

### S-027 Preview pictures and videos
As the user, I tap a picture or a video, see it full screen, and swipe to the next one in the folder.
Screens: preview-picture, preview-video
Depends: S-007
Acceptance:
- [live] Pinch, double-tap and swipe down to close; the picture grows from its row and goes back to it.
- [live] Share, Open with, Properties and Move to trash work from the preview; trashing shows the next one.
- [live] HEIC, WebP, GIF and very large pictures show without running out of memory.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Up to its own pixels and twice that: once the fingers are still, the part in view is read again from the file (`PictureDetail`). A picture of 192 megapixels: 380 to 420 MB for the whole app, debug copy. Videos play with Android's own player: the one that was tapped starts at once, one that's swiped to waits. What Android can't show (SVG, TIFF, some AVI) says so or opens in another app.

### S-028 Preview PDFs and text
As the user, I read a PDF, a Markdown or a text file without leaving Kamiro.
Screens: preview-pdf, preview-text
Depends: S-027
Acceptance:
- [live] A 300-page PDF opens on its first page at once and scrolls smoothly.
- [unit] Text over 1 MB shows its start and says so; UTF-8, UTF-16 and Latin-1 read right.
- [snap] Markdown is laid out with AndroidLib's `:markdown`.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: A page of its own, not in the row of pictures. PDFs zoom to four times; pages are drawn at 2,400 pixels wide at most. A PDF with a password opens in another app. Markdown over 200,000 letters is shown as it's written. "Open as text" reads any file here.

### S-029 Open Properties
As the user, I see everything about an item: where, size, dates, kind, and what's special to a photo, a song or an APK.
Screens: properties
Depends: S-010
Acceptance:
- [unit] For a photo its size in pixels, camera and date taken; for an APK its app, version and package; for several items their total.
- [live] Holding a value copies it; SHA-256 is worked out only when asked.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: From a selection's menu, a folder's menu, a preview or the reading page. Also a video's length and size, a song's title, artist and album, and the version of an app already on the phone. Seen, not timed by a script: holding a value.

### S-030 See folder sizes
As the user, folders show their size too, worked out in the background.
Screens: browse
Depends: S-003
Acceptance:
- [unit] Links aren't followed; leaving the folder stops the work; a folder that keeps changing is measured again only after ten times what the last measure took.
- [live] Sorting by size reorders once the sizes are in, without the list jumping under my finger.
Status: done, built 2026-12-26, approved by the owner 2026-12-28
Built: Measured one folder after the other, for as long as the folder is on screen (`FolderSizes`). One that Android keeps partly closed shows no size rather than a wrong one. The new order waits until the list is still: the code does it, no script checks it.

## M5 Archives and order (0.5.0)

### S-031 Look inside a zip
As the user, I open a zip like a folder and open or copy out a single file.
Screens: zip-browse
Depends: S-007, S-011
Acceptance:
- [unit] Names in UTF-8 and older encodings read right; a zip over 4 GB works.
- [live] A zip with a password asks for it; a wrong one says so.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: A tap on a zip opens it like a folder, a zip inside a zip too. A file in it opens from a copy only Kamiro sees, gone after a day; so such a picture has no Trash and no Properties. macOS's own notes (`__MACOSX`) aren't shown. The password is asked once for each zip, and never kept past the app.

### S-032 Extract an archive
As the user, I extract a zip next to it, or to a folder I choose.
Screens: zip-extract
Depends: S-012
Acceptance:
- [unit] Entries that point outside the folder ("../") are refused, and the total size is checked against the room left before starting.
- [unit] Several items at the top of the zip go into a folder named after it; a single one doesn't get an extra folder.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: From the zip's page or the selection's menu, next to the zip or anywhere with "Extract to…". A damaged file is named and the others still come out; a zip with items that would land outside its folder isn't extracted as a whole.

### S-033 Compress items
As the user, I compress the selection to a zip, with a password if I want one.
Screens: zip-compress
Depends: S-012
Acceptance:
- [unit] One file gives "report.zip", not "report.pdf.zip"; a folder keeps its whole name.
- [live] Kamiro on the Mac opens the zip, French names included.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: Locked with AES-256. 7-Zip opens those; the Mac's `ditto` doesn't ("Unknown compression type"), and Finder wasn't tried. File names in a locked zip stay readable. A zip without a password was opened on the Mac with `ditto` and `unzip`, French names included; Kamiro for Mac extracts with the same `ditto`, so it opens those and not the locked ones.

### S-034 Pin folders to Home
As the user, I pin the folders I use, in my order.
Screens: home-edit
Depends: S-006
Acceptance:
- [live] Pin to Home from a folder's menu; drag to reorder, and Unpin. A pinned folder that's gone is dimmed: "Not there anymore".
- [unit] Renaming or moving a pinned folder in Kamiro keeps its pin.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: "Pin to Home" is in the folder's menu and in the selection's. "Edit" beside Pinned turns it into a list to drag by the handle; TalkBack gets Move up and Move down, not tried with it.

### S-035 Rename several items at once
As the user, I rename a selection by rules and see every new name before anything changes.
Screens: rename-items
Depends: S-014, S-018
Acceptance:
- [unit] The same rules and test cases as Kamiro for Mac (new name, find and replace, case, date, number), extensions left alone, taken names marked.
- [unit] One Undo puts every name back.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: A page of its own, with the Mac's rules. Android keeps no creation date, so the date is the one the file was changed.

### S-036 Copy to and Move to
As the user, I send the selection straight to a pinned or recent folder.
Screens: copy-to
Depends: S-011, S-034
Acceptance:
- [unit] The sheet lists pins, then the last five destinations, then Other….
- [live] New folder is there in the sheet too.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: In the selection's menu. A tap on a folder sends at once, its arrow looks inside first.

## M6 System and polish (1.0.0)

### S-037 See what fills my storage
As the user, I open Disk usage and see what takes the most room, and go down into it.
Screens: disk-usage
Depends: S-030, S-016
Acceptance:
- [unit] The parts add up to the total; what apps keep for themselves shows as one part, "Apps and system".
- [live] A folder's page goes down a level on tap and up on Back; items can be trashed from there.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: The ring on the storage's tile opens it, and "Disk usage" in any folder's menu. The trash counts as one part, by its own name. Android has no way to say what one app takes without another permission, so apps and Android stay one part.

### S-038 Save here from other apps
As the user, I share a file to Kamiro, or pick one from it, in any app.
Screens: save-here
Depends: S-011
Acceptance:
- [live] Share › Kamiro asks where, and saves with the file's real name.
- [live] An app that asks for a file can take one from Kamiro.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: Share › Kamiro opens a sheet over the other app and stays until all is written. Tried with Chrome, which was handed one file, then two. Android 17 sends apps that ask for a file to its own picker first: Kamiro is there under "Browse files in other apps". While choosing, files of another kind are faded.

### S-039 Use an SD card or USB drive
As the user, a drive I plug in shows under Locations, and I can eject it.
Screens: home-usb
Depends: S-006, S-012
Acceptance:
- [live] Browse and copy both ways on a USB-C drive in exFAT; pulling it out during a copy says what wasn't copied.
- [live] Eject opens Android's own page when an app isn't allowed to do it.
- [unit] The trash is on the drive itself; a drive that can't be written to says so.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: Tried with an SD card that Android simulates (FAT): browsing, both ways, its own trash, Undo, taken out during a move. A real USB drive hasn't been tried. Search covers the phone's storage only. Android doesn't tell apps of a drive it can't read.

### S-040 Settings
As the user, I choose the language, hidden files, folders on top, trash days, colors and the app lock.
Screens: settings, settings-dark
Depends: S-001
Acceptance:
- [unit] Theme: System, Light or Dark. Color: the wallpaper's (the default) or one of the Mac apps' ten accents (AppShellKit's `AccentOption.all`), with the same values. Text is readable (4.5:1) in each. Built early, 2026-12-26, at the owner's request.
- [live] The app lock also hides Kamiro in the recent apps (AndroidLib's `AppLock`).
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: Hidden files and folders on top are the same switches as in a folder's view sheet. Trash: 7, 30 or 90 days. The lock closes again after a minute away. Turning it on and unlocking weren't tried: the test phone has no screen lock.

### S-041 Fast from the first tap
As the user, Kamiro opens and moves without a hitch.
Screens: home
Depends: S-006, S-025
Acceptance:
- [live] Cold start to Home under 500 ms on the Pixel 10 Pro XL; a baseline profile covers Home, a folder and a preview.
- [live] The folder transition drops no frame.
Status: built 2026-12-28 (1.2.1), waits on the owner's look
Built: On the Pixel 7 Pro, optimized copy: 209 ms cold with the profile, 246 ms without. The profile covers all of Kamiro's own code. 1.2.1 is installed with its profile, so it's compiled from the first launch, and rows come a few per frame: coming back to a folder starts with a frame of 19 to 26 ms, where it was 34 to 49 compiled and 55 to 75 as 1.2.0 was installed. "No frame" isn't met: that first one, before anything moves, is still over 8 ms. Not measured on the Pixel 10 Pro XL.

### S-042 Everyone can use it
As the user, every screen works with TalkBack, large text and a keyboard, in both languages.
Screens: all
Depends: S-040
Acceptance:
- [live] Selecting, pasting and undoing work with TalkBack alone.
- [snap] Font scale 1.3 in French cuts nothing off.
- [live] With a keyboard: Ctrl+X, Ctrl+C, Ctrl+V, Ctrl+Z, F2 and Delete.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: Keyboard: also Ctrl+A, Ctrl+F, arrows, Space to select, Enter to open; Android lists them (Search key and /). TalkBack: every control on Home, Settings, a folder, a selection and Disk usage has words, and rows can be opened and held. A session with TalkBack's own gestures needs a person's fingers: scripts go past them.

### S-043 App icon
As the user, Kamiro has the Mac app's icon, adapted for Android.
Screens: launcher
Depends: S-001
Acceptance:
- [snap] Drawn from the Mac app's `Icon/AppIcon.icon`; the adaptive and themed (one-color) versions read well at 48 dp.
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: The Mac's folder, smaller to leave air in the circle, its arrow a quarter bigger. In one color the arrow is cut right through.

### S-044 Release 1.0 on my Pixel
As the user, I have the signed Kamiro on my Pixel, and it replaces Solid Explorer.
Depends: S-013, S-017, S-018, S-020, S-028, S-033, S-041, S-042, S-043
Acceptance:
- [live] Signed with its own release key, copied to `~/Desktop/Key/android/`, installed with `android-release`.
- [manual] Seven days as my only file explorer, without opening Solid Explorer once.
Status: done, approved by the owner 2026-12-28

## M7 Server and wide screens (1.1.0)

### S-045 Connect to my server
As the user, I add my Unraid server once and see it under Locations.
Screens: server-add
Depends: S-006
Acceptance:
- [live] Servers on the Wi-Fi are offered by name when they announce themselves (AndroidLib's `:discovery`); an address can be typed.
- [unit] The password is kept encrypted by the Keystore (`:store`); a wrong one says so, and SMB1 is refused.
- [live] Away from home, the server's row says it can't be reached within 3 seconds, and the rest of Kamiro never waits for it.
UX:
- Flow: Home › Add a server → Android asks once for the local network → tap a server found, or type an address → user name, password → Connect → its shares. On its row, ⋮ › Edit or Remove
- Surface: a full screen (several fields with the keyboard up); the row is a tile under Locations
- States: looking; none found, type an address; no permission, with Allow; wrong name or password under the fields; doesn't answer, SMB 1 only, refused, under the address; the row says its address or "Can't be reached"
- Words: "Add a server" / « Ajouter un serveur », "Leave both empty to go in as a guest." / « Laissez les deux vides pour entrer comme invité. », "Remove “Tower” from Kamiro?" / « Retirer « Tower » de Kamiro ? »
- Access: Next goes from field to field, Done connects; errors are read out; the password can be shown
Status: done, approved by the owner 2026-12-28
Built: smbj 0.15.0 (approved 2026-12-28), SMB 2 and 3, encryption when the server wants it. Checked with Samba 4.23 in Docker; the owner connected their Unraid server and a Windows PC on 2026-12-28, without issues. A server that announced itself is found again when its address changes.

### S-046 Browse my server
As the user, I go through the shares like any folder.
Screens: server-browse
Depends: S-045
Acceptance:
- [live] The same list, sort, selection and Properties; thumbnails only on Wi-Fi.
- [live] A dropped connection comes back by itself once, then says so with Try again.
UX:
- Flow: Home › the server → a share → folders as anywhere → a picture, video, PDF, text or zip opens in Kamiro, anything else in another app, read as it goes
- Surface: the same pages as the phone's folders
- States: no answer, password refused, closed folder, not Kamiro's server anymore: each says so, with Try again, Edit server or Add a server
- Words: "The server doesn’t answer. It may be off, or on another network." / « Le serveur ne répond pas. Il est peut-être éteint, ou sur un autre réseau. »
- Access: as the other lists; a whole share can't be cut, renamed or deleted
Status: done, approved by the owner 2026-12-28
Built: no folder sizes, item counts or Disk usage there, which would read the whole server, and Search doesn't look there. Another computer's change shows after a pull on the list.

### S-047 Copy to and from my server
As the user, I copy and move files between the phone and the server, both ways.
Screens: transfer
Depends: S-046, S-012
Acceptance:
- [live] A 2 GB file goes both ways with the same SHA-256; losing Wi-Fi in the middle leaves no half file under the real name.
- [unit] The server has no trash: Delete there says it's for good and asks first.
- [live] Speed measured against Solid Explorer on the same file, before settling on the SMB library.
UX:
- Flow: the same Cut, Copy, Paste, Copy to and dragging; Delete asks, then deletes for good
- Surface: the transfer card; an `AlertDialog` before deleting
- States: a server lost in the middle says "the server didn’t answer", and the unfinished copy goes; one left on the server goes when it's back
- Words: "A server has no trash. This can’t be undone." / « Un serveur n’a pas de corbeille. Cette action est irréversible. »
- Access: as the phone's folders
Status: done, approved by the owner 2026-12-28
Built: 2 GB both ways with the same SHA-256. 35 MB/s through the USB cable, which is all it gives (34 measured without Kamiro). On the owner's phone, 900 MB took about 8 seconds (some 112 MB/s) on 2026-12-28. The owner accepted that speed the same day, without the comparison with Solid Explorer: smbj stays. A move, copy or rename there can be undone; a new item or a Replace can't, since there's no trash.

### S-048 Two folders side by side
As the user, with the phone on its side, or on a tablet, I see two folders and drag between them.
Screens: two-panes
Depends: S-011
Acceptance:
- [live] Shows from the expanded width; each side has its own history and address bar.
- [live] Dragging to the other side moves on the same storage and copies to another, and says which before I let go.
UX:
- Flow: the phone on its side, a folder open on the left → the right side starts on a Home of its own → a folder there → hold an item and drag sideways → the words by the finger say where → let go → Undo for ten seconds
- Surface: the same pages, in halves; previews, documents, search and Settings still take the whole screen
- States: the right side is kept while another page covers it and when the phone is turned upright; nothing to do, the words say only "1 item"
- Words: "Move 1 item to Photos" / « Déplacer 1 élément vers Photos », "Paste on the left" / « Coller à gauche »
- Access: Cut then Paste on the left or right does the same without dragging; Back and a keyboard's keys are for the side last touched
Status: done, built 2026-12-27, approved by the owner 2026-12-28
Built: From 840 dp (a phone on its side, a tablet), once the left side is in a folder. Holding an item then going sideways carries it; up or down still selects a range; an item already selected is carried whichever way. Checked on the Pixel 7 Pro, never on a tablet. Dragging: 1 late frame of 284. Opening a folder: 15 late of 473 in twelve changes of page, the late frame of S-041.

## M8 Everyday use (1.2.0)

### S-049 Jump to my places from any folder
As the user, deep in a folder of my server, I go straight to the phone's storage, a pinned folder or Home, without going back through every folder.
Screens: places
Depends: S-006, S-034, S-045
Acceptance:
- [live] A ☰ in every folder opens a panel with Home, the locations, the pinned folders and the trash; one tap goes there, and Back returns to the folder.
- [live] What was cut or copied still waits; a server out of reach says so.
- [live] With two folders side by side, each side has its own panel and goes there alone.
- [unit] The place the folder is in is lit, the closest one if several hold it.
UX:
- Flow: ☰ at the top left of a folder → the panel → a place → Back returns to the folder. Back, or a tap beside it, closes the panel
- Surface: a panel over the page (a navigation drawer), opened by its button only: the edge of the screen is Android's back gesture. ☰ takes the back arrow's place, which the gesture does already
- States: the place it's in is lit, and only closes the panel; a pinned folder that's gone is dimmed; a server says "Can't be reached"; choosing a file for another app, no trash
- Words: "Places" / « Raccourcis » (spoken), "Home" / « Accueil », and Home's own words for the rest
- Access: TalkBack reads nothing of the panel while it's closed; its two groups are headings
Status: done, built 2026-12-28, approved by the owner 2026-12-28
Built: asked for by the owner after a day with 1.1. Locations come before the pinned folders: on a phone on its side, only the first few fit. Folders open as smoothly as before (2 to 3% late frames, optimized, with and without it).

## M9 Public (1.3.0)

### S-050 Know when there's a newer Kamiro
As the user, Kamiro tells me when a new version is out, and installs it when I say so.
Screens: home, settings
Depends: S-040
Acceptance:
- [live] Home says a newer version is there; the sheet says what's new in the person's language, and one button gets it.
- [live] Asked at most once a day, when Home opens; a switch in Settings turns it off, and a row there asks now.
- [live] A file whose SHA-256 isn't GitHub's, or that isn't a newer Kamiro with the same key, is deleted and never reaches Android's installer.
- [live] "Not now" takes that version off Home for good; Settings still has it.
- [unit] When it's time to ask, with a clock set back too; the notes in one language.
UX:
- Flow: open Kamiro → card on Home → sheet → Update → Android's own question → the new version. Settings › About › Check for updates does the same
- Surface: a card under the search field, never a dialog or a notification; the sheet is short and one task
- States: checking, up to date, GitHub doesn't answer (said only when asked by hand), downloading with Cancel, stopped, no room, not genuine
- Words: "Kamiro 1.4.0 is available" / « Kamiro 1.4.0 est disponible », "Update" / « Mettre à jour », "Not now" / « Pas maintenant »
- Access: the answer in Settings and a problem in the sheet are read aloud when they appear
Status: built 2026-12-28

## Later
- Open RAR and 7z archives. Read only, if zip alone turns out not to be enough.
- Convert pictures from the item menu. As Kamiro for Mac does (JPEG, PNG, WebP, HEIC).
- Tabs. Several folders open at once, if pins and the paste bar aren't enough.
- Open Android/data with Shizuku. Android closes this folder to every app; Shizuku is the usual way in, with a setup to redo after each restart.

## Dropped
- Cloud accounts, SFTP, FTP, WebDAV: the owner works with local files, and rarely one SMB server.
- A tray apart from the clipboard: the paste bar does it with words people know.
- Two panes on a phone held upright: too narrow for both.
- A storage cleaner that suggests what to delete: Disk usage shows it, the person decides.
- Root.
