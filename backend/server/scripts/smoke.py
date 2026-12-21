#!/usr/bin/env python3
"""Synthetic end-to-end smoke test for the Open Factor sync server.

Starts a disposable server against a temporary SQLite database, then exercises
the documented CLI and HTTP flows using stdlib only. Nothing here touches real
user data. Run from anywhere with:

    python3 -I backend/server/scripts/smoke.py --bin backend/server/bin/openfactor
"""

from __future__ import annotations

import argparse
import os
import shutil
import sys
import tempfile
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))
sys.dont_write_bytecode = True

from smoke_auth import run_auth  # noqa: E402
from smoke_restore import run_restore  # noqa: E402
from smoke_runtime import SmokeState, build_context, tail_log  # noqa: E402
from smoke_support import SmokeFailure, check  # noqa: E402
from smoke_sync_baseline import run_sync_baseline  # noqa: E402
from smoke_sync_progress import run_sync_progress  # noqa: E402


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bin", default="bin/openfactor", help="path to openfactor binary")
    parser.add_argument("--keep-tmp", action="store_true", help="keep temp dir and print its path")
    args = parser.parse_args()

    binary = Path(args.bin).resolve()
    check(
        binary.is_file() and os.access(binary, os.X_OK),
        f"binary not found or not executable: {binary}",
    )

    tmp = Path(tempfile.mkdtemp(prefix="openfactor-smoke-"))
    ctx = build_context(binary, tmp)
    state = SmokeState()
    try:
        run_auth(ctx, state)
        run_sync_baseline(ctx, state)
        run_sync_progress(ctx, state)
        run_restore(ctx, state)
    except Exception as error:
        if ctx.process is not None:
            try:
                ctx.stop()
            except Exception:
                ctx.process.kill()
                ctx.process.wait()
        print(f"FAIL: {error}", file=sys.stderr)
        print(tail_log(ctx.log_path), file=sys.stderr)
        if args.keep_tmp or not isinstance(error, SmokeFailure):
            print(f"workspace kept at {tmp}", file=sys.stderr)
        return 1
    finally:
        if ctx.process is not None and ctx.process.poll() is None:
            ctx.process.kill()
            ctx.process.wait()

    if args.keep_tmp:
        print(f"workspace kept at {tmp}")
    else:
        shutil.rmtree(tmp, ignore_errors=True)
    print("synthetic smoke test passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
