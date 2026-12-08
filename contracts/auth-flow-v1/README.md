# Account creation and email verification

Damon owns this canonical schema/examples; Stephan owns native implementation. One milestone only: signup, confirmation email, resend and verified native session. Recovery and onboarding remain unavailable. Existing auth-v1/auth-composition-v1/auth-composition-v2 schemas and examples are unchanged.

Exact `X-Scout-Capabilities: auth-flow-v1` negotiates GET /v1/screens/auth/login, /createAccount and /verifyEmail. Other capabilities cannot request the new screens (426); unsupported routes remain denied. Responses are public, no-store and composed from typed Java nodes. Query/header identity, pending email, verification claims and native-state claims are ignored. No credential POST or generic action endpoint exists. Login under this capability omits the unfinished recovery control.

## Grammar additions

Reuse composition-v2's bounded, ordered root/stack/form tree and presentation tokens. Root/native gate may additionally be confirmationPending. All unknown present nodes/properties/operations/states reject the document; no expression evaluator. Container limits and stable IDs do not change.

- Form mode signIn: exactly one email and password, optional Notice, arbitrary supported order.
- Form mode signUp: exactly one email/password/passwordConfirmation, optional Notice, arbitrary supported order (2–4 children overall, mode-specific constraints apply). These are local bindings only, never field values.
- Native operations: auth.signIn, auth.signUp, auth.resendConfirmation. Navigation: auth.login/auth.createAccount only. No success, recovery or onboarding destination.
- AuthLegal leaf: required detail (1–240 code points), termsLabel/privacyLabel (1–80 each). Root or Stack only, never Form. Native resolves reviewed HTTPS legal URLs from configuration; wire contains no URL.
- Legal presentation fields: foreground, accent, background, padding, spacing, alignment. Detail uses foreground; both links use accent. Defaults: text.secondary/accent.cyan/clear/zero insets/8/leading. Other bounds/tokens inherit the existing role rules. No unused secondary text role.

## Mandatory semantic and native gates

JSON Schema supplements, not replaces, global validation: existing depth6/node100/64KiB bounds, unique IDs and maximum one Form/Navigation/root footer still apply. Maximum one AuthLegal. A signUp form requires public root gate and exactly one legal node. auth.signUp requires that form/mode/public gate. auth.signIn requires signIn form/public gate. auth.resendConfirmation requires confirmationPending and no form; all credential forms require a public root, even without a submit action. Layout/order/template IDs never confer authorization.

Native must independently establish confirmationPending from an actual SDK signup acknowledgement. A public GET cannot create pending identity, authorize resend or prove email delivery/account existence. Resend uses native pending email only, respects provider cooldown/errors, and never claims verification. Signup remains disabled without approved Terms/Privacy configuration; a BFF action cannot override that gate. Passwords clear on submit/exit; pending account identity clears on account change/sign-out.

The exact PKCE callback remains scout://auth/callback. Success requires a real native Supabase session, confirmed nonanonymous user, and BFF /v1/session ID equality; a template, deep link label, GET or resend acknowledgement cannot establish success. Native handles expired/replayed links, account mismatch and provider failures without entering a verified state. Existing native verified-session UI is used; no public success screen is added.

## Examples and rollout evidence

Only two new shared examples: create-account.json anchors the new secure field binding/legal/native-signup wire shape, and invalid/confirmation-gate-bypass.json independently anchors the resend/native-gate boundary. Both are test artifacts, never loaded to serve production screens. Other state combinations, supported reorderings and invalid cases are Java/Swift mutations of validated baselines. Auth account/entitlement/onboarding/capability combinations remain Java structural tests.

Publish/enable native capability only after paired schema/mirror/native-state tests and peer review pass. Backend deployment remains explicit; old capabilities continue unchanged. Approved legal URLs, real signup email delivery/resend and native callback verification are still required before claiming the milestone complete. No database migration, account persistence or production deployment is part of this PR.
