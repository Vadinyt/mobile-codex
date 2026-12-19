#!/usr/bin/env bash
# Optional Galaxy/KernelSU migration before the FIRST launch of Stable.
set -euo pipefail
umask 077
die() { echo "$*" >&2; exit 1; }
home="$HOME/.mobile-codex-signing"
apk="$home/MobileCodex.apk"
[[ -s $apk && -s $home/signer ]] || die 'Run the stable signing helper first.'
cert() { apksigner verify --print-certs "$1" | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}'; }
[[ $(cert "$apk") == "$(cat "$home/signer")" ]] || die 'Local signer mismatch.'
digest=$(sha256sum "$apk" | cut -d' ' -f1)
[[ $digest =~ ^[0-9a-f]{64}$ ]] || die 'APK digest unavailable.'
cat <<'NOTICE'
Finish all chats and terminal jobs first. This stops both apps for a local copy.
It copies Linux (including provider configuration, keys and any logins inside it),
private workspace, chat history, attachments, provider preferences and instructions.
It omits Android grants, Codex sign-in tokens and the Android app's WebView data.
Nothing is uploaded. Only use this with your own trusted apps, before opening Stable.
NOTICE
read -r -p 'Type COPY to proceed: ' answer
[[ $answer == COPY ]] || die 'Cancelled.'
scratch=$(mktemp -d "$home/migration.XXXXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
# Validate the old APK against the certificate recorded by the 0.6.4 build.
su -c 'nsenter -t 1 -m -- /system/bin/sh -s' > "$scratch/old.apk" <<'OLD'
set -eu
export PATH=/system/bin
apk=$(pm path --user 0 dev.mobilecodex.custom | sed -n 's/^package://p')
case "$apk" in /data/app/*/base.apk) cat "$apk" ;; *) exit 1 ;; esac
OLD
[[ $(cert "$scratch/old.apk") == 6da56ea4424b5db4f7806264a556c67789e49ce2600845edb31c35ed59193757 ]] || die 'Source is not the expected v0.6.4 build.'
# The sole dynamic root argument is a 64-digit lowercase hex digest.
su -c "nsenter -t 1 -m -- /system/bin/sh -s -- $digest" <<'DEVICE'
set -eu
export PATH=/system/bin
umask 077
fail() { echo "$*" >&2; exit 1; }
src=/data/user/0/dev.mobilecodex.custom
dst=/data/user/0/dev.mobilecodex.custom.stable
installed=$(pm path --user 0 dev.mobilecodex.custom.stable | sed -n 's/^package://p')
case "$installed" in /data/app/*/base.apk) ;; *) fail 'Install Stable first.' ;; esac
actual=$(sha256sum "$installed")
[ "${actual%% *}" = "$1" ] || fail 'Installed Stable APK differs from your local signed APK.'
for dir in "$src" "$dst" "$src/files" "$src/files/linux" "$src/files/linux/rootfs"; do
  [ -d "$dir" ] && [ ! -L "$dir" ] || fail 'Expected private directory missing or linked.'
done
uid=$(stat -c %u "$dst")
[ "$uid" -ge 10000 ] && [ "$uid" != "$(stat -c %u "$src")" ] || fail 'Unexpected app UID.'
am force-stop --user 0 dev.mobilecodex.custom.stable
am force-stop --user 0 dev.mobilecodex.custom
[ -f "$src/files/linux/rootfs/.mobile-codex-ready" ] || fail 'Linux is incomplete.'
for dest in "$dst/files" "$dst/shared_prefs"; do
  [ ! -e "$dest" ] && [ ! -L "$dest" ] || fail 'Stable has existing data. No files replaced.'
done
for dir in "$src/shared_prefs" "$src/files/.codex"; do
  [ ! -L "$dir" ] || fail 'Unexpected link in source.'
done
stage=$(mktemp -d "$dst/.mobile-copy.XXXXXXXX")
trap 'rm -rf "$stage"' EXIT
mkdir -p "$stage/files/linux" "$stage/files/.codex" "$stage/shared_prefs"
echo 'Copying Linux. Leave both apps closed.'
cp -a "$src/files/linux/rootfs" "$stage/files/linux/rootfs"
for entry in files/workspace files/images files/attachments files/sessions.json files/sessions.json.last-good files/.codex/AGENTS.md files/.codex/AGENTS.override.md shared_prefs/provider-defaults-v1.xml; do
  [ ! -L "$src/$entry" ] || fail 'Unexpected linked source entry.'
  if [ -e "$src/$entry" ]; then cp -a "$src/$entry" "$stage/$entry"; fi
done
# Never follow the guest's absolute symlinks when assigning Android ownership.
chown -hR "$uid:$uid" "$stage/files" "$stage/shared_prefs"
[ -f "$stage/files/linux/rootfs/.mobile-codex-ready" ] || fail 'Copy did not complete.'
# restorecon on staging paths can assign the generic s0 label, losing the
# destination app's MCS categories. Read the actual installed app label.
label=$(ls -Zd "$dst" | awk 'NR == 1 {print $1}')
case "$label" in u:object_r:app_data_file:s0:c[0-9]*) ;; *) fail 'Cannot determine Stable SELinux categories.' ;; esac
# Physical traversal and -h are essential: absolute guest links must not
# resolve against Android's filesystem.
find "$stage/files" "$stage/shared_prefs" -exec chcon -h "$label" {} +
for dir in "$stage/files" "$stage/shared_prefs" "$stage/files/linux/rootfs"; do
  [ "$(ls -Zd "$dir" | awk 'NR == 1 {print $1}')" = "$label" ] || fail 'SELinux labeling did not complete.'
done
[ ! -e "$dst/files" ] && [ ! -e "$dst/shared_prefs" ] || fail 'Stable opened during copy.'
mv "$stage/shared_prefs" "$dst/shared_prefs"
if ! mv "$stage/files" "$dst/files"; then
  mv "$dst/shared_prefs" "$stage/shared_prefs"
  fail 'Could not commit copy.'
fi
echo 'Copy complete. Open Stable, enable Linux in Tools and sign in to Codex.'
DEVICE
