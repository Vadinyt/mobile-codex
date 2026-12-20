import os
import signal
import subprocess
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SUPERVISOR = ROOT / "app/src/main/assets/rooms/command-supervisor.py"

class ApprovedTerminalSupervisorTests(unittest.TestCase):
    def test_explicit_host_argv_runs_in_child_and_preserves_exit_code(self):
        result = subprocess.run([sys.executable, str(SUPERVISOR), "--argv", sys.executable,
                                 "-c", "print('TERMINAL_OK'); raise SystemExit(7)"],
                                capture_output=True, text=True, timeout=5)
        self.assertEqual(result.returncode, 7, result.stderr)
        self.assertEqual(result.stdout.strip(), "TERMINAL_OK")

    def test_no_command_is_rejected(self):
        result = subprocess.run([sys.executable, str(SUPERVISOR), "--argv"],
                                capture_output=True, text=True, timeout=5)
        self.assertNotEqual(result.returncode, 0)

    @unittest.skipUnless(os.name == "posix", "process groups require POSIX")
    def test_cancel_terminates_running_child(self):
        child = subprocess.Popen([sys.executable, str(SUPERVISOR), "--argv", sys.executable,
                                  "-u", "-c", "import time; print('READY',flush=True); time.sleep(120)"],
                                 stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
        try:
            self.assertEqual(child.stdout.readline().strip(), "READY")
            child.send_signal(signal.SIGTERM)
            stdout, stderr = child.communicate(timeout=5)
            self.assertNotEqual(child.returncode, 0)
        finally:
            if child.poll() is None:
                child.kill()
                child.communicate()
