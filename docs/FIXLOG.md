# Kamiro for Android fix log

## 2026-12-26 Rows with a thumbnail's machinery made typing slower
Symptom: with thumbnails in, filtering 10,000 files had frames of 38 to 61 ms, where 0.3 had 24 at worst.
Cause: every row started the work of loading a picture and noted its place on screen, even a text file's.
Fix: `Thumbnail` draws the plain icon at once for kinds that never have a picture. 20 ms at worst after it, with the copy compiled in full.
Rule: measure the optimized copy again after a change to a list's row, on the same scripts as before, compiled the same way.

## 2026-12-26 Changing only the case of a name failed now and then
Symptom: "three.txt" to "Three.txt" said the name was already used, about one time in three.
Cause: the item goes through a temporary name, and just after, Android's cache could still say the new spelling exists.
Fix: `Disk.rename` looks in the folder's own list instead of asking whether the path exists.
Rule: after changing a name, don't trust `exists` for another spelling of it. A live check that passes once isn't proof: this one passed twice before it failed.

## 2026-12-26 Trashing 1,000 files took 20 seconds
Symptom: 20 ms per file, where a rename from the shell takes 0.4 ms.
Cause: each file had its own note, its own folder and its own walk up the path to make sure the trash wasn't inside it.
Fix: what's trashed together from one folder shares a place and a note (`Trash.put`): 8.5 s, the rest is Android updating its index at each rename.
Rule: for anything done to many files, count what each one costs, and try it with 1,000 on the phone.

## 2026-12-26 Making a folder during a long copy did nothing
Symptom: found by rereading. New folder, Rename and Trash waited, silently, for a 5 GB copy to end.
Cause: all file work took turns on one lock.
Fix: only transfers take turns (`FileWork`).
Rule: something quick never waits behind something long without saying so.

## 2026-12-26 Android asked about notifications over Kamiro's own question
Symptom: the permission prompt covered the sheet that asks what to do with a taken name.
Cause: it was asked after 3 seconds of any transfer, even one waiting for an answer.
Fix: only while the copy is moving; the time spent on a question doesn't count in the time left either.
Rule: ask one thing at a time.

## 2026-12-26 The back gesture showed two pages melted into one
Symptom: halfway through the gesture, the folder and the one behind it couldn't be told apart.
Cause: both have the same background, and the page on top faded as it moved.
Fix: `Page` in `KamiroRoot.kt` gives a moving page round corners, an outline and a shadow; it only fades at the end.
Rule: look at the back gesture halfway (`input motionevent` DOWN and MOVE, then a screenshot), not only at its two ends.

## 2026-12-26 Screenshots of the wrong page
Symptom: in dark mode, the access page's picture was Home.
Cause: changing the app's dark mode restarts the activity, and the page asked for was only read on the first start. Two runs at once also undid each other's text size, and an open menu has a window of its own, named in the phone's language.
Fix: the page is read at every start and opened once; the script accepts pop-up windows.
Rule: a picture that isn't of the page asked for is a failure, not a detail: look at each one.

## 2026-12-26 The back gesture and the back arrow moved differently
Symptom: the arrow slid the page away, the gesture shrank it to 70%.
Cause: Navigation has two more settings for the gesture, `predictivePopEnterTransition` and `predictivePopExitTransition`, and its own motion when they aren't set.
Fix: both get the same motion in `KamiroRoot.kt`: the page shrinks to 90% over the one before.
Rule: a fade through, as Google's page draws it for whole screens, leaves an empty screen when the finger stops halfway. Keep the page behind in view and fade only at the end.

## 2026-12-27 A message covered the page's own bar
Symptom: back from a zip inside a zip, "1 item extracted" sat on top of Extract here and Extract to….
Cause: each page with a bar set one shared yes or no. Two pages overlap while one slides away: the one that left said "no bar" after the new one had said "bar".
Fix: `BottomBars.Take()` counts the pages with a bar.
Rule: during a page change both pages exist. What they share is counted or keyed, never one flag.

