#!/usr/bin/env bash
# Interactive bootstrap. Save to a file before running to keep stdin on the terminal.
set -euo pipefail
umask 077
[[ -n ${PREFIX:-} && -x "$PREFIX/bin/pkg" && $(id -u) != 0 ]] || { echo "Use a normal Termux session."; exit 1; }
pkg install -y apksigner aapt unzip gh
gh auth status --hostname github.com || { echo 'Sign into GitHub using gh auth login and run setup again.'; exit 1; }
ref=feature/v0.6.4-custom
install_helper() {
  local data
  data=$(mktemp "$HOME/.mc-script.XXXXXXXX")
  gh api "repos/Vadinyt/mobile-codex/contents/tools/$1?ref=$ref" --jq .content | base64 -d > "$data"
  printf '%s  %s\n' "$2" "$data" | sha256sum -c -
  bash -n "$data"
  mv -f "$data" "$HOME/$3"
}
install_helper mobile-codex-update.sh debb8c2a2ded266177832210f47232077972f050a71bca3839c6ac4500189530 mc-update.sh
install_helper migrate-mobile-codex.sh 47a2e42929b0d963a146e4b8298a62144e1bd5cd434d994cda3fd06de5807e47 mc-migrate.sh
if [[ -f $HOME/.mobile-codex-signing/release.p12 ]]; then
  bash "$HOME/mc-update.sh" update
else
  bash "$HOME/mc-update.sh" init
fi
echo 'If migrating, choose Done instead of Open. Then run bash ~/mc-migrate.sh'
