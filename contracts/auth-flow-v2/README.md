# Native authentication messages

`X-Scout-Capabilities: auth-flow-v2` supports the same login/createAccount/verifyEmail routes, typed components, actions and independent native-state gates as auth-flow-v1. It adds required `AuthScreen.parameters.messages`: a closed object with all 15 keys below. Every value is plain display text, 1–240 Unicode code points. Native must not interpret markup, URLs, interpolation or instructions from these strings.

Keys: missingCredentials, legalUnavailable, passwordMismatch, signupUnavailable, confirmationRequired, confirmationResent, resendFailed, invalidCallback, signOutFailed, unavailableFlow, invalidCredentials, weakPassword, rateLimited, sessionExpired, verificationFailed.

Java composers own message copy. Native SDK/state outcomes choose a typed key; receiving a catalog or showing a message never changes identity, pending state, operation eligibility or legal configuration. Credentials and email addresses never enter this catalog. Native uses minimal safe offline copy only when no validated catalog is available; malformed v2 catalogs reject the document rather than silently accepting partial input. A catalog must follow the current validated screen, not remain cached across an incompatible screen/account transition.

Older capabilities remain supported with no messages property. Strict older clients cannot opt into v2 implicitly. The new schema and one representative signup/catalog example are canonical; invalid cases are baseline-validated mutations, account-state combinations remain Java tests. Existing examples and schemas are not retired.

Rollout: deploy reviewed backend support before native selects this capability. This change supplies copy only; actual email delivery and callback acceptance remain independently verified through native Supabase and /v1/session. No database changes are required.
