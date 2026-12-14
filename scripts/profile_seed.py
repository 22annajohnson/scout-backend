#!/usr/bin/env python3
"""Generate reviewable development-only player setup/reset SQL. Never connects to a database."""
import argparse
import hashlib
import json
import math
from pathlib import Path
from uuid import UUID

ROOT = Path(__file__).resolve().parents[1]
PROJECT = "lrcpifrphqymisfdltue"
NAMES = ["Alex", "Jordan", "Taylor", "Morgan", "Riley", "Sam", "Casey", "Avery", "Jamie", "Drew", "Skyler", "Robin", "Cameron", "Reese", "Quinn", "Parker", "Hayden", "Rowan", "Blake", "Finley", "Sage", "Emery", "Dakota", "Ellis", "Harper", "Kendall", "Logan", "Micah", "Payton", "River"]

def quote(value):
    return "'" + str(value).replace("'", "''") + "'"

def identity(prefix, index):
    return f"{prefix}000000-0000-4000-8000-{index:012d}"

def guard(project):
    if project != PROJECT:
        raise ValueError("This seed is restricted to the Scout development project")
    return ["-- DEVELOPMENT ONLY: " + PROJECT,
            "-- Review and run as migration owner after V001–V007. Never production.",
            "-- Fictional AI-generated photos are deliberately reused; no Auth users are created.",
            "BEGIN;", "SELECT set_config('scout.development_players','true',true);"]

def seed(latitude=40.78, longitude=-73.97, project=PROJECT, test_user=None):
    lines = guard(project)
    if not math.isfinite(latitude) or not math.isfinite(longitude) or not -80 <= latitude <= 80 or not -170 <= longitude <= 170:
        raise ValueError("Choose a finite development centre away from the poles/dateline")
    photos = [(ROOT / f"db/development/swipe-photos/photo-{n}.jpg").read_bytes() for n in range(1, 4)]
    if any(not p.startswith(b"\xff\xd8") or len(p) > 2097152 for p in photos):
        raise ValueError("Expected existing bounded permitted JPEG assets")
    lines.append((ROOT / "db/development/profile-scenarios.sql").read_text())
    for index, name in enumerate(NAMES, 1):
        user, candidate = identity("76", index), identity("77", index)
        scenario = "nearby" if index <= 20 else "far" if index <= 25 else "inactive" if index <= 28 else "unpublished"
        lat = round(latitude + (2 if scenario == "far" else (index % 5 - 2) * .01), 2)
        lon = round(longitude + (index % 4 - 2) * .01, 2)
        count = 1 + index % 3
        ids = [identity("78", index * 10 + pos) for pos in range(count)]
        draft = dict(firstName="Demo " + name, age=21 + index % 24, sportId="pickleball", photoIds=ids,
                     bio=f"Fictional Scout test player {index}. Enjoys friendly rallies and meeting local players.",
                     skill=["justStarting", "gettingComfortable", "confident"][index % 3],
                     intensity=["goodCompany", "challenge"][index % 2],
                     intents=[["regularPartner"], ["pickupGames", "learnTogether"], ["tournaments"]][index % 3],
                     location=dict(latitude=lat, longitude=lon, radiusMiles=16),
                     availability=dict(timeZone="America/New_York", days=[dict(day=day, ranges=[dict(startMinute=540 + (index % 3) * 60, endMinute=780, endsNextDay=False)] if day in (3, 6, 7) else []) for day in range(1, 8)]))
        lines.append(f"DO $$ BEGIN IF EXISTS(SELECT 1 FROM app.starter_profile WHERE user_id='{user}') AND NOT EXISTS(SELECT 1 FROM app.development_seed_player WHERE user_id='{user}' AND candidate_id='{candidate}') THEN RAISE EXCEPTION 'Refusing to overwrite an unregistered user'; END IF; IF EXISTS(SELECT 1 FROM app.swipe_profile WHERE (user_id='{user}' OR candidate_id='{candidate}') AND (NOT development_profile OR user_id<>'{user}' OR candidate_id<>'{candidate}')) THEN RAISE EXCEPTION 'Refusing to overwrite a real profile'; END IF; END $$;")
        lines.append(f"INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at) VALUES('{user}',1,5,5,{quote(draft['firstName'])},{draft['age']},'pickleball',CURRENT_TIMESTAMP) ON CONFLICT(user_id) DO NOTHING;")
        lines.append(f"INSERT INTO app.starter_profile(user_id,first_name,age,sport_id,latitude,longitude) VALUES('{user}',{quote(draft['firstName'])},{draft['age']},'pickleball',{lat},{lon}) ON CONFLICT(user_id) DO NOTHING;")
        lines.append(f"INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,sport_id,development_profile) VALUES('{candidate}','{user}',{quote(draft['firstName'])},{draft['age']},'pickleball',true) ON CONFLICT(candidate_id) DO NOTHING;")
        lines.append(f"INSERT INTO app.development_seed_player(user_id,candidate_id,incoming_like,scenario) VALUES('{user}','{candidate}',{'true' if index in (1,2,3) else 'false'},{quote(scenario)}) ON CONFLICT(user_id) DO NOTHING;")
        for pos, photo_id in enumerate(ids):
            image = photos[(index + pos) % 3]
            lines.append(f"INSERT INTO app.player_profile_photo(photo_id,user_id,jpeg) VALUES('{photo_id}','{user}',decode('{image.hex()}','hex')) ON CONFLICT(photo_id) DO NOTHING;")
        lines.append(f"INSERT INTO app.player_profile_draft(user_id,revision,draft,resume_section) VALUES('{user}',1,{quote(json.dumps(draft, sort_keys=True))}::jsonb,'overview') ON CONFLICT(user_id) DO NOTHING;")
        lines.append(f"SELECT set_config('scout.actor','{user}',true); SELECT app.publish_player_profile();")
        lines.append(f"UPDATE app.swipe_profile SET active={'false' if scenario == 'inactive' else 'true'},published={'false' if scenario == 'unpublished' else 'true'} WHERE candidate_id='{candidate}' AND user_id='{user}' AND development_profile;")
    if test_user:
        lines.append(f"SELECT app.seed_profile_incoming('{UUID(test_user)}');")
    lines += ["SELECT set_config('scout.actor','',true);", "COMMIT;"]
    return "\n".join(lines) + "\n"

