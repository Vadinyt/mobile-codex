"""Simulate the device shell with fixture directories. Never use su or touch Android."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class StableMigration(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        base = Path(temp.name)
        self.old = base / "old"
        self.new = base / "stable"
        self.new.mkdir()
        self.root = self.old / "files/linux/rootfs"
        self.root.mkdir(parents=True)
        (self.root / ".mobile-codex-ready").write_text("fixture")
        (self.root / "usr").mkdir()
        (self.root / "bin").symlink_to("/usr/bin")
        (self.old / "files/.codex").mkdir()
        (self.old / "files/.codex/auth.json").write_text("excluded")
        (self.old / "files/.codex/AGENTS.md").write_text("rules")
        (self.old / "files/sessions.json").write_text("[]")
        (self.old / "shared_prefs").mkdir()
        (self.old / "shared_prefs/provider-defaults-v1.xml").write_text("<map/>")
        self.bin = base / "bin"
        self.bin.mkdir()
        self.label_log = base / "labels"
        chcon = self.bin / "chcon"
        chcon.write_text("""#!/bin/sh
[ "$1" = -h ] && [ "$2" = u:object_r:app_data_file:s0:c22,c256,c512,c768 ] || exit 1
[ "$FAIL_LABEL" = 0 ] || exit 1
shift 2
printf '%s\n' "$@" >> "$LABEL_LOG"
""")
        chcon.chmod(0o700)
        self.apk = base / "base.apk"
        self.apk.write_bytes(b"fixture")
        self.digest = hashlib.sha256(self.apk.read_bytes()).hexdigest()
        body = Path("tools/migrate-mobile-codex.sh").read_text().split("<<'DEVICE'\n", 1)[1].split("\nDEVICE")[0]
        self.script = body.replace("export PATH=/system/bin", """
pm() { echo "package:$APK"; }
stat() { if [ "$3" = "$DST" ]; then echo 10022; else echo 10021; fi; }
am() { :; }
chown() { [ "$1" = -hR ] && [ "$2" = 10022:10022 ]; }
ls() {
  [ "$1" = -Zd ] || return 1
  if [ "$2" = "$DST" ] && [ "$FAIL_LABEL" = 2 ]; then
    echo "u:object_r:app_data_file:s0 $2"
  elif [ "$2" = "$DST" ] || grep -Fxq "$2" "$LABEL_LOG"; then
    echo "u:object_r:app_data_file:s0:c22,c256,c512,c768 $2"
  else
    echo "u:object_r:app_data_file:s0 $2"
  fi
}
""").replace("/data/user/0/dev.mobilecodex.custom.stable", "$DST").replace("/data/user/0/dev.mobilecodex.custom", "$SRC").replace("/data/app/*/base.apk", "*/base.apk")
        self.assertNotIn("/data/user/", self.script)
        self.assertNotIn("su -c", self.script)

    def simulate(self, digest=None, labels="0"):
        return subprocess.run(["sh", "-s", "--", digest or self.digest], input=self.script, text=True,
                              capture_output=True, env=dict(os.environ, SRC=str(self.old), DST=str(self.new),
                                                           APK=str(self.apk), FAIL_LABEL=labels, LABEL_LOG=str(self.label_log),
                                                           PATH=str(self.bin) + os.pathsep + os.environ["PATH"]))

    def test_guest_symlinks_and_instructions_survive_without_codex_auth(self):
        result = self.simulate()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual("/usr/bin", os.readlink(self.new / "files/linux/rootfs/bin"))
        self.assertTrue(any(line.endswith("/rootfs/bin") for line in self.label_log.read_text().splitlines()))
        self.assertEqual("rules", (self.new / "files/.codex/AGENTS.md").read_text())
        self.assertFalse((self.new / "files/.codex/auth.json").exists())
        self.assertEqual("excluded", (self.old / "files/.codex/auth.json").read_text())
        self.assertTrue((self.new / "shared_prefs/provider-defaults-v1.xml").exists())
        self.assertNotEqual(0, self.simulate().returncode)

    def test_wrong_apk_and_failed_labeling_do_not_publish_any_data(self):
        self.assertNotEqual(0, self.simulate("bad").returncode)
        self.assertEqual([], list(self.new.iterdir()))
        self.assertNotEqual(0, self.simulate(labels="1").returncode)
        self.assertEqual([], list(self.new.iterdir()))
        self.assertNotEqual(0, self.simulate(labels="2").returncode)
        self.assertEqual([], list(self.new.iterdir()))

    def test_unexpected_source_link_fails_closed(self):
        (self.old / "files/workspace").symlink_to(self.old)
        self.assertNotEqual(0, self.simulate().returncode)
        self.assertEqual([], list(self.new.iterdir()))
