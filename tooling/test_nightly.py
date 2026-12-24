import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import nightly


def release(tag, draft=False, prerelease=None):
    return {'tag_name': tag, 'draft': draft, 'prerelease': 'nightly' in tag if prerelease is None else prerelease}


class NightlyTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        patch = mock.patch.object(nightly, 'ROOT', self.root)
        patch.start()
        self.addCleanup(patch.stop)
        self.git('init', '-q', '-b', 'main')
        self.commit('app.kt', 'Release')
        self.git('tag', 'v1.2.0')

    def git(self, *command):
        identity = {f'GIT_{who}_{what}': 'test@example.com' for who in ('AUTHOR', 'COMMITTER') for what in ('NAME', 'EMAIL')}
        subprocess.run(['git', '-c', 'commit.gpgsign=false', '-c', 'tag.gpgsign=false', *command], cwd=self.root, check=True,
                       capture_output=True, env={**os.environ, **identity, 'GIT_CONFIG_GLOBAL': os.devnull})

    def commit(self, file, message):
        path = self.root / file
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(message)
        self.git('add', '-A')
        self.git('commit', '-q', '-m', message)

    def plan(self, *tags):
        return nightly.plan('1.2.0', [release(tag) for tag in ('v1.2.0', *tags)])[0]

    def test_android_installs_every_later_version_over_every_earlier_one(self):
        order = [nightly.stable_code('0.22.1'), nightly.code('0.22.1', 1), nightly.code('0.22.1', 999), nightly.stable_code('0.22.2'),
                 nightly.code('0.22.2', 1), nightly.stable_code('0.23.0'), nightly.code('0.99.99', 999), nightly.stable_code('1.0.0')]
        self.assertEqual(sorted(set(order)), order)
        self.assertLess(nightly.code('99.99.99', 999), 2_100_000_000)
        for version, number in (('0.100.0', 0), ('0.1.100', 0), ('0.1.0', 1000)):
            with self.assertRaises(SystemExit):
                nightly.code(version, number)

    def test_a_nightly_is_counted_from_the_stable_release_and_made_once(self):
        self.assertIsNone(self.plan())
        self.commit('app.kt', 'One')
        self.commit('app.kt', 'Two')
        self.assertEqual(2, self.plan())
        self.assertEqual(2, self.plan('v1.1.0-nightly.7'))
        self.git('tag', 'v1.2.0-nightly.2')
        self.assertIsNone(self.plan('v1.2.0-nightly.2'))
        self.commit('app.kt', 'Three')
        self.assertEqual(3, self.plan('v1.2.0-nightly.2'))

    def test_words_alone_make_no_nightly(self):
        self.commit('docs/words.md', 'Words')
        self.assertIsNone(self.plan())
        self.commit('app.kt', 'App')
        self.assertEqual(2, self.plan())

    def test_the_stable_release_comes_first(self):
        self.commit('app.kt', 'One')
        self.git('tag', 'v1.3.0')
        self.commit('app.kt', 'Two')
        old = release('v1.2.0')
        for unpublished in (release('v1.3.0', draft=True), release('v1.3.0', prerelease=True)):
            self.assertIsNone(nightly.plan('1.3.0', [old, unpublished])[0])
        self.assertEqual(1, nightly.plan('1.3.0', [old, release('v1.3.0')])[0])

    def test_an_older_release_gets_no_more_nightlies(self):
        self.commit('app.kt', 'One')
        self.assertIsNone(self.plan('v1.10.0'))
        self.assertIsNone(self.plan('v1.2.1'))
        self.assertEqual(1, self.plan('v1.1.9', 'media-pack-7'))

    def test_a_release_from_another_history_is_no_base(self):
        self.git('checkout', '-q', '--orphan', 'other')
        self.commit('app.kt', 'Rewritten')
        with self.assertRaises(SystemExit):
            self.plan()

    def test_a_shorter_main_is_never_published_as_newer(self):
        self.commit('app.kt', 'One')
        with self.assertRaises(SystemExit):
            self.plan('v1.2.0-nightly.10')

    def test_the_notes_link_the_app_and_say_what_is_in_it(self):
        self.commit(nightly.NEXT, 'See [how](../PERFORMANCE.md).')
        self.commit('app.kt', 'Faster (#7)')
        text = nightly.notes('1.2.0', 2, 'owner/app', 'https://ci')
        self.assertIn('https://github.com/owner/app/releases/download/v1.2.0-nightly.2/open-factor.apk', text)
        self.assertIn('](https://github.com/owner/app/blob/v1.2.0-nightly.2/docs/open-factor/PERFORMANCE.md)', text)
        self.assertIn('- Faster (#7) (', text)
        self.assertNotIn('- Release', text)


if __name__ == '__main__':
    unittest.main()
