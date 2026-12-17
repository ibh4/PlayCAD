#!/usr/bin/env python3
"""Small emulator test helper for MakerSpace (ONLY talks to emulator-5556).

Usage:
  pico_ui.py query [substr]
  pico_ui.py tap <text-or-@node>        # taps by matching visible name/contentDescription
  pico_ui.py wait <seconds>
  pico_ui.py shot <out.png>
  pico_ui.py log [grep] [lines]
"""
import json
import os
import subprocess
import sys
import time

PKG = "com.makerspace.robotlab"
DEVICE = "emulator-5556"
ENV = os.environ.copy()
ENV["PATH"] = (
    os.path.expanduser("~/Library/Android/sdk/platform-tools")
    + ":"
    + os.path.expanduser("~/.local/node-v22.14.0-darwin-arm64/bin")
    + ":"
    + os.path.expanduser("~/.local/bin")
    + ":"
    + ENV.get("PATH", "")
)


def run(cmd, check=False):
    r = subprocess.run(cmd, capture_output=True, text=True, env=ENV)
    if check and r.returncode != 0:
        sys.stderr.write(r.stdout + r.stderr)
        raise SystemExit(r.returncode)
    return r


def query(substr=None):
    cmd = ["pico-cli", "interact", "query", "--package", PKG, "-d", DEVICE, "--compact"]
    controls = []
    for attempt in range(4):
        r = run(cmd)
        try:
            d = json.loads(r.stdout)
        except Exception:
            d = {}
        data = d.get("data") or {}
        controls = data.get("controls") or []
        if controls:
            break
        time.sleep(0.6)
    if substr:
        controls = [c for c in controls if substr in (c.get("name") or "")]
    return controls


def tap(target):
    if target.startswith("@"):
        node = target[1:]
        controls = [c for c in query() if c.get("node") == node]
        if not controls:
            print("node not found:", node)
            return 1
        c = controls[0]
    else:
        controls = query(target)
        if not controls:
            print("NOT FOUND:", target)
            return 1
        # prefer exact name match
        exact = [c for c in controls if (c.get("name") or "") == target]
        named = [c for c in controls if (c.get("name") or "").startswith(target)]
        c = (exact or named or controls)[0]
    click = None
    for a in c.get("actions", []):
        if a.get("key") == "click":
            click = a
            break
    if click is None:
        print("no click action on:", c.get("name"), c.get("role"))
        return 1
    r = run([
        "pico-cli", "interact", "act", "--package", PKG, "-d", DEVICE,
        "--node", c["node"], "--action-id", str(click["id"]), "--action", "click", "--compact",
    ])
    try:
        d = json.loads(r.stdout)
        ok = d.get("data", {}).get("performed", False)
    except Exception:
        ok = False
    print(("TAP OK  " if ok else "TAP FAIL") + " :: " + (c.get("name") or "")[:80])
    return 0 if ok else 1


def shot(path):
    run(["bash", "-lc", f"mkdir -p '{os.path.dirname(os.path.abspath(path))}'"])
    r = run(["pico-cli", "capture", "screenshot", "-d", DEVICE, "--out", path, "--replace"])
    print(r.stdout.strip().splitlines()[-1] if r.stdout.strip() else r.stderr.strip())


def main():
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return 1
    cmd = args[0]
    if cmd == "query":
        for c in query(args[1] if len(args) > 1 else None):
            acts = [a.get("key") for a in c.get("actions", [])]
            print(f"{c.get('node')} | {c.get('role')} | {acts} | {c.get('name')}")
    elif cmd == "tap":
        return tap(args[1])
    elif cmd == "wait":
        time.sleep(float(args[1]))
    elif cmd == "shot":
        shot(args[1])
    elif cmd == "log":
        pat = args[1] if len(args) > 1 else ""
        n = args[2] if len(args) > 2 else "120"
        r = run(["pico-cli", "app", "logcat", "--package", PKG, "-d", DEVICE, "-n", n])
        for ln in r.stdout.splitlines():
            if not pat or pat in ln:
                print(ln)
    else:
        print(__doc__)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
