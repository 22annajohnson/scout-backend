# Password recovery

Damon owns canonical Java composers/schema/examples; Stephan owns native recovery. Negotiate exact `X-Scout-Capabilities: auth-recovery-v1`. Existing capabilities and their bytes remain supported and unchanged. The new capability includes existing login/signup/confirmation plus GET screens forgotPassword, resetRequested, newPassword, passwordUpdated and recoveryExpired under `/v1/screens/auth/`. Only the new login restores the Forgot password destination. Public screen retrieval never creates recovery state; identity/query/native-state claims are ignored. Credential POSTs remain denied.

## Typed additions and native rules

Reuse current bounded containers, presentation tokens and local field bindings. Form passwordReset contains exactly one email; updatePassword contains exactly one password and passwordConfirmation, in either order. Both permit one optional Notice. No credential values or generic action payloads. Existing singleton/depth/size/ID rules remain.

- `public`: signIn/signUp/passwordReset forms. Native `auth.sendPasswordReset` requires the email form.
- `resetRequested`: no form. The same sendPasswordReset operation uses only the native pending email after a real provider acknowledgement. Response copy never confirms account existence or delivery.
- `passwordRecovery`: updatePassword form only. Native `auth.updatePassword` requires this independent native gate and matching password fields.
- `passwordUpdated`: no form, only safe navigation back to login. Established only after successful SDK password update and local session cleanup; it does not claim other devices were revoked.
- `recoveryExpired`: no form; Request a new reset link navigates to auth.forgotPassword, never directly grants recovery.

Navigation destinations remain login/createAccount plus forgotPassword; success/pending/recovery gates cannot be reached by generic navigation. Old confirmationPending/sessionVerified rules remain. All non-update credential forms require public; updatePassword requires passwordRecovery even without a submit action. Operations must match their form/gate. Native rechecks all these conditions independently of BFF rendering.

Pinned Supabase Swift PKCE exchanges emit signedIn, not the implicit-flow passwordRecovery event. Native therefore authorizes recovery only through SDK-verified PKCE exchange correlated with a locally initiated reset intent (bounded expiry, matching verified email/account and BFF UUID equality). Ordinary session restore, a URL type parameter or screen GET cannot grant recovery. Native preserves minimal intent securely for interrupted flows, clears/invalidates it on account changes and sign-out, and rejects cancelled/replayed/mismatched recovery. SDK owns tokens and PKCE storage; passwords are never persisted. Exact callback remains scout://auth/callback. Native must clear recovery authority after completion/cancellation and keep recovery-only sessions out of normal signed-in UI.

## Messages, examples and design

The required closed catalog has the existing 15 auth-flow-v2 keys plus missingEmail, missingPassword, resetRequestFailed, passwordUpdateFailed and recoveryExpired. Values remain plain text, 1–240 Unicode code points. Native outcomes select keys; copy cannot grant state/authority.

One new-password golden anchors the new form/gate/catalog. One independent public-password-update negative anchors the cross-platform security boundary. Other states and invalid inputs are Java/Swift structural/mutation tests, not extra JSON files.

Figma authentication frames 262:4119, 262:4154, 262:4176, 262:4211 and 262:4303 supply copy and reused components. Existing bundled native logo/atmosphere/styles remain. Footer Back to sign in provides navigation; header Back remains omitted in the current vocabulary. Supporting reset privacy text is included in the Notice rather than introducing a separate text component; no unfinished profile/onboarding persistence claim is made. Whole-composition overflow follows the accepted native layout behavior.

## Delivery

Deploy reviewed backend support before selecting this capability in native. No database migration or production deployment is part of this increment. Provider email/callback delivery, reset-intent expiry and old/new-password behavior require real development acceptance after automated tests. Onboarding remains queued until recovery is accepted.
