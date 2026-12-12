# Match inbox v1

`X-Scout-Capabilities: match-inbox-v1`; confirmed native Supabase session required.
Schemas are generated from `contracts/source`. One shared `examples/inbox.json`
covers ordered rows plus distinct earlier/completing recipient states. Remaining
states, malformed inputs and business combinations are Java/Swift test mutations.

- `GET /v1/matches?cursor=<event UUID>`: newest-first page of at most20 events;
  `nextCursor` is the last returned event ID when another page exists. Cursor must
  belong to the actor. Notifications are independent of the page: oldest-first,
  at most5 pending earlier-liker events. No GET changes state.
- Alternatively `GET /v1/matches?focus=<owned event UUID>` starts the page at that
  event (inclusive), then returns older rows. This lets a banner open/highlight an
  event outside the first page. Focus and cursor are mutually exclusive; unknown
  or foreign focus receives404. Notification selection is unaffected.
- `GET /v1/matches/{matchId}`: participant event for fresh receipt reconciliation.
  Match metadata survives peer unpublishing; private identity/photo is redacted.
- `POST /v1/matches/{eventId}/ack` with exactly `{"kind":"banner"}`, `inbox` or
  `celebration`: separate monotonic, retry-safe actor acknowledgments. Response
  binds `userId`, `eventId`, `kind`. Other accounts receive404.
- `GET /v1/matches/{matchId}/photos/{photoId}`: participant authorization, then
  current published/active peer photo authorization. Same bounded private JPEG
  path/cache as discovery; no arbitrary URL, redirect or bearer forwarding.

MatchInbox has ordered children (root16, Stack12, depth6, total100 nodes). Header
is optional/root-only/max1. Rows can nest/reorder, bind a unique event from the page,
and expose only `matches.open` with the same event ID. Text/Stack use existing
semantic presentation fields; rows additionally allow secondaryForeground.
There is no fixed tree, message composer, calendar, friend request or chat sending.
Opening a row highlights it in the inbox and acknowledges its unread marker.
Banner open/dismiss acknowledges the banner separately; copy is supplied by BFF.

`available=false` requires null photo and false celebrationPending. Banner presence
matches bannerPending; banner and celebration cannot both be pending for one event.
Native validates IDs, actor, dates, cursor, row bindings and these state invariants.
Native polls at most every30 seconds while active, coalesces refreshes, refreshes on
resume/Messages entry, and clears visible state on account changes. Locally acked
events must not reappear because a stale GET finishes later; failed acks retry.

Only a fresh locally submitted `matched` receipt plus matching participant detail
with celebrationPending authorizes the existing Figma celebration. Restored outbox
receipts and inbox GETs never present it. Native acknowledges before presentation
to suppress restart/replay duplicates; a crash in that small interval may omit the
celebration, but the durable match remains in Messages. The earlier liker receives
only a banner and unread inbox entry.

## Development deployment

Review/apply V006 after V001–V005 before deploying this backend/native increment.
Its trigger creates both recipient events atomically with a new match; the app role
cannot create events or edit delivery identity. Existing matches backfill as read,
with no banner/celebration. Acknowledgments cannot be reversed. The trigger function
is owned by the migration owner, SECURITY DEFINER with fixed search_path and no
runtime execute grant. No new external configuration or push provider is needed.
No migration is executed on startup. Do not infer deployed readiness from a merge.

The completing action alone gets a new matched receipt. Original-key retries retain
their immutable receipt; a different key for an existing like returns saved/none.
This prevents an earlier liker from triggering celebration by resubmitting a like.
