#!/usr/bin/env python3
"""Times a release APK of Open Factor on a DISPOSABLE emulator: put the same years of data in, take the same journeys.

  python3 tooling/performance/fixture.py --output /tmp/years --size years --one-file
  (cd openfactor && ./gradlew :benchmark:assembleDebug)
  python3 tooling/performance/measure.py --serial emulator-5554 --fixture /tmp/years --apk before.apk --out before.json
  python3 tooling/performance/measure.py --serial emulator-5554 --fixture /tmp/years --apk after.apk --out after.json
  python3 tooling/performance/compare.py --before before.json --after after.json

It REPLACES the app and its data. It refuses anything but an emulator it can be root on.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile
import time

ROOT = Path(__file__).resolve().parents[2]
APP, BENCHMARK = 'org.openfactor.app', 'org.openfactor.benchmark'
HOME = f'/data/data/{APP}'
FOLDERS = ('files', 'shared_prefs', 'no_backup')
RESULTS = f'/sdcard/Android/media/{BENCHMARK}'


class Device:
    def __init__(self, serial):
        self.serial = serial

    def adb(self, *args, check=True, timeout=600):
        done = subprocess.run(['adb', '-s', self.serial, *map(str, args)], capture_output=True, text=True, timeout=timeout)
        if check and done.returncode:
            raise SystemExit(f'adb {" ".join(map(str, args))}\n{done.stdout}{done.stderr}')
        return done.stdout.strip()

    def shell(self, command, **options):
        return self.adb('shell', command, **options)


def prepare(device):
    if device.shell('getprop ro.kernel.qemu') != '1' and device.shell('getprop ro.boot.qemu') != '1':
        raise SystemExit('This wipes the app. Use an emulator made for it.')
    device.adb('root', check=False)
    device.adb('wait-for-device')
    if device.shell('id -u') != '0':
        raise SystemExit('The emulator has to allow adb root: use a google_apis image, not a Play one.')
    # Nothing arrives from outside while something is being timed, and the screen stays on.
    device.shell('cmd connectivity airplane-mode enable; svc power stayon true; wm dismiss-keyguard; settings put global verifier_verify_adb_installs 0')


def stop_the_clock(device, today):
    """The same afternoon for every run: what the app offers depends on the hour and on how old the records are."""
    device.shell(f"settings put global auto_time 0; date {today.strip()[5:7]}{today.strip()[8:10]}1705{today.strip()[:4]}.00")


def install(device, apk, benchmark, fixture):
    """A new install that already holds the fixture's data."""
    device.adb('uninstall', APP, check=False)
    device.adb('install', '-r', apk)
    device.adb('install', '-r', '-t', benchmark)
    device.shell(f'pm grant {APP} android.permission.POST_NOTIFICATIONS; mkdir -p ' + ' '.join(f'{HOME}/{x}' for x in FOLDERS))
    owner, label = device.shell(f'stat -c "%u %C" {HOME}').split()
    for folder in FOLDERS:
        if (fixture / folder).is_dir():
            device.adb('push', f'{fixture / folder}/.', f'{HOME}/{folder}/')
    device.shell(f'chown -R {owner}:{owner} {HOME}/files {HOME}/shared_prefs {HOME}/no_backup && chcon -R {label} {HOME}/files {HOME}/shared_prefs {HOME}/no_backup')


def launch(device):
    """One launch, so data in an older form is rewritten before anything is timed. Returns when the app says it is usable."""
    device.shell(f'am force-stop {APP}; logcat -c')
    device.shell(f'am start -W -n {APP}/.MainActivity')
    for _ in range(120):
        if 'Fully drawn' in device.shell(f'logcat -d -s ActivityTaskManager:I | grep "Fully drawn {APP}"', check=False):
            break
        time.sleep(.5)
    else:
        raise SystemExit('The app never became usable')
    time.sleep(8)
    kept = int(device.shell(f'stat -c %s {HOME}/shared_prefs/open_factor_recovery.xml', check=False) or 0)
    if not kept:
        raise SystemExit('The app did not read the data it was given')
    device.shell(f'input keyevent KEYCODE_HOME; sleep 1; am force-stop {APP}')


# What Android has done with the app's code. Right after an update nothing is compiled. The first night it compiles what the
# app's own profile names and what was used that day; 'settled' is as far as that can ever go.
STATES = {'updated': 'verify', 'night': 'speed-profile', 'settled': 'speed'}


def compile_as(device, state):
    out = device.shell(f'cmd package compile -f -m {STATES[state]} {APP}')
    if 'Success' not in out and 'PERFORMED' not in out:
        raise SystemExit(f'Could not prepare the code: {out}')


def journeys(device, only, iterations):
    device.shell(f'rm -rf {RESULTS}/*')
    names = ','.join(f'{BENCHMARK}.{name}' for name in only) if only else ''
    chosen = f'-e class {names} ' if names else ''
    out = device.shell(f'am instrument -w -r -e disposable true -e iterations {iterations} {chosen}'
                       f'-e androidx.benchmark.suppressErrors EMULATOR,NOT-PROFILEABLE,LOW-BATTERY,DEBUGGABLE,UNLOCKED '
                       f'{BENCHMARK}/androidx.test.runner.AndroidJUnitRunner', timeout=3_600, check=False)
    return out, failed(out)


def failed(out):
    """What went wrong, without what was only skipped: the profile is not recorded while measuring."""
    stacks = re.findall(r'INSTRUMENTATION_STATUS: stack=(.*(?:\n(?!INSTRUMENTATION).*){0,12})', out)
    return [stack for stack in stacks if 'AssumptionViolatedException' not in stack.splitlines()[0]]


def collect(device, folder):
    device.adb('pull', RESULTS, folder)
    found = {}
    for file in sorted(Path(folder).rglob('*benchmarkData.json')):
        for test in json.loads(file.read_text())['benchmarks']:
            place = test['className'].rsplit('.', 1)[-1]
            for name, values in (test['metrics'] | test.get('sampledMetrics', {})).items():
                runs = values['runs']
                found[f'{place}.{test["name"]}.{name}'] = [x for run in runs for x in run] if runs and isinstance(runs[0], list) else runs
    return found


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--fixture', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--benchmark', type=Path, default=ROOT / 'openfactor/benchmark/build/outputs/apk/debug/benchmark-debug.apk')
    parser.add_argument('--only', nargs='*', help='Journeys such as StartupBenchmark or EverydayBenchmark#food')
    parser.add_argument('--state', choices=STATES, default='settled', help='How far Android has compiled the app: just updated, or used for a while')
    parser.add_argument('--iterations', type=int, default=8)
    parser.add_argument('--traces', type=Path, help='Keep the system traces here')
    args = parser.parse_args()
    device = Device(args.serial)
    prepare(device)
    stop_the_clock(device, (args.fixture / 'today').read_text())
    install(device, args.apk, args.benchmark, args.fixture)
    launch(device)
    compile_as(device, args.state)
    out, failures = journeys(device, args.only, args.iterations)
    with tempfile.TemporaryDirectory() as folder:
        folder = args.traces or folder
        Path(folder).mkdir(parents=True, exist_ok=True)
        result = collect(device, folder)
    args.out.write_text(json.dumps(result, indent=1) + '\n')
    print(f'{args.out}: {len(result)} measurements')
    if failures:
        raise SystemExit('Some journeys failed:\n' + '\n'.join(failures))
    if not result:
        raise SystemExit(out[-3_000:])


if __name__ == '__main__':
    main()
