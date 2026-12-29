#!/usr/bin/env python3
"""Uses Kamiro's test copy with real taps on the Pixel 7 Pro (or ANDROID_SERIAL), in English.

Needs tools/seed-tree.sh once and the test copy installed (tools/snap-android.sh installs it). Stops at the first FAIL.
Only writes inside Kamiro-seed. Puts back the rotation it changes.
"""
import hashlib
import http.server
import json
import os
import re
import subprocess
import sys
import tempfile
import threading
import time
import unicodedata
import xml.etree.ElementTree as ET

PKG = "io.github.matguitarist.kamiro.test"
MAIN = f"{PKG}/io.github.matguitarist.kamiro.MainActivity"
# The same start as from the home screen, so coming back finds the same task.
LAUNCHER = "-a android.intent.action.MAIN -c android.intent.category.LAUNCHER"
SEED = "/storage/emulated/0/Kamiro-seed"
# Everything that moves, renames or deletes does it here, and nowhere else.
MOVES = f"{SEED}/Moves"
TRASH = f"{SEED}/.trash"
NIGHT = os.environ.get("NIGHT", "no")
SHOTS = os.environ.get("SHOTS")
LANG = os.environ.get("LANG_TAG", "en")


def serial():
    if os.environ.get("ANDROID_SERIAL"):
        return os.environ["ANDROID_SERIAL"]
    for line in subprocess.run(["adb", "devices", "-l"], capture_output=True, text=True).stdout.splitlines():
        if "model:Pixel_7" in line:
            return line.split()[0]
    sys.exit("FAIL connect the Pixel 7 Pro and unlock it")


SERIAL = serial()


def adb(*args):
    return subprocess.run(["adb", "-s", SERIAL, *args], capture_output=True, text=True).stdout


def sh(command):
    return adb("shell", command)


def screen():
    """Every node on screen: (text, description, tag, bounds)."""
    for _ in range(5):
        raw = adb("exec-out", "uiautomator", "dump", "/dev/tty")
        end = raw.rfind("</hierarchy>")
        if end > 0:
            root = ET.fromstring(raw[raw.find("<?xml"):end + 12])
            # Compose gives a row's spoken text to a child of its own; TalkBack reads them as one.
            return [(n.get("text"), n.get("content-desc") or next((c.get("content-desc") for c in n), ""), n.get("resource-id"),
                     tuple(map(int, re.findall(r"\d+", n.get("bounds"))))) for n in root.iter("node")]
        time.sleep(0.5)
    fail("the screen can't be read")


def find(what, nodes=None):
    """By text, tag, or the start of a description."""
    for node in nodes or screen():
        text, spoken, tag, _ = node
        if what in (text, tag) or (spoken and (spoken == what or spoken.startswith(what + ","))):
            return node
    return None


def wait(what, seconds=6):
    end = time.time() + seconds
    while time.time() < end:
        node = find(what)
        if node:
            return node
        time.sleep(0.2)
    fail(f"never saw {what!r}")


def middle(node):
    a, b, c, d = node[3]
    return (a + c) // 2, (b + d) // 2


def tap(what):
    x, y = middle(wait(what))
    sh(f"input tap {x} {y}")
    time.sleep(0.8)


def hold(what):
    x, y = middle(wait(what))
    sh(f"input swipe {x} {y} {x} {y} 800")
    time.sleep(0.6)


def to_trash():
    """Home's last tile: below the fold on some screens."""
    sh("input swipe 540 1700 540 900 300")
    time.sleep(0.8)
    tap("open-trash")


def back():
    sh("input keyevent KEYCODE_BACK")
    time.sleep(0.9)


def items():
    return [spoken.split(",")[0] for _, spoken, tag, _ in screen() if tag == "item" and spoken]


def in_front():
    return sh("dumpsys window | grep -m1 mCurrentFocus")


def start(path, page="browse"):
    sh(f"am force-stop {PKG}")
    sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER} --es page {page} --es path '{path}' --es night {NIGHT} --es trash {TRASH}")
    time.sleep(1.5)


passed = 0


def ok(text):
    global passed
    passed += 1
    print(f"PASS {text}", flush=True)


def fail(text):
    print(f"FAIL {text}\n     in front: {in_front().strip()}", flush=True)
    shot("fail")
    sys.exit(1)


def check(good, text, detail=""):
    ok(text) if good else fail(f"{text} {detail}")


def folder_log():
    return [line for line in adb("logcat", "-d", "-v", "epoch", "-s", "Kamiro").splitlines() if "items in" in line]


def background():
    """How light the page's background is, 0 to 255."""
    raw = subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap"], capture_output=True).stdout
    wide, high = int.from_bytes(raw[0:4], "little"), int.from_bytes(raw[4:8], "little")
    at = 16 + (high // 2 * wide + 8) * 4
    return sum(raw[at:at + 3]) // 3


def launch():
    sh(f"am force-stop {PKG}")
    sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER}")
    time.sleep(1.5)


def look():
    """The theme and the color. Puts back the phone's own dark mode, and System and Wallpaper in the test copy."""
    phone = "yes" if "yes" in sh("cmd uimode night") else "no"
    try:
        sh("cmd uimode night no")
        launch()
        tap("Settings"); tap("Dark")
        time.sleep(1)
        check(background() < 60, "Dark turns Kamiro dark on a light phone", background())
        tap("accent-Mint")
        wait("Mint")
        launch()
        check(background() < 60, "and stays after a restart", background())
        tap("Settings")
        wait("Mint")
        ok("the color stays too")
        sh("cmd uimode night yes")
        tap("Light")
        time.sleep(1)
        check(background() > 200, "Light stays light on a dark phone", background())
        tap("theme-System")
        time.sleep(1)
        check(background() < 60, "System follows the phone when it's dark", background())
        sh("cmd uimode night no")
        time.sleep(1.5)
        check(background() > 200, "and when it's light", background())
        tap("accent-Wallpaper")
    finally:
        sh(f"cmd uimode night {phone}")


def names(folder):
    """What's really on the storage."""
    return sorted(line for line in sh(f"ls -A '{folder}'").splitlines() if line)


def text(path):
    return sh(f"cat '{path}'").strip()


