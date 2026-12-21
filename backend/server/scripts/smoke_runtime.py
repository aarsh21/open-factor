"""Process, CLI and workspace runtime helpers for the smoke test."""

from __future__ import annotations

import os
import signal
import socket
import sqlite3
import subprocess
import time
import urllib.error
from dataclasses import dataclass
from pathlib import Path

from smoke_support import Client, SmokeFailure, check

@dataclass
class SmokeState:
    server_id: str = ""
    alice_token: str = ""
    bob_token: str = ""
    alice_session: str = ""
    alice_account: str = ""
    bob_account: str = ""
    generation: str = ""
    first_cursor: int = 0
    second_token: str = ""


@dataclass
class SmokeContext:
    binary: Path
    tmp: Path
    db_path: Path
    backup_path: Path
    log_path: Path
    base_url: str
    client: Client
    env: dict[str, str]
    process: subprocess.Popen[bytes] | None = None

    def start(self) -> None:
        with self.log_path.open("ab") as log_file:
            self.process = subprocess.Popen(
                [str(self.binary), "serve"],
                stdout=log_file,
                stderr=subprocess.STDOUT,
                env=self.env,
                cwd=str(self.log_path.parent),
            )

    def wait_ready(self, timeout: float = 20.0) -> None:
        check(self.process is not None, "server process was not started")
        deadline = time.monotonic() + timeout
        last_error = "no response"
        while time.monotonic() < deadline:
            if self.process.poll() is not None:
                raise SmokeFailure(
                    f"server exited with {self.process.returncode} before becoming ready\n"
                    + tail_log(self.log_path)
                )
            try:
                status, _ = self.client.request("GET", "/readyz")
                if status == 200:
                    return
                last_error = f"readyz returned {status}"
            except (OSError, urllib.error.URLError) as error:
                last_error = str(error)
            time.sleep(0.1)
        raise SmokeFailure(
            f"server was not ready within {timeout}s ({last_error})\n"
            + tail_log(self.log_path)
        )

    def stop(self) -> None:
        process = self.process
        if process is None:
            return
        if process.poll() is None:
            process.send_signal(signal.SIGTERM)
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)
                raise SmokeFailure("server did not stop after SIGTERM")
        self.process = None


def find_free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


def build_context(binary: Path, tmp: Path) -> SmokeContext:
    data_dir = tmp / "data"
    data_dir.mkdir(mode=0o700)
    db_path = data_dir / "openfactor.db"
    backup_path = tmp / "backup" / "openfactor-backup.db"
    backup_path.parent.mkdir(mode=0o700)
    log_path = tmp / "server.log"
    port = find_free_port()
    base_url = f"http://127.0.0.1:{port}"
    env = os.environ.copy()
    env.update(
        {
            "OF_ADDR": f"127.0.0.1:{port}",
            "OF_DB": str(db_path),
            "OF_LOG_FORMAT": "json",
            "OF_LOG_LEVEL": "info",
        }
    )
    return SmokeContext(
        binary=binary,
        tmp=tmp,
        db_path=db_path,
        backup_path=backup_path,
        log_path=log_path,
        base_url=base_url,
        client=Client(base_url),
        env=env,
    )


def run_cli(
    binary: Path,
    env: dict[str, str],
    args: list[str],
    stdin_text: str | None = None,
    expect: int | None = 0,
    timeout: int = 30,
) -> subprocess.CompletedProcess[str]:
    result = subprocess.run(
        [str(binary), *args],
        input=stdin_text,
        text=True,
        capture_output=True,
        env=env,
        timeout=timeout,
    )
    failed = result.returncode == 0 if expect is None else result.returncode != expect
    if failed:
        detail = (result.stderr or result.stdout or "").strip()
        if len(detail) > 500:
            detail = detail[:500] + "..."
        wanted = "non-zero" if expect is None else str(expect)
        raise SmokeFailure(
            f"CLI {' '.join(args)} exited {result.returncode}, expected {wanted}: {detail}"
        )
    return result


def tail_log(path: Path, limit: int = 60) -> str:
    if not path.exists():
        return "server log is empty"
    lines = path.read_text(encoding="utf-8", errors="replace").splitlines()
    return "--- server log (tail) ---\n" + "\n".join(lines[-limit:])


def verify_backup(path: Path) -> None:
    check(path.is_file() and path.stat().st_size > 0, "backup file was not created")
    connection = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    try:
        result = connection.execute("PRAGMA integrity_check").fetchone()
        check(result == ("ok",), f"backup integrity_check failed: {result}")
        tables = [
            row[0]
            for row in connection.execute(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
            )
        ]
        check(bool(tables), "backup contains no application tables")
    finally:
        connection.close()
