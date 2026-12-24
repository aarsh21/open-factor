#!/usr/bin/env python3
"""Say whether main holds the same app as the last main commit that passed the Android workflow.

A release needs a passing run for the current main commit, so every push gets one. When only words, the website or the
film changed since a commit that passed, testing the same app again proves nothing, and the run can finish at once.
Whenever that is not certain, the answer is no and everything runs.
"""
import json
import os
import subprocess

# Nothing the app or its tests read. tooling/check.py does, and the workflow always runs it beside this. Anything not
# listed here counts as the app.
WORDS = ('docs/', 'site/', 'promo/')


def is_words(path: str) -> bool:
    return path.startswith(WORDS) or ('/' not in path and path.endswith('.md'))


def output(*command: str) -> str:
    return subprocess.run(command, check=True, capture_output=True, text=True).stdout


def unchanged_since() -> str | None:
    """The run that already passed for this app, or None."""
    passed = json.loads(output('gh', 'run', 'list', '--repo', os.environ['GITHUB_REPOSITORY'],
                               '--workflow', 'open-factor-android.yml', '--branch', 'main', '--event', 'push',
                               '--status', 'success', '--limit', '1', '--json', 'headSha,url'))
    if not passed:
        return None
    output('git', 'fetch', '--quiet', '--depth=1', 'origin', passed[0]['headSha'])
    # Without renames, a file moved out of the app still counts as a change to it.
    changed = output('git', 'diff', '--name-only', '--no-renames', '-z', passed[0]['headSha'], 'HEAD').split('\0')[:-1]
    app = [path for path in changed if not is_words(path)]
    print(f'{len(changed)} files differ from {passed[0]["url"]}, {len(app)} of them in the app: {app[:10]}')
    return None if app else passed[0]['url']


def main() -> None:
    try:
        url = unchanged_since()
    except (subprocess.CalledProcessError, ValueError, KeyError) as problem:
        print(f'Could not compare, so everything runs: {problem} {getattr(problem, "stderr", "")}')
        url = None
    with open(os.environ['GITHUB_OUTPUT'], 'a') as out:
        out.write(f'unchanged={"true" if url else "false"}\n')
    if url:
        with open(os.environ['GITHUB_STEP_SUMMARY'], 'a') as summary:
            summary.write(f'The app is the same as in [the last run that passed]({url}), so it was not built and tested again.\n')


if __name__ == '__main__':
    main()
