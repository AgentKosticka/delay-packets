import pathlib
import tempfile
import unittest
from unittest.mock import patch

import smoke


class SmokeRunnerTest(unittest.TestCase):
    def test_silent_asset_allowlist(self):
        allowed = ['minecraft/lang/en_au.json', 'minecraft/font/unifont.zip', 'icons/icon_32x32.png']
        banned = ['minecraft/sounds/records/11.ogg', 'minecraft/sounds.json.ogg',
                  'minecraft/music/index.json', 'minecraft/sounds/hidden.png',
                  'minecraft/unknown.zip', 'audio.wav', 'minecraft/sounds/test.mp3',
                  'minecraft/custom.opus']
        self.assertTrue(all(map(smoke.permitted_asset, allowed)))
        self.assertFalse(any(map(smoke.permitted_asset, banned)))

    def test_fabric_library_overrides_vanilla(self):
        with tempfile.TemporaryDirectory() as tmp:
            game = {'libraries': [{'name': 'g.test:a:1', 'downloads': {'artifact': {'path': 'old.jar', 'url': 'https://old.example'}}},
                                  {'name': 'g.test:b:1', 'rules': [{'action': 'allow', 'os': {'name': 'windows'}}]}]}
            fabric = {'libraries': [{'name': 'g.test:a:2', 'url': 'https://repo.example/'}]}
            jobs, cp, native = smoke.library_jobs(game, fabric, pathlib.Path(tmp))
            self.assertEqual(len(jobs), 1)
            self.assertEqual(jobs[0][0]['url'], 'https://repo.example/g/test/a/2/a-2.jar')
            self.assertEqual(cp[0].name, 'a-2.jar')
            self.assertEqual(native, [])

    def test_launcher_arguments_exclude_demo_multiplayer_and_windows(self):
        args = ['--username', '${auth_player_name}',
                {'rules': [{'action': 'allow', 'features': {'is_demo_user': True}}], 'value': '--demo'},
                {'rules': [{'action': 'allow', 'features': {'is_quick_play_multiplayer': True}}], 'value': '--quickPlayMultiplayer'},
                {'rules': [{'action': 'allow', 'os': {'name': 'windows'}}], 'value': '--windows'}]
        self.assertEqual(smoke.substitute(args, {'auth_player_name': 'DelayProbe'}), ['--username', 'DelayProbe'])

    def test_disposable_options_skip_first_run(self):
        with tempfile.TemporaryDirectory() as tmp:
            game = pathlib.Path(tmp)
            smoke.write_test_options(game, 5141)
            options = dict(line.split(':', 1) for line in (game / 'options.txt').read_text().splitlines())
            self.assertEqual(options['version'], '5141')
            self.assertEqual(options['onboardAccessibility'], 'false')
            self.assertEqual(options['tutorialStep'], 'none')
            self.assertEqual(options['soundCategory_master'], '0.0')

    def test_asset_index_is_filtered_and_content_addressed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = pathlib.Path(tmp)
            fake = {'assetIndex': {'id': '1'}}
            sha1 = 'a' * 40
            def descriptor(spec, path):
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text('{"objects":{"minecraft/lang/en_au.json":{"hash":"'+ sha1 +'","size":3},"minecraft/sounds/test.ogg":{"hash":"'+'b'*40+'","size":5}}}')
                return path
            with patch.object(smoke, 'descriptor', side_effect=descriptor), patch.object(smoke, 'download_jobs') as download:
                smoke.asset_setup(fake, root)
            jobs = download.call_args.args[0]
            self.assertEqual(len(jobs), 1)
            self.assertEqual(jobs[0][0]['sha1'], sha1)
            self.assertEqual(list(smoke.load_json(root/'assets/indexes/1.json')['objects']), ['minecraft/lang/en_au.json'])


if __name__ == '__main__':
    unittest.main()
