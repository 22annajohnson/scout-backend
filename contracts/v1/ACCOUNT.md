# Verified account boundary

`GET /v1/me` requires the normal bearer access token, no capability header. Success uses `account.schema.json`: version/requestId/result containing only userId and emailVerified=true. It performs no writes and caches no user result; Cache-Control is no-store. No client-supplied user ID, email-confirmed flag or onboarding status is accepted.

This endpoint first passes the existing JWT filter, then `VerifiedAccountService` obtains the current provider user through the infrastructure adapter. Provider user ID must equal the verified JWT subject, `is_anonymous` must be false, and `email_confirmed_at` must be a valid timestamp. Otherwise return 401 (invalid identity), 403 (unconfirmed/anonymous/forbidden) or 503 (provider/configuration failure). Outages, malformed/oversized responses, rate limits and redirects fail closed. Requests have connect/read timeouts, response size bounded to 64 KiB, and redirects disabled to avoid bearer leakage. Error bodies are redacted and follow the v1 error schema.

Configuration: SUPABASE_URL plus SUPABASE_PUBLISHABLE_KEY. Neither a service-role key nor database credentials are needed. Native sign-in/refresh/recovery still use Supabase directly; the BFF only performs authenticated GET /auth/v1/user with the caller's existing bearer. HTTPS required except literal loopback used by isolated tests. The provider URL is trusted deployment configuration, never client input.

Modules: presentation/account owns HTTP mapping; domain/account owns eligibility and actor identity; infrastructure/auth owns provider I/O. Domain imports neither presentation, persistence nor Spring/network libraries. A boundary test enforces that dependency direction. Future repositories must accept this authorized actor and still scope every query/write to it; provider identity does not authorize arbitrary JDBC rows. No account information from user-editable metadata is used for authorization.

`/v1/session` remains the existing JWT identity diagnostic and is unchanged. `/v1/me` does not yet return onboarding state; native must not guess completed status. A durable onboarding API follows in a separate reviewed increment. Local signed-provider tests are not proof of live provider availability. No migration or live service restart is part of this PR.

Reference: [Supabase current-user verification](https://supabase.com/docs/reference/javascript/auth-getuser) describes the provider network lookup as the authenticated source for authorization rules; this adapter implements that HTTP boundary in Java.
