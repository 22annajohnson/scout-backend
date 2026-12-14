# Profile builder

`profile-builder-v1` requires `presentation-tree-v1`. Private drafts and published profiles are separate; saving a section never publishes. `canSwipe` reflects the eligible published snapshot, not unfinished edits. The server owns completion. A saved resume section survives autosaves; first-time state starts at the first incomplete section. Age remains 18+; launch sport is Pickleball.

Authenticated routes: GET `/v1/profile`, POST `/v1/profile/actions`, PUT `/v1/profile/photos` (JPEG ≤2 MiB, `If-Match` revision and `Idempotency-Key`, optional owned `replacePhotoId`), GET `/v1/profile/photos/{photoId}`. JSON responses are bounded to 1 MiB. Photo writes return full state. Section saves and publication use revision checks and immutable same-key receipts. Retry the same key/body after uncertain failure; reload on conflict.

`examples/profile.json` is the single multi-screen compatibility example. `ProfileContractTests` validates it and mutates contextual boundaries. Domain and PostgreSQL tests cover completion, ownership, publication, distance eligibility, retries and seed scenarios without more snapshots.

Availability is canonical: seven ordered days, quarter-hour ranges, adjacent/overlapping times merged and overnight ranges split at midnight. Empty availability may be privately saved but cannot be published. Photos are owner-scoped; publication copies only selected owned images. Discovery ranks complete published same-sport profiles by distance within the viewer's radius and excludes self/previous decisions. No shared availability does not itself exclude a player. Incomplete profiles may browse using saved location; new decisions return `409 profile_required`, never an authentication failure.

## Development rollout

Review/apply V007 after V001–V006, then deploy the backend before the paired native build. This migration does not publish old setup data. No production SQL is automatic.

Generate the reviewed 30-player seed:

```sh
python3 scripts/profile_seed.py --development-project lrcpifrphqymisfdltue --latitude 40.78 --longitude -73.97 --output /tmp/scout-profile-seed.sql
```

Run that SQL only in the approved development database, as migration owner. Enable `scout.development.players=true` only on the development service (default false excludes fictional players). The seed contains 20 nearby, five distant, three inactive and two unpublished complete profiles. Three nearby fictional players like newly published real development accounts automatically; no Auth accounts are created. Existing accounts can use `--test-user UUID`. Rerunning preserves decisions and refuses collisions with unregistered/real profiles. The existing permitted AI-generated JPEGs are deliberately reused and labelled fictional.

For repeat testing, stop the app, back up development data, then generate `--reset-actor UUID` instead. Review/apply that SQL and clear only this environment's pending demo decisions in the test app before relaunching. It resets only that account's relations with registered synthetic players and restores incoming-like scenarios; it never deletes profile edits, photos or Auth accounts. Other real-user relations remain intact.
