# Swipe v1

Authenticated requests require `X-Scout-Capabilities: swipe-v1` and a current,
confirmed, nonanonymous Supabase account with a completed starter profile.

- `GET /v1/swipe/candidates`: up to ten published, active adult profiles, ordered
  by stable candidate ID. Excludes self, profiles without photos, and every
  previously actioned profile. No ranking, recycling, or mutual matching yet.
- `POST /v1/swipe/actions`: `{idempotencyKey,candidateId,decision}` where decision
  is `pass` or `like`. Same key/body replays a saved receipt, even after unpublish;
  changed body conflicts. A fresh key with the same prior decision returns saved
  under that key without adding another action. Opposite decision conflicts.
- `GET /v1/swipe/candidates/{candidateId}/photos/{photoId}`: authenticated JPEG,
  at most 2 MiB, no-store. Publication eligibility remains required; prior action
  does not interrupt a photo already being displayed.

Only a matching saved receipt authorizes advancing the native deck. A failure
retains the current card/key for retry. `matchStatus:notSupported` is explicit.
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

Deployment requires reviewed V003 after V001/V002 and an explicit development
seed/publication operation. V003 never publishes existing private onboarding
photos. Runtime cannot modify published profile/photo data. Migration credentials
remain separate. No new environment variables or storage service are required.
