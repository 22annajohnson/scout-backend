#!/usr/bin/env python3
"""Upload only the three bundled fictional JPEGs; emit reviewed SQL, never execute it."""
import argparse
import getpass
import hashlib
import json
import os
from pathlib import Path
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
PROJECT = 'https://lrcpifrphqymisfdltue.supabase.co'
BUCKET = 'scout-development-photos'
LIMIT = 2097152


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def assets():
    result = []
    for index in range(1, 4):
        body = (ROOT / f'db/development/swipe-photos/photo-{index}.jpg').read_bytes()
        if not body.startswith(b'\xff\xd8') or not 4 <= len(body) <= LIMIT:
            raise ValueError('Invalid bundled JPEG')
        digest = hashlib.sha256(body).hexdigest()
        result.append((f'development/{digest}.jpg', digest, body))
    return result


def request(secret, method, path, body=None, content_type='application/json'):
    req = urllib.request.Request(PROJECT + '/storage/v1/' + path, data=body, method=method,
                                 headers={'apikey': secret, 'Content-Type': content_type})
    try:
        with urllib.request.build_opener(NoRedirect()).open(req, timeout=20) as response:
            data = response.read(LIMIT + 1)
            if len(data) > LIMIT:
                raise ValueError('Storage response exceeds limit')
            return response.status, response.headers.get_content_type(), data
    except urllib.error.HTTPError as error:
        # Never print provider bodies, request headers, or keys.
        body = error.read(8192)
        error.close()
        return error.code, '', body


def missing_object(status, body):
    if status == 404:
        return True
    # Storage versions can wrap a missing object as HTTP 400 with a typed 404 payload.
    if status == 400:
        try:
            failure = json.loads(body)
            return failure.get('code') == 'NoSuchKey' or str(failure.get('statusCode')) == '404'
        except (ValueError, AttributeError):
            return False
    return False


def upload(secret, images):
    status, _, body = request(secret, 'GET', 'bucket/' + BUCKET)
    if status == 404:
        status, _, _ = request(secret, 'POST', 'bucket', json.dumps({
            'id': BUCKET, 'name': BUCKET, 'public': False,
            'file_size_limit': LIMIT, 'allowed_mime_types': ['image/jpeg']}).encode())
        if status not in (200, 201):
            raise ValueError(f'Private bucket creation failed (HTTP {status})')
        status, _, body = request(secret, 'GET', 'bucket/' + BUCKET)
    if status != 200:
        raise ValueError(f'Bucket verification failed (HTTP {status})')
    bucket = json.loads(body)
    if bucket.get('public') is not False or bucket.get('file_size_limit') != LIMIT or bucket.get('allowed_mime_types') != ['image/jpeg']:
        raise ValueError('Bucket must be private, JPEG-only, with a 2 MiB limit; existing settings were not changed')
    for key, digest, image in images:
        path = 'object/authenticated/' + BUCKET + '/' + key
        status, mime, data = request(secret, 'GET', path)
        if missing_object(status, data):
            status, _, _ = request(secret, 'POST', 'object/' + BUCKET + '/' + key, image, 'image/jpeg')
            if status not in (200, 201):
                raise ValueError(f'Photo upload failed (HTTP {status}); safe to retry')
            status, mime, data = request(secret, 'GET', path)
        if status != 200 or mime != 'image/jpeg' or data != image or hashlib.sha256(data).hexdigest() != digest:
            raise ValueError('Uploaded photo verification failed; no SQL generated')


def sql(images, rollback=False):
    lines = ['-- Development project lrcpifrphqymisfdltue only. Review before execution.',
             '-- V005 required. Stable IDs; existing decisions and matches are untouched.', 'BEGIN;']
    for index, name in enumerate(['Demo player A', 'Demo player B', 'Demo player C'], 1):
        user = f'70000000-0000-4000-8000-{index:012d}'
        candidate = f'71000000-0000-4000-8000-{index:012d}'
        if not rollback:
            lines.append(f"INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES ('{user}','{name}',28,'pickleball') ON CONFLICT (user_id) DO NOTHING;")
            lines.append(f"INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,introduction,sport_id,development_profile,published) VALUES ('{candidate}','{user}','{name}',28,'Fictional player for testing photo browsing and swipes.','pickleball',true,true) ON CONFLICT (candidate_id) DO NOTHING;")
        lines.append(f"DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM app.swipe_profile WHERE candidate_id='{candidate}' AND user_id='{user}' AND development_profile AND name='{name}') THEN RAISE EXCEPTION 'Expected fictional profile missing or changed'; END IF; END $$;")
        for position, (key, digest, image) in enumerate(images):
            photo = f'72000000-0000-4000-8000-{index * 10 + position:012d}'
            # Abort on collisions or changed images. Never replace unrelated/private data.
            lines.append(f"DO $$ BEGIN IF EXISTS (SELECT 1 FROM app.swipe_photo WHERE photo_id='{photo}' AND (candidate_id<>'{candidate}' OR position<>{position} OR (jpeg=decode('{image.hex()}','hex') OR (object_key='{key}' AND object_sha256='{digest}' AND object_bytes={len(image)})) IS NOT TRUE)) THEN RAISE EXCEPTION 'Photo differs from reviewed seed'; END IF; END $$;")
            if rollback:
                lines.append(f"UPDATE app.swipe_photo SET jpeg=decode('{image.hex()}','hex'),object_key=NULL,object_sha256=NULL,object_bytes=NULL WHERE candidate_id='{candidate}' AND photo_id='{photo}';")
            else:
                lines.append(f"INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg,object_key,object_sha256,object_bytes) VALUES ('{candidate}','{photo}',{position},'Fictional development photo {position + 1}',NULL,'{key}','{digest}',{len(image)}) ON CONFLICT (candidate_id,photo_id) DO UPDATE SET jpeg=NULL,object_key=EXCLUDED.object_key,object_sha256=EXCLUDED.object_sha256,object_bytes=EXCLUDED.object_bytes;")
    lines.append('COMMIT;')
    return '\n'.join(lines) + '\n'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--upload', action='store_true', help='Create/verify the private dev bucket and upload three images')
    parser.add_argument('--output', type=Path, required=True, help='SQL output after verified uploads; never executed')
    parser.add_argument('--rollback-output', type=Path, required=True)
    args = parser.parse_args()
    if not args.upload:
        parser.error('Explicit --upload required; this writes three objects to the development project')
    if args.output.resolve() == args.rollback_output.resolve():
        parser.error('Output paths must differ')
    secret = os.environ.get('SUPABASE_STORAGE_SECRET_KEY') or getpass.getpass('Development Supabase secret key (hidden): ')
    if not secret.startswith('sb_secret_'):
        parser.error('Use a development server secret key, never the publishable key')
    images = assets()
    try:
        upload(secret, images)
        args.output.write_text(sql(images))
        args.rollback_output.write_text(sql(images, rollback=True))
    except (ValueError, OSError, urllib.error.URLError) as error:
        raise SystemExit('Storage preparation failed; no database changes. Check bucket/configuration and retry.') from None
    print('Verified three private JPEGs. Forward and rollback SQL written for review; neither was executed.')


if __name__ == '__main__':
    main()
