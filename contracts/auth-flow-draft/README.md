# Expanded authentication — draft only

PR #5 replaces its old static catalog, runtime JSON files, fixture-generated exact-tree schema and 17 screen snapshots with a non-routed Java draft composer. This is a reviewable reconciliation, not completed signup/recovery functionality.

`AuthFlowDraftComposer` reuses the current typed Screen, Stack, Navigation, Introduction, Notice and presentation parameters. Its 17 flow requirements are Java enums/records, not executable JSON actions. Login delegates to the existing composer. Other previews contain no forms, actions or navigation destinations; they explicitly explain missing native/provider work. Missing legal configuration conditionally adds a notice. A configuration boolean cannot enable signup. The class is not a Spring bean and no controller calls it.

## Capability agreement with Stephan

`auth-flow-v1` is a proposed name only. The public controller rejects it (426 on login); it is absent from the supported capability enum. Existing auth-v1/auth-composition-v1/auth-composition-v2 responses and schemas remain unchanged. Current native code executes only auth.signIn, accepts only public/sessionVerified gates and keeps create-account/forgot-password destinations unavailable. Existing 14 mirrors remain byte-identical at ab3bc1d; no mirror update is needed.

Future enablement requires a separately reviewed dynamic grammar, native implementation and rollout agreement. Do not resurrect auth-v2 or infer compatibility from these preview documents. No draft success label establishes native state. The draft requirement metadata must never be serialized as proof of an SDK result.

## Unfinished work and acceptance gates

- Native signUp/resendConfirmation/sendPasswordReset/updatePassword, email/password/passwordConfirmation local bindings and secure forms. Credentials and token refresh remain entirely native.
- Independent native result gates: confirmation pending, provider-confirmed email, reset email sent, valid recovery session (also for password mismatch), completed password update, pending sign-in, expired-link/session and error states. Success routes cannot be entered through a BFF navigation action.
- continueSession must verify the current BFF identity/domain state; retry only repeats an actual native pending operation. Neither is an arbitrary command.
- Approved Terms/Privacy HTTPS configuration and signup legal behavior are missing. No legal URLs are invented; no signup operation is emitted.
- Real confirmation/recovery email delivery, PKCE callback handling, expiry/replay/account-switch/cancellation/offline/provider-rate-limit tests remain required. The configured callback alone proves none of these.
- Final form/action/notice/legal component parameters, accessibility/copy and dynamic layouts need paired native review before adding a new schema/capability. This PR does not claim these wire contracts are settled.

## Testing strategy

Java tests cover all 17 requirements and legal-configuration combinations using structural assertions, plus explicit recovery/success/pending-operation expectations. Existing parameterized invalid tests cover the shared grammar. HTTP tests prove the proposed and obsolete capabilities remain rejected. No new golden file is needed: previews use the existing small compatibility suite and schema. Add a committed example only for a distinct agreed cross-platform behavior or exact serialization requirement; business-state combinations remain in Java. No database or service changes accompany this draft.
