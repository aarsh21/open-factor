"""ADB orchestration limited to new verification installs on disposable emulators."""
import json
import os
from pathlib import Path
import re
import subprocess as sp
import time
from uuid import uuid4

PACKAGE = 'org.openfactor.app.verification'
RUNNER = f'{PACKAGE}.test/androidx.test.runner.AndroidJUnitRunner'
APK = Path(__file__).resolve().parents[2] / 'openfactor/app/build/outputs/apk'
ADB = Path(os.environ['ANDROID_HOME']) / 'platform-tools/adb'


class Phone:
    def __init__(self, serial, folder, name, port):
        if not re.fullmatch(r'emulator-\d+', serial):
            raise ValueError('Only use disposable emulator serials')
        self.adb = [ADB, '-s', serial]
        self.folder = folder
        self.name = name
        self.port = f'tcp:{port}'
        self.video = f'/sdcard/sync-{uuid4().hex}.mp4'
        self.runners = []

    def run(self, *args, check=True):
        return sp.run([*self.adb, *args], capture_output=True, text=True, check=check, timeout=60).stdout.strip()

    def install(self, cleanup):
        packages = self.run('shell', 'pm', 'list', 'packages', PACKAGE)
        if packages:
            raise RuntimeError(f'{self.name}: verification package already installed. Use fresh emulators.')
        for package, relative in [(PACKAGE, 'debug/app-debug.apk'), (PACKAGE + '.test', 'androidTest/debug/app-debug-androidTest.apk')]:
            artifact = APK / relative
            metadata = json.loads(artifact.with_name('output-metadata.json').read_text())
            if metadata['applicationId'] != package or metadata['elements'][0]['outputFile'] != artifact.name:
                raise RuntimeError('Rebuild both APKs with -PopenfactorVerificationBuild=true')
            self.run('install', '-g', '-t', artifact)
            cleanup.callback(self.run, 'uninstall', package, check=False)
        self.connect()
        cleanup.callback(self.disconnect, False)
        cleanup.callback(self.stop)

    def connect(self):
        self.run('reverse', '--no-rebind', self.port, self.port)

    def disconnect(self, check=True):
        self.run('reverse', '--remove', self.port, check=check)
        if check and self.port in self.run('reverse', '--list'):
            raise RuntimeError('Could not disconnect the server')

    def start(self, role, cert, weight, reps):
        with (self.folder / f'{role}.log').open('w') as log:
            self.runner = sp.Popen([*self.adb, 'shell', 'am', 'instrument', '-w', '-e', 'class',
                                    'org.openfactor.app.TwoPhoneSyncTest', '-e', 'ofRole', role,
                                    '-e', 'ofWeight', weight, '-e', 'ofReps', reps,
                                    '-e', 'ofSyncCert', cert, '-e', 'ofSyncPort', self.port[4:], RUNNER],
                                   stdout=log, stderr=sp.STDOUT)
            self.runners.append(self.runner)

    def stop(self):
        self.run('shell', 'am', 'force-stop', PACKAGE)
        for runner in self.runners:
            runner.wait(timeout=15)

    def pid(self):
        return self.run('shell', 'pidof', PACKAGE, check=False)

    def gate(self, name):
        self.run('shell', 'run-as', PACKAGE, 'touch', f'files/gate-{name}')

    def wait(self, name, timeout=60):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if self.runner.poll() is not None:
                raise RuntimeError(f'{self.name}: instrumentation exited before {name}; check logs')
            path = f'files/proof-{name}'
            if self.run('shell', 'run-as', PACKAGE, 'ls', path, check=False) == path:
                return self.run('shell', 'run-as', PACKAGE, 'cat', path)
            time.sleep(.25)
        raise TimeoutError(f'{self.name}: {name}')

    def capture(self, cleanup):
        self.started = time.monotonic()
        self.recorder = sp.Popen([*self.adb, 'shell', 'screenrecord', '--bit-rate', '6500000', self.video])
        cleanup.callback(self.finish)

    def finish(self):
        if self.recorder.poll() is None:
            self.run('shell', f'pkill -INT -f "^screenrecord .*{self.video}$"', check=False)
            self.recorder.wait(timeout=15)
        self.run('pull', self.video, self.folder / f'{self.name}.mp4')
        self.run('shell', 'rm', self.video)
