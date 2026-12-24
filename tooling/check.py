#!/usr/bin/env python3
"""Every check that needs no build, in about a second: python3 tooling/check.py"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent


def run(script):
    done = subprocess.run([sys.executable, "-I", str(script)], capture_output=True, text=True)
    return done.returncode, (done.stdout + done.stderr).strip()


def main() -> int:
    scripts = [HERE / f"verify_{name}.py" for name in ("design_rules", "android_architecture", "source_size", "public_facts", "agent_text")]
    with ThreadPoolExecutor() as pool:
        results = list(pool.map(run, scripts))
    for code, text in sorted(results):
        print(("" if code == 0 else "FAILED ") + text)
    return int(any(code for code, _ in results))


if __name__ == "__main__":
    raise SystemExit(main())
