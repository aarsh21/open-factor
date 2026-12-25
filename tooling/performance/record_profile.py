#!/usr/bin/env python3
"""Notes which code the everyday journeys run, so Android compiles it in the first night after an update.

  (cd openfactor && ./gradlew :benchmark:assembleDebug :app:assembleRelease -PopenfactorReadableCode=true)   # then sign the APK
  python3 tooling/performance/record_profile.py --serial emulator-5554 --fixture /tmp/years --apk readable.apk

It writes openfactor/app/src/main/baseline-prof.txt. Record again when the main pages change a lot: a rule for code that
is gone does nothing, and code without a rule only waits for Android to notice by itself that it is used.
Like measure.py it REPLACES the app on a DISPOSABLE emulator.
"""
import argparse
from pathlib import Path
import re

from measure import BENCHMARK, RESULTS, ROOT, Device, install, launch, prepare, stop_the_clock

PROFILE = ROOT / 'openfactor/app/src/main/baseline-prof.txt'


def rules(recorded):
    """One line per class instead of one per method: a tenth of the size, and a renamed method keeps its place."""
    classes, hot = set(), set()
    for line in recorded.splitlines():
        found = re.match(r'([HSP]*)(L[^;]+;)', line)
        # Generated under another name in every build; the code itself sits in the class that wrote the lambda.
        if not found or '$$ExternalSynthetic' in line or '$$InternalSynthetic' in line:
            continue
        classes.add(found[2])
        if 'H' in found[1]:
            hot.add(found[2])
    return ''.join(f'{name}\n' + (f'HSP{name}->**(**)**\n' if name in hot else '') for name in sorted(classes))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--apk', type=Path, required=True)
    parser.add_argument('--fixture', type=Path, required=True)
    parser.add_argument('--benchmark', type=Path, default=ROOT / 'openfactor/benchmark/build/outputs/apk/debug/benchmark-debug.apk')
    args = parser.parse_args()
    device = Device(args.serial)
    prepare(device)
    stop_the_clock(device, (args.fixture / 'today').read_text())
    install(device, args.apk, args.benchmark, args.fixture)
    launch(device)
    device.shell(f'rm -rf {RESULTS}/*')
    out = device.shell(f'am instrument -w -r -e disposable true -e record true -e class {BENCHMARK}.ProfileRecorder '
                       f'-e androidx.benchmark.suppressErrors EMULATOR,NOT-PROFILEABLE,LOW-BATTERY,DEBUGGABLE,UNLOCKED '
                       f'{BENCHMARK}/androidx.test.runner.AndroidJUnitRunner', timeout=3_600, check=False)
    recorded = device.shell(f'cat {RESULTS}/ProfileRecorder_record-baseline-prof.txt', check=False)
    if not recorded.startswith(('H', 'S', 'P', 'L')):
        raise SystemExit(out[-3_000:])
    PROFILE.write_text(rules(recorded))
    print(f'{PROFILE}: {PROFILE.read_text().count("->")} classes with busy code')


if __name__ == '__main__':
    main()
