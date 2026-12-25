from datetime import date
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from xml.etree import ElementTree

sys.path[:0] = [str(Path(__file__).resolve().parent), str(Path(__file__).resolve().parent / 'performance')]
import compare
import fixture
import measure
import record_profile
from storage_snapshot import resolve_snapshot


class CompareTest(unittest.TestCase):
    def test_a_change_counts_only_when_the_runs_stand_apart(self):
        self.assertEqual('2.0× faster', compare.verdict([100, 101, 99, 100], [50, 51, 49, 50]))
        self.assertEqual('1.5× slower', compare.verdict([100, 101, 99, 100], [150, 151, 149, 150]))
        self.assertEqual('same', compare.verdict([100, 140, 80, 120], [90, 130, 85, 110]))
        self.assertEqual('same', compare.verdict([100, 100, 100, 100], [98, 98, 98, 98]))
        self.assertEqual('2.0× less', compare.verdict([100, 101, 99, 100], [50, 51, 49, 50], ('less', 'more')))
        self.assertEqual('-49.5', compare.verdict([50, 51, 50, 50], [.5, .4, .6, .5], compare.words('tabs.firstFoodLateMs')))
        # One slow run among several is the computer, not the app.
        self.assertEqual('same', compare.verdict([100, 100, 100, 100, 900], [101, 100, 100, 99, 100]))

    def test_passes_are_pooled(self):
        with tempfile.TemporaryDirectory() as folder:
            files = [Path(folder) / name for name in ('a.json', 'b.json')]
            files[0].write_text(json.dumps({'cold': [1, 2]}))
            files[1].write_text(json.dumps({'cold': [3], 'warm': [4]}))
            self.assertEqual({'cold': [1, 2, 3], 'warm': [4]}, compare.pool(files))
            self.assertIn('| cold | 2.0 (1.0–3.0) | 2.0 (1.0–3.0) | same |', compare.table(compare.pool(files), compare.pool(files)))


class MeasureTest(unittest.TestCase):
    def test_the_journeys_run_only_when_a_script_that_replaces_the_app_starts_them(self):
        class Device:
            def shell(self, command, **_):
                self.last = command
                return ''
        device = Device()
        measure.journeys(device, ['StartupBenchmark#cold'], 1)
        self.assertIn(' -e disposable true ', device.last)
        sources = Path(__file__).resolve().parent.parent / 'openfactor/benchmark/src/main/java'
        tests = [file for file in sources.rglob('*.kt') if '@Test' in file.read_text()]
        self.assertGreaterEqual(len(tests), 3)
        for file in tests:
            self.assertIn('requireDisposable()', file.read_text(), file.name)

    def test_a_skipped_test_is_not_a_failed_journey(self):
        skipped = 'INSTRUMENTATION_STATUS: stack=org.junit.AssumptionViolatedException: got: <false>\n\tat org.junit.Assume.assumeThat(Assume.java:106)\nINSTRUMENTATION_STATUS_CODE: -4\n'
        broken = 'INSTRUMENTATION_STATUS: stack=java.lang.IllegalStateException: No "Log set"\n\tat App.find(App.kt:9)\nINSTRUMENTATION_STATUS_CODE: -2\n'
        self.assertEqual([], measure.failed(skipped))
        self.assertEqual(['java.lang.IllegalStateException: No "Log set"\n\tat App.find(App.kt:9)'], measure.failed(skipped + broken))


class ProfileTest(unittest.TestCase):
    def test_a_class_is_named_once_and_generated_names_are_left_out(self):
        recorded = 'HSPLa/One;->draw(I)V\nPLa/One;->rare()V\nLa/One;\nSPLa/Two;->start()V\nHPLa/One$$ExternalSyntheticLambda3;->invoke()V\n'
        self.assertEqual('La/One;\nHSPLa/One;->**(**)**\nLa/Two;\n', record_profile.rules(recorded))


class FixtureTest(unittest.TestCase):
    def test_a_long_history_is_divided_the_way_the_app_does_it(self):
        self.assertEqual([[0, 1, 2], list(range(3, 35)), list(range(35, 67))], fixture.divided(list(range(67))))
        self.assertEqual([list(range(32))], fixture.divided(list(range(32))))
        self.assertEqual([], fixture.divided([]))

    def test_the_files_are_ones_the_app_can_open_and_the_same_every_time(self):
        with tempfile.TemporaryDirectory() as folder:
            for name in ('one', 'two'):
                fixture.write(Path(folder) / name, 'new', date(2026, 5, 4), '99.0.0')
            one, two = ({file.relative_to(root).as_posix(): file.read_bytes() for file in root.rglob('*') if file.is_file()}
                        for root in (Path(folder) / 'one', Path(folder) / 'two'))
            self.assertEqual(one, two)
            text = ElementTree.fromstring(one['shared_prefs/open_factor.xml']).findtext("string[@name='data']")
            data = resolve_snapshot(json.loads(text), one.__getitem__)
            self.assertEqual(6, len(data['history']))
            self.assertEqual({'2026-04', '2026-05'}, set(data['storageFood']))
            for key in data['storageFood'].values():
                raw = next(content for name, content in one.items() if name.endswith(f'{key}.json'))
                self.assertEqual(key, hashlib.sha256(raw).hexdigest())


if __name__ == '__main__':
    unittest.main()
