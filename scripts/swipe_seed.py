#!/usr/bin/env python3
"""Print a development-only seed for review. Never connects to or changes a database."""
from pathlib import Path
import argparse
import hashlib

ROOT = Path(__file__).resolve().parents[1]

def seed():
    photos = [(ROOT / f'db/development/swipe-photos/photo-{i}.jpg').read_bytes() for i in range(1, 4)]
    if any(not image.startswith(b'\xff\xd8') or len(image) > 2097152 for image in photos):
        raise ValueError('Expected bounded JPEG seed assets')
    lines = ['-- DEVELOPMENT ONLY: Supabase project lrcpifrphqymisfdltue.',
             '-- Review before running as migration owner after V001, V002, V003.',
             '-- Fictional profiles; does not create Supabase Auth users or change real users.',
             '-- Existing pass/like decisions are deliberately not reset.', 'BEGIN;']
    for index, name in enumerate(['Demo player A', 'Demo player B', 'Demo player C'], 1):
        user = f'70000000-0000-4000-8000-{index:012d}'
        candidate = f'71000000-0000-4000-8000-{index:012d}'
        lines.append(f"INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES ('{user}','{name}',28,'pickleball') ON CONFLICT (user_id) DO NOTHING;")
        lines.append(f"INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,introduction,sport_id,development_profile,published) VALUES ('{candidate}','{user}','{name}',28,'Fictional player for testing photo browsing and swipes.','pickleball',true,true) ON CONFLICT (candidate_id) DO NOTHING;")
        for position, image in enumerate(photos):
            photo = f'72000000-0000-4000-8000-{index * 10 + position:012d}'
            lines.append(f"INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg) VALUES ('{candidate}','{photo}',{position},'Fictional development photo {position + 1}',decode('{image.hex()}','hex')) ON CONFLICT (candidate_id,photo_id) DO NOTHING;")
    lines.append('COMMIT;')
    return '\n'.join(lines) + '\n'

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True, help='SQL file to review; never executed by this script')
    args = parser.parse_args()
    content = seed().encode()
    args.output.write_bytes(content)
    print(f'Wrote development seed: {len(content)} bytes; SHA256 {hashlib.sha256(content).hexdigest()}')
