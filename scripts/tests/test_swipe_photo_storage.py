import importlib.util
import json
from pathlib import Path
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location('photo_storage', Path(__file__).resolve().parents[1] / 'swipe_photo_storage.py')
storage = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(storage)


class PhotoStorageTests(unittest.TestCase):
    def test_missing_object_is_not_an_arbitrary_provider_failure(self):
        self.assertTrue(storage.missing_object(404, b''))
        self.assertTrue(storage.missing_object(400, b'{"statusCode":"404"}'))
        self.assertTrue(storage.missing_object(400, b'{"code":"NoSuchKey"}'))
        self.assertFalse(storage.missing_object(400, b'{"code":"AccessDenied"}'))
        self.assertFalse(storage.missing_object(403, b''))
        self.assertFalse(storage.missing_object(400, b'not json'))

    def test_existing_verified_objects_are_not_overwritten(self):
        images = storage.assets()
        bucket = json.dumps({'public': False, 'file_size_limit': storage.LIMIT, 'allowed_mime_types': ['image/jpeg']}).encode()
        with patch.object(storage, 'request', side_effect=[(200, 'application/json', bucket)] + [(200, 'image/jpeg', image) for _, _, image in images]) as request:
            storage.upload('sb_secret_test', images)
            self.assertEqual(request.call_count, 4)
            self.assertTrue(all(call.args[1] == 'GET' for call in request.call_args_list))

    def test_public_bucket_and_wrong_bytes_stop_preparation(self):
        with patch.object(storage, 'request', return_value=(200, '', b'{"public":true}')):
            with self.assertRaises(ValueError):
                storage.upload('sb_secret_test', storage.assets())
        bucket = json.dumps({'public': False, 'file_size_limit': storage.LIMIT, 'allowed_mime_types': ['image/jpeg']}).encode()
        with patch.object(storage, 'request', side_effect=[(200, '', bucket), (200, 'image/jpeg', b'wrong')]):
            with self.assertRaises(ValueError):
                storage.upload('sb_secret_test', storage.assets())

    def test_new_bucket_uploads_then_reads_each_object(self):
        images = storage.assets()
        bucket = json.dumps({'public': False, 'file_size_limit': storage.LIMIT, 'allowed_mime_types': ['image/jpeg']}).encode()
        responses = [(404, '', b''), (200, '', b''), (200, '', bucket)]
        for _, _, image in images:
            responses += [(404, '', b''), (200, '', b''), (200, 'image/jpeg', image)]
        with patch.object(storage, 'request', side_effect=responses) as request:
            storage.upload('sb_secret_test', images)
            self.assertEqual(request.call_count, 12)

    def test_sql_is_scoped_and_has_explicit_rollback(self):
        forward = storage.sql(storage.assets())
        rollback = storage.sql(storage.assets(), rollback=True)
        self.assertEqual(forward.count('INSERT INTO app.swipe_photo'), 9)
        self.assertEqual(rollback.count('UPDATE app.swipe_photo SET jpeg='), 9)
        self.assertIn('IS NOT TRUE', forward)
        self.assertNotIn('DELETE', forward + rollback)
        self.assertNotIn('UPDATE app.swipe_action', forward + rollback)
        self.assertNotIn('storage.objects', forward + rollback)


if __name__ == '__main__':
    unittest.main()
