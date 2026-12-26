#!/bin/zsh
# Times the ways to read a 10,000-file folder, on the test copy. Needs tools/seed-tree.sh first.
set -eu
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | awk '/model:Pixel_7/ {print $1; exit}')}
pkg=io.github.matguitarist.kamiro.test
adb logcat -c
adb shell am start -n $pkg/io.github.matguitarist.kamiro.BenchActivity --es path ${1:-/sdcard/Kamiro-seed/10k} >/dev/null
for i in {1..60}; do sleep 1; adb logcat -d -s KamiroBench | grep -q 'done$' && break; done
adb logcat -d -s KamiroBench | sed 's/.*KamiroBench: //'
