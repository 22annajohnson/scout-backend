# Onboarding feedback and navigation v2

Negotiate `X-Scout-Capabilities: onboarding-v2` on the existing onboarding GET, action POST, photo PUT and private photo GET. Endpoint authorization, sequential revisions, idempotency, persisted state, completion and response envelope version 1 are unchanged. Request bodies use `../onboarding-v1/action.schema.json`; photo receipts and errors have identical shapes. No migration or new database configuration is required.

The response schema ID is `https://scoutsports.app/contracts/onboarding-v2/response.schema.json`. Production Java composers supply the tree and catalog; the fixture is only a compatibility example. Existing `onboarding-v1` responses and examples remain unchanged for current clients.

## Native feedback

`OnboardingScreen.parameters.messages` is a required closed catalog of 19 plain-text strings, each 1–240 Unicode code points. Keys: `loading`, `unavailableTitle`, `unavailableDetail`, `retry`, `signOut`, `alertTitle`, `dismiss`, `retryPhoto`, `pendingPhoto`, `saving`, `uploading`, `preparingPhoto`, `locating`, `basicsInvalid`, `locationDenied`, `photoInvalid`, `deviceFailed`, `uploadPending`, `requestFailed`.

Native state selects the key. Copy never grants permission, changes navigation or proves a save/upload succeeded. Render as text, with no expression, interpolation or URL interpretation. Preserve the server's existing error message and fieldErrors for rejected requests. Before a validated document exists, and for legacy v1, native centralized fallback copy remains necessary. Do not share cached private state/catalogs across accounts.

## Reusable navigation

`OnboardingNavigation.parameters` contains `brand: SCOUT`, `brandSize: compact | regular`, and exactly one `trailing` union:

- `{kind: caption, text: <0–80 characters>}`
- `{kind: button, icon: back, accessibilityLabel: <1–80 characters>, action: {kind: submit, operation: back}}`

The brand resolves to bundled original-color artwork: compact is 96 points wide, regular is 112. No remote asset or arbitrary tint. Existing navigation presentation fields remain supported; v2 additionally accepts integer spacing 0–32. Native keeps the minimum 44-point action target. The composer currently emits compact artwork and the same caption/back arrangement as v1. Back remains an authorized, revision-checked server mutation; a button cannot bypass step rules.

## Shared example and rollout

`fixtures/basics.json` protects the exact feedback catalog and typed back-button serialization together. Other states, caption variants, Unicode limits and invalid union/action cases are Java tests and native mutations, not extra fixture files. Native will mirror this schema and example (two files); all prior mirrors stay pinned and supported. Backend capability deployment must precede the native provider switching to v2. Stephan owns the paired native review and test handoff; no deployed change is implied by this directory.
