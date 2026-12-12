import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location('profile_seed',Path(__file__).resolve().parents[1]/'profile_seed.py')
seed=importlib.util.module_from_spec(spec);spec.loader.exec_module(seed)
class ProfileSeedTests(unittest.TestCase):
    def test_repeatable_thirty_profiles_and_explicit_guard(self):
        a=seed.seed();self.assertEqual(a,seed.seed())
        self.assertEqual(a.count('INSERT INTO app.development_seed_player('),30)
        self.assertEqual(a.count('SELECT app.publish_player_profile();'),30)
        self.assertIn('Refusing to overwrite an unregistered user',a)
        self.assertIn('Refusing to overwrite a real profile',a)
        self.assertNotIn('DELETE FROM app.swipe_action',a)
        with self.assertRaises(ValueError):seed.seed(project='production')
        with self.assertRaises(ValueError):seed.seed(latitude=float('nan'))
    def test_reset_only_registered_pairs_no_profiles_or_auth(self):
        sql=seed.reset('10000000-0000-4000-8000-000000000001')
        self.assertIn('app.development_seed_player',sql)
        self.assertNotIn('DELETE FROM app.starter_profile',sql)
        self.assertNotIn('DELETE FROM app.player_profile',sql)
        self.assertNotIn('auth.users',sql)
        self.assertIn('SELECT app.seed_profile_incoming',sql)
