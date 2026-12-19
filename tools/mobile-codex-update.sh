#!/usr/bin/env bash
# Run in Termux as its normal user. Only the optional migration uses Android root.
set -euo pipefail
set +x
umask 077
die() { printf '%s\n' "$*" >&2; exit 1; }
home="$HOME/.mobile-codex-signing"
key="$home/release.p12"
package=dev.mobilecodex.custom.stable
repo=Vadinyt/mobile-codex
mkdir -p "$home"
chmod 700 "$home"
work=$(mktemp -d "$home/work.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
cert() {
  apksigner verify --print-certs "$1" | awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}'
}
init_key() {
  [[ ! -e $key && ! -e $home/signer && ! -e $home/version ]] || die 'Key or signing history already exists. Run update, or restore your original key.'
  local password again
  read -rsp 'Choose a new signing password (12+ ASCII characters): ' password; echo
  read -rsp 'Repeat it: ' again; echo
  [[ $password == "$again" && ${#password} -ge 12 ]] || die 'Passwords differ or too short.'
  LC_ALL=C
  [[ $password != *[![:print:]]* ]] || die 'Use printable ASCII for PKCS12 compatibility.'
  MC_STORE_PASSWORD="$password" keytool -genkeypair -storetype PKCS12 -keystore "$work/new.p12" \
    -storepass:env MC_STORE_PASSWORD -alias mobile-codex -keyalg RSA -keysize 3072 -validity 12000 \
    -dname 'CN=Mobile Codex Personal Release'
  ln "$work/new.p12" "$key"
  echo "Back up $key privately and keep the password separately. Never replace this file."
}
sign_build() {
  local apk=$1 meta code password fingerprint last=0
  [[ -f $key ]] || die 'No key. Restore your release.p12 or use init only for a first install.'
  meta=$(aapt dump badging "$apk" | sed -n '1p')
  [[ $meta == "package: name='$package' versionCode='"* ]] || die "Unexpected Android package."
  code=$(printf '%s\n' "$meta" | cut -d"'" -f4)
  [[ $code =~ ^[1-9][0-9]{0,9}$ ]] || die 'Invalid version code.'
  if [[ -f $home/version ]]; then last=$(cat "$home/version"); fi
  [[ $last =~ ^[0-9]+$ && $code -ge $last ]] || die 'Older build refused.'
  echo "$meta"
  read -rsp 'Signing password: ' password; echo
  printf '%s\n' "$password" | apksigner sign --ks "$key" --ks-type PKCS12 --ks-key-alias mobile-codex \
    --ks-pass stdin --out "$work/signed.apk" "$apk"
  unset password
  fingerprint=$(cert "$work/signed.apk")
  [[ $fingerprint =~ ^[0-9a-f]{64}$ ]] || die 'Expected exactly one verified certificate.'
  if [[ -f $home/signer ]]; then
    [[ $(cat "$home/signer") == "$fingerprint" ]] || die 'Signing identity changed. Restore the original key.'
  elif [[ -e $home/version ]]; then
    die 'Missing certificate record. Restore your signing directory.'
  else
    printf '%s\n' "$fingerprint" > "$home/signer"
  fi
  mv -f "$work/signed.apk" "$home/MobileCodex.apk"
  printf '%s\n' "$code" > "$home/version"
  echo "Verified certificate SHA-256 $fingerprint"
}
download_build() {
  local run record artifact digest sha
  run=$(gh api "repos/$repo/actions/runs?branch=feature%2Fv0.6.4-custom&status=success&event=push&per_page=50" \
    --jq '.workflow_runs | map(select(.path == ".github/workflows/custom-apk.yml" and .head_repository.full_name == "Vadinyt/mobile-codex")) | first | .id')
  [[ $run =~ ^[0-9]+$ ]] || die 'No successful custom workflow run.'
  record=$(gh api "repos/$repo/actions/runs/$run/artifacts" --jq '.artifacts[] | select(.name=="mobile-codex-stable-unsigned" and .expired==false) | [.id,.digest,.workflow_run.head_sha] | @tsv')
  read -r artifact digest sha <<<"$record"
  [[ $artifact =~ ^[0-9]+$ && $digest =~ ^sha256:[0-9a-f]{64}$ && $sha =~ ^[0-9a-f]{40}$ ]] || die 'No current stable artifact with a GitHub digest.'
  echo "Downloading $repo commit $sha, run $run"
  gh api "repos/$repo/actions/artifacts/$artifact/zip" > "$work/build.zip"
  printf '%s  %s\n' "${digest#sha256:}" "$work/build.zip" | sha256sum -c -
  unzip -p "$work/build.zip" mobile-codex-unsigned.apk > "$work/input.apk"
  sign_build "$work/input.apk"
  echo "Signed APK saved in $home/MobileCodex.apk"
  termux-open --view --content-type application/vnd.android.package-archive "$home/MobileCodex.apk"
}
case "${1:-update}" in
  init) init_key; download_build ;;
  update) download_build ;;
  open) termux-open --view --content-type application/vnd.android.package-archive "$home/MobileCodex.apk" ;;
  backup) [[ -s $key ]] || die 'No key'; termux-open --send "$key" ;;
  *) die 'Usage: init | update | open | backup' ;;
esac
