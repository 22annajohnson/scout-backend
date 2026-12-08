# Native Supabase → Spring Boot session checkpoint

Owner: Damon (BFF), Stephan (native). This checkpoint takes precedence over expanding onboarding persistence, per user instruction on 2026-12-08.

## Exact integration

- Development Supabase URL: `https://lrcpifrphqymisfdltue.supabase.co`.
- Native: Supabase SDK with supplied publishable key, PKCE and Keychain-backed session. Passwords, confirmation/recovery and refresh stay native.
- Callback: `scout://auth/callback`. Register `scout` URL scheme in the app; match host `auth` and path `/callback` exactly before forwarding to the native SDK. Add the exact URI to Supabase Authentication → URL Configuration → Redirect URLs. Redirect allowlist verification is pending; public settings cannot establish it.
- Local BFF (iOS Simulator on this Mac): `http://127.0.0.1:8080`. Loopback HTTP is development-only; physical devices need an explicitly configured reachable host and appropriate transport policy. Production requires HTTPS.
- Native sends `GET /v1/session` with `Authorization: Bearer <access token>`. No capability header, query token, publishable key or password goes to the BFF.
- Response HTTP 200: `{"userId":"<verified JWT subject>"}` matching `session.schema.json`. Preserve this existing endpoint shape; it is not a screen envelope. Compare to current Supabase SDK user ID before displaying success. Ignore responses from an earlier account/session generation.
- Missing/invalid/expired/wrong-project token returns 401. Native can refresh once using its SDK, then retry once; never retry an arbitrary number of times. Do not display success from a locally decoded JWT alone.

## Backend configuration

Set `SUPABASE_URL` to the project URL above; optional `PORT=8080`. Start the verified JAR from the feature branch. No database profile, DB password, service-role key or signing secret is required for this checkpoint. The BFF validates ES256/RS256 signature via JWKS, exact issuer, audience `authenticated`, expiry, role and UUID subject. This proves token identity; it does not perform live revocation/account-status or email-verification checks, and is not authorization for JDBC data access. Future persistence requires explicit service authorization.

## Evidence and remaining gate

- Endpoint exists in `SessionController` inherited from unmerged bootstrap PR #3. Backend contract PR #4 is stacked on that branch. Neither PR is deployment evidence.
- Public project probes on 2026-12-08: one ES256 EC signing key; email sign-in/signup enabled; email autoconfirm disabled. Confirmation required. Redirect settings, actual email delivery and a real authenticated session are not yet verified.
- Local BFF health UP, anonymous `/v1/session` returns 401, public auth screen returns validated JSON. Local signed-token tests return exactly the fixture user ID and reject invalid signature, issuer, audience, role, subject and expiration. These tests are NOT the real Supabase native round trip.
- Completion requires a confirmed dev user entering credentials directly into native UI, SDK sign-in success, BFF 200, and exact user-ID match. Record app/backend commits and pass/fail without tokens, passwords or email addresses. Do not claim completion before that evidence exists.
