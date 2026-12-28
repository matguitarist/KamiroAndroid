#!/bin/zsh
# Samba servers to test against, in Docker on this Mac. Reachable from this Mac only; the phone gets there with adb reverse.
# Usage: tools/test-server.sh start [folder to copy into Media] | stop
#   127.0.0.1:1445  the usual one        user tester, password secret-1
#   127.0.0.1:1446  speaks SMB 1 only
#   127.0.0.1:1447  asks for encryption
# Shares: Media (read and write), Backup (read only), Closed (refused), Public (guests).
# Then: KAMIRO_SMB=1445 ./gradlew :app:testDebugUnitTest --tests '*Server*'   and   tools/test-android.py server
set -eu
names=(kamiro-smb kamiro-smb-old kamiro-smb-sealed)
stop() { for name in $names; do docker rm -f $name >/dev/null 2>&1 || true; done }
[[ ${1:-} == stop ]] && { stop; print "Stopped"; exit 0 }
[[ ${1:-} == start ]] || { sed -n '3,3p' $0; exit 1 }
stop
setup='
apk add --no-cache samba >/dev/null 2>&1
mkdir -p /srv/media/Films /srv/media/Photos /srv/backup /srv/closed /srv/public
echo hello > /srv/public/hello.txt; echo old > /srv/backup/old.txt
adduser -D -H tester; adduser -D -H other
printf "secret-1\nsecret-1\n" | smbpasswd -a -s tester
printf "other-1\nother-1\n" | smbpasswd -a -s other
cat > /etc/samba/smb.conf <<END
[global]
netbios name = TOWER
map to guest = Bad User
guest account = nobody
vfs objects = catia fruit streams_xattr
fruit:metadata = stream
$EXTRA
[Media]
path = /srv/media
read only = no
valid users = tester
force user = root
[Backup]
path = /srv/backup
read only = yes
valid users = tester
[Closed]
path = /srv/closed
valid users = other
[Public]
path = /srv/public
guest ok = yes
read only = no
force user = root
END
exec smbd --foreground --no-process-group --debug-stdout'
run() { docker run -d --rm --name $1 -p 127.0.0.1:$2:445 -e EXTRA="$3" alpine:3 sh -c $setup >/dev/null }
run kamiro-smb 1445 "server min protocol = SMB2"
run kamiro-smb-old 1446 $'server min protocol = NT1\nserver max protocol = NT1'
run kamiro-smb-sealed 1447 $'server min protocol = SMB3\nserver smb encrypt = required'
until docker logs kamiro-smb 2>&1 | grep -q "smbd version"; do sleep 1; done
[[ -n ${2:-} ]] && docker cp $2/. kamiro-smb:/srv/media/
print "Ready"