def shot(name):
    if SHOTS:
        os.makedirs(SHOTS, exist_ok=True)
        with open(f"{SHOTS}/{name}.png", "wb") as out:
            out.write(subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap", "-p"], capture_output=True).stdout)


def fresh():
    """The sample files for moving, made again from nothing."""
    sh(f"am force-stop {PKG}")
    # A run that stopped midway isn't this one's business.
    sh(f"run-as {PKG} rm -f files/transfer")
    sh(f"rm -rf '{MOVES}' '{TRASH}'; mkdir -p '{MOVES}/A' '{MOVES}/B'")
    sh(f"cd '{MOVES}/A'; for n in one two three; do echo $n > $n.txt; done; mkdir Sub; echo deep > Sub/deep.txt")


def gone_or(what, seconds=5):
    """Waits until it isn't on screen anymore."""
    end = time.time() + seconds
    while find(what) and time.time() < end:
        time.sleep(0.3)
    return not find(what)


def until(test, seconds=5):
    end = time.time() + seconds
    while time.time() < end:
        if test():
            return True
        time.sleep(0.2)
    return False


def drag(start, end, still):
    """Holds at a point, drags to another, and stays there for some seconds."""
    (x, y), (a, b) = start, end
    steps = "".join(f"input motionevent MOVE {x + (a - x) * n // 6} {y + (b - y) * n // 6}; " for n in range(1, 7))
    sh(f"input motionevent DOWN {x} {y}; sleep 0.8; {steps} sleep {still}; input motionevent UP {a} {b}")
    time.sleep(0.6)


def moves():
    """Select, cut, copy, paste, conflicts, rename, new, trash and undo."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    fresh()
    start(A)
    hold("one.txt")
    check((find("selected") or [""])[0].startswith("1 selected"), "holding an item selects it", find("selected"))
    tap("two.txt")
    check(find("selected")[0].startswith("2 selected"), "a tap adds another", find("selected"))
    shot("select")
    back()
    check(not find("selected") and "one.txt" in items(), "Back ends the selection and stays in the folder")

    start(f"{SEED}/Folders")
    rows = [node for node in screen() if node[2] == "item"]
    x, y = middle(rows[1])
    bottom = max(node[3][3] for node in rows)
    drag((x, y), (x, bottom - 60), 2)
    count = int(find("selected")[0].split()[0])
    check(count > len(rows), f"holding and dragging takes a range and scrolls at the edge ({count} items)", len(rows))
    tap("select-all")
    check(find("selected")[0].startswith("60 selected"), "Select all", find("selected"))
    back()

    start(A)
    hold("one.txt"); tap("two.txt"); tap("cut")
    wait("2 items to move")
    shot("cut-dimmed")
    tap("Go to Moves"); tap("B")
    shot("paste-bar")
    tap("paste")
    wait("2 items moved")
    check(names(B) == ["one.txt", "two.txt"] and names(A) == ["Sub", "three.txt"], "cut and paste moves", (names(A), names(B)))
    tap("Undo")
    check(until(lambda: names(A) == ["Sub", "one.txt", "three.txt", "two.txt"]) and names(B) == [], "Undo moves them back", (names(A), names(B)))

    start(A)
    for _ in range(2):
        hold("one.txt"); tap("copy"); tap("paste")
        wait("1 item copied")
    check(names(A)[:4] == ["Sub", "one copy 2.txt", "one copy.txt", "one.txt"], "copying in the same folder makes name copy, name copy 2", names(A))

    hold("Sub"); tap("cut")
    tap("Go to Moves"); tap("B")
    sh(f"echo b > '{B}/b.txt'")
    wait("b.txt")
    hold("b.txt"); tap("copy")
    wait("2 items to paste")
    ok("a second folder adds to the paste bar")
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1)
    sh(f"am kill {PKG}")
    time.sleep(1)
    check(not sh(f"pidof {PKG}").strip(), "Android closed Kamiro in the background")
    sh(f"am start -n {MAIN} {LAUNCHER}")
    wait("2 items to paste")
    ok("and what waits is still there")
    tap("waiting")
    wait("Waiting to be pasted")
    shot("waiting-list")
    check(find("Sub") and find("b.txt"), "a tap on the bar lists it")
    back()
    tap("empty-waiting")
    check(gone_or("paste-bar") and "Sub" in names(A) and names(B) == ["b.txt"], "emptying the bar touches no file")

    fresh()
    sh(f"echo old > '{B}/one.txt'; echo old > '{B}/two.txt'")
    start(A)
    hold("one.txt"); tap("two.txt"); tap("copy")
    tap("Go to Moves"); tap("B"); tap("paste")
    wait("“one.txt” is already here")
    shot("conflict")
    tap("replace")
    wait("“two.txt” is already here")
    tap("keep-both")
    wait("2 items copied")
    check(names(B) == ["one.txt", "two 2.txt", "two.txt"] and text(f"{B}/one.txt") == "one" and text(f"{B}/two.txt") == "old",
          "Replace and Keep both do what they say", names(B))
    tap("more"); tap("undo")
    check(until(lambda: names(B) == ["one.txt", "two.txt"] and text(f"{B}/one.txt") == "old"), "Undo from the menu brings the old one back", names(B))

    start(A)
    hold("three.txt"); tap("selection-more"); tap("rename")
    shot("rename")
    sh("input text one")
    wait("This name is already used here.")
    ok("a taken name says so")
    sh("input keyevent --longpress KEYCODE_DEL KEYCODE_DEL KEYCODE_DEL; input text Three")
    time.sleep(0.5)
    tap("confirm-name")
    check(until(lambda: "Three.txt" in names(A)) and "three.txt" not in names(A), "renames by case alone", names(A))
    # Right after a change of case, Android's cache may still know the old spelling: back and forth, it must hold.
    for n in range(6):
        old, new = ("Three", "three") if n % 2 == 0 else ("three", "Three")
        hold(f"{old}.txt"); tap("selection-more"); tap("rename")
        sh(f"input text {new}")
        time.sleep(0.4)
        tap("confirm-name")
        check(until(lambda: f"{new}.txt" in names(A)), f"and {old} to {new}", names(A))
    hold("Three.txt"); tap("selection-more"); tap("rename")
    sh("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input text notes.md")
    time.sleep(0.5)
    tap("confirm-name")
    wait("Change “.txt” to “.md”?")
    shot("extension")
    tap("keep-extension")
    check(until(lambda: "notes.txt" in names(A)), "another extension asks first, and the old one can stay", names(A))

    for expected in ("New folder", "New folder 2"):
        tap("new")
        shot("new-menu")
        tap("new-folder")
        wait(expected)
        tap("confirm-name")
        check(until(lambda: expected in names(A)), f"makes {expected}", names(A))
    tap("new"); tap("new-markdown")
    tap("confirm-name")
    wait("Untitled.md")
    check("Untitled.md" in names(A), "makes a Markdown file, and shows it")


def trash():
    """The trash, the gallery, and the trash page."""
    A = f"{MOVES}/A"
    fresh()
    sh(f"screencap -p '{A}/kamiro-picture.png'")
    sh(f"content call --uri content://media --method scan_file --arg '{A}/kamiro-picture.png'")
    known = lambda: "kamiro-picture.png" in sh(
        "content query --uri content://media/external/images/media --projection _display_name:_data --where \"_display_name='kamiro-picture.png'\"")
    check(until(known), "the gallery knows the picture")
    start(A)
    hold("kamiro-picture.png"); tap("one.txt"); tap("trash")
    wait("2 items moved to the trash")
    shot("trash-snackbar")
    check(names(A) == ["Sub", "three.txt", "two.txt"], "the items leave their folder", names(A))
    check(until(lambda: not known()), "the picture leaves the gallery")
    tap("Undo")
    check(until(lambda: "kamiro-picture.png" in names(A) and "one.txt" in names(A)), "Undo puts them back", names(A))
    check(until(known, 10), "and the picture is in the gallery again")

    hold("one.txt"); tap("two.txt"); tap("Sub"); tap("trash")
    wait("3 items moved to the trash")
    back(); time.sleep(0.5)
    to_trash()
    wait("Items stay here for 30 days.")
    shot("trash")
    check(sorted(items()) == ["Sub", "one.txt", "two.txt"], "the trash page lists them", items())
    sh(f"rm -rf '{A}/Sub'; echo other > '{A}/one.txt'")
    tap("one.txt"); tap("Sub")
    shot("trash-select")
    tap("put-back")
    check(until(lambda: "one 2.txt" in names(A) and text(f"{A}/Sub/deep.txt") == "deep") and text(f"{A}/one.txt") == "other",
          "put back keeps both when the name is taken", names(A))
    tap("empty-trash")
    wait("Delete 1 item?")
    shot("trash-empty-ask")
    tap("cancel")
    check(find("two.txt"), "emptying asks first, and Cancel keeps everything")
    tap("empty-trash"); tap("delete")
    wait("The trash is empty")
    check(names(f"{TRASH}/files") == [] and names(f"{TRASH}/info") == [], "then nothing is left of it")
    shot("trash-empty")


def many():
    """1,000 files at once."""
    folder = f"{MOVES}/Many"
    fresh()
    sh(f"mkdir '{folder}'; cd '{folder}'; i=0; while [ $i -lt 1000 ]; do echo $i > f$i.txt; i=$((i+1)); done")
    start(folder)
    hold("f0.txt"); tap("select-all")
    check(find("selected")[0].startswith("1,000 selected"), "selects 1,000 files", find("selected"))
    x, y = middle(wait("trash"))
    began = time.time()
    sh(f"input tap {x} {y}")
    check(until(lambda: sh(f"ls -A '{folder}' | wc -l").strip() == "0", 60), f"1,000 files to the trash in {time.time() - began:.1f} s")
    wait("1,000 items moved to the trash", 15)
    x, y = middle(wait("Undo"))
    began = time.time()
    sh(f"input tap {x} {y}")
    check(until(lambda: sh(f"ls -A '{folder}' | wc -l").strip() == "1000", 60), f"and back in {time.time() - began:.1f} s")
    sh(f"am force-stop {PKG}; rm -rf '{MOVES}' '{TRASH}'")


def type_in(what, letters):
    """Instead of what a field has."""
    tap(what)
    sh(f"input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input text '{letters}'")
    time.sleep(0.6)


def more(choice):
    tap("selection-more")
    tap(choice)


def zips():
    """Zips from other tools: looking in, taking out, passwords. Then one of Kamiro's own, read on the Mac."""
    import make_zips
    A = f"{MOVES}/A"
    fresh()
    with tempfile.TemporaryDirectory() as made:
        make_zips.make(made)
        for name in sorted(os.listdir(made)):
            adb("push", f"{made}/{name}", f"{A}/{name}")
    # "1 item" each way; asked again for every zip below.
    def taken_out():
        wait("1 item extracted")

    start(A)
    tap("Trip.zip")
    wait("zip-title")
    shot("zip")
    check(items() == ["Été à Québec", "Inner.zip", "Read me.txt"], "a zip opens like a folder", items())
    tap("Été à Québec")
    check(until(lambda: items() == ["Plans"] + [f"Photo {n}.png" for n in range(1, 5)]), "and so do its folders", items())
    tap("Photo 2.png")
    wait("preview")
    shot("zip-picture")
    check(not find("preview-trash"), "a picture in it opens, with no Trash: it's a copy")
    back()
    back()
    tap("Read me.txt")
    check(until(lambda: any("Hello from the zip" in (n[0] or "") for n in screen())), "a text in it can be read")
    back()
    tap("Inner.zip")
    check(until(lambda: items() == ["Deep.txt"]), "a zip in a zip opens too", items())
    back()
    hold("Read me.txt")
    shot("zip-select")
    tap("extract-here")
    taken_out()
    check(text(f"{A}/Read me.txt") == "Hello from the zip", "one file comes out", names(A))
    tap("extract-here")
    check(until(lambda: "Trip" in names(A) and names(f"{A}/Trip") == ["Inner.zip", "Read me.txt", "Été à Québec"]),
          "the whole zip goes in a folder with its name, without macOS's notes", names(f"{A}/Trip"))
    tap("Undo")
    check(until(lambda: "Trip" not in names(A)), "Undo takes it away", names(A))

    start(A)
    hold("Old.zip"); more("extract-here")
    taken_out()
    check("Été.txt" in names(A), "accents from an old Windows zip", names(A))

    start(A)
    tap("Locked.zip")
    wait("Secret.txt")
    tap("extract-here")
    wait("“Locked.zip” has a password")
    sh("input text wrong")
    tap("unlock")
    wait("That isn’t the password.")
    shot("password-wrong")
    type_in("password", "kamiro")
    tap("unlock")
    taken_out()
    check(text(f"{A}/Secret.txt") == "secret", "a password: a wrong one says so, the right one opens it")

    start(A)
    hold("Broken.zip"); more("extract-here")
    wait("Some items weren’t extracted")
    shot("zip-broken")
    back()
    check(names(f"{A}/Broken") == ["Good.txt"], "a damaged file is named, the good one comes out", names(f"{A}/Broken"))

    start(A)
    tap("Trap.zip")
    wait("zip-outside")
    shot("zip-trap")
    tap("extract-here")
    time.sleep(1)
    check(items() == ["Fine.txt"] and "Outside.txt" not in names(MOVES) and "Trap" not in names(A), "nothing gets out of the folder", names(MOVES))

    adb("logcat", "-c")
    start(A)
    tap("Many.zip")
    wait("File 00000.txt")
    took = re.findall(r"read 10000 items in (\d+) ms", adb("logcat", "-d", "-s", "Kamiro"))
    check(took and int(took[0]) < 1500, f"10,000 files in a zip: read in {took[0] if took else '?'} ms")

    fresh()
    sh(f"echo été > '{A}/Sub/Été à Québec.txt'")
    for name, password in (("Plain", ""), ("Secret", "kamiro")):
        start(A)
        hold("Sub"); tap("one.txt"); more("compress")
        check(find("Archive.zip"), "several items: Archive.zip")
        type_in("zip-name", name)
        if password:
            type_in("password", password)
            shot("compress")
        # The keyboard covers the button on a small screen: the sheet scrolls.
        tap("zip-make")
        wait("2 items compressed")
        with tempfile.TemporaryDirectory() as mac:
            adb("pull", f"{A}/{name}.zip", f"{mac}/{name}.zip")
            run = lambda *command: subprocess.run(command, capture_output=True, text=True, cwd=mac)
            if password:
                check(run("7zz", "x", f"-p{password}", "-oout", f"{name}.zip").returncode == 0 and run("7zz", "t", "-pno", f"{name}.zip").returncode != 0,
                      "7-Zip opens the locked one, with its password only")
            else:
                check(run("ditto", "-xk", f"{name}.zip", "out").returncode == 0 and run("unzip", "-tq", f"{name}.zip").returncode == 0, "the Mac opens it")
            got = sorted(unicodedata.normalize("NFC", os.path.relpath(os.path.join(root, file), f"{mac}/out")) for root, _, files in os.walk(f"{mac}/out") for file in files)
            check(got == ["Sub/deep.txt", "Sub/Été à Québec.txt", "one.txt"], "with every name right", got)


def pins():
    """Pin a folder, reorder, unpin. Ends with the pins as they were."""
    fresh()
    start(f"{MOVES}/B")
    tap("more"); tap("pin-folder")
    wait("Pinned to Home")
    launch()
    wait("pin-B")
    shot("home-pinned")
    ok("Pin to Home puts the folder there")
    order = lambda: [node[3][1] for node in screen() if node[2] == "edit-pin"]
    tap("edit-pins")
    count = len(order())
    handles = [middle(node) for node in screen() if node[2] == "drag-pin"]
    (x, last), (_, first) = handles[-1], handles[0]
    steps = "".join(f"input motionevent MOVE {x} {last + (first - 20 - last) * n // 12}; " for n in range(1, 13))
    sh(f"input motionevent DOWN {x} {last}; {steps} input motionevent UP {x} {first - 20}")
    time.sleep(0.8)
    shot("home-edit")
    top = min(node[3][1] for node in screen() if node[2] == "edit-pin")
    check(abs(middle(wait("B"))[1] - top) < 160, "dragging moves it to the top")
    tap("edit-pins")
    launch()
    tiles = [node[2] for node in screen() if (node[2] or "").startswith("pin-")]
    check(tiles[0] == "pin-B", "and it stays there", tiles)
    sh(f"rm -r '{MOVES}/B'")
    launch()
    wait("Not there anymore")
    shot("home-gone")
    ok("a pinned folder that's gone says so")
    tap("edit-pins")
    tap("Unpin B")
    check(len(order()) == count - 1, "Unpin takes it off")
    tap("edit-pins")
    check(not find("pin-B"), "Home is as before")


def rename():
    """New names for several items at once, and Undo."""
    A = f"{MOVES}/A"
    fresh()
    start(A)
    hold("one.txt"); tap("three.txt"); tap("two.txt"); more("rename")
    wait("Rename 3 items")
    type_in("rule-name", "Trip")
    shot("rename-items")
    status = lambda: [node[0] for node in screen() if node[0]]
    check("3 names will change" in status(), "the page shows what changes before it does", status())
    tap("rename-all")
    wait("3 items renamed")
    check(names(A) == ["Sub", "Trip 1.txt", "Trip 2.txt", "Trip 3.txt"], "a new name numbers them", names(A))
    check(text(f"{A}/Trip 1.txt") == "one" and text(f"{A}/Trip 2.txt") == "three", "in the order of the list")
    tap("Undo")
    check(until(lambda: names(A) == ["Sub", "one.txt", "three.txt", "two.txt"]), "Undo brings every name back", names(A))
    sh(f"echo 4 > '{A}/Xne.txt'")
    wait("Xne.txt")
    hold("one.txt"); tap("two.txt"); more("rename")
    type_in("rule-find", "o"); type_in("rule-replace", "X")
    check("1 name can’t be used" in status(), "a taken name stops it", status())
    shot("rename-taken")


def sending():
    """Copy to and Move to, without the paste bar."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    fresh()
    start(B)
    sh(f"echo b > '{B}/b.txt'")
    wait("b.txt")
    hold("b.txt"); tap("copy"); tap("paste")
    wait("1 item copied")
    start(A)
    hold("one.txt"); tap("two.txt"); more("move-to")
    wait("Move 2 items to")
    shot("move-to")
    tap("B")
    wait("2 items moved")
    check("one.txt" in names(B) and "one.txt" not in names(A), "Move to: one tap on a folder used before", names(B))
    tap("Undo")
    check(until(lambda: "one.txt" in names(A)), "and Undo", names(A))
    hold("three.txt"); more("copy-to")
    wait("Copy 1 item to")
    row = middle(wait("B"))[1]
    arrow = min((node for node in screen() if node[2] == "look-in"), key=lambda node: abs(middle(node)[1] - row))
    x, y = middle(arrow)
    sh(f"input tap {x} {y}")
    wait("send-here")
    shot("sheet-folder")
    tap("sheet-new-folder"); tap("confirm-name")
    check(until(lambda: "New folder" in names(B)), "a new folder from the sheet", names(B))
    wait("New folder")
    back()
    check(find("sheet-folder") and find("sheet-folder")[0] == "B", "Back goes up in the sheet", find("sheet-folder"))
    tap("sheet-item"); tap("send-here")
    wait("1 item copied")
    check(names(f"{B}/New folder") == ["three.txt"] and "three.txt" in names(A), "Copy to: another folder, by browsing")


def usage():
    """What takes room, down into a folder, and a file to the trash from there."""
    A = f"{MOVES}/A"
    fresh()
    sh(f"head -c 3000000 /dev/urandom > '{A}/Sub/big.bin'; head -c 1000000 /dev/urandom > '{A}/small.bin'")
    launch()
    if not find("open-usage"):
        sh("input swipe 540 1700 540 900 300")
    tap("open-usage")
    wait("usage-total", 20)
    check(find("Apps and system"), "the phone's storage has a part for apps and Android")
    start(A)
    tap("more"); tap("usage-of")
    wait("usage-total", 20)
    shot("usage-folder")
    check(items()[:2] == ["Sub", "small.bin"], "the biggest first", items())
    tap("Sub")
    check(until(lambda: items() == ["big.bin", "deep.txt"]), "a folder opens a page of its own", items())
    hold("big.bin"); tap("trash")
    check(until(lambda: items() == ["deep.txt"]), "trashed from there, and measured again", items())
    back()
    check(until(lambda: items()[:1] == ["small.bin"]), "the page above knows it", items())
    back()
    tap("more"); tap("undo")
    check(until(lambda: "big.bin" in names(f"{A}/Sub")), "and Undo from the folder", names(f"{A}/Sub"))


def saving():
    """Share › Kamiro, and an app that asks for a file."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    fresh()
    # Other apps lend files through Android's index.
    sh(f"screencap -p '{A}/shared.png'; content call --uri content://media --method scan_file --arg '{A}/shared.png'")
    known = lambda: re.search(r"_id=(\d+)", sh("content query --uri content://media/external/images/media --projection _id --where \"_display_name='shared.png'\""))
    check(until(lambda: known() is not None), "a picture to share")
    uri = f"content://media/external/images/media/{known().group(1)}"
    # B is known as a destination.
    start(A)
    hold("one.txt"); more("copy-to")
    tap("other-folder")
    for name in ("Kamiro-seed", "Moves", "B"):
        for _ in range(6):
            if find(name):
                break
            sh("input swipe 540 1700 540 1100 300"); time.sleep(0.5)
        tap(name)
    tap("send-here")
    wait("1 item copied")
    sh(f"am force-stop {PKG}")
    sh(f"am start -W --grant-read-uri-permission -a android.intent.action.SEND -t image/png --eu android.intent.extra.STREAM {uri} -n {PKG}/io.github.matguitarist.kamiro.SaveActivity")
    wait("Save “shared.png” to")
    shot("save-here")
    tap("B")
    check(until(lambda: "shared.png" in names(B)), "Share › Kamiro saves under the file's real name", names(B))
    check(sh(f"cmp '{A}/shared.png' '{B}/shared.png' && echo same").strip() == "same", "every byte of it")
    check(until(lambda: "SaveActivity" not in in_front()), "and goes away")
    sh(f"am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT hello -n {PKG}/io.github.matguitarist.kamiro.SaveActivity")
    time.sleep(1)
    check("SaveActivity" not in in_front(), "text alone isn't a file: it says so and closes")

    pick = f"{PKG}/io.github.matguitarist.kamiro.PickActivity"
    sh(f"am start -W -a android.intent.action.GET_CONTENT -c android.intent.category.OPENABLE -t 'text/*' -n {pick}")
    wait("Choose a file")
    shot("pick-home")
    check(not find("settings") and not find("open-trash") and not find("edit-pins"), "choosing: only what helps to find a file")
    back()
    check(until(lambda: "PickActivity" not in in_front()), "Back gives up")


def keys():
    """A keyboard: select, cut, paste, undo, rename, trash."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    ctrl = lambda key: (sh(f"input keycombination KEYCODE_CTRL_LEFT KEYCODE_{key}"), time.sleep(0.8))
    fresh()
    start(A)
    ctrl("A")
    check(find("selected")[0].startswith("4 selected"), "Ctrl+A", find("selected"))
    ctrl("X")
    wait("4 items to move")
    ok("Ctrl+X")
    tap("Go to Moves"); tap("B")
    ctrl("V")
    check(until(lambda: names(B) == ["Sub", "one.txt", "three.txt", "two.txt"]), "Ctrl+V", names(B))
    ctrl("Z")
    check(until(lambda: names(B) == [] and len(names(A)) == 4), "Ctrl+Z", names(B))
    start(A)
    hold("one.txt")
    sh("input keyevent KEYCODE_F2")
    wait("confirm-name")
    ok("F2")
    back(); back()
    if not find("selected"):
        hold("one.txt")
    sh("input keyevent KEYCODE_FORWARD_DEL")
    check(until(lambda: "one.txt" not in names(A)), "Delete", names(A))
    start(A)
    # Arrows move the focus; Space selects, Enter opens.
    for _ in range(4):
        sh("input keyevent KEYCODE_DPAD_DOWN"); time.sleep(0.3)
    shot("keyboard-focus")
    sh("input keyevent KEYCODE_SPACE"); time.sleep(0.6)
    check(find("selected"), "arrows and Space select")


def settings():
    """Hidden files and the trash's days, from Settings."""
    A = f"{MOVES}/A"
    fresh()
    sh(f"touch '{A}/.hidden.txt'")
    start("", page="settings")
    tap("show-hidden"); time.sleep(0.5)
    start(A)
    check(".hidden.txt" in items(), "hidden files show", items())
    start("", page="settings")
    tap("show-hidden"); time.sleep(0.5)
    tap("trash-days"); tap("days-90"); time.sleep(0.5)
    check(find("90 days"), "the trash keeps things 90 days")
    start(A)
    hold("one.txt"); tap("trash"); time.sleep(0.8)
    start("", page="trash")
    shot("trash-90")
    check(any("90 days" in (node[0] or "") for node in screen()), "and its page says so", [n[0] for n in screen() if n[0]])
    start("", page="settings")
    tap("trash-days"); tap("days-30"); time.sleep(0.5)


def updates():
    """A newer Kamiro, from a pretend GitHub on this Mac. NEXT_APK, a test copy with a higher version, is really installed."""
    apk = os.environ.get("NEXT_APK")
    asked = []
    given = {"version": "99.0.0", "file": b"not an app", "sha256": "0" * 64}

    class GitHub(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            asked.append(self.path)
            body = given["file"]
            if self.path == "/latest":
                notes = "- **Tabs:** several folders at once.\n- Faster search.\n\n## Français\n\n- **Onglets :** plusieurs dossiers à la fois.\n\nSHA-256 of the APK: no one reads it here"
                asset = {"name": "Kamiro.apk", "browser_download_url": f"http://localhost:{PORT}/Kamiro.apk", "size": len(body), "digest": "sha256:" + given["sha256"]}
                body = json.dumps({"tag_name": "v" + given["version"], "name": "", "body": notes, "html_url": "", "assets": [asset]}).encode()
            self.send_response(200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            try:
                if self.path != "/latest" and given.get("slow"):
                    self.wfile.write(body[:4])
                    time.sleep(12)
                self.wfile.write(body)
            except OSError:
                pass  # stopped on the phone

        def log_message(self, *_):
            pass

    def home(feed=True, page="home"):
        sh(f"am force-stop {PKG}")
        sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER} --es page {page} --es night {NIGHT}" + (f" --es updates http://localhost:{PORT}/latest" if feed else ""))
        time.sleep(2)

    def to_updates():
        for _ in range(3):
            sh("input swipe 540 1700 540 500 300")
        time.sleep(0.8)

    PORT = 8199
    server = http.server.ThreadingHTTPServer(("localhost", PORT), GitHub)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
    try:
        home()
        wait("Kamiro 99.0.0 is available")
        check(asked == ["/latest"], "Home says there's a newer Kamiro", asked)
        shot("update-home")
        home(feed=False)
        check(find("Kamiro 99.0.0 is available") and asked == ["/latest"], "and still does the next time, without asking again", asked)
        tap("update")
        wait("Tabs: several folders at once.")
        check(not any("SHA-256" in (n[0] or "") or "Français" in (n[0] or "") for n in screen()), "what's new, in one language")
        shot("update-sheet")
        tap("update-get")
        wait("This download isn’t a genuine Kamiro update, so it was deleted.")
        ok("a download that isn't what GitHub says is refused")
        shot("update-refused")
        back()

        given["sha256"] = hashlib.sha256(given["file"]).hexdigest()
        home()
        tap("update"); tap("update-get")
        wait("This download isn’t a genuine Kamiro update, so it was deleted.")
        ok("and so is a file that isn't a Kamiro")
        back()

        given["slow"] = True
        tap("update")
        left, top, right, bottom = wait("update-get")[3]
        sh(f"input tap {(left + right) // 2} {(top + bottom) // 2}; sleep 1.5; input tap {right - 70} {(top + bottom) // 2}")
        check(until(lambda: find("update-get")) and not find("update-problem"), "Cancel stops the download")
        given["slow"] = False
        back()

        tap("update-later")
        check(gone_or("Kamiro 99.0.0 is available"), "Not now takes it off Home")
        home(feed=False)
        check(not find("Kamiro 99.0.0 is available"), "for good")
        home(feed=False, page="settings"); to_updates()
        check(find("Kamiro 99.0.0 is available"), "Settings still says it")
        shot("update-settings")

        tap("update-auto")
        before = len(asked)
        home()
        time.sleep(1)
        check(len(asked) == before, "turned off, it doesn't ask", asked)
        home(page="settings"); to_updates()
        tap("update-auto")

        given["version"] = "0.1.0"
        home()
        home(page="settings"); to_updates()
        tap("update-ask")
        wait("Kamiro is up to date.")
        ok("asked by hand, it says when there's nothing newer")
        server.shutdown(); server.server_close()
        tap("update-ask")
        wait("GitHub doesn’t answer. Check the connection, then try again.")
        ok("and when it can't ask")

        if apk:
            given.update(version="99.0.0", file=open(apk, "rb").read())
            given["sha256"] = hashlib.sha256(given["file"]).hexdigest()
            server = http.server.ThreadingHTTPServer(("localhost", PORT), GitHub)
            threading.Thread(target=server.serve_forever, daemon=True).start()
            sh(f"appops set {PKG} REQUEST_INSTALL_PACKAGES allow")
            home()
            tap("update"); tap("update-get")
            check(until(lambda: "packageinstaller" in in_front()), "a real one goes to Android's installer", in_front())
            time.sleep(1.5)
            shot("update-installer")
            tap("Update")
            if until(lambda: find("App scan recommended"), 8):
                # Play Protect doesn't know this copy. It isn't sent to Google.
                tap("More details"); time.sleep(1)
                _, _, _, bottom = next(n[3] for n in screen() if "Install without scanning" in (n[0] or ""))
                sh(f"input tap 540 {bottom - 26}")
            version = lambda: re.search(r"versionName=(\S+)", sh(f"dumpsys package {PKG}")).group(1)
            until(lambda: version() == "99.0.0", 40)
            check(version() == "99.0.0", "and is installed", version())
            home(feed=False)
            check(not find("Kamiro 99.0.0 is available"), "Home doesn't offer what's installed")
            print("     the test copy is 99.0.0 now: adb install -r -d puts the usual one back")
    finally:
        server.shutdown()
        sh(f"appops set {PKG} REQUEST_INSTALL_PACKAGES default")
        adb("reverse", "--remove", f"tcp:{PORT}")


def spoken():
    """What TalkBack relies on: each control has words, and a row can be opened and selected."""
    A = f"{MOVES}/A"

    def height(node):
        """Less than a finger: it's cut by the edge of the screen, and its words with it."""
        _, top, _, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
        return bottom - top

    def controls():
        sh("uiautomator dump /data/local/tmp/spoken.xml")
        xml = sh("cat /data/local/tmp/spoken.xml")
        tree = ET.fromstring(xml[xml.index("<?xml"):])
        return [node for node in tree.iter("node") if node.get("package") == PKG and node.get("clickable") == "true" and height(node) > 90]

    def mute(page):
        nodes = controls()
        silent = [
            (node.get("resource-id"), node.get("bounds")) for node in nodes
            if not any(part.get("text") or part.get("content-desc") for part in node.iter("node"))
        ]
        check(nodes and not silent, f"{page}: {len(nodes)} controls, all with words", silent)

    fresh()
    launch()
    mute("Home")
    sh("input swipe 540 1700 540 700 300"); time.sleep(0.8)
    mute("Home's end")
    start("", page="settings")
    mute("Settings")
    sh("input swipe 540 1700 540 700 300"); time.sleep(0.8)
    mute("Settings' end")
    start(A)
    mute("a folder")
    rows = [node for node in controls() if node.get("resource-id") == "item" and node.get("long-clickable") == "true"]
    check(len(rows) == 4, "each row says it can be held to select", len(rows))
    hold("one.txt")
    mute("a selection")
    tap("cut")
    mute("the paste bar")
    tap("paste")  # Where it already is: nothing moves, and nothing waits for the next part.
    start(A, page="disk-usage")
    wait("usage-total", 20)
    mute("Disk usage")


def drive():
    """An SD card that Android simulates: browse, copy both ways, its own trash, pulled out during a copy. Taken away at the end."""
    A = f"{MOVES}/A"

    def to_end():
        """The last rows, clear of the gesture bar: holding a finger on it opens Google."""
        for _ in range(3):
            sh("input swipe 540 1800 540 500 200"); time.sleep(0.6)

    fresh()
    try:
        sh("sm set-virtual-disk true")
        check(until(lambda: "disk:" in sh("sm list-disks"), 15), "Android made a disk")
        disk = sh("sm list-disks").split()[0]
        if "mounted" not in "".join(line for line in sh("sm list-volumes public").splitlines()):
            sh(f"sm partition {disk} public")
        check(until(lambda: " mounted " in sh("sm list-volumes public"), 30), "and mounted it", sh("sm list-volumes all"))
        volume, _, uuid = sh("sm list-volumes public").split()[:3]
        root = f"/storage/{uuid}"
        launch()
        sh("input swipe 540 1700 540 700 300"); time.sleep(0.8)
        wait("drive")
        shot("home-drive")
        ok("it's on Home, under Locations")
        tap("eject"); time.sleep(1.5)
        shot("eject")
        check("settings" in in_front().lower(), "Eject opens Android's page", in_front())
        launch()
        sh("input swipe 540 1700 540 700 300"); time.sleep(0.8)
        tap("drive")
        time.sleep(1)
        check(not find("Android doesn’t let Kamiro read this drive."), "and opens")
        start(A)
        hold("one.txt"); tap("Sub"); tap("copy")
        start(root)
        tap("paste")
        wait("2 items copied")
        check(sh(f"cat {root}/Sub/deep.txt").strip() == "deep", "copied to the drive", sh(f"ls -AR {root}"))
        shot("drive")
        try:
            sh(f"settings put system user_rotation 1; am force-stop {PKG}")
            sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER} --es page two-panes --es path '{A}' --es other '{root}' --es night {NIGHT} --es trash {TRASH}")
            time.sleep(2.5)
            wide, high = sorted(map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]), reverse=True)
            drag(middle(wait("three.txt")), (wide * 3 // 4, high // 4), 0.5)
            check(until(lambda: "three.txt" in names(root)) and "three.txt" in names(A), "from side to side, another storage gets a copy", names(root))
        finally:
            sh("settings put system user_rotation 0")
            time.sleep(1.5)
        start(root)
        to_end()
        hold("one.txt"); tap("trash")
        wait("1 item moved to the trash")
        check(".Kamiro-trash-test" in names(root) and "one.txt" not in names(root), "its trash is on the drive itself", names(root))
        tap("Undo")
        check(until(lambda: "one.txt" in names(root)), "Undo", names(root))
        start(root)
        # Android makes its own folders on a new card: Sub is below them.
        to_end()
        hold("Sub"); tap("cut")
        start(f"{MOVES}/B"); tap("paste")
        check(until(lambda: names(f"{MOVES}/B") == ["Sub"] and "Sub" not in names(root)), "moved back to the phone", names(root))
        # Pulled out during a move: big enough to still be going.
        sh(f"mkdir '{A}/Big'; for n in 1 2 3; do head -c 120000000 /dev/zero > '{A}/Big'$n.bin; done")
        start(A)
        hold("Big1.bin"); tap("Big2.bin"); tap("Big3.bin"); tap("cut")
        start(root)
        x, y = middle(wait("paste"))
        sh(f"input tap {x} {y}; sleep 0.4; sm unmount {volume}")
        time.sleep(3)
        shot("drive-pulled")
        left = [name for name in names(A) if name.endswith(".bin")]
        print("     still on the phone:", left)
        check(find("OK") or len(left) < 3, "pulled out: it says what wasn't moved", [n[0] for n in screen() if n[0]])
        if find("OK"):
            check(any("the drive was taken out" in n[0] for n in screen() if n[0]), "and why", [n[0] for n in screen() if n[0]])
            tap("OK"); time.sleep(0.6)
            shot("drive-gone")
        if not sh(f"pidof {PKG}").strip():
            # Android ends an app that has a file open on a drive it takes away. Opened again with the drive still out.
            print("     Android closed Kamiro")
            launch(); time.sleep(1.5)
            shot("drive-closed")
        sh(f"sm mount {volume}")
        until(lambda: " mounted " in sh("sm list-volumes public"), 20)
        time.sleep(2)
        until(lambda: not any("Kamiro-copy" in name for name in names(root)), 5)
        there = names(root)
        check(all(name in there or name in left for name in ("Big1.bin", "Big2.bin", "Big3.bin")), "nothing is lost", (left, there))
        check(not any("Kamiro-copy" in name for name in there), "and no unfinished copy stays", there)
    finally:
        sh("sm set-virtual-disk false")
        fresh()


def turned(way):
    sh(f"settings put system user_rotation {way}")
    time.sleep(2)


def sides():
    """The phone on its side: two folders, their histories, back, keys, paste, dragging, previews."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    ctrl = lambda key: (sh(f"input keycombination KEYCODE_CTRL_LEFT KEYCODE_{key}"), time.sleep(0.8))
    wide, high = sorted(map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]), reverse=True)

    def on(side, tag="item"):
        """What that side shows."""
        return [node for node in screen() if node[2] == tag and ((node[3][0] + node[3][2]) / 2 < wide / 2) == (side == "left")]

    def listed(side):
        return [node[1].split(",")[0] for node in on(side) if node[1]]

    def at(side, name):
        for _ in range(20):
            for node in on(side):
                if node[1].split(",")[0] == name:
                    return middle(node)
            time.sleep(0.2)
        fail(f"no {name} on the {side}: {listed(side)}")

    def press(side, name, still=False):
        x, y = at(side, name)
        sh(f"input swipe {x} {y} {x} {y} 800" if still else f"input tap {x} {y}")
        time.sleep(0.9)

    def both(left, right):
        sh(f"am force-stop {PKG}")
        sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER} --es page two-panes --es path '{left}' --es other '{right}' --es night {NIGHT} --es trash {TRASH}")
        time.sleep(2)
        raw = subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap"], capture_output=True).stdout
        if int.from_bytes(raw[0:4], "little") != wide:
            # Coming from the home screen, which is always upright, Android can keep it so.
            turned(0)
            turned(1)

    def carry(start, end):
        """Holds, drags, and says what's written by the finger before it lets go."""
        (x, y), (a, b) = start, end
        steps = "".join(f"input motionevent MOVE {x + (a - x) * n // 6} {y + (b - y) * n // 6}; " for n in range(1, 7))
        sh(f"input motionevent DOWN {x} {y}; sleep 0.8; {steps}")
        seen = screen()
        shot("carry")
        sh(f"input motionevent UP {a} {b}")
        time.sleep(0.6)
        inside = next((n[3] for n in seen if n[2] == "carry"), None)
        return next((n[0] for n in seen if inside and n[0] and n[3][0] >= inside[0] and n[3][1] >= inside[1] and n[3][2] <= inside[2] and n[3][3] <= inside[3]), None)

    auto, turn = sh("settings get system accelerometer_rotation").strip(), sh("settings get system user_rotation").strip()
    fresh()
    launch()
    if find("empty-waiting"):
        tap("empty-waiting")
    try:
        sh("settings put system accelerometer_rotation 0")
        turned(1)
        both(A, B)
        check(listed("left")[:2] == ["Sub", "one.txt"] and not listed("right"), "a folder on each side", (listed("left"), listed("right")))
        shot("two-panes")
        x, y = middle(on("right", "open-places")[0])
        sh(f"input tap {x} {y}"); time.sleep(1)
        seen = on("right", "place-storage")
        check(seen and not on("left", "place-storage") and listed("left")[:2] == ["Sub", "one.txt"], "☰ on the right opens there, and leaves the left alone")
        shot("two-panes-places")
        x, y = middle(seen[0])
        sh(f"input tap {x} {y}"); time.sleep(1)
        check(listed("right") and listed("left")[:2] == ["Sub", "one.txt"], "and goes there on the right only", listed("right"))
        back()
        check(until(lambda: not listed("right")) and listed("left")[:2] == ["Sub", "one.txt"], "Back returns the right side", listed("right"))
        press("left", "Sub")
        check(listed("left") == ["deep.txt"], "going in on the left", listed("left"))
        both(A, MOVES)
        press("right", "B"); press("left", "Sub")
        back()
        check("one.txt" in listed("left") and listed("right") == [], "Back is for the side last touched", (listed("left"), listed("right")))
        sh(f"input tap {wide * 3 // 4} {high * 3 // 4}"); time.sleep(0.4)
        back()
        check(listed("right")[:2] == ["A", "B"] and "one.txt" in listed("left"), "and the other keeps its own history", (listed("left"), listed("right")))
        turned(0)
        check("one.txt" in items() and "B" not in items(), "upright, only the left one", items())
        turned(1)
        check("one.txt" in listed("left") and listed("right")[:2] == ["A", "B"], "and both again on its side", (listed("left"), listed("right")))

        both(A, B)
        empty = (wide * 3 // 4, high * 3 // 4)
        says = carry(at("left", "one.txt"), empty)
        check(says == "Move 1 item to B", "dragging says where it goes", says)
        check(until(lambda: names(B) == ["one.txt"] and "one.txt" not in names(A)), "and moves it", names(B))
        tap("Undo")
        check(until(lambda: names(B) == [] and "one.txt" in names(A)), "Undo", names(B))
        both(A, MOVES)
        press("left", "one.txt", still=True); press("left", "three.txt")
        says = carry(at("left", "one.txt"), at("right", "B"))
        check(says == "Move 2 items to B", "the selection goes in the folder under the finger", says)
        check(until(lambda: names(B) == ["one.txt", "three.txt"]), "both moved", names(B))
        says = carry(at("left", "Sub"), at("right", "A"))
        check(says == "1 item" and "Sub" in names(A), "nothing to do where it already is", says)

        fresh()
        both(A, B)
        press("left", "one.txt", still=True)
        ctrl("C")
        wait("paste-left"); wait("paste-right")
        shot("paste-sides")
        tap("paste-right")
        check(until(lambda: names(B) == ["one.txt"] and "one.txt" in names(A)), "Paste on the right", names(B))
        press("right", "one.txt", still=True)
        sh("input keyevent KEYCODE_FORWARD_DEL")
        check(until(lambda: names(B) == [] and "one.txt" in names(A)), "the Delete key is for the side in use", (names(A), names(B)))

        press("left", "one.txt", still=True); more("copy-to")
        wait("Copy 1 item to"); tap("look-in"); wait("send-here")
        back()
        check(find("Copy 1 item to") and not find("send-here"), "Back goes up in a sheet")
        back()
        check(gone_or("Copy 1 item to") and find("selected"), "then closes it, and only it", find("selected"))

        both(f"{SEED}/Media", B)
        press("left", "Clip wide.mp4")
        time.sleep(1)
        shot("preview-wide")
        check(not find("address"), "a preview covers both sides", [n[2] for n in screen()])
        back()
        check(on("left") and find("address"), "and gives them back")
        # The list has moved to show the file just seen: any document in view will do.
        press("left", next(name for name in listed("left") if name in ("Book.pdf", "Latin.txt", "Notes.md")))
        time.sleep(1)
        shot("read-wide")
        check(not on("right", "address"), "a document takes the whole screen")
        back()
        check(on("right", "address"), "Back shows both again")

        launch()
        shot("home-wide")
        sh(f"input swipe {wide // 2} {high * 3 // 4} {wide // 2} {high // 5} 300"); time.sleep(0.8)
        sh(f"input swipe {wide // 2} {high * 3 // 4} {wide // 2} {high // 5} 300"); time.sleep(0.8)
        tap("storage")
        check(on("right", "search"), "from Home, the right side starts on a Home of its own")
        shot("home-right")
    finally:
        sh(f"settings put system user_rotation {turn}; settings put system accelerometer_rotation {auto}")
        fresh()


def share():
    """Android's share sheet opens; nothing is sent."""
    start(SEED)
    hold("App.apk"); tap("Backup.zip"); tap("share")
    time.sleep(2)
    check(PKG not in in_front(), f"several files open Android's share sheet: {in_front().split(' u0 ')[-1].strip(' }')}")
    shot("share")
    back()
    hold("Empty")
    check(find("A folder can’t be shared as it is."), "a folder can't be shared as it is")


def tour():
    """Pictures of the new screens, found by tags and file names only: for any language (LANG_TAG, NIGHT, SHOTS)."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    fresh()
    sh(f"screencap -p '{A}/picture.png'; cp '{A}/picture.png' '{B}/picture.png'; echo b > '{B}/one.txt'")
    start(A)
    hold("one.txt"); tap("picture.png")
    shot("select")
    tap("cut")
    shot("cut-dimmed")
    back(); back()
    start(B)
    tap("paste")
    wait("keep-both")
    shot("conflict")
    tap("keep-both"); wait("keep-both"); tap("skip")
    time.sleep(1)
    shot("said")
    tap("more")
    shot("undo-menu")
    back()
    tap("new")
    shot("new-menu")
    tap("new-folder")
    shot("new-folder")
    sh("input text one.txt")
    time.sleep(1)
    shot("name-taken")
    start(A)
    hold("three.txt"); tap("two.txt"); tap("trash")
    shot("trash-snackbar")
    back(); time.sleep(0.5)
    shot("home")
    to_trash()
    tap("two.txt")
    shot("trash")
    tap("delete-now")
    shot("delete-ask")
    tap("cancel")
    sh(f"am force-stop {PKG}; rm -rf '{MOVES}' '{TRASH}'")


def write(what):
    sh(f"input text '{what.replace(' ', '%s')}'")
    time.sleep(1.2)


def search():
    """The whole phone and one folder, by name and by filter. Moves and renames only in Kamiro-seed/Moves."""
    fresh()
    sh(f"mkdir -p '{MOVES}/.quiet' '{MOVES}/Media'; touch '{MOVES}/Media/.nomedia'")
    sh(f"echo a > '{MOVES}/Été zanzibar 2026.txt'; echo b > '{MOVES}/.quiet/zanzibar hidden.txt'; echo c > '{MOVES}/Media/zanzibar silent.jpg'")
    sh(f"dd if=/dev/zero of='{MOVES}/zanzibar big.mp4' bs=1048576 count=12 2>/dev/null")
    start(SEED, "home")
    tap("search")
    write("zanzibar")
    wait("zanzibar hidden.txt")
    found = items()
    check(sorted(found) == sorted(["Été zanzibar 2026.txt", "zanzibar hidden.txt", "zanzibar silent.jpg", "zanzibar big.mp4"]),
          "finds what Android's index leaves out: hidden, .nomedia and not yet known", found)
    write(" ete")
    check(items() == ["Été zanzibar 2026.txt"], "every word counts, accents don't", items())
    tap("clear-text")
    wait("Type part of a name, or choose a kind.")
    write("zanzibar")
    tap("filter-size"); tap("filter-size-TenMega")
    check(items() == ["zanzibar big.mp4"], "a size narrows it", items())
    tap("kind-Images")
    wait("No item matches.")
    tap("clear-filters")
    check(len(items()) == 4, "Clear filters keeps the words", items())
    sh("input keyevent KEYCODE_ESCAPE")

    hold("zanzibar silent.jpg"); tap("selection-more"); tap("show-in-folder")
    wait("Media")
    check(items() == ["zanzibar silent.jpg"], "Show in folder opens its folder", items())
    back()
    check(len(items()) == 4, "and Back comes back to the results", items())

    hold("zanzibar big.mp4"); tap("trash")
    time.sleep(1)
    check("zanzibar big.mp4" not in items(), "what's put in the trash leaves the results", items())
    tap("Undo")
    time.sleep(1)
    check("zanzibar big.mp4" in items(), "and Undo brings it back", items())
    hold("zanzibar hidden.txt"); tap("selection-more"); tap("rename")
    sh("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input keyevent KEYCODE_DEL")
    write("zanzibar renamed.txt")
    sh("input keyevent KEYCODE_ENTER")
    wait("zanzibar renamed.txt")
    check(names(f"{MOVES}/.quiet") == ["zanzibar renamed.txt"], "a result can be renamed where it is", names(f"{MOVES}/.quiet"))

    start(MOVES)
    tap("filter")
    write("ete")
    check(items() == ["Été zanzibar 2026.txt"], "the filter narrows this folder", items())
    tap("clear-text"); write("silent")
    wait("No item here matches.")
    tap("filter-everywhere")
    wait("zanzibar silent.jpg")
    ok("one tap takes the same words to the whole phone")
    back()
    wait("No item here matches.")
    back()
    if find("search-field"):
        back()
    check(find("search-field") is None and "Media" in items(), "Back closes the filter, and the folder is whole again", items())

    start(SEED, "home")
    tap("open-Videos")
    found = items()
    check("zanzibar big.mp4" in found and all(n.rsplit(".", 1)[-1] in ("mp4", "mkv", "webm", "mov", "avi") for n in found), "Videos shows videos only", found)
    back()
    sh(f"content call --uri content://media --method scan_file --arg '{MOVES}/zanzibar big.mp4'")
    wait("zanzibar big.mp4, MP4")
    ok("a file that just arrived shows on Home by itself")
    tap("see-all")
    wait("Today")
    ok("See all lists them by day")

    start(f"{SEED}/10k")
    time.sleep(2)
    tap("filter")
    sh(f"dumpsys gfxinfo {PKG} reset")
    for letter in "99.txt":
        sh(f"input text {letter}")
    time.sleep(1)
    check(items()[0] == "File 99.txt", "10,000 files filter as you type", items())
    frames = sh(f"dumpsys gfxinfo {PKG}")
    print("     typing: " + "; ".join(re.findall(r"(?:Total frames rendered|Janky frames|90th percentile|99th percentile): .*", frames)[:4]))
    sh(f"am force-stop {PKG}; rm -rf '{MOVES}' '{TRASH}'")


def color(x, y):
    """The color at a point of the screen."""
    raw = subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap"], capture_output=True).stdout
    width, height = int.from_bytes(raw[0:4], "little"), int.from_bytes(raw[4:8], "little")
    at = len(raw) - width * height * 4 + (y * width + x) * 4
    return tuple(raw[at:at + 3])


def middle_band():
    """The middle of the screen, to see whether something moves there."""
    raw = subprocess.run(["adb", "-s", SERIAL, "exec-out", "screencap"], capture_output=True).stdout
    return raw[len(raw) * 2 // 5:len(raw) * 3 // 5]


def is_red(point):
    r, g, b = color(*point)
    return r > 180 and g < 90 and b < 90


def size():
    return tuple(map(int, re.findall(r"\d+", sh("wm size").splitlines()[-1])))


def corner(wide, high):
    """Just inside the top left of a picture shown whole: the samples have a red mark there."""
    width, height = size()
    scale = min(width / wide, height / high)
    return int((width - wide * scale) / 2) + 20, int((height - high * scale) / 2) + 20


def twice(point):
    """Two quick taps: one after the other, the second can come too late."""
    x, y = point
    sh(f"(sleep 0.12; input tap {x} {y}) & input tap {x} {y}; wait")


def pinch(point, start, end):
    """Two fingers around a point, from one distance to another (the debug build's Pinch)."""
    apk = sh(f"pm path --user 0 {PKG}").strip().split(":", 1)[1]
    said = sh(f"CLASSPATH={apk} app_process / io.github.matguitarist.kamiro.Pinch {point[0]} {point[1]} {start} {end} 2>&1")
    if said.strip():
        fail(f"can't pinch: {said[:300]}")
    time.sleep(1)


def next_page():
    width, height = size()
    sh(f"input swipe {width * 4 // 5} {height // 2} {width // 6} {height // 2} 200")
    time.sleep(1.2)


def name_shown():
    node = find("preview-name")
    return node and node[0]


def preview():
    """Icons, views, pictures, videos, PDFs, texts and properties. Needs tools/seed-media.sh once."""
    fresh()
    shots = f"{MOVES}/Shots"
    sh(f"mkdir '{shots}'; cd '{SEED}/Media'; cp 'Photo wide.jpg' '{shots}/1.jpg'; cp 'Photo tall.jpg' '{shots}/2.jpg'; cp 'Photo tall.heic' '{shots}/3.heic'; cp Moving.gif '{shots}/4.gif'; cp Huge.jpg '{shots}/5.jpg'; cp Broken.jpg '{shots}/6.jpg'; cp 'Clip wide.mp4' '{shots}/7.mp4'")
    width, height = size()
    middle_of = (width // 2, height // 2)

    start(shots)
    rows = [node for node in screen() if node[2] == "item"]
    tap("sort"); tap("shown-Icons"); back()
    cells = [node for node in screen() if node[2] == "item"]
    check(len(cells) == 7 and cells[1][3][1] == cells[0][3][1] and rows[1][3][1] > rows[0][3][1], "a folder switches to icons, side by side")
    before = cells[0][3][2] - cells[0][3][0]
    tap("sort")
    a, b, c, d = wait("icon-size")[3]
    sh(f"input tap {c - 30} {(b + d) // 2}")
    time.sleep(0.5)
    back()
    after = next(node for node in screen() if node[2] == "item")[3]
    check(after[2] - after[0] > before * 1.7, "and they get bigger", f"{before} then {after[2] - after[0]}")
    start(f"{MOVES}/A")
    cells = [node for node in screen() if node[2] == "item"]
    check(cells[1][3][1] > cells[0][3][1], "another folder is still a list")
    start(MOVES)
    hold("Shots"); tap("selection-more"); tap("rename")
    sh("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input keyevent KEYCODE_DEL")
    write("Pics")
    sh("input keyevent KEYCODE_ENTER")
    wait("Pics")
    shots = f"{MOVES}/Pics"
    tap("Pics")
    cells = [node for node in screen() if node[2] == "item"]
    check(cells[1][3][1] == cells[0][3][1], "a renamed folder keeps its icons")

    tap("1.jpg")
    wait("preview-name")
    check(name_shown() == "1.jpg" and is_red(corner(4000, 3000)), "a tap shows the picture whole, the right way up", color(*corner(4000, 3000)))
    next_page()
    check(name_shown() == "2.jpg" and is_red(corner(3000, 4000)), "a swipe shows the next, turned as the camera was held", name_shown())
    next_page()
    check(name_shown() == "3.heic" and is_red(corner(3000, 4000)), "HEIC shows, the right way up", name_shown())
    twice(middle_of)
    time.sleep(1.5)
    check(not is_red(corner(3000, 4000)), "two taps come closer")
    for _ in range(3):
        sh(f"input swipe {width // 4} {height // 3} {width * 9 // 10} {height * 9 // 10} 300")
        time.sleep(0.5)
    time.sleep(1)
    check(is_red((30, 30 + max(0, int((height - 4000 * width / 3000 * 2.5) / 2)))), "a finger moves around in it, to its corner")
    shot("zoomed-heic")
    twice(middle_of)
    time.sleep(1.5)
    next_page()
    one = middle_band()
    time.sleep(0.7)
    check(one != middle_band() and name_shown() == "4.gif", "a GIF moves", name_shown())
    next_page()
    time.sleep(1.5)
    check(name_shown() == "5.jpg" and is_red(corner(4000, 3000)), "192 megapixels show", name_shown())
    twice(middle_of)
    time.sleep(2.5)
    shot("zoomed-huge")
    print("     memory with it zoomed in: " + re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {PKG}")).group(1) + " kB")
    twice(middle_of)
    time.sleep(1.5)
    next_page()
    wait("This picture can’t be shown here.")
    ok("a broken file says so")
    next_page()
    check(name_shown() == "7.mp4" and find("play-big"), "a video that's swiped to waits for its button", name_shown())
    button = middle(find("play"))
    tap("play-big")
    time.sleep(4)
    one = middle_band()
    check(find("preview-name") is None and one != middle_band(), "and then plays, and its bars leave")
    # Reading the screen takes two seconds while a video moves: the button is where it was.
    sh(f"input tap {middle_of[0]} {height // 5}; sleep 0.5; input tap {button[0]} {button[1]}")
    time.sleep(0.6)
    where = wait("position")[0]
    time.sleep(1.2)
    check(where != "0:00" and wait("position")[0] == where, f"it pauses, at {where}")
    a, b, c, d = wait("seek")[3]
    sh(f"input tap {a + (c - a) * 3 // 4} {(b + d) // 2}")
    time.sleep(1)
    check(wait("position")[0] in ("0:14", "0:15", "0:16"), "and goes where it's told", wait("position")[0])

    tap("preview-properties")
    wait("1280 × 720")
    ok("Properties says a video's size")
    back()
    check(name_shown() == "7.mp4", "and leaves the preview open")
    back()
    time.sleep(0.5)
    check(find("preview") is None and "1.jpg" in items(), "Back closes the preview", items())

    tap("2.jpg")
    wait("preview-name")
    tap("preview-trash")
    time.sleep(1.2)
    check(name_shown() == "3.heic" and "2.jpg" not in names(shots), "Trash shows the next one", name_shown())
    tap("Undo")
    time.sleep(1.5)
    check("2.jpg" in names(shots), "and can be undone", names(shots))
    sh(f"input swipe {middle_of[0]} {middle_of[1]} {middle_of[0]} {height * 9 // 10} 250")
    time.sleep(1.2)
    check(find("preview") is None and "2.jpg" in items(), "a finger down puts it back in its place", items())
    tap("1.jpg")
    wait("preview-name")
    auto, turn = sh("settings get system accelerometer_rotation").strip(), sh("settings get system user_rotation").strip()
    try:
        sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
        time.sleep(2.5)
        check(name_shown() == "1.jpg", "turning the phone keeps the preview", name_shown())
    finally:
        sh(f"settings put system user_rotation {turn}; settings put system accelerometer_rotation {auto}")
        time.sleep(2)
    tap("preview-share")
    time.sleep(1.5)
    check(PKG not in in_front(), "Share opens Android's sheet")

    start(f"{SEED}/Media")
    began = time.time()
    tap("Book.pdf")
    wait("1 of 300")
    ok(f"a PDF opens on its first page, {time.time() - began:.1f} s with the taps and the reading of the screen")
    sh(f"dumpsys gfxinfo {PKG} reset")
    for _ in range(10):
        sh(f"input swipe {width // 2} {height * 4 // 5} {width // 2} {height // 5} 100")
    frames = sh(f"dumpsys gfxinfo {PKG}")
    print("     PDF: " + "; ".join(re.findall(r"(?:Total frames rendered|Janky frames|90th percentile|99th percentile): .*", frames)[:4]))
    page = next((text for text, *_ in screen() if text and text.endswith(" of 300")), None)
    check(page and int(page.split()[0]) > 10, f"and goes on: {page}")
    back()
    tap("Locked.pdf")
    wait("This PDF has a password. Open it in another app.")
    ok("one with a password says so")
    back()
    tap("Latin.txt")
    wait("Été à Québec, en Latin-1")
    back()
    sh(f"input swipe {width // 2} {height * 4 // 5} {width // 2} {height // 5} 300")
    time.sleep(1)
    tap("Wide.txt")
    wait("Été à Québec, en UTF-16")
    ok("Latin-1 and UTF-16 read right")
    back()
    tap("Song with cover.mp3")
    time.sleep(1.5)
    check(PKG not in in_front(), "a song opens in another app")

    start(f"{SEED}/Media")
    hold("Kamiro.apk"); tap("selection-more"); tap("properties-of")
    wait("io.github.matguitarist.kamiro.test")
    ok("Properties says an app's package")
    sh(f"input swipe {width // 2} {height * 4 // 5} {width // 2} {height // 3} 300")
    tap("sha256")
    time.sleep(2)
    sums = [text for text, *_ in screen() if text and re.fullmatch("[0-9a-f]{64}", text)]
    check(sums == [sh(f"sha256sum '{SEED}/Media/Kamiro.apk'").split()[0]], "SHA-256 is right, once asked", sums)
    start(f"{SEED}/Media")
    hold("Book.pdf"); tap("Latin.txt"); tap("selection-more"); tap("properties-of")
    wait("2 files, 0 folders")
    ok("several items have a total")

    sh(f"mkdir '{MOVES}/Big' '{MOVES}/Small'; cp '{SEED}/Media/Huge.jpg' '{MOVES}/Big/'; cp '{SEED}/Media/Latin.txt' '{MOVES}/Small/'")
    start(MOVES)
    tap("sort"); tap("Size"); back()
    time.sleep(1)
    order = items()
    check(order.index("Big") < order.index("Small"), "folders sort by what they weigh", order)
    big = find("Big")
    check("MB" in (big[1] or ""), "and say it", big[1])
    tap("sort"); tap("view-forget"); back()
    sh(f"am force-stop {PKG}; rm -rf '{MOVES}' '{TRASH}'")


def pinching():
    """Two fingers on icons, a picture and a PDF. Needs tools/seed-media.sh once."""
    width, height = size()
    middle_of = (width // 2, height // 2)

    def across():
        cells = [node[3] for node in screen() if node[2] == "item"]
        return sum(1 for cell in cells if cell[1] == cells[0][1])

    start(f"{SEED}/Media", "icons")
    # The folder remembers the size of the last run: start from the smallest.
    for _ in range(3):
        pinch(middle_of, 330, 240)
    before = across()
    pinch(middle_of, 240, 330)
    check(across() == before - 1, "two fingers apart make icons bigger, one step at a time", f"{before} then {across()}")
    pinch(middle_of, 330, 240)
    check(across() == before, "and closer make them smaller", across())
    check(find("Media") and not find("preview") and not find("selected"), "without opening or choosing anything")
    start(f"{SEED}/Media", "preview-picture")
    wait("preview-name")
    pinch(middle_of, 200, 800)
    shot("pinched-picture")
    check(not is_red(corner(4000, 3000)) and not find("preview-name"), "they zoom in a picture")
    pinch(middle_of, 900, 150)
    check(is_red(corner(4000, 3000)) and find("preview-name"), "and back out")
    start(f"{SEED}/Media", "preview-pdf")
    wait("reading")
    shot("pdf-1")
    pinch((width // 2, height * 3 // 10), 200, 500)  # where the text is
    time.sleep(1)
    shot("pdf-2")
    one = middle_band()
    sh(f"input swipe {width * 4 // 5} {height // 2} {width // 5} {height // 2} 300")
    time.sleep(1)
    check(one != middle_band(), "a PDF zoomed in moves sideways")
    shot("pdf-3")
    pinch(middle_of, 900, 150)
    time.sleep(1)
    shot("pdf-4")
    sh(f"am force-stop {PKG}")


def big():
    """A 5 GB copy with the screen off, one that's stopped, and one that's killed. Needs 11 GB free; takes it all away after."""
    A, B = f"{MOVES}/A", f"{MOVES}/B"
    fresh()
    try:
        print("     making 5 GB…", flush=True)
        sh(f"dd if=/dev/zero of='{A}/big.bin' bs=4194304 count=1250 2>/dev/null")
        size = sh(f"stat -c %s '{A}/big.bin'").strip()

        def paste():
            start(A)
            hold("big.bin"); tap("copy")
            tap("Go to Moves"); tap("B")
            x, y = middle(wait("paste"))
            sh(f"input tap {x} {y}")

        paste()
        time.sleep(1.2)
        shot("transfer")
        check(any(name.startswith(".Kamiro-copy-") for name in names(B)) and "big.bin" not in names(B), "it's under a hidden name until it's whole", names(B))
        began = time.time()
        sh("input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP")
        time.sleep(2)
        service = "TransferService" in sh(f"dumpsys activity services {PKG}")
        done = until(lambda: names(B) == ["big.bin"], 240)
        sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        check(done and sh(f"stat -c %s '{B}/big.bin'").strip() == size, f"5 GB copied with the screen off in {time.time() - began:.0f} s", names(B))
        check(service, "Android was told, with a notification")
        sh(f"rm '{B}/big.bin'")

        paste()
        time.sleep(1.5)
        # The screen can't be read while the bar moves: Stop is at the end of the card.
        wide, high = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
        sh(f"input tap {int(wide * 0.88)} {int(high * 0.919)}")
        check(until(lambda: names(B) == []) and sh(f"stat -c %s '{A}/big.bin'").strip() == size, "Stop leaves the original and no half file", names(B))

        paste()
        # +, New folder, Enter, by their places: the screen can't be read now.
        sh(f"input tap {int(wide * 0.697)} {int(high * 0.082)}; sleep 0.7; input tap {int(wide * 0.8)} {int(high * 0.145)}; sleep 1; input keyevent KEYCODE_ENTER")
        check(until(lambda: "New folder" in names(B)) and len(names(B)) == 2, "a folder can be made during a copy", names(B))
        sh(f"rmdir '{B}/New folder'")
        sh(f"am force-stop {PKG}")
        check(len(names(B)) == 1 and names(B)[0].startswith(".Kamiro-copy-"), "killed in the middle, only the hidden copy is there", names(B))
        start(B)
        wait("The last transfer didn’t finish")
        shot("interrupted")
        check(find("big.bin") and names(B) == [], "the next start says so, and cleaned it up", names(B))
        tap("ok")
        check(sh(f"stat -c %s '{A}/big.bin'").strip() == size, "the original never moved")
    finally:
        sh(f"rm -rf '{MOVES}'")


FAR = "smb://127.0.0.1:1445"


def on_server(command):
    return subprocess.run(["docker", "exec", "kamiro-smb", "sh", "-c", command], capture_output=True, text=True).stdout


def line(on):
    """The phone's way to the test server."""
    adb(*(["reverse", "tcp:1445", "tcp:1445"] if on else ["reverse", "--remove", "tcp:1445"]))


def server():
    """A server, from the page that adds it. Needs tools/test-server.sh start <folder with Media in it>."""
    if "smbd" not in on_server("ps"):
        sys.exit("FAIL start tools/test-server.sh first")
    on_server("rm -rf /srv/media/Work; mkdir -p /srv/media/Work/Sub; echo one > /srv/media/Work/one.txt; echo two > /srv/media/Work/two.txt; echo deep > /srv/media/Work/Sub/deep.txt")
    fresh()
    line(True)
    sh(f"pm grant {PKG} android.permission.ACCESS_LOCAL_NETWORK")
    sh(f"run-as {PKG} rm -f shared_prefs/servers-known.xml")
    try:
        start(SEED, "server-add")
        shot("server-add")
        type_in("server-address", "127.0.0.1:1445")
        type_in("server-user", "tester")
        type_in("password", "wrong-1")
        back()
        tap("server-connect")
        wait("The server didn’t accept this user name and password.", 8)
        ok("a wrong password says so")
        shot("server-wrong")
        type_in("password", "secret-1")
        back()
        tap("server-connect")
        wait("Media", 8)
        check({"Media", "Backup", "Public"} <= set(items()), "the right one opens the server's shares", items())
        shot("server-shares")
        kept = sh(f"run-as {PKG} cat shared_prefs/servers-known.xml") + sh(f"run-as {PKG} find . -type f -exec grep -l secret-1 {{}} +")
        check("127.0.0.1" in kept and "secret-1" not in kept, "the password isn't anywhere in clear", kept)
        tap("Media"); tap("Work")
        check(items() == ["Sub", "one.txt", "two.txt"], "a folder there is a list like the others", items())
        shot("server-folder")

        # From the server to the phone, and back.
        hold("one.txt"); tap("two.txt"); tap("copy")
        start(f"{MOVES}/B")
        tap("paste")
        check(until(lambda: names(f"{MOVES}/B") == ["one.txt", "two.txt"], 10), "copied to the phone", names(f"{MOVES}/B"))
        check(text(f"{MOVES}/B/two.txt") == "two", "with what's in them")
        start(f"{MOVES}/A")
        hold("three.txt"); tap("cut")
        start(f"{FAR}/Media/Work")
        tap("paste")
        check(until(lambda: "three.txt" in on_server("ls /srv/media/Work"), 10), "moved to the server")
        check(until(lambda: "three.txt" not in names(f"{MOVES}/A")), "and gone from the phone")
        wait("three.txt")
        ok("the list shows it without asking")
        tap("Undo")
        check(until(lambda: "three.txt" in names(f"{MOVES}/A") and "three.txt" not in on_server("ls /srv/media/Work"), 10), "Undo brings it back")

        # Delete is for good, and asks.
        hold("two.txt"); tap("trash")
        wait("A server has no trash. This can’t be undone.")
        shot("server-delete")
        tap("cancel")
        check("two.txt" in on_server("ls /srv/media/Work"), "Cancel keeps it")
        tap("trash"); tap("delete")
        check(until(lambda: "two.txt" not in on_server("ls /srv/media/Work")), "Delete there is for good")

        # Another app reads it as it goes, and only what it was handed.
        on_server("rm -rf /srv/media/Work/*; echo 'from the server' > /srv/media/Work/one.txt")
        start(f"{FAR}/Media/Work")
        hold("one.txt"); tap("share")
        time.sleep(2)
        check(PKG not in in_front(), "a server's file can be shared")
        shot("server-share")
        back(); back()

        # Out of reach.
        line(False)
        began = time.time()
        start(f"{FAR}/Media")
        wait("The server doesn’t answer. It may be off, or on another network.", 6)
        ok(f"without the server, the folder says so ({time.time() - began:.1f} s with the start)")
        shot("server-away")
        line(True)
        tap("try-again")
        wait("Work", 6)
        ok("Try again brings it back")
        line(False)
        launch()
        sh("input swipe 540 1900 540 300 200")
        check(until(lambda: find("Can’t be reached"), 6), "Home says it can't be reached")
        shot("server-home-away")
        line(True)
        launch()
        sh("input swipe 540 1900 540 300 200")
        check(until(lambda: find("127.0.0.1:1445"), 6), "and shows its address when it can")
        shot("server-home")
        tap("server-more"); tap("edit-server")
        wait("Edit server")
        shot("server-edit")
        type_in("server-name", "Tower")
        back()
        tap("server-connect")
        wait("Tower", 8)
        ok("a new name, without typing the password again")
        tap("Tower")
        wait("Media", 8)
        back()
        tap("server-more"); tap("remove-server")
        wait("Remove “Tower” from Kamiro?")
        shot("server-remove")
        tap("remove")
        check(until(lambda: not find("server")), "removed from Home")
        check("127.0.0.1" not in sh(f"run-as {PKG} cat shared_prefs/servers-known.xml"), "and forgotten")
    finally:
        line(True)
        on_server("rm -rf /srv/media/Work")
        sh(f"rm -rf '{MOVES}' '{TRASH}'")


def add_server():
    """The test server, as if it had been added by hand before."""
    start(SEED, "server-add")
    type_in("server-address", "127.0.0.1:1445"); type_in("server-user", "tester"); type_in("password", "secret-1")
    back()
    tap("server-connect")
    wait("Media", 8)


def returns():
    """A long folder comes back to the very same place, as rows and with large text."""
    long = f"{MOVES}/Long"
    fresh()
    sh(f"mkdir '{long}'; cd '{long}'; for n in $(seq 10 69); do mkdir Folder$n; done")
    seen = lambda: [(spoken.split(",")[0], box) for _, spoken, tag, box in screen() if tag == "item" and spoken]
    try:
        for scale in ("1.0", "1.3"):
            sh(f"settings put system font_scale {scale}"); time.sleep(1)
            for where, swipes in (("in the middle", 2), ("at the end", 9)):
                start(long)
                for _ in range(swipes):
                    sh("input swipe 540 1800 540 700 300"); time.sleep(0.7)
                time.sleep(0.8)
                before = seen()
                x, y = [(b[0] + b[2]) // 2 for _, b in before][3], [(b[1] + b[3]) // 2 for _, b in before][3]
                sh(f"input tap {x} {y}"); time.sleep(1)
                check(not items(), f"text {scale}, {where}: into {before[3][0]}", items())
                back()
                check(until(lambda: seen() == before), "and back to the same rows, at the same place", (before[:2], seen()[:2]))
    finally:
        sh("settings put system font_scale 1.0")
        fresh()


def places():
    """The panel of places, from any folder."""
    B = f"{MOVES}/B"
    fresh()
    start(B)
    check(find("place-home") is None, "closed, the panel isn't there for anyone")
    tap("open-places")
    wait("place-home")
    shot("places")
    seen = screen()
    check(all(find(tag, seen) for tag in ("place-pin", "place-storage", "place-trash")), "☰ shows Home, the pinned folders, the storage and the trash")
    back()
    check(gone_or("place-home") and find("Go to Moves"), "Back closes it, still in the folder")
    tap("open-places")
    wide, high = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1])
    sh(f"input tap {wide - 40} {high // 2}"); time.sleep(0.8)
    check(gone_or("place-home"), "so does a tap beside it")
    start(f"{MOVES}/A")
    hold("one.txt"); tap("copy")
    wait("paste-bar")
    tap("open-places")
    check(gone_or("paste-bar"), "what waits to be pasted makes way")
    tap("place-storage")
    check(until(lambda: find("Kamiro-seed") or "Android" in items()), "one tap to the storage", items())
    wait("paste-bar")
    ok("what was copied still waits")
    tap("open-places")
    tap("place-storage")
    check(gone_or("place-home"), "the place it's in only closes the panel")
    back()
    check(until(lambda: "one.txt" in items()), "Back returns to the folder it came from", items())
    tap("open-places"); tap("place-home")
    wait("search")
    ok("Home")
    back()
    check(until(lambda: "one.txt" in items()), "and back from Home too", items())
    tap("open-places"); tap("place-trash")
    time.sleep(0.5)
    check(find("open-places") is None and not items(), "the trash")
    back()
    wait("open-places")
    start(f"{MOVES}/A")
    if find("empty-waiting"):
        tap("empty-waiting")


def far_tour():
    """Pictures of the server's screens, in any language (LANG_TAG, NIGHT, SHOTS)."""
    on_server("rm -rf /srv/media/Work; mkdir -p /srv/media/Work; echo one > /srv/media/Work/one.txt")
    fresh()
    line(True)
    sh(f"run-as {PKG} rm -f shared_prefs/servers-known.xml")
    try:
        start(SEED, "server-add")
        shot("server-add")
        type_in("server-address", "127.0.0.1:1445"); type_in("server-user", "tester"); type_in("password", "wrong-1")
        back(); tap("server-connect")
        time.sleep(3)
        shot("server-wrong")
        type_in("password", "secret-1")
        back(); tap("server-connect")
        wait("Media", 8); hold("Media")
        shot("server-share")
        start(f"{FAR}/Media/Work")
        hold("one.txt"); tap("trash")
        shot("server-delete")
        tap("cancel"); back()
        sh(f"echo new > '{MOVES}/A/one.txt'")
        start(f"{MOVES}/A"); hold("one.txt"); tap("copy")
        start(f"{FAR}/Media/Work"); tap("paste"); wait("skip")
        shot("server-replace")
        tap("skip")
        line(False)
        start(f"{FAR}/Media")
        wait("try-again", 8)
        shot("server-away")
        tap("open-places"); time.sleep(3)
        shot("places-server")
        check(find("place-server"), "the server is in the panel")
        tap("place-storage")
        wait("open-places"); time.sleep(0.5)
        check(len(items()) > 0, "from a server that's away to the phone in two taps")
        launch(); sh("input swipe 540 1900 540 300 200"); time.sleep(3)
        shot("server-home-away")
        line(True)
        tap("server-more"); shot("server-menu"); tap("edit-server")
        wait("server-name"); shot("server-edit"); back()
        tap("server-more"); tap("remove-server"); shot("server-remove")
        tap("remove")
    finally:
        line(True)
        on_server("rm -rf /srv/media/Work")
        sh(f"am force-stop {PKG}; rm -rf '{MOVES}' '{TRASH}'")


def far_files():
    """What's done with the files of a server. Needs tools/test-server.sh start <folder with Media in it>."""
    if "Photo wide.jpg" not in on_server("ls /srv/media/Media"):
        sys.exit("FAIL start tools/test-server.sh with a folder that has Media in it")
    on_server("rm -rf /srv/media/Work; mkdir -p /srv/media/Work /srv/media/Look; echo one > /srv/media/Work/one.txt; cd /srv/media/Media; "
              "cp 'Photo wide.jpg' Huge.jpg 'Photo tall.heic' 'Clip wide.mp4' Book.pdf Notes.md 'Song with cover.mp3' ../Look")
    fresh()
    line(True)
    sh(f"pm grant {PKG} android.permission.ACCESS_LOCAL_NETWORK")
    sh(f"run-as {PKG} rm -f shared_prefs/servers-known.xml; run-as {PKG} rm -rf cache/thumbnails cache/looks")
    try:
        add_server()
        hold("Backup")
        nodes = screen()
        check(find("trash", nodes) and find("copy", nodes), "a share can be chosen")
        shot("far-share")
        tap("trash")
        check(find("Delete 1 item?") is None, "but not deleted")
        back()
        check(find("new") is None, "nothing can be made beside the shares")

        start(f"{FAR}/Media/Look")
        wait("Photo wide.jpg")
        time.sleep(3)
        shot("far-media")
        tap("Photo wide.jpg")
        wait("preview-name")
        time.sleep(1.5)
        check(is_red(corner(4000, 3000)), "a picture of a server shows, the right way up", color(*corner(4000, 3000)))
        shot("far-picture")
        back()
        tap("Huge.jpg")
        time.sleep(4)
        check(is_red(corner(4000, 3000)), "so do 192 megapixels")
        back()
        tap("Photo tall.heic")
        time.sleep(2)
        check(is_red(corner(3000, 4000)), "and HEIC")
        back()
        tap("Clip wide.mp4")
        time.sleep(4)
        shot("far-video")
        one = middle_band(); time.sleep(0.7)
        check(one != middle_band() or not find("video_failed"), "a video plays from the server")
        back()
        tap("Book.pdf")
        time.sleep(2.5)
        shot("far-pdf")
        check(find("This PDF can’t be opened.") is None and "MainActivity" in in_front(), "a PDF opens")
        back()
        tap("Notes.md")
        time.sleep(1.5)
        shot("far-text")
        back()
        hold("Song with cover.mp3"); tap("selection-more"); tap("properties-of")
        time.sleep(2)
        shot("far-properties")
        back()

        start(f"{FAR}/Media")
        tap("Trip.zip")
        time.sleep(2)
        shot("far-zip")
        check(len(items()) > 0, "a zip opens without extracting it")

        start(f"{FAR}/Media/Work")
        tap("new"); tap("new-folder"); tap("confirm-name")
        check(until(lambda: "New folder" in on_server("ls /srv/media/Work")), "a new folder there")
        wait("New folder")
        hold("one.txt"); tap("selection-more"); tap("rename")
        sh("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input keyevent KEYCODE_DEL")
        write("first.txt")
        sh("input keyevent KEYCODE_ENTER")
        check(until(lambda: "first.txt" in on_server("ls /srv/media/Work")), "renamed there", on_server("ls /srv/media/Work"))
        wait("first.txt")
        tap("Undo")
        check(until(lambda: "one.txt" in on_server("ls /srv/media/Work")), "and Undo")
        wait("one.txt")

        # Replace, which is for good there and says so.
        start(f"{MOVES}/A")
        sh(f"echo newer > '{MOVES}/A/one.txt'")
        hold("one.txt"); tap("copy")
        start(f"{FAR}/Media/Work")
        tap("paste")
        wait("If you replace it, the one already here is deleted for good: a server has no trash.")
        shot("far-replace")
        tap("replace")
        check(until(lambda: on_server("cat /srv/media/Work/one.txt") == "newer\n"), "Replace writes the new one")
        check(on_server("ls -A /srv/media/Work").split() == ["New", "folder", "one.txt"], "and leaves nothing behind", on_server("ls -A /srv/media/Work"))

        # Copy to… knows the server.
        start(f"{MOVES}/A")
        hold("two.txt"); more("copy-to")
        tap("other-server")
        shot("far-destination")
        tap("Media"); tap("Work"); tap("send-here")
        check(until(lambda: on_server("cat /srv/media/Work/two.txt") == "two\n"), "Copy to finds the server")
    finally:
        on_server("rm -rf /srv/media/Work /srv/media/Look")
        sh(f"rm -rf '{MOVES}' '{TRASH}'")


def far_big():
    """2 GB to the phone and back, with the same SHA-256, and a line cut in the middle. Needs 5 GB free on the phone."""
    on_server("rm -rf /srv/media/Work; mkdir -p /srv/media/Work; head -c 2147483648 /dev/urandom > /srv/media/Work/big.bin")
    fresh()
    line(True)
    B = f"{MOVES}/B"
    try:
        if "127.0.0.1" not in sh(f"run-as {PKG} cat shared_prefs/servers-known.xml"):
            add_server()
        asked = on_server("sha256sum /srv/media/Work/big.bin").split()[0]

        def go(here, there):
            start(here)
            hold("big.bin"); tap("copy")
            start(there)
            x, y = middle(wait("paste"))
            sh(f"input tap {x} {y}")
            return time.time()

        began = go(f"{FAR}/Media/Work", B)
        time.sleep(4)
        shot("far-transfer")
        sh("input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP")
        done = until(lambda: names(B) == ["big.bin"], 400)
        sh("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard")
        took = time.time() - began
        check(done and sh(f"sha256sum '{B}/big.bin'").split()[0] == asked, f"2 GB to the phone, screen off, the same to the last bit: {2147 / took:.0f} MB/s")
        on_server("rm /srv/media/Work/big.bin")
        began = go(B, f"{FAR}/Media/Work")
        done = until(lambda: on_server("ls -A /srv/media/Work").split() == ["big.bin"], 400)
        took = time.time() - began
        check(done and on_server("sha256sum /srv/media/Work/big.bin").split()[0] == asked, f"and back: {2147 / took:.0f} MB/s")

        sh(f"rm '{B}/big.bin'")
        go(f"{FAR}/Media/Work", B)
        time.sleep(3)
        # As when the Wi-Fi goes: nothing answers anymore, and nothing says so.
        subprocess.run(["docker", "pause", "kamiro-smb"], capture_output=True)
        began = time.time()
        check(until(lambda: names(B) == [], 60), f"without the server, the half copy goes", names(B))
        print(f"     after {time.time() - began:.0f} s", flush=True)
        wait("ok", 20)
        shot("far-lost")
        tap("ok")
        subprocess.run(["docker", "unpause", "kamiro-smb"], capture_output=True)
        check(on_server("sha256sum /srv/media/Work/big.bin").split()[0] == asked, "and the original is whole")
        sh(f"rm -rf '{B}'/*; echo")
        start(f"{MOVES}")
    finally:
        subprocess.run(["docker", "unpause", "kamiro-smb"], capture_output=True)
        line(True)
        on_server("rm -rf /srv/media/Work")
        sh(f"rm -rf '{MOVES}' '{TRASH}'")


def main():
    sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"cmd locale set-app-locales {PKG} --locales en")
    sh(f"rm -rf {SEED}/arrived.txt '{MOVES}' '{TRASH}'")

    start(SEED)
    seen = [name for name in items() if name not in ("5k", "Media")]  # tools/seed-media.sh
    check(seen[:5] == ["10k", "Empty", "Folders", "Photos", "Projects"], "folders first, A to Z", seen)
    check(not any(name.startswith(".") for name in seen), "hidden items stay out")

    tap("Projects"); tap("Été"); tap("Brouillons")
    wait("This folder is empty")
    ok("walks down to an empty folder")
    back()
    check(items() == ["Brouillons"], "Back shows the folder before")
    tap("Go to Kamiro-seed")
    check("10k" in items(), "a crumb goes to its folder")
    back()
    check(items() == ["Brouillons"], "Back after a crumb comes back")

    start(f"{SEED}/Folders")
    for _ in range(3):
        sh("input swipe 540 1700 540 700 300")
    time.sleep(1)
    before = items()
    tap(before[4])
    wait("This folder is empty")
    back()
    check(items() == before, "Back keeps the place in a long list", f"{before} then {items()}")
    sh("input keyevent KEYCODE_HOME")
    time.sleep(1)
    sh(f"am kill {PKG}")
    time.sleep(1)
    check(not sh(f"pidof {PKG}").strip(), "Android closed Kamiro in the background")
    sh(f"am start -n {MAIN} {LAUNCHER}")
    time.sleep(2.5)
    check(items() == before, "and it comes back to the same folder and place", items())

    auto, turn = sh("settings get system accelerometer_rotation").strip(), sh("settings get system user_rotation").strip()
    try:
        sh("settings put system accelerometer_rotation 0; settings put system user_rotation 1")
        time.sleep(2)
        check(before[0] in items() or before[1] in items(), "turning the phone keeps the folder and the place", items())
    finally:
        sh(f"settings put system user_rotation {turn}; settings put system accelerometer_rotation {auto}")
        time.sleep(2)

    start(SEED)
    adb("logcat", "-c")
    made = float(sh(f"date +%s.%N; touch {SEED}/arrived.txt").split()[0])
    wait("arrived.txt")
    late = float(folder_log()[-1].split()[0]) - made
    check(late < 1, f"a new file shows by itself, {late * 1000:.0f} ms after it's made")
    sh(f"rm {SEED}/arrived.txt")
    time.sleep(1)
    check("arrived.txt" not in items(), "and leaves by itself")

    tap("sort"); tap("Size"); back()
    files = [name for name in items() if "." in name]
    check(files[:2] == ["Movie night.mp4", "Backup.zip"], "sorts by size, largest first", files)
    tap("sort"); tap("Size")
    wait("Smallest first")
    ok("the same order again turns it around")
    tap("Show hidden files"); tap("Name"); back()
    check(".hidden-folder" in items(), "hidden files show when asked", items())
    tap("sort"); tap("Show hidden files"); back()

    tap("more"); tap("Go to path…")
    sh("input keyevent KEYCODE_DEL; input text /sdcard/nowhere; input keyevent KEYCODE_ENTER")
    wait("No folder at this path.")
    ok("a wrong path says so")
    check(any("nowhere" in (text or "") for text, *_ in screen()), "and keeps what was typed")
    sh("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A; sleep 0.5; input keyevent KEYCODE_DEL")
    sh("input text /sdcard/Kamiro-seed/10k/File%s9000.txt; input keyevent KEYCODE_ENTER")
    wait("File 9000.txt", 10)
    ok("a file's path opens its folder with the file in view")

    start(SEED)
    sh("input swipe 540 1700 540 700 300")
    time.sleep(1)
    tap("strange.xyzzy")
    wait("No app opens this kind of file.")
    ok("a file no app opens says so")
    back()
    for name in ("App.apk",):
        start(SEED)
        if not find(name):
            sh("input swipe 540 1700 540 700 300")
            time.sleep(1)
        tap(name)
        time.sleep(2)
        check(PKG not in in_front(), f"{name} opens in another app: {in_front().split(' u0 ')[-1].split('/')[0].strip(' }')}")

    adb("logcat", "-c")
    start(f"{SEED}/10k")
    time.sleep(2)
    log = [line.split("Folder", 1)[-1] for line in folder_log()]
    first = int(re.search(r"in (\d+) ms", log[0]).group(1))
    check(first < 500, f"10,000 files: first rows after {first} ms", log)
    print("     " + " | ".join(log))
    sh(f"dumpsys gfxinfo {PKG} reset")
    for _ in range(8):
        sh("input swipe 540 1900 540 500 120")
    frames = sh(f"dumpsys gfxinfo {PKG}")
    print("     scrolling: " + "; ".join(re.findall(r"(?:Total frames rendered|Janky frames|90th percentile|99th percentile): .*", frames)[:4]))

    sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE deny")
    time.sleep(1)
    sh(f"am start -n {MAIN} {LAUNCHER}")
    wait("Allow access to your files")
    ok("without access, the page that asks for it")
    tap("allow")
    time.sleep(1.5)
    check("com.android.settings" in in_front(), "Allow opens Android's switch")
    back()
    wait("Kamiro can’t see your files yet.")
    ok("coming back with it still off says so")
    tap("allow")
    time.sleep(1.5)
    switch = next((n for n in screen() if n[0] == "Allow access to manage all files"), None)
    if switch:
        x, y = middle(switch)
        sh(f"input tap {x} {y}")
        time.sleep(1)
        back()
        wait("Locations")
        ok("with the switch on, Home shows at once")
    else:
        print("     SKIP the switch itself: Android's page has other words here")
    sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"am force-stop {PKG}")


if __name__ == "__main__":
    # A part by its name (look), or everything.
    parts = {"look": look, "moves": moves, "trash": trash, "share": share, "zips": zips, "pins": pins, "rename": rename, "sending": sending, "usage": usage, "saving": saving, "keys": keys, "settings": settings, "updates": updates, "spoken": spoken, "drive": drive, "sides": sides, "big": big, "tour": tour, "many": many, "search": search, "preview": preview, "pinch": pinching, "server": server, "far": far_files, "fartour": far_tour, "places": places, "returns": returns, "farbig": far_big, "browse": main}
    if len(sys.argv) > 1:
        sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
        sh(f"cmd locale set-app-locales {PKG} --locales {LANG}; pm grant {PKG} android.permission.POST_NOTIFICATIONS")
        for name in sys.argv[1:]:
            parts[name]()
        print(f"{passed} passed")
    else:
        for name in ("look", "moves", "trash", "many", "share", "zips", "pins", "rename", "sending", "usage", "saving", "keys", "settings", "updates", "spoken", "drive", "sides", "search", "preview", "pinch", "big", "browse"):
            parts[name]()
        print(f"{passed} passed")
