#!/bin/zsh
# Screens of Kamiro's test copy on the Pixel 7 Pro (or ANDROID_SERIAL). Needs tools/seed-tree.sh and tools/seed-media.sh once. Unlock the phone first.
# Usage: tools/snap-android.sh [pages]   e.g. home,browse,browse-sort,search
# NIGHT=yes or no, LANG_TAG=en or fr, SCALE=1.3 (font size, put back after), SHOTS=folder, BUILD=no to skip the build.
set -u
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | awk '/model:Pixel_7/ {print $1; exit}')}
[[ -n $ANDROID_SERIAL ]] || { print "FAIL connect the Pixel 7 Pro and unlock it"; exit 1 }
root=${0:A:h}/..
pkg=io.github.matguitarist.kamiro.test
seed=/storage/emulated/0/Kamiro-seed
shots=${SHOTS:-/tmp/Kamiro-android}
if [[ ${BUILD:-yes} == yes ]]; then
  (cd $root/android && JAVA_HOME=/opt/homebrew/opt/openjdk@21 PATH=/opt/homebrew/opt/openjdk@21/bin:$PATH ./gradlew -q -PtestCopy :app:assembleDebug) || exit 1
  adb install -r $root/android/app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
fi
adb shell appops set --uid $pkg MANAGE_EXTERNAL_STORAGE allow
adb shell cmd locale set-app-locales $pkg --locales ${LANG_TAG:-en} >/dev/null
scale=$(adb shell settings get system font_scale | tr -d '\r')
[[ $scale == null ]] && scale=1.0
turn=$(adb shell settings get system user_rotation | tr -d '\r')
trap 'adb shell settings put system font_scale $scale; adb shell settings put system user_rotation $turn; rm -f $shots/raw.png' EXIT
[[ -n ${SCALE:-} ]] && adb shell settings put system font_scale $SCALE
mkdir -p $shots
for page in ${(s:,:)${1:-access,home,browse,browse-empty,browse-closed,browse-10k,browse-sort,address-edit,search-start,search,search-none,search-filters,browse-filter,kind-images,recent,settings,icons,preview-picture,preview-video,preview-pdf,preview-text,preview-long,properties,home-edit,copy-to,rename-items,two-panes,zip-browse,zip-extract,zip-compress,places,disk-usage,locked}}; do
  case $page in
    browse-empty) dir=$seed/Empty ;;
    browse-closed) dir=/storage/emulated/0/Android/data ;;
    browse-10k) dir=$seed/10k ;;
    icons|preview-*|properties|copy-to|rename-items|zip-compress) dir=$seed/Media ;;
    zip-browse|zip-extract) dir=$seed/Projects/Zips ;;
    browse-deep) dir=$seed/Projects/Été/Brouillons ;;
    disk-usage) dir=/storage/emulated/0 ;;
    *) dir=$seed ;;
  esac
  # The two sides need the phone on its side.
  [[ $page == two-panes ]] && adb shell settings put system user_rotation 1 || adb shell settings put system user_rotation $turn
  adb shell am force-stop $pkg
  adb shell am start -W --activity-clear-task -n $pkg/io.github.matguitarist.kamiro.MainActivity --es page $page --es path "$dir" --es other "$seed/Media" --es night ${NIGHT:-no} >/dev/null
  sleep 2.5
  if ! adb shell dumpsys window | grep -m1 mCurrentFocus | grep -qiE "$pkg|pop-?up"; then print "SKIP $page: Kamiro isn't in front"; continue; fi
  adb exec-out screencap -p > $shots/raw.png
  swift ${0:A:h}/crop-top.swift $shots/raw.png $shots/$page.png 110 && print "SHOT $shots/$page.png"
done
