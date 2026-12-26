#!/bin/zsh
# Makes the sample folder Kamiro is checked with: Kamiro-seed on the phone in ANDROID_SERIAL (the Pixel 7 Pro).
# Only ever touches that one folder. "tools/seed-tree.sh remove" takes it away.
set -eu
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | awk '/model:Pixel_7/ {print $1; exit}')}
[[ -n $ANDROID_SERIAL ]] || { print "FAIL connect the Pixel 7 Pro and unlock it"; exit 1 }
seed=/sdcard/Kamiro-seed
adb shell "rm -rf $seed"
[[ ${1:-} == remove ]] && { print "removed $seed"; exit 0 }
adb shell "mkdir -p $seed/Empty $seed/10k $seed/Photos $seed/Projects/Été/Brouillons $seed/.hidden-folder
cd $seed
echo hello > 'Notes 2.txt'; echo hello > 'Notes 10.txt'; echo hello > 'Élan.md'; echo '{}' > data.json; echo secret > .hidden.txt
echo x > 'A very long file name that goes on and on so the middle has to give way before the extension.pdf'
dd if=/dev/zero of='Movie night.mp4' bs=1048576 count=24 2>/dev/null
dd if=/dev/zero of='Backup.zip' bs=1048576 count=4 2>/dev/null
echo x > Song.mp3; echo x > App.apk; echo x > 'Mystery file'; echo x > strange.xyzzy; echo x > 'Report.pdf'
touch -t 202612251000 Report.pdf; touch -t 202606011000 Song.mp3; touch -t 202401151000 Backup.zip
mkdir $seed/Folders; cd $seed/Folders; i=1; while [ \$i -le 60 ]; do mkdir \"Folder \$i\"; i=\$((i+1)); done
cd $seed/10k; i=1; while [ \$i -le 10000 ]; do : > \"File \$i.txt\"; i=\$((i+1)); done"
adb exec-out screencap -p > /tmp/kamiro-seed.png && adb push /tmp/kamiro-seed.png $seed/Photos/Screen.png >/dev/null && rm /tmp/kamiro-seed.png
adb shell "content call --uri content://media --method scan_file --arg /storage/emulated/0/Kamiro-seed" >/dev/null  # adb's files aren't indexed on their own
print "made $seed on $ANDROID_SERIAL"
