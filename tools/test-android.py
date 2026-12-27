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
    sh(f"am start -W --activity-clear-task -n {MAIN} {LAUNCHER} --es page {page} --es path '{path}' --es night no")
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
        tap("accent-Green")
        wait("Green")
        launch()
        check(background() < 60, "and stays after a restart", background())
        tap("Settings")
        wait("Green")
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


def main():
    sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
    sh(f"cmd locale set-app-locales {PKG} --locales en")
    sh(f"rm -f {SEED}/arrived.txt")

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
    hold("Backup.zip")
    wait("Open with…")
    ok("holding an item opens its menu")
    back()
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
    print(f"{passed} passed")


if __name__ == "__main__":
    # A part by its name (look), or everything.
    parts = {"look": look}
    if len(sys.argv) > 1:
        sh(f"appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow")
        sh(f"cmd locale set-app-locales {PKG} --locales en")
        for name in sys.argv[1:]:
            parts[name]()
        print(f"{passed} passed")
    else:
        look()
        main()