def reset(actor, project=PROJECT):
    actor = str(UUID(actor)); lines = guard(project)
    lines += ["-- Back up the development database before running. Only this actor↔registered synthetic pairs are reset.",
              f"DO $$ BEGIN IF EXISTS(SELECT 1 FROM app.development_seed_player WHERE user_id='{actor}') THEN RAISE EXCEPTION 'Reset actor must be your real development account'; END IF; END $$;",
              f"CREATE TEMP TABLE reset_pairs ON COMMIT DROP AS SELECT m.match_id FROM app.swipe_match m JOIN app.development_seed_player s ON (m.user_low='{actor}' AND m.user_high=s.user_id) OR (m.user_high='{actor}' AND m.user_low=s.user_id);",
              f"DELETE FROM app.swipe_submission WHERE (user_id='{actor}' AND candidate_id IN(SELECT candidate_id FROM app.development_seed_player)) OR (user_id IN(SELECT user_id FROM app.development_seed_player) AND candidate_id IN(SELECT candidate_id FROM app.swipe_profile WHERE user_id='{actor}'));",
              "DELETE FROM app.match_event WHERE match_id IN(SELECT match_id FROM reset_pairs);",
              "DELETE FROM app.swipe_match WHERE match_id IN(SELECT match_id FROM reset_pairs);",
              f"DELETE FROM app.swipe_like WHERE (sender_user_id='{actor}' AND recipient_user_id IN(SELECT user_id FROM app.development_seed_player)) OR (recipient_user_id='{actor}' AND sender_user_id IN(SELECT user_id FROM app.development_seed_player));",
              f"DELETE FROM app.swipe_action WHERE (user_id='{actor}' AND candidate_id IN(SELECT candidate_id FROM app.development_seed_player)) OR (user_id IN(SELECT user_id FROM app.development_seed_player) AND candidate_id IN(SELECT candidate_id FROM app.swipe_profile WHERE user_id='{actor}'));",
              f"SELECT app.seed_profile_incoming('{actor}');", "COMMIT;"]
    return "\n".join(lines) + "\n"

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--development-project", required=True, choices=[PROJECT])
    parser.add_argument("--latitude", type=float, default=40.78)
    parser.add_argument("--longitude", type=float, default=-73.97)
    parser.add_argument("--test-user", help="Existing development account UUID; optional for fresh signup scenarios")
    parser.add_argument("--reset-actor", help="Reset only this account's interactions with registered synthetic players")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    content = (reset(args.reset_actor, args.development_project) if args.reset_actor else seed(args.latitude, args.longitude, args.development_project, args.test_user)).encode()
    args.output.write_bytes(content)
    print(f"Wrote reviewable development SQL: {len(content)} bytes; SHA256 {hashlib.sha256(content).hexdigest()}")
