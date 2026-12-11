# Development photo storage

Only the three bundled fictional JPEGs move to the private `scout-development-photos`
bucket in development project `lrcpifrphqymisfdltue`. Nine existing photo IDs reference
three content-addressed objects. Real onboarding uploads remain private PostgreSQL
data; this change does not publish or move them.

The native endpoint and contract are unchanged. The BFF checks verified identity,
completed onboarding and candidate/photo RLS before fetching an object. It returns
JPEG bytes with `no-store`, never a signed URL or redirect. Failed downloads, missing
configuration, wrong MIME, size or SHA-256 return the existing retryable 503 response.
The Storage request has a 15-second deadline and 2 MiB ceiling. Network I/O does not
hold a database connection. Existing database JPEGs continue working.

## Download traffic

Each backend process caches verified object bytes for five minutes, bounded to
16 MiB and 64 entries with least-recently-used eviction. Concurrent requests for
the same content share one Storage download; at most eight distinct downloads run
at once. Failed downloads are not cached. Every photo request still checks actor
authorization before accessing cached bytes, so unpublishing blocks access even
with a warm cache. Immutable SHA-256 paths allow the three shared demo images to
be reused across all nine photo IDs without another Storage transfer while cached.

This reduces **Supabase-to-Render** traffic. Render still sends bytes to each client
request; the native in-memory cache avoids repeat requests within an account's
session. No public CDN, persistent client cache or changed HTTP privacy headers
are introduced. Cache contents are local to each instance and disappear on restart;
cold starts, expiry and eviction trigger downloads again. Storage deletion alone
can take up to five minutes to affect cached bytes; unpublish the profile first for
immediate access revocation. Hosted billing savings have not been measured yet.

## Reviewed development rollout

1. Apply `db/migrations/V005__swipe_photo_storage.sql` after V001–V004, using the
   migration owner. It adds optional object metadata, preserves existing bytes and
   enforces exactly one source. Runtime grants and privacy policies stay unchanged.
   It does not create a bucket or move photos. This is an explicit database change.
2. In Supabase Settings → API Keys, create a dedicated development **secret** key.
   Enter it directly in Render's secret environment variable
   `SUPABASE_STORAGE_SECRET_KEY=sb_secret_<private-value>`. Keep the existing
   `SUPABASE_URL=https://lrcpifrphqymisfdltue.supabase.co`.
   `SWIPE_PHOTO_BUCKET=scout-development-photos` is optional (that is the default).
   Never put this key in iOS, Git, chat, logs or the publishable-key variable.
   Supabase secret keys bypass Storage RLS and are project-wide, not bucket-scoped;
   the BFF therefore performs authorization first and restricts origin, bucket and
   content-addressed object paths. Use a separate key so it can be rotated independently.
3. Deploy the reviewed backend before switching photo references. Without the new
   secret, existing byte-backed images still work; object-backed images fail closed.
4. Run `python3 scripts/swipe_photo_storage.py --upload --output /private/tmp/scout-storage-forward.sql --rollback-output /private/tmp/scout-storage-rollback.sql`.
   The prompt hides the key; alternatively use a private local environment variable.
   This explicitly creates/verifies the private JPEG-only bucket (2 MiB maximum),
   uploads three images without overwriting existing objects, and downloads all three
   to compare bytes and hashes. Do not add public or authenticated-client bucket
   policies. The script never executes SQL and never alters an existing bucket.
5. Review the generated forward SQL, then approve/run it in the development project.
   It creates the three fictional profiles if absent, validates existing identities
   and photos, preserves photo IDs and decisions, and replaces only their matching
   bundled JPEG bytes with verified object references. Unexpected collisions abort
   the transaction. It does not publish real profiles or reset swipe history.
6. Verify authenticated photo requests and the native deck: photos browse normally;
   unauthorized/self/unpublished and mismatched candidate/photo requests stay denied.
   Check private bucket access without credentials is denied. Stephan owns the
   combined native handoff after hosted verification.

For rollback, run the generated rollback SQL while the new backend is still running;
it restores bundled bytes for the same nine IDs without changing decisions. Verify
photo responses before reverting backend code. Keep objects until rollback is no
longer needed; object deletion is a separate explicit operation. Do not rerun the
legacy seed expecting it to migrate photos (`ON CONFLICT DO NOTHING` preserves them).

Sources: [private downloads](https://supabase.com/docs/guides/storage/serving/downloads)
and [server secret keys](https://supabase.com/docs/guides/getting-started/api-keys).
