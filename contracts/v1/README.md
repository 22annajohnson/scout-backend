# Scout screen contract v1 (Damon)

Revision 1, capability `auth-v1`. Canonical schemas and golden fixtures live here; native mirrors must record the source commit and SHA-256 checksums. Schema changes require both owners' review. This retained compatibility capability is login only. Flexible composition uses the separately negotiated [auth-composition-v1 contract](../composition-v1/README.md). Both responses are built by typed Java composers; fixtures are test-only.

`GET /v1/screens/auth/login` sends `X-Scout-Capabilities: auth-v1` and no credentials. Exact capability match is deliberate; missing/unsupported capability returns HTTP 426 with `error.schema.json`. Successful GET returns `screen.schema.json`, no-store, with a new opaque request ID. No read mutates state. There is no generic POST action endpoint.

## Native rendering and security

- Required root is AuthScreen v1; its ordered slots are AuthNavigation, AuthIntroduction, AuthForm, AuthActions. AuthForm has exactly email/password fields. All v1 slots are required. Unknown nodes, versions, fields, operations, destinations or extra parameters fail closed to native retry/update UI. There are no optional extension slots in revision 1.
- Node IDs are stable across responses, unique in the tree. Max 100 nodes, depth 6 and body 64 KiB. Envelope version, component version, template revision and private draft revision are distinct.
- Auth-v1 includes the native Scout auth theme: bundled court atmosphere + ink gradient, glass form, typography, secure native fields, keyboard/VoiceOver/Dynamic Type and pinned action region. Image tokens/remote URLs are unnecessary; assets belong to the native theme, not BFF downloads. Match Figma login 262:3970. Backend does not encode pixel layout.
- Fields declare local native binding identifiers only. Placeholders are display hints, never values. The payload cannot include passwords, input values, expressions, URLs, network methods or arbitrary bindings. Native `auth.signIn` invokes the native Supabase adapter; secrets never enter BFF JSON, telemetry, query strings or logs.
- Navigation allows only `auth.createAccount` and `auth.forgotPassword` for this slice. A destination does not grant authorization or imply successful login. Native operation outcomes and verified BFF state gate subsequent routing. Prototype success links are not executable business rules.
- Clear account-scoped models on sign-out/account switch and reject late responses from old sessions. Keep credential drafts native and ephemeral. Token refresh/confirmation/recovery stay native.
- Field errors use allowlisted field/code/message triples, never echoed input; HTTP statuses preserve 401/403/409/422/503 semantics. Unknown error codes show safe generic retry; never automatic navigation.

## Compatibility and rollout

Native publishes capability only once the full schema/actions/theme are supported. Server retains `auth-v1` unchanged until a replacement capability and compatible native release exist; revisions change copy/composition only within supported schema. Additive JSON fields are not silently accepted in this strict revision. Unknown required content blocks interaction. A new component/operation requires negotiated capability and paired fixtures first. Enable client renderer before switching templates. Never infer permissions from capability claims.

## Verification

Java validates every compiled response against the bundled schema and semantic limits before serving. HTTP tests compare response to the golden fixture after normalizing requestId, reject unsupported capability and deny credential POSTs. Negative fixtures/tests exercise unsupported actions, duplicate IDs, extra credential fields and unknown components. iOS must run the same cases. No provider or deployment is configured by this contract.
