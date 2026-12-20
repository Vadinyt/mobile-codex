#!/usr/bin/env python3
"""Bound the lifetime of an explicitly approved Android shell command and its jobs."""
import os
import signal
import subprocess
import sys

def main():
    if sys.argv[1:2] == ['--argv']:
        # This argv is constructed by Android after the user's separate approval.
        argv = sys.argv[2:]
        if not argv:
            return 2
        timeout = 600
    else:
        import json
        command = json.loads(sys.stdin.buffer.readline(32001).decode('utf-8'))['command']
        argv = ['/system/bin/sh', '-c', command]
        timeout = 60
    child = None
    cancelled = False
    def stop(*_):
        nonlocal cancelled
        cancelled = True
        if child is None:
            return
        try:
            os.killpg(child.pid, signal.SIGTERM)
            os.killpg(child.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
    signal.signal(signal.SIGTERM, stop)
    signal.signal(signal.SIGINT, stop)
    child = subprocess.Popen(argv, start_new_session=True, stdin=subprocess.DEVNULL)
    if cancelled:
        stop()
    try:
        return child.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        return 124
    finally:
        stop()
        try:
            os.killpg(child.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        child.wait()

if __name__ == '__main__':
    sys.exit(main())

