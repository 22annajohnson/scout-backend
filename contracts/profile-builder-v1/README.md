# Profile builder (paired implementation in progress)

`profile-builder-v1` requires `presentation-tree-v1`. Private drafts and published profiles are separate; saving a section never publishes. `canSwipe` reflects the eligible published snapshot, not unfinished edits. The server owns completion and the next unfinished section. Age remains 18+; launch sport is Pickleball.

Planned authenticated routes: GET `/v1/profile`, POST `/v1/profile/actions`, PUT `/v1/profile/photos` (JPEG ≤2 MiB, `If-Match` revision and `Idempotency-Key`, optional owned `replacePhotoId`), GET `/v1/profile/photos/{photoId}`. JSON responses are bounded to 1 MiB and photo writes return the full state. These routes are not activated by the schema alone.

`examples/profile.json` is the single multi-screen compatibility example: carried onboarding data, unfinished essentials, ordered shared presentation plus bound inputs and seven day editors. `ProfileContractTests` validates it and mutates contextual boundaries; `ProfileDraftTests` and `WeeklyAvailabilityTests` cover business combinations without additional snapshots.

Availability is canonical: seven ordered days, quarter-hour ranges, adjacent/overlapping times merged and overnight ranges split at midnight. Empty availability may be privately saved but cannot be published. Photo IDs are owner-scoped; publication is explicit. Native control bindings never grant account, photo or action authority.
