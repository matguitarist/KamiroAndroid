#!/usr/bin/env python3
"""Uses Kamiro's test copy with real taps on the Pixel 7 Pro (or ANDROID_SERIAL), in English.

Needs tools/seed-tree.sh once and the test copy installed (tools/snap-android.sh installs it). Stops at the first FAIL.
Only writes inside Kamiro-seed. Puts back the rotation it changes.
"""
import os
import re
import subprocess
import sys
import time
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
    sh("input keycombination 113 29; input text notes.md")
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
    tap("open-trash")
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


def share():
    """Android's share sheet opens; nothing is sent."""
    start(SEED)
    hold("data.json"); tap("Backup.zip"); tap("share")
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
    tap("open-trash")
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
    sh("input keycombination 113 29; input keyevent KEYCODE_DEL")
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
    check("zanzibar big.mp4" in found and all(n.rsplit(".", 1)[-1] in ("mp4", "mkv", "webm", "mov") for n in found), "Videos shows videos only", found)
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


def main():
    sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"cmd locale set-app-locales {PKG} --locales en")
    sh(f"rm -rf {SEED}/arrived.txt '{MOVES}' '{TRASH}'")

    start(SEED)
    seen = items()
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
    sh("input keycombination 113 29; input keyevent KEYCODE_DEL")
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
    for name in ("Report.pdf", "Mystery file", "App.apk"):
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
    parts = {"look": look, "moves": moves, "trash": trash, "share": share, "big": big, "tour": tour, "many": many, "search": search, "browse": main}
    if len(sys.argv) > 1:
        sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
        sh(f"cmd locale set-app-locales {PKG} --locales {LANG}; pm grant {PKG} android.permission.POST_NOTIFICATIONS")
        for name in sys.argv[1:]:
            parts[name]()
        print(f"{passed} passed")
    else:
        for name in ("look", "moves", "trash", "many", "share", "search", "big", "browse"):
            parts[name]()
        print(f"{passed} passed")
