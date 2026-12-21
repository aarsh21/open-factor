#!/usr/bin/env python3
"""Keep implementation files reviewable, including new files before they are staged."""
import os
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
SOURCE = {'.kt', '.kts', '.java', '.go', '.py', '.sh', '.js', '.mjs', '.ts', '.tsx', '.css', '.html', '.rs', '.swift', '.sql'}
LIMIT = 450


def sources():
    files = subprocess.check_output(['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard'], cwd=ROOT)
    for entry in files.split(b'\0'):
        path = ROOT / os.fsdecode(entry)
        if path.suffix in SOURCE and not path.is_symlink() and path.is_file():
            with path.open('rb') as stream:
                yield path.relative_to(ROOT), sum(1 for _ in stream)


def main():
    counts = dict(sources())
    violations = [(name, size) for name, size in counts.items() if size > LIMIT]
    for name, size in sorted(violations):
        print(f'{name}: {size} lines exceeds {LIMIT}. Extract a cohesive responsibility into a named sibling.', file=sys.stderr)
    if not counts or violations:
        return 1
    print(f'Source size: {len(counts)} files checked, largest {max(counts.values())} lines (limit {LIMIT}).')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
