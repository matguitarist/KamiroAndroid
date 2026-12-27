#!/bin/zsh
# Adds the files the previews are checked with to Kamiro-seed on the Pixel 7 Pro: Media (one of each kind) and 5k (5,000 photos).
# Needs ffmpeg and cwebp (Homebrew), and tools/seed-tree.sh once before. Takes about 5 minutes and 3 GB of the phone.
# Both folders have a .nomedia: they stay out of the phone's gallery.
set -eu
export ANDROID_SERIAL=${ANDROID_SERIAL:-$(adb devices -l | awk '/model:Pixel_7/ {print $1; exit}')}
[[ -n $ANDROID_SERIAL ]] || { print "FAIL connect the Pixel 7 Pro and unlock it"; exit 1 }
root=${0:A:h}/..
seed=/sdcard/Kamiro-seed
made=$(mktemp -d)
trap 'rm -rf $made' EXIT
swift ${0:A:h}/make-media.swift $made
cd $made
ff() { ffmpeg -loglevel error -y "$@" }
ff -f lavfi -i testsrc=size=1280x720:rate=30:duration=20 -f lavfi -i sine=frequency=440:duration=20 -pix_fmt yuv420p -c:v libx264 -c:a aac "Clip wide.mp4"
ff -f lavfi -i testsrc2=size=720x1280:rate=30:duration=8 -pix_fmt yuv420p -c:v libx264 "Clip tall.mkv"
ff -f lavfi -i testsrc=size=640x480:rate=15:duration=2 -c:v msmpeg4 "Old clip.avi"
ff -f lavfi -i testsrc=size=400x300:rate=10:duration=2 "Moving.gif"
sips -Z 1200 "Photo wide.jpg" --out small.png -s format png >/dev/null; cwebp -quiet small.png -o "Picture.webp"
ff -i small.png -vf scale=600:600 cover.jpg
ff -f lavfi -i sine=frequency=330:duration=90 -i cover.jpg -map 0 -map 1 -c:v copy -id3v2_version 3 -metadata title="Song of tests" -metadata artist="The Kamiros" -metadata album="Samples" "Song with cover.mp3"
rm small.png cover.jpg
print 'not a picture' > "Broken.jpg"
print '# Notes\n\nA **Markdown** file with a list:\n\n- one\n- two\n\n| Word | Mot |\n| --- | --- |\n| Folder | Dossier |\n\n```\nval code = true\n```\n\n[A link](https://example.com)' > "Notes.md"
print -n 'Été à Québec, en Latin-1' | iconv -f UTF-8 -t ISO-8859-1 > "Latin.txt"
print -n 'Été à Québec, en UTF-16' | iconv -f UTF-8 -t UTF-16 > "Wide.txt"
awk 'BEGIN { for (n = 1; n <= 60000; n++) printf "2026-12-26 10:00:00 line %d of a long log that goes on\n", n }' > "Long.log"
[[ -f $root/android/app/build/outputs/apk/debug/app-debug.apk ]] && cp $root/android/app/build/outputs/apk/debug/app-debug.apk Kamiro.apk
adb shell "rm -rf $seed/Media $seed/5k; mkdir -p $seed/Media $seed/5k; touch $seed/Media/.nomedia $seed/5k/.nomedia"
for file in *(.); do adb push "$file" $seed/Media/ >/dev/null; done
python3 ${0:A:h}/make_zips.py zips
adb shell "mkdir -p $seed/Projects/Zips"
adb push zips/. $seed/Projects/Zips/ >/dev/null
adb push many /data/local/tmp/kamiro-many >/dev/null
adb shell "cd $seed/5k; c=1; while [ \$c -le 100 ]; do i=1; while [ \$i -le 50 ]; do cp /data/local/tmp/kamiro-many/\$i.jpg \"Photo \$c-\$i.jpg\"; i=\$((i+1)); done; c=\$((c+1)); done; rm -rf /data/local/tmp/kamiro-many"
adb shell "ls $seed/Media; ls $seed/5k | wc -l; du -sh $seed/5k"
