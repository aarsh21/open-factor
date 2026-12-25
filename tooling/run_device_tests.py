#!/usr/bin/env python3
"""Install the debug and test APKs and run one shard of the device tests, without building anything.

The shard passes only when Android reports that every test in it ran and none failed. A crash fails it too, with one
exception: when Android itself (system_server) died and no test had failed, the shard is run once more from a clean install.
"""
import argparse
from dataclasses import dataclass, field
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APP = 'org.openfactor.app'
RUNNER = f'{APP}.test/androidx.test.runner.AndroidJUnitRunner'
# A hung test fails on its own with the stuck stack trace instead of silently using up the job.
TEST_TIMEOUT_MS = 300_000
STARTED, PASSED, IGNORED, ASSUMPTION = 1, 0, -3, -4


@dataclass
class Test:
    owner: str
    name: str
    seconds: float = 0
    outcome: str = 'unfinished'
    trace: str = ''


@dataclass
class Report:
    """Reads the raw protocol of `am instrument -r`, line by line."""
    expected: int | None = None
    tests: list[Test] = field(default_factory=list)
    code: int | None = None
    ending: list[str] = field(default_factory=list)
    confused: list[str] = field(default_factory=list)
    _status: dict[str, str] = field(default_factory=dict)
    _key: str | None = None
    _since: float = 0

    def feed(self, line: str, now: float) -> Test | None:
        """Takes one line; returns the test it finished, if it finished one."""
        line = line.rstrip('\r\n')
        if line.startswith('INSTRUMENTATION_STATUS: '):
            self._key, _, value = line.removeprefix('INSTRUMENTATION_STATUS: ').partition('=')
            self._status[self._key] = value
            return None
        if line.startswith('INSTRUMENTATION_STATUS_CODE: '):
            status, self._status, self._key = self._status, {}, None
            return self._step(int(line.split(': ')[1]), status, now)
        if line.startswith('INSTRUMENTATION_CODE: '):
            self.code = int(line.split(': ')[1])
        elif self._key is not None:
            self._status[self._key] += '\n' + line
        elif line:
            self.ending.append(line)
        return None

    def _step(self, code: int, status: dict[str, str], now: float) -> Test | None:
        if 'test' not in status:
            return None
        name = status.get('class', ''), status['test']
        expected = int(status.get('numtests', 0))
        if expected < 1 or self.expected not in (None, expected):
            self.confused.append(f'Android first spoke of {self.expected} tests, then of {expected}')
        self.expected = expected
        running = self.tests[-1] if self.tests and self.tests[-1].outcome == 'unfinished' else None
        if code == STARTED:
            if any((test.owner, test.name) == name for test in self.tests):
                self.confused.append(f'{".".join(name)} started twice')
            self.tests.append(Test(*name))
            self._since = now
            return None
        if running is None or (running.owner, running.name) != name:
            self.confused.append(f'{".".join(name)} ended without running')
            return None
        test = running
        test.seconds = now - self._since
        test.outcome = {PASSED: 'passed', IGNORED: 'skipped', ASSUMPTION: 'skipped'}.get(code, 'failed')
        test.trace = status.get('stack', '')
        return test

    def named(self, outcome: str) -> list[Test]:
        return [test for test in self.tests if test.outcome == outcome]

    def problems(self) -> list[str]:
        found = [f'{test.owner}.{test.name} {"did not finish" if test.outcome == "unfinished" else "failed"}'
                 for test in self.tests if test.outcome in ('failed', 'unfinished')]
        if self.code != -1:
            found.append('The run ended early: ' + (' '.join(self.ending)[:500] or 'no result was reported'))
        if not self.tests or len(self.tests) != self.expected:
            found.append(f'{len(self.tests)} of {self.expected or "an unknown number of"} tests ran')
        elif not self.named('passed'):
            found.append('Not one test passed')
        return found + self.confused

    def write_junit(self, path: Path, suite: str) -> None:
        root = ET.Element('testsuite', name=suite, tests=str(len(self.tests)), skipped=str(len(self.named('skipped'))),
                          failures=str(len(self.named('failed')) + len(self.named('unfinished'))))
        for test in self.tests:
            case = ET.SubElement(root, 'testcase', classname=test.owner, name=test.name, time=f'{test.seconds:.3f}')
            if test.outcome == 'skipped':
                ET.SubElement(case, 'skipped')
            elif test.outcome != 'passed':
                # A screen printed into a message can hold characters XML does not allow.
                clean = ''.join(c for c in test.trace if c in '\t\n' or c >= ' ')
                ET.SubElement(case, 'failure', message=test.outcome).text = clean
        ET.ElementTree(root).write(path, encoding='utf-8', xml_declaration=True)


