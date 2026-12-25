#!/usr/bin/env python3
"""Decide whether main has something for a nightly release, and what that nightly is called.

A nightly is the commits on main since the last stable release: v0.22.1-nightly.3 is 0.22.1 with three commits on top.
Android installs only higher version codes, so a nightly's code lies between the stable release it follows and the next.
"""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent))
from ci_app_unchanged import is_words

ROOT = Path(__file__).resolve().parents[1]
NEXT = 'docs/open-factor/releases/next.md'
# Published before codes left room for nightlies.
OLD_CODES = {'0.22.1': 37}


def code(version: str, nightly: int = 0) -> int:
    """0.23.0 is 2300000, its fourth nightly 2300004."""
    major, minor, patch = map(int, version.split('.'))
    if minor > 99 or patch > 99 or nightly > 999:
        raise SystemExit(f'{version} nightly {nightly} does not fit a version code. Make a stable release first.')
    return ((major * 100 + minor) * 100 + patch) * 1000 + nightly


def stable_code(version: str) -> int:
    return OLD_CODES.get(version, code(version))


def output(*command: str) -> str:
    return subprocess.run(command, check=True, capture_output=True, text=True, cwd=ROOT).stdout


def parts(tag: str) -> list[int]:
    return [int(part) for part in tag.removeprefix('v').split('.')]


def number(tag: str, version: str) -> int | None:
    found = re.fullmatch(re.escape(f'v{version}-nightly.') + r'([1-9]\d*)', tag)
    return int(found[1]) if found else None


def plan(version: str, releases: list[dict]) -> tuple[int | None, str]:
    """The nightly that the checked out commit is, or why there is none."""
    published = {release['tag_name'] for release in releases if not release['draft']}
    stable = f'v{version}'
    newest = max((tag for release in releases if not release['draft'] and not release['prerelease']
                  and re.fullmatch(r'v\d+\.\d+\.\d+', tag := release['tag_name'])), key=parts, default='nothing')
    if newest != stable:
        return None, f'A nightly follows the newest stable release. That is {newest}, but main says {stable}.'
    if subprocess.run(['git', 'merge-base', '--is-ancestor', stable, 'HEAD'], cwd=ROOT).returncode:
        raise SystemExit(f'{stable} is not part of main. Its history was changed.')
    nightly = int(output('git', 'rev-list', '--count', '--first-parent', f'{stable}..HEAD'))
    earlier = max((n for tag in published if (n := number(tag, version))), default=0)
    if nightly < earlier:
        raise SystemExit(f'{stable}-nightly.{earlier} is out, but main has only {nightly} commits since {stable}. Its history was changed.')
    last = f'{stable}-nightly.{earlier}' if earlier else stable
    changed = output('git', 'diff', '--name-only', '--no-renames', '-z', last, 'HEAD').split('\0')[:-1]
    if nightly == earlier or all(is_words(path) for path in changed):
        return None, f'The app is the same as in {last}.'
    return nightly, f'{len(changed)} files differ from {last}.'


def notes(version: str, nightly: int, repo: str, ci_url: str) -> str:
    tag = f'v{version}-nightly.{nightly}'
    files = f'https://github.com/{repo}'
    commits = output('git', 'log', '--first-parent', '--format=- %s (%h)', f'v{version}..HEAD')
    coming = ROOT / NEXT
    words = coming.read_text(encoding='utf8').replace('](../', f']({files}/blob/{tag}/docs/open-factor/') if coming.is_file() else ''
    return f'''## Download

[**Download this nightly**]({files}/releases/download/{tag}/open-factor.apk)

This is the newest Open Factor, built from `main` before its stable release. It passed the same automatic checks, but nobody has used it for long. For everyday use, take the [stable version]({files}/releases/latest).

**Export a complete backup first.** It installs over the stable app and keeps your log. Android doesn't go back to an older version: for that you would remove the app, install the stable one and restore your backup. The app offers the next stable version when it is out. It doesn't look for newer nightlies.

{words}
## Commits since {version}

{commits}
[Passed build and Android device checks]({ci_url}).
'''


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--notes', type=Path, required=True, help='where to write the release notes')
    args = parser.parse_args()
    repo = os.environ['GITHUB_REPOSITORY']
    build = (ROOT / 'openfactor/app/build.gradle.kts').read_text(encoding='utf8')
    version = re.search(r'^\s*versionName = "([0-9]+\.[0-9]+\.[0-9]+)"\s*$', build, re.M)[1]
    pages = json.loads(output('gh', 'api', '--paginate', '--slurp', f'repos/{repo}/releases?per_page=100'))
    nightly, reason = plan(version, [release for page in pages for release in page])
    print(reason)
    with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf8') as out:
        if nightly is None:
            out.write('build=false\n')
            return
        name = f'{version}-nightly.{nightly}'
        args.notes.write_text(notes(version, nightly, repo, os.environ['CI_URL']), encoding='utf8')
        out.write(f'build=true\nversion={name}\ntag=v{name}\ncode={code(version, nightly)}\n')
        print(f'This is {name}, version code {code(version, nightly)}.')


if __name__ == '__main__':
    main()
