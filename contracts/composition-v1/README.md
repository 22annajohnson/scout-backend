# Composable authentication presentation

Capability `auth-composition-v1`, envelope/component revision 1. Owned by Damon (Java/schema/goldens) and Stephan (native decoder/factory). This replaces the proposed fixture-shaped auth-v2 approach before flow expansion. It does not replace the retained `auth-v1` client response. New capability support must be explicitly negotiated; never infer it from payload keys.

Production `AuthLoginComposer` constructs immutable typed components and parameter records, then `ScreenContract` serializes and validates the result. Schemas are reusable component definitions, not generated from screen fixtures. Golden JSON is test evidence only and excluded from the runtime JAR. There is no runtime JSON screen loader. Native renders supplied order and parameters instead of matching a template ID or known full tree.

## Context and conditional composition

`CompositionContext` carries a server-verified identity, immutable entitlements, an onboarding-state snapshot, and supported client capabilities. None of these fields are serialized. State without verified identity is rejected. The public login endpoint builds an anonymous context from its server policy and the negotiated capability, ignoring query/header claims of identity, entitlement or onboarding state—even with a valid bearer token. Trusted private context population must be wired through the provider-confirmed account/domain boundary and authorized repository in the dependent work; this PR does not claim that wiring or persistence exists.

Conditional inclusion is resolved in Java by omitting nodes. There are no client expressions, arbitrary bindings or hidden conditional payloads. The composer omits the signup action when CREATE_ACCOUNT is unavailable. For verified identity it omits credential form/actions and adds a resumable-onboarding notice only when state is IN_PROGRESS and RESUME_ONBOARDING is present; COMPLETE yields a completion notice. These variants demonstrate the composition seam in tests; they are not exposed by the public endpoint. The legacy capability selects its original public login response, never a private variant.

An entitlement in a composition is a presentation decision, never permission for a command. Native `sessionVerified` gates must independently check native verified session state; a screen cannot establish a session or navigate by assertion. Backend commands must still verify and authorize their caller. No context fields come from generic action payloads.

## Container rules

| Container | Allowed direct children | Cardinality / placement |
| --- | --- | --- |
| Envelope | AuthScreen | Exactly one |
| AuthScreen | AuthNavigation, AuthIntroduction, AuthNotice, AuthForm, AuthActions, AuthStack | 1–16; body preserves supplied order; only explicit `placement: footer` goes to the pinned action region |
| AuthStack | AuthStack, AuthIntroduction, AuthNotice, AuthForm, inline AuthActions | 1–12; recursive vertical layout; `spacing` compact or regular |
| AuthForm | AuthField, AuthNotice | 2–3; exactly one email and one password field, in either order; optional notice may appear anywhere |
| All other components | None | Leaves reject a components property |

Global limits: one navigation, one form and one footer at most; unique stable IDs, 100 total nodes, depth 6 with root at depth 1, 64 KiB UTF-8. Navigation and footer are root-only. A signIn action anywhere requires the form. These semantic constraints supplement JSON Schema and are mandatory on both sides. Missing components are allowed within these rules; unknown PRESENT components, parameters, actions or versions reject the whole response.

Navigation is SCOUT/back=false for this initial vocabulary. Form mode is signIn only; form secondary is optional. Actions primary is required, secondary optional, placement required (inline/footer). Absent optional buttons are omitted, never null. Helpers may be empty and must render exactly as provided. Notice tone is info/success, title 1–120 characters and detail 1–240. All text limits are Unicode code points. Stable IDs, template IDs and screen IDs use `[a-z][a-zA-Z0-9_.-]{0,79}`; template revision is 1–2147483647 and does not select a native layout. Request ID is opaque 1–80 characters.

Root requiredNativeState is public/sessionVerified; it is a native safety gate independent of server composition. Supported native operation is auth.signIn. Internal navigation is auth.createAccount/auth.forgotPassword, with native unavailable fallback until implemented. Passwords, token refresh, confirmation and recovery remain native Supabase operations. Fields contain only binding identifiers, labels and placeholders, never values. No URLs, network methods, scripts or arbitrary expressions are accepted.

## Validation and rollout

GET `/v1/screens/auth/login` with exact `X-Scout-Capabilities: auth-composition-v1` returns the typed anonymous composition, no-store. Exact `auth-v1` retains its golden response (apart from per-request requestId). Missing/unknown capability returns 426. The new capability is not advertised by a native build until its full grammar, semantics and all negative fixtures pass. Neither the live 8080 BFF nor existing native builds are silently upgraded.

Positive fixtures cover anonymous, signup-unavailable, resumable/not-entitled/completed states and alternate order/nesting with inline actions. Tests compare composer output to snapshots, validate all trees, reject unsafe compositions, preserve old golden bytes, and prove forged client context does not change the public response. To deliberately refresh positive fixtures after an agreed contract change, run `./mvnw -Dtest=AuthCompositionTests#stateDependentTypedCompositionsMatchSharedGoldens -Dscout.updateGoldens=true test`, inspect the diff, then run normal `./mvnw verify` without that flag. Never refresh goldens in CI.
