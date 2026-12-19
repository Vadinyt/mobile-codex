#!/usr/bin/env bash
# Run the actual client script with a disposable HOME and local substitutes for
# GitHub downloads and the Android installer. Use real keytool, aapt and apksigner.
set -euo pipefail
export HOME=$(mktemp -d)
trap 'rm -rf -- "$HOME"' EXIT
export FIXTURE="$HOME/test.zip"
mkdir "$HOME/bin"
export PATH="$HOME/bin:$PATH"
zip -qj "$FIXTURE" "$1"
cat > "$HOME/bin/gh" <<'STUB'
#!/usr/bin/env bash
case "$2" in
  */runs\?*) echo 1 ;;
  */artifacts) printf '42\tsha256:%s\t%040d\n' "$(sha256sum "$FIXTURE"|cut -d' ' -f1)" 1 ;;
  */zip) cat "$FIXTURE" ;;
  *) exit 1 ;;
esac
STUB
printf '#!/usr/bin/env bash\nexit 0\n' > "$HOME/bin/termux-open"
chmod +x "$HOME/bin/"*
pass=$(openssl rand -hex 18)
client=tools/mobile-codex-update.sh
printf '%s\n' "$pass" "$pass" "$pass" | bash "$client" init
dir="$HOME/.mobile-codex-signing"
cp "$dir/signer" "$HOME/initial"
printf '%s\n' "$pass" | bash "$client" update
cmp "$HOME/initial" "$dir/signer"
if bash "$client" init </dev/null; then exit 1; fi
echo 2099999999 > "$dir/version"
if printf '%s\n' "$pass" | bash "$client" update; then exit 1; fi
echo 'Stable identity, key reuse and downgrade guard passed.'
