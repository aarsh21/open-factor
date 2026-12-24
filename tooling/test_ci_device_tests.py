import io
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock
import xml.etree.ElementTree as ET

sys.path.insert(0, str(Path(__file__).resolve().parent))
import ci_app_unchanged
import run_device_tests
from run_device_tests import Report


def step(name, code, total=2, **extra):
    fields = {'class': 'org.openfactor.app.SomeTest', 'test': name, 'numtests': total, **extra}
    return [f'INSTRUMENTATION_STATUS: {key}={value}' for key, value in fields.items()] + [f'INSTRUMENTATION_STATUS_CODE: {code}']


def read(*lines):
    report = Report()
    for second, line in enumerate('\n'.join(lines).split('\n')):
        report.feed(line + '\r\n', second)
    return report


DONE = ['INSTRUMENTATION_RESULT: stream=', '', 'OK (2 tests)', 'INSTRUMENTATION_CODE: -1']


class ReportTest(unittest.TestCase):
    def test_a_complete_run_passes_and_counts_skipped_tests(self):
        report = read(*step('a', 1), *step('a', 0), *step('b', 1), *step('b', -4), *DONE)
        self.assertEqual([], report.problems())
        self.assertEqual(['passed', 'skipped'], [test.outcome for test in report.tests])

    def test_a_failure_keeps_its_whole_trace_and_is_written(self):
        report = read(*step('a', 1), *step('a', -2, stack='java.lang.AssertionError: no\n\tat one\x07\n\tat two'), *step('b', 1), *step('b', 0), *DONE)
        self.assertEqual(['org.openfactor.app.SomeTest.a failed'], report.problems())
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder, 'report.xml')
            report.write_junit(path, 'suite')
            root = ET.parse(path).getroot()
        self.assertEqual(('2', '1'), (root.get('tests'), root.get('failures')))
        self.assertIn('\tat two', root.find('.//failure').text)

    def test_nothing_short_of_a_complete_run_passes(self):
        crash = ['INSTRUMENTATION_RESULT: shortMsg=Process crashed.', 'INSTRUMENTATION_CODE: 0']
        cases = {
            'the app crashed': [*step('a', 1), *step('a', 0), *step('b', 1), *crash],
            'Android died': [*step('a', 1), 'INSTRUMENTATION_ABORTED: System has crashed.'],
            'a test went missing': [*step('a', 1), *step('a', 0), *DONE],
            'no tests at all': ['INSTRUMENTATION_CODE: -1'],
            'nothing was installed': ['INSTRUMENTATION_FAILED: org.openfactor.app.test/x'],
            'silence': [],
            'another test ended': [*step('a', 1), *step('b', 0), *step('b', 1), *step('b', 0), *DONE],
            'one test ended twice': [*step('a', 1), *step('a', 0), *step('a', 0), *step('b', 1), *step('b', 0), *DONE],
            'one test ran twice instead of two': [*step('a', 1), *step('a', 0), *step('a', 1), *step('a', 0), *DONE],
            'the total changed': [*step('a', 1, 3), *step('a', 0, 3), *step('b', 1), *step('b', 0), *DONE],
            'the total was nothing at first': [*step('a', 1, 0), *step('a', 0, 0), *step('b', 1), *step('b', 0), *DONE],
            'everything was skipped': [*step('a', 1), *step('a', -4), *step('b', 1), *step('b', -3), *DONE],
        }
        for name, lines in cases.items():
            with self.subTest(name):
                self.assertTrue(read(*lines).problems())