class Device:
    def __init__(self, serial: str | None):
        adb = shutil.which('adb') or str(Path(os.environ.get('ANDROID_HOME', ''), 'platform-tools/adb'))
        self.adb = [adb, *(['-s', serial] if serial else [])]

    def run(self, *command: str, check: bool = True) -> str:
        done = subprocess.run([*self.adb, *command], capture_output=True, text=True, errors='replace', timeout=300)
        if check and done.returncode:
            raise SystemExit(f'adb {" ".join(command)} failed:\n{done.stdout}{done.stderr}')
        return done.stdout.strip()

    def android(self) -> str:
        """The process Android itself runs in; a new one means that Android died and came back."""
        return self.run('shell', 'pidof system_server', check=False)

    def await_android(self, before: str) -> None:
        for _ in range(60):
            if self.android() not in ('', before) and 'package:' in self.run('shell', 'pm path android', check=False):
                time.sleep(10)
                self.run('shell', 'input keyevent 82', check=False)
                return
            time.sleep(2)
        raise SystemExit('Android died and did not come back.')

    def install(self, apks: list[Path]) -> None:
        for package in (APP, f'{APP}.test'):
            self.run('uninstall', package, check=False)
        for apk in apks:
            self.run('install', '-t', str(apk))

    def test(self, arguments: dict[str, str], log: Path) -> Report:
        report = Report()
        extras = [part for key, value in arguments.items() for part in ('-e', key, value)]
        self.run('logcat', '-c', check=False)
        with log.open('wb') as stream:
            logcat = subprocess.Popen([*self.adb, 'logcat', '-v', 'threadtime'], stdout=stream, stderr=subprocess.DEVNULL)
            try:
                with subprocess.Popen([*self.adb, 'shell', 'am', 'instrument', '-w', '-r', *extras, RUNNER],
                                      stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors='replace') as run:
                    for line in run.stdout:
                        test = report.feed(line, time.monotonic())
                        if test:
                            print(f'[{len(report.tests)}/{report.expected}] {test.outcome} {test.seconds:.1f}s '
                                  f'{test.owner.rpartition(".")[2]}.{test.name}', flush=True)
                            if test.outcome == 'failed':
                                print(test.trace, flush=True)
            finally:
                logcat.terminate()
                logcat.wait()
        return report


def find_apks(folder: Path) -> list[Path]:
    found = sorted(folder.rglob('*.apk'))
    tests = [apk for apk in found if apk.name.endswith('-androidTest.apk')]
    apps = [apk for apk in found if apk.name == 'app-debug.apk']
    if len(tests) != 1 or len(apps) != 1:
        raise SystemExit(f'Expected one app and one test APK in {folder}, found {[str(apk) for apk in found]}.')
    return apps + tests


def download(artifact: str, job: str, folder: Path) -> None:
    """Fetches the APKs that another job of this workflow run is building, as soon as they are there."""
    repo, run = os.environ['GITHUB_REPOSITORY'], os.environ['GITHUB_RUN_ID']

    def ask(path: str) -> dict | None:
        done = subprocess.run(['gh', 'api', f'repos/{repo}/actions/runs/{run}/{path}'], capture_output=True, text=True)
        if done.returncode:
            print(f'GitHub did not answer, asking again: {done.stderr.strip()}', flush=True)
            return None
        return json.loads(done.stdout)

    print(f'Waiting for {artifact}.', flush=True)
    for attempt in range(90):
        artifacts = ask(f'artifacts?name={artifact}')
        if artifacts and artifacts['artifacts']:
            subprocess.run(['gh', 'run', 'download', run, '--repo', repo, '--name', artifact, '--dir', str(folder)], check=True)
            return
        # Asked less often: every shard shares one hourly allowance of requests.
        if attempt % 3 == 2:
            jobs = ask('jobs?filter=latest&per_page=100')
            built = next((each for each in jobs['jobs'] if each['name'] == job), None) if jobs else None
            if built and built['conclusion'] not in (None, 'success'):
                raise SystemExit(f'The {job} job ended with {built["conclusion"]}, so there is nothing to test.')
        time.sleep(10)
    raise SystemExit(f'{artifact} never arrived.')


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--apks', type=Path, required=True, help='folder holding app-debug.apk and app-debug-androidTest.apk')
    parser.add_argument('--output', type=Path, required=True, help='folder for the JUnit report and the device log')
    parser.add_argument('--shard', default='1/1', help='which part of the tests to run, such as 2/4')
    parser.add_argument('--serial', help='device to use when several are connected')
    parser.add_argument('--argument', action='append', default=[], metavar='KEY=VALUE', help='extra instrumentation argument')
    parser.add_argument('--artifact', help='in GitHub Actions: first download the APKs from this artifact of the same run')
    parser.add_argument('--artifact-job', default='build', help='name of the job that uploads the artifact')
    args = parser.parse_args()
    shard, shards = map(int, args.shard.split('/'))
    if not 1 <= shard <= shards:
        parser.error('--shard counts from 1, such as 1/4')
    if args.artifact:
        download(args.artifact, args.artifact_job, args.apks)
    args.output.mkdir(parents=True, exist_ok=True)
    arguments = {'timeout_msec': str(TEST_TIMEOUT_MS), **dict(pair.split('=', 1) for pair in args.argument)}
    if shards > 1:
        arguments |= {'numShards': str(shards), 'shardIndex': str(shard - 1)}
    device, apks = Device(args.serial), find_apks(args.apks)
    for attempt in (1, 2):
        device.install(apks)
        android = device.android()
        report = device.test(arguments, args.output / f'logcat-{attempt}.txt')
        report.write_junit(args.output / f'TEST-device-{attempt}.xml', f'device {args.shard}')
        problems = report.problems()
        if attempt == 2 or not problems or report.named('failed') or device.android() == android:
            break
        print('::warning::Android itself died during the tests, not the app. Running this shard once more.', flush=True)
        device.await_android(android)
    print(f'\n{len(report.named("passed"))} passed, {len(report.named("skipped"))} skipped, {len(problems)} problems. Slowest:')
    for test in sorted(report.tests, key=lambda each: -each.seconds)[:8]:
        print(f'  {test.seconds:5.1f}s {test.owner.rpartition(".")[2]}.{test.name}')
    for problem in problems:
        print(f'::error::{problem}')
    return 1 if problems else 0


if __name__ == '__main__':
    sys.exit(main())
