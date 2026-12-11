# Swipe v1

Authenticated requests require `X-Scout-Capabilities: swipe-v1` and a current,
confirmed, nonanonymous Supabase account with a completed starter profile.

- `GET /v1/swipe/candidates`: up to ten published, active adult profiles, ordered
  by stable candidate ID. Excludes self, profiles without photos, and every
  previously actioned profile. No ranking or recycling. `incomingLike` reports a prior like from that player;
  incoming passes are never exposed.
- `POST /v1/swipe/actions`: `{idempotencyKey,candidateId,decision}` where decision
  is `pass` or `like`. Same key/body replays a saved receipt, even after unpublish;
  changed body conflicts. A fresh key with the same prior decision returns saved
  under that key without adding another action. Opposite decision conflicts.
- `GET /v1/swipe/candidates/{candidateId}/photos/{photoId}`: authenticated JPEG,
  at most 2 MiB, no-store. Publication eligibility remains required; prior action
  does not interrupt a photo already being displayed.

Native may advance after durably storing the decision in an account/environment-scoped
outbox, before the request finishes. Retry the same key/body after uncertain failures.
A preloaded incoming like is provisional: only a matching receipt with
`matchStatus:matched` and a nonnull `matchId` confirms a saved mutual match.
`none` requires a null ID; passes cannot match. Reciprocal likes create one pair
match transactionally. Original receipts remain immutable even if a match forms later;
this slice has no notification/list endpoint for the earlier liker. Failed saves
remain visible and retryable, never silently discarded.
Responses are at most 512 KiB. Unknown fields/components/actions fail closed.

`SwipeCard` has ordered children; `PhotoGallery` is root-only and can contain one
`ProfileIdentity` overlay. Recursive `Stack` supports Identity, MatchVibe, Text,
and Stack; root allows those plus Gallery. Maximum depth six (root counts), 100
nodes, unique node IDs, at most one gallery/identity/vibe, unique photo IDs and
trait labels. Root candidate ID must equal its envelope candidate ID. Per-node
presentation uses the existing semantic tokens. No URLs, expressions, credentials,
or arbitrary assets. Fractional trait values 0–5 are allowed; current real profiles
have no feedback, so Java composition emits empty traits without invented scores.

The single deck example protects composition, identity overlay, padded body,
truthful missing feedback, and fictional-data disclosure. Account/eligibility
combinations and malformed variants belong in Java/Swift parameterized tests.

Deployment requires reviewed V003 then V004 after V001/V002 and an explicit development
seed/publication operation. V003 never publishes existing private onboarding
photos. Runtime cannot modify published profile/photo data. Migration credentials
remain separate. No new environment variables or storage service are required.

V004 projects existing likes (not passes) into participant-scoped rows, adds unique
mutual-match storage, and adds immutable match outcomes to submission receipts.
Existing receipts start as `none`; existing reciprocal likes are recognized on a
new submission, not fabricated into historical receipts. It does not publish profiles.
This revision changes the unreleased swipe-v1 contract in place: PR25 is unmerged,
with only the paired PR21 local development consumer. Upgrade that consumer and
backend together; leave the older local test service running until then.

Each candidate also preloads `matchPresentation`, a normal version-1 document.
Its `MatchScreen` requires `matchConfirmed` for the same actor/candidate receipt;
preloading or `incomingLike` alone never authorizes display. Ordered children are
root-only `MatchHeader`/`MatchActions`, `MatchPortraits`, `Text`, and recursive
`Stack`. Maximum one header/actions/portraits, depth six and 100 unique nodes.
Portrait photo IDs must belong to the candidate gallery. Match-only Text adds
`display`; other Text roles remain unchanged. Header uses bundled white SCOUT
artwork at width100; actions allow only native `swipe.keepSwiping`. Current-player
photo comes from authenticated native onboarding state with the approved fallback.
No messaging action or promise is included until chat exists. The shared deck
example includes this tree; reordered/invalid/gating cases are code mutations.
Match stacks with `leadingIcon:play` default to the bundled 24pt Play icon beside
ordered text and the native panel surface; explicit background overrides it.
Other stacks default clear. MatchActions defaults to the outlined Keep swiping
button, with explicit button presentation taking precedence.

Card-detail follow-up: `StatGrid` and `IconRows` are reusable leaves in the card
root or any card Stack. StatGrid has `columns:3` and 1–3 `{id,label,value}` items;
IconRows has 1–3 `{id,icon:"shield",title,detail}` rows. IDs use the existing stable
identifier grammar and are unique per collection. Labels/values/titles are 1–80
characters, row details 1–240. No actions, URLs or numeric score semantics.
Both accept existing stack presentation fields plus `secondaryForeground`, but
no accent. Native defaults: grid gap16/cell padding12/radius22/minimum height80;
rows gap4/padding12/icon24/copy gap4. Accessibility sizes can use one column.
Availability uses ordinary Stack/Text without fabricated selected days or times;
About uses the published introduction once, or explicit unavailable copy. Court
history, reliability, playing style and scores remain unavailable until owned
sources exist. This changes presentation only: no new profile writes or migrations.
Deploy with the paired card-detail consumer; older strict swipe clients reject
unknown components. The existing unmerged swipe/match PR is a prerequisite.