## 2026-12-27 An unfinished copy stayed on a drive pulled out during a move
Symptom: the drive was back, and a hidden `.Kamiro-copy-…` was still on it. The message said "it didn't work".
Cause: the copy was noted for removal only when its folder no longer existed. For a moment after a drive leaves, its folder still seems to be there, and reading it gives any error at all.
Fix: every copy that fails is noted, and forgotten once the drive is back and the copy is gone. The message asks Android which drives are there and names the drive.
Rule: never tell whether a drive left from one failed file: ask `Drives`. A clean-up is crossed off when it's seen done, not when it was tried.

## 2026-12-27 Back closed the whole sheet instead of going up in it
Symptom: in Copy to…, Back in a folder closed the sheet. Found by the `sending` test, before anyone had it.
Cause: each of the two sides gave its content a back dispatcher of its own through `LocalNavigationEventDispatcherOwner`. A sheet is another window, but it's composed in the page and inherited the page's dispatcher, so its own back never reached it.
Fix: the dispatcher is only given when two sides can show, and `SheetBackHandler` takes the one of the sheet's window.
Rule: a composition local that stands for the window (back, view, insets) goes into sheets and dialogs too. A back step inside a sheet uses `SheetBackHandler`.

## 2026-12-28 Kamiro froze after a move to a server
Symptom: a file moved to a server, and nothing moved on screen anymore. Found by the `server` test, before anyone had it.
Cause: `FolderSizes.changed` went up from a path with `substringBeforeLast('/')` until it was empty. "/a/b" ends at "", but "smb://tower/a" ends at "smb:", which has no "/" and stays as it is for ever.
Fix: server paths aren't measured, so they're skipped. The phone's search skips them too.
Rule: a loop that climbs a path stops when a step changes nothing. A path isn't always the phone's: whatever listens to `FileWork.changed` says which ones it's for.

## 2026-12-28 An unfinished copy stayed on a drive for good
Symptom: found by the drive test. The card pulled out during a copy, a hidden `.Kamiro-copy-…` stayed on it once it was back.
Cause: Android ends an app that has a file open on a drive it takes away. Opened again with the drive still out, Kamiro didn't find the copy, and forgot it.
Fix: `FileWork` keeps a copy on an absent drive in its list of leftovers, as it did for servers, and removes it when the drive is back.
Rule: "it isn't there" on a drive that's out isn't "it's gone". Test a pulled drive with Kamiro closed by Android too: it happens about one time in four.

## 2026-12-28 The first frame of a folder was late, and so were the measures
Symptom: opening a folder, or coming back to one, began with a frame of 60 to 75 ms on the Pixel 7 Pro.
Cause: two. An app installed by `adb install` isn't compiled at all (`status=verify`) until Android gets to it, and the measures were made in that state. Compiled, 34 to 49 ms were left: every row in view built in the page's first frame, 13% of it spent writing "36 bytes" and "3 items".
Fix: installed with its `.dm` profile, compiled from the first launch. `ItemList` brings its rows three per frame (`Arrival`), hidden by the motion between pages; `Texts.kt` keeps the sizes and counts already written. 19 to 26 ms are left, the page itself.
Rule: look at the `dexopt` status before believing a measure. Record the late frame (`atrace`, `simpleperf`: the `daily` copy allows it) before guessing at it.

## 2026-12-28 The tests failed on Android 13, not Kamiro
Symptom: on an Android 13 emulator, seven parts of `test-android.py` failed: names typed after the old one, pinches that did nothing, drags that missed.
Cause: `input keycombination` wants key names there, not numbers; `InputManagerGlobal` came with Android 14, and the pinch tool died without a word; the emulator turns by itself, and shows Android's "Viewing full screen" bubble.
Fix: key names, the older class when the new one is missing, and any word from the pinch tool is a failure. On an emulator: `settings put system accelerometer_rotation 0` and `settings put secure immersive_mode_confirmations confirmed`.
Rule: try each release on the oldest Android it says it runs on. A test tool that fails has to say so.
