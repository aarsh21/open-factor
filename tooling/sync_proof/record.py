"""Record two fresh Android emulators and check both stores against a real Go server."""
import argparse
from contextlib import ExitStack, closing
import hashlib
import json
from pathlib import Path
import sqlite3
import sys
import time

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from android_sync_smoke import fixture
from sync_proof.phone import Phone, APK


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def server_row(db, expected):
    with closing(sqlite3.connect(f'{db.as_uri()}?mode=ro', uri=True)) as connection:
        rows = connection.execute('SELECT workout_id, version, workout FROM sync_records').fetchall()
        receipts, = connection.execute('SELECT COUNT(*) FROM sync_receipts').fetchone()
    require(len(rows) == expected == receipts, f'Expected {expected} records and receipts')
    if not rows:
        return None
    (workout_id, version, body), = rows
    workout = json.loads(body)
    require(workout_id == workout['id'] and version == 1, 'Unexpected ID or version')
    exercise, = workout['exercises']
    logged, = exercise['sets']
    require(logged['completed'], 'Incomplete set')
    return {key: workout[key] for key in ('id', 'startedAt', 'finishedAt')} | {
        'setId': logged['id'], 'weightKg': logged['weightKg'], 'reps': logged['reps']}


def record(args):
    require(args.first != args.second, 'Provide distinct emulators')
    folder = args.output.resolve()
    folder.mkdir(parents=True)
    results = {'apkSHA256': hashlib.sha256((APK / 'debug/app-debug.apk').read_bytes()).hexdigest()}
    with fixture() as (db, cert, port), ExitStack() as cleanup:
        a = Phone(args.first, folder, 'A', port)
        b = Phone(args.second, folder, 'B', port)
        for phone in (a, b):
            phone.install(cleanup)
            phone.start(phone.name, cert, args.weight, args.reps)
        for phone in (a, b):
            phone.wait('connected')
        a.disconnect()
        server_row(db, 0)
        a.capture(cleanup)
        b.capture(cleanup)

        def mark(event):
            elapsed = round(time.monotonic() - a.started, 3)
            print(elapsed, event, flush=True)
            results.setdefault('timeline', {})[event] = elapsed
            (folder / 'evidence.json').write_text(json.dumps(results, indent=2) + '\n')

        results['secondRecorderOffset'] = round(b.started - a.started, 3)
        time.sleep(2)
        mark('endpointDisconnected')
        b.gate('begin')
        b.wait('empty')
        mark('secondPhoneEmpty')
        a.gate('begin')
        results['offline'] = json.loads(a.wait('saved'))
        server_row(db, 0)
        mark('savedWithZeroRemoteRows')
        time.sleep(2)
        results['pidBefore'] = a.pid()
        require(results['pidBefore'], 'Process not running')
        a.stop()
        require(not a.pid(), 'Process survived force-stop')
        mark('forceStopped')
        time.sleep(.8)
        a.start('restart', cert, args.weight, args.reps)
        results['reopened'] = json.loads(a.wait('reopened'))
        results['pidAfter'] = a.pid()
        require(results['pidAfter'] and results['pidAfter'] != results['pidBefore'], 'Expected a new process')
        require(results['offline'] == results['reopened'], 'Reopened record changed')
        mark('reopenedOffline')
        time.sleep(1.5)
        a.gate('pending')
        a.wait('queued')
        server_row(db, 0)
        mark('onePendingZeroRemoteRows')
        time.sleep(2)
        a.connect()
        mark('endpointRestored')
        a.gate('retry')
        results['afterUpload'] = json.loads(a.wait('uploaded'))
        results['server'] = server_row(db, 1)
        mark('oneRemoteRow')
        time.sleep(1.5)
        a.gate('show')
        b.gate('fetch')
        results['phoneA'] = json.loads(a.wait('shown'))
        results['phoneB'] = json.loads(b.wait('shown'))
        mark('bothPhonesShowingWorkout')
        require(all(results[key] == results['offline'] for key in ('phoneA', 'phoneB', 'afterUpload', 'server')),
                'Workout ID, timestamps, set ID, weight or reps differ')
        require(server_row(db, 1) == results['server'], 'Unexpected duplicate or edit')
        time.sleep(4)
        mark('verified')
        for phone in (a, b):
            phone.gate('done')
            require(phone.runner.wait(timeout=30) == 0, 'Instrumentation failed')
        for role in ('B', 'restart'):
            require('OK (1 test)' in (folder / f'{role}.log').read_text(), f'{role} failed')
    print('PASS: one durable workout, one receipt, two matching Android stores')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('first')
    parser.add_argument('second')
    parser.add_argument('output', type=Path)
    parser.add_argument('--weight', default='82.5', choices=['82.5', '67.5', '72.5'])
    parser.add_argument('--reps', default='8', choices=['6', '8', '10'])
    record(parser.parse_args())
