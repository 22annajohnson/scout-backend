# Auth compositions, capability auth-v2

Owner Damon; native owner Stephan. Envelope stays version 1; all v2 auth components use component version 2. Existing `auth-v1` login remains unchanged. Canonical positive fixtures define the reviewed ordered slots and dispatch constants; `scripts/generate-auth-v2-schema.py` compiles those structures into the checked-in closed schema. Text may change within limits; dispatch, native gates, IDs and slots may not change silently.

`GET /v1/screens/auth/{screenId}` with exact `X-Scout-Capabilities: auth-v2` returns any of the 17 named compositions in fixtures. Unknown screen 404; missing/unsupported capability 426. Responses are no-store, read-only and have no account data. `auth-v1` can only request login. A public success/recovery composition does not establish native state or authorize any operation.

## Native state and dispatch

The client validates the entire required tree, then checks `AuthScreen.parameters.requiredNativeState` against its actual native state. `public` allows login/createAccount/forgotPassword/requestConfirmation; other gates require the corresponding SDK or local validation outcome. A server string cannot create that outcome. New-password and password-mismatch screens additionally require a valid native recovery session; passwordUpdated follows only successful SDK update, not a deep link. Email-verified requires provider confirmation, not display of this composition. Never allow a server navigation action to enter a success screen or onboarding.

Allowlisted native operations: `auth.signIn`, `auth.signUp`, `auth.resendConfirmation`, `auth.sendPasswordReset`, `auth.updatePassword`, `auth.continueSession`, `auth.retry`. The native dispatcher may support `auth.signOut` independently; no composition currently emits it. Fields bind only to native `email`, `password`, `passwordConfirmation`; no submitted values ever reach this BFF. Modes: signIn, signUp, resendConfirmation, passwordReset, updatePassword.

Navigation destinations are restricted to auth.login, auth.createAccount, auth.forgotPassword and auth.requestConfirmation. Back is an explicit login action, not an arbitrary URL or hidden stack operation. `continueSession` rechecks the current verified user/onboarding state before routing; while that API is unavailable it must remain in a safe pending/retry state. `retry` only repeats a known native pending operation, once on explicit tap; with no operation it returns to login. Neither operation executes arbitrary action data.

Buttons include `enabled`; false never permits execution. True means presentation availability only: native guards remain authoritative. Signing-in buttons stay disabled until the actual request completes/cancels. Confirmation resend uses the actual provider retry policy/native timer; the design's static “30s” is not a server guarantee and is not sent as a fake countdown. Native renders the current countdown where applicable.

`AuthNotice` carries title/detail/tone; `AuthSupportingText` carries text. `AuthLegal` carries detail/termsLabel/privacyLabel, never a URL. Native resolves reviewed HTTPS links from configuration; missing legal configuration disables signup and offers an unavailable explanation. No invented legal link or consent. Other design assets remain bundled in the native auth theme.

## Compatibility and verification

All slots required, no unknown-node skipping. Unique stable IDs, max 100 nodes, depth 6, 64 KiB; no executable bindings, extra credential fields or remote network destinations. Native must advertise auth-v2 only after implementing every composition, gate and operation. Until then request auth-v1 login and retain safe unsupported fallback for navigation. Deploy native support before enabling expanded routes for clients. Roll back to auth-v1 without changing private state.

Figma auth page 262:3954, all 17 frame contexts/interactions inspected on 2026-12-08. Prototype success transitions and OPEN_URL examples deliberately become guarded native operations. No prototype URL executes. Fixtures include negative recovery-gate bypass, unsafe success navigation and credential injection; both server and native must reject them. Screen GETs perform no Supabase operation and accept no passwords. Live confirmation/recovery email delivery and legal links remain separate configuration tests.
