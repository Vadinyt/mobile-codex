# Personal Android builds

The stable package is `dev.mobilecodex.custom.stable`. Keep the old app intact. Android cannot install this over either earlier APK because both older signing keys were temporary. The stable workflow builds unsigned APKs. Run the signing helper inside Termux, outside PRoot. It uses the authenticated GitHub CLI, verifies the Actions artifact digest, checks package ID and version, signs the APK in private storage and checks its certificate before opening the Android installer.

## Setup

Log into GitHub CLI with read access to Vadinyt/mobile-codex and its Actions artifacts. Obtain the reviewed tools/setup-mobile-codex.sh from the custom branch and save it under your Termux home. Run it with bash. Use a unique long ASCII password. Enter it twice to create the PKCS12 file, then again when signing. If interrupted after key creation, rerun setup or use the update command.

Before using Stable, back up the encrypted `~/.mobile-codex-signing/release.p12` to private storage outside Termux and save the password separately. `bash ~/mc-update.sh backup` opens Android's sharing dialog. Choose a trusted private destination. Never post the file or password. Save the certificate fingerprint separately too. Losing either key or password prevents in-place updates. If moving to a new phone, restore the original release.p12 into a private ~/.mobile-codex-signing directory (mode 700, key mode 600) before running setup. Verify the printed certificate fingerprint against your saved fingerprint.

## Optional one-time migration

Install Stable and tap Done. Do not start it. Stop active tasks. From Termux run `bash ~/mc-migrate.sh` and review the prompt before authorizing root. Only the original custom v0.6.4 build on Android user 0 is accepted. Keep enough free space for another copy of the old Linux files, projects, attachments and chat history. The helper checks the old APK signing certificate and compares the new installed APK to the local signed file. It stops both apps, stages a local copy, assigns the new UID and restores SELinux labels. An existing destination files or shared_prefs directory stops the migration. Never clear your old installation.

The Linux directory includes provider credentials and private files. Only migrate on your own trusted device. The helper omits Android account tokens outside Linux, WebView data, developer tools, OS grants and runtime caches. Re-enable Linux in Tools, sign in to Codex, reselect external projects and check each provider separately. Chat transcripts may contain old paths and may not resume remote sessions. Do not run both copies against the same rotating credentials. If the device refuses migration, keep using the original while diagnosing the failure.

## Updates

Run `bash ~/mc-update.sh` when a new successful custom build is available. The latest artifact is retained for 30 days. Use `bash ~/mc-update.sh open` to reopen the last signed APK without another download. Keep the same workflow identity, application ID and keystore. GitHub run numbers increase for new builds. Reruns keep the same version code.
