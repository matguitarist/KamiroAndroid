# Kamiro for Android fix log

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