class RetryTest(unittest.TestCase):
    """Only the death of Android itself earns a second run, and never one that hides a failure."""
    passed = [*step('a', 1), *step('a', 0), *step('b', 1), *step('b', 0), *DONE]
    died = [*step('a', 1), *step('a', 0), *step('b', 1), 'INSTRUMENTATION_ABORTED: System has crashed.']
    failed_then_died = [*step('a', 1), *step('a', -2, stack='no'), *step('b', 1), 'INSTRUMENTATION_ABORTED: System has crashed.']

    def outcome(self, runs, android):
        runs, android = iter(runs), iter(android)
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(sys, 'argv', ['run', '--apks', folder, '--output', folder]), \
                mock.patch.object(run_device_tests, 'find_apks', return_value=[]), mock.patch('sys.stdout', io.StringIO()), \
                mock.patch.multiple(run_device_tests.Device, install=mock.DEFAULT, await_android=mock.DEFAULT,
                                    android=lambda _: next(android), test=lambda *_: read(*next(runs))):
            return run_device_tests.main(), len(list(runs))

    def test_android_dying_is_tried_once_more(self):
        self.assertEqual((0, 0), self.outcome([self.died, self.passed], ['1', '2', '2']))
        self.assertEqual((1, 0), self.outcome([self.died, self.died], ['1', '2', '2']))

    def test_the_app_crashing_or_a_failure_is_not(self):
        self.assertEqual((1, 1), self.outcome([self.died, self.passed], ['1', '1']))
        self.assertEqual((1, 1), self.outcome([self.failed_then_died, self.passed], ['1', '2']))


class UnchangedTest(unittest.TestCase):
    def test_only_words_leave_the_app_unchanged(self):
        for path in ('docs/open-factor/BUILDING.md', 'site/build.py', 'promo/film/a.ts', 'README.md'):
            self.assertTrue(ci_app_unchanged.is_words(path), path)
        for path in ('openfactor/app/build.gradle.kts', 'openfactor/README.md', 'tooling/x.py', 'contracts/sync/v1/a.json',
                     'backend/media/video-index.json', '.github/workflows/open-factor-android.yml', 'LICENSE', 'docsite/x'):
            self.assertFalse(ci_app_unchanged.is_words(path), path)

    def answer(self, folder, last):
        """Compares a real clone against [last], the commit GitHub would name."""
        real = subprocess.run

        def run(command, **options):
            if command[0] == 'gh':
                return mock.Mock(stdout='[]' if last is None else f'[{{"headSha": "{last}", "url": "https://example.com"}}]')
            return real(command, cwd=folder, **options)
        out = Path(folder, '..', 'out').resolve()
        out.write_text('')
        with mock.patch.dict(os.environ, GITHUB_REPOSITORY='a/b', GITHUB_OUTPUT=str(out), GITHUB_STEP_SUMMARY=os.devnull), \
                mock.patch.object(ci_app_unchanged.subprocess, 'run', run), mock.patch('sys.stdout', io.StringIO()):
            ci_app_unchanged.main()
        return out.read_text().strip()

    def test_a_shallow_clone_is_compared_with_the_commit_that_passed(self):
        with tempfile.TemporaryDirectory() as folder:
            origin, clone = Path(folder, 'origin'), Path(folder, 'clone')
            origin.mkdir()

            def git(*command):
                return subprocess.run(['git', '-c', 'user.name=t', '-c', 'user.email=t@example.com', *command],
                                      cwd=origin, check=True, capture_output=True, text=True).stdout.strip()

            def commit(path):
                file = origin / path
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(path)
                git('add', '-A')
                git('commit', '-qm', path)
                return git('rev-parse', 'HEAD')
            git('init', '-q')
            git('config', 'uploadpack.allowAnySHA1InWant', 'true')
            old, app = commit('README.md'), commit('openfactor/app/a.kt')
            commit('docs/a.md')
            real = subprocess.run
            real(['git', 'clone', '-q', '--depth=1', origin.as_uri(), str(clone)], check=True)
            self.assertEqual('unchanged=true', self.answer(clone, app))
            self.assertEqual('unchanged=false', self.answer(clone, old))
            self.assertEqual('unchanged=false', self.answer(clone, None))
            self.assertEqual('unchanged=false', self.answer(clone, 'f' * 40))


if __name__ == '__main__':
    unittest.main()
