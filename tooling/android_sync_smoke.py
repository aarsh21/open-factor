#!/usr/bin/env python3
"""Run a synthetic Android ↔ Go sync journey over real TLS on a disposable emulator."""
import argparse
import base64
from contextlib import contextmanager, ExitStack
import http.client
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import socket
import ssl
import subprocess
import tempfile
from threading import Thread
import time

ROOT = Path(__file__).resolve().parents[1]


class Proxy(BaseHTTPRequestHandler):
    port: int

    def forward(self):
        conn = http.client.HTTPConnection('127.0.0.1', self.port, timeout=20)
        try:
            data = self.rfile.read(int(self.headers.get('Content-Length', '0')))
            headers = {k: self.headers[k] for k in ('Content-Type', 'Authorization') if k in self.headers}
            conn.request(self.command, self.path, data, headers)
            response = conn.getresponse()
            body = response.read()
            self.send_response(response.status)
            self.send_header('Content-Type', 'application/json')
            self.send_header('Content-Length', str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        finally:
            conn.close()

    do_GET = do_DELETE = do_POST = forward

    def log_message(self, *_args):
        pass


@contextmanager
def fixture():
    """Isolated database and loopback-only TLS endpoint shared by the Android live tests."""
    with tempfile.TemporaryDirectory() as folder, ExitStack() as cleanup:
        tmp = Path(folder)
        server = tmp / 'openfactor'
        subprocess.run(['go', 'build', '-o', server, './cmd/openfactor'], cwd=ROOT / 'backend/server', check=True)
        with socket.socket() as reserved:
            reserved.bind(('127.0.0.1', 0))
            Proxy.port = reserved.getsockname()[1]
        config = dict(os.environ, OF_ADDR=f'127.0.0.1:{Proxy.port}', OF_DB=str(tmp / 'synthetic.db'))
        subprocess.run([server, 'user', 'add', 'synthetic'], env=config, input=b'disposable-integration-test\n', check=True)
        proc = subprocess.Popen([server, 'serve'], env=config)
        cleanup.callback(proc.wait, timeout=15)
        cleanup.callback(proc.terminate)
        for _ in range(50):
            if subprocess.run([server, 'healthcheck'], env=config, capture_output=True).returncode == 0:
                break
            if proc.poll() is not None:
                raise SystemExit('Temporary Go server exited.')
            time.sleep(.1)
        else:
            raise SystemExit('Temporary Go server did not become ready.')
        subprocess.run(['openssl', 'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-days', '1',
                        '-subj', '/CN=127.0.0.1', '-addext', 'subjectAltName=IP:127.0.0.1',
                        '-keyout', 'key.pem', '-out', 'cert.pem'], cwd=tmp, check=True, stderr=subprocess.DEVNULL)
        cert = base64.b64encode(ssl.PEM_cert_to_DER_cert((tmp / 'cert.pem').read_text())).decode()
        tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        tls.load_cert_chain(tmp / 'cert.pem', tmp / 'key.pem')
        proxy = cleanup.enter_context(ThreadingHTTPServer(('127.0.0.1', 0), Proxy))
        proxy.socket = tls.wrap_socket(proxy.socket, server_side=True)
        Thread(target=proxy.serve_forever, daemon=True).start()
        cleanup.callback(proxy.shutdown)
        yield tmp / 'synthetic.db', cert, proxy.server_port


def run(serial: str):
    if not serial.startswith('emulator-'):
        raise SystemExit('Supply a disposable emulator serial, not a physical phone.')
    env = dict(os.environ, ANDROID_SERIAL=serial)
    adb = Path(env['ANDROID_HOME']) / 'platform-tools' / 'adb'
    subprocess.run([adb, '-s', serial, 'get-state'], check=True)
    with fixture() as (_, cert, server_port), ExitStack() as cleanup:
        port = f'tcp:{server_port}'
        subprocess.run([adb, '-s', serial, 'reverse', '--no-rebind', port, port], check=True)
        cleanup.callback(subprocess.run, [adb, '-s', serial, 'reverse', '--remove', port])
        subprocess.run([
            './gradlew', ':app:connectedDebugAndroidTest', '--max-workers=3', '-PopenfactorMediaMode=source',
            '-PopenfactorVerificationBuild=true', '-Pandroid.testInstrumentationRunnerArguments.class=org.openfactor.app.SyncJourneyTest',
            f'-Pandroid.testInstrumentationRunnerArguments.ofSyncCert={cert}',
            f'-Pandroid.testInstrumentationRunnerArguments.ofSyncPort={server_port}',
        ], cwd=ROOT / 'openfactor', env=env, check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('serial', help='An empty disposable emulator, e.g. emulator-5554')
    run(parser.parse_args().serial)
