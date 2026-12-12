# Onboarding refresh-token flow

The initial `POST /api/v1/auth/onboarding/token` contract is unchanged. After the existing email/mobile verification grants are consumed and the merchant identity is resolved, the backend creates one refresh session and returns its opaque credential only in the `RTTMT_ONBOARDING_REFRESH` HttpOnly cookie. The cookie value is never included in JSON or persisted as plaintext.

Refresh sessions have a fixed seven-day lifetime from initial issuance. Rotation replaces the current token but does not change the session expiry. Every token in a session expires at the session expiry. A session row points to exactly one current token row; each used token records its replacement.

`POST /api/v1/auth/onboarding/refresh` rotates the cookie and returns a new 15-minute access JWT. The refresh operation locks the session and presented token rows and checks session state, expiry, merchant status, and `token_version`. A concurrent request cannot create a second current token. Reuse of a previously rotated token revokes that device session; the revocation commits before the endpoint returns HTTP 401.

`POST /api/v1/auth/onboarding/logout` revokes only the refresh session identified by its cookie and clears that cookie. Account-wide invalidation remains available through merchant `token_version` changes.

## Cookie and trusted origins

The cookie uses `Path=/api/v1/auth/onboarding`, `HttpOnly`, configurable `Secure`, and configurable `SameSite`. `RTTMT_REFRESH_TRUSTED_ORIGINS` configures the exact origins allowed to use the cookie endpoints. Credentialed CORS is restricted to the token, refresh, and logout paths. Refresh and logout reject missing or untrusted `Origin` headers.

For local HTTP development, defaults are `http://localhost:3000`, `Secure=false`, and `SameSite=Lax`. Production must set `RTTMT_REFRESH_COOKIE_SECURE=true`. If frontend and API are cross-site, set `RTTMT_REFRESH_COOKIE_SAME_SITE=None`; this requires Secure. If they are same-site, use Lax unless deployment requirements call for stricter behavior. No cookie Domain is set, so it is host-only.

Example environment configuration:

```text
RTTMT_REFRESH_TRUSTED_ORIGINS=https://onboarding.example.com
RTTMT_REFRESH_COOKIE_SECURE=true
RTTMT_REFRESH_COOKIE_SAME_SITE=Lax
```

## Response-loss behavior

Rotation commits the replacement token hash and marks the presented token used before the HTTP response reaches the browser. If the response is lost after commit, the browser may still hold the now-used token. A retry is treated as token reuse and revokes that refresh session. The merchant must restart the email/mobile verification flow to establish a new refresh session. This fail-closed behavior prevents accepting a consumed token twice.

## Postman outline

1. Complete the existing email and mobile OTP flow, then call the initial token endpoint with its existing request body. Store the returned access JWT and allow Postman to retain the `RTTMT_ONBOARDING_REFRESH` cookie.
2. Call refresh with `Origin: http://localhost:3000` and no body. Postman sends the cookie; save the new access JWT and replacement cookie.
3. Re-submit a copy of the old cookie with the same Origin. The endpoint returns 401 and revokes that refresh session. The current cookie for that session will then also return 401.
4. Call logout with the current cookie and trusted Origin. The response clears the cookie and revokes only that session; other independent device cookies remain usable.
