# Account Verification — Sequential API Flow (Postman-style)

**Module:** Merchant Onboarding — Account Verification (Step 1)
**Base URL:** `{{baseUrl}}` = `http://localhost:8080`
**Content-Type:** `application/json` for every request
**Auth:** none for these endpoints (pre-authentication onboarding area)

The frontend performs **one** Step 1 screen. There is **no** `POST /verification-session`
call. The first OTP `send` creates the verification session on the server and returns
its opaque token. Every later request reuses that token.

> Store `data.verificationSession` from the first OTP send response as
> `{{verificationSession}}` and send it on every subsequent call.

---

## 0. Variables used by the collection

| Variable | Example | Where it comes from |
| --- | --- | --- |
| `baseUrl` | `http://localhost:8080` | environment |
| `email` | `merchant@example.com` | Step 1 form |
| `mobileNumber` | `916299349073` | Step 1 form (10 digits or `+91` + 10 digits) |
| `emailOtp` | `123456` | inbox |
| `mobileOtp` | `123456` | SMS / MSG91 widget |
| `emailVerificationGrant` | opaque string | email verify response |
| `mobileVerificationGrant` | opaque string | mobile verify response |
| `verificationSession` | opaque string | first OTP send response |

All responses use the existing envelope:

```json
{
  "success": true,
  "message": "...",
  "data": { },
  "timestamp": "2026-01-01T00:00:00Z",
  "traceId": "..."
}
```

Errors use `success: false` plus `error.code` / `error.message`.

---

## Email-first flow (default design)

### 1. EMAIL SEND — creates the session

`POST {{baseUrl}}/api/v1/auth/onboarding/email-otp/send`

```json
{
  "email": "{{email}}"
}
```

`verificationSession` is intentionally absent on the first call.

**200 OK**

```json
{
  "success": true,
  "data": {
    "message": "If the email address is valid, an OTP has been sent.",
    "expiresInSeconds": 300,
    "resendCooldownSeconds": 60,
    "verificationSession": "opaque-session-token",
    "sessionExpiresAt": "2026-01-01T00:30:00Z",
    "sessionExpiresInSeconds": 1800
  }
}
```

Save `data.verificationSession` as `{{verificationSession}}`.

> Re-sending email OTP: include the same `verificationSession`. The server validates
> it and reuses it; no second session is created.

```json
{
  "email": "{{email}}",
  "verificationSession": "{{verificationSession}}"
}
```

An unknown/expired supplied session is rejected with `VERIFICATION_SESSION_INVALID`
(or `VERIFICATION_SESSION_EXPIRED`) **before** an OTP is delivered.

---

### 2. EMAIL VERIFY — binds an email grant to that session

`POST {{baseUrl}}/api/v1/auth/onboarding/email-otp/verify`

```json
{
  "email": "{{email}}",
  "otp": "{{emailOtp}}",
  "verificationSession": "{{verificationSession}}"
}
```

**200 OK**

```json
{
  "success": true,
  "data": {
    "verified": true,
    "message": "Email verified successfully.",
    "verificationGrant": "opaque-email-grant"
  }
}
```

Save `data.verificationGrant` as `{{emailVerificationGrant}}`.

`verificationSession` is required. The grant is single-use, hash-stored and bound to
this session, this channel and this normalized email.

---

### 3. MOBILE SEND — reuses the same session

`POST {{baseUrl}}/api/v1/auth/onboarding/mobile-otp/send`

```json
{
  "mobileNumber": "{{mobileNumber}}",
  "verificationSession": "{{verificationSession}}"
}
```

**200 OK**

```json
{
  "success": true,
  "data": {
    "message": "If the mobile number is valid, an OTP has been sent.",
    "expiresInSeconds": 300,
    "resendCooldownSeconds": 60,
    "verificationSession": "opaque-session-token",
    "sessionExpiresAt": "2026-01-01T00:30:00Z",
    "sessionExpiresInSeconds": 1750
  }
}
```

The returned token must equal the email send token — the existing session is reused.
A new challenge invalidates any older unused mobile grant for that number.

---

### 4. MOBILE VERIFY — binds a mobile grant to the same session

`POST {{baseUrl}}/api/v1/auth/onboarding/mobile-otp/verify`

```json
{
  "mobileNumber": "{{mobileNumber}}",
  "otp": "{{mobileOtp}}",
  "verificationSession": "{{verificationSession}}"
}
```

**200 OK**

```json
{
  "success": true,
  "data": {
    "verified": true,
    "message": "Mobile verified successfully.",
    "verificationGrant": "opaque-mobile-grant"
  }
}
```

Save `data.verificationGrant` as `{{mobileVerificationGrant}}`.

---

### 5. TOKEN — consumes both grants and issues the onboarding JWT

`POST {{baseUrl}}/api/v1/auth/onboarding/token`

```json
{
  "email": "{{email}}",
  "mobileNumber": "{{mobileNumber}}",
  "emailVerificationGrant": "{{emailVerificationGrant}}",
  "mobileVerificationGrant": "{{mobileVerificationGrant}}",
  "verificationSession": "{{verificationSession}}"
}
```

**200 OK**

```json
{
  "success": true,
  "data": {
    "merchantId": 42,
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresAt": "2026-01-01T00:15:00Z",
    "expiresInSeconds": 900,
    "authority": "ONBOARDING_ACCESS"
  }
}
```

Use `Authorization: Bearer {{accessToken}}` for Steps 2–9.

The endpoint rejects the request (no JWT, no identity created) when:

| Condition | Error code |
| --- | --- |
| Missing/expired/unknown session | `VALIDATION_ERROR`, `VERIFICATION_SESSION_INVALID`, `VERIFICATION_SESSION_EXPIRED` |
| Grants from two sessions | `VERIFICATION_SESSION_MISMATCH` |
| Grant bound to another contact | `VERIFICATION_GRANT_CONTACT_MISMATCH` |
| Grant unknown / already used / expired | `VERIFICATION_GRANT_INVALID`, `VERIFICATION_GRANT_ALREADY_USED`, `VERIFICATION_GRANT_EXPIRED` |
| OTP state no longer verified / stale | `EMAIL_NOT_VERIFIED`, `MOBILE_NOT_VERIFIED`, `EMAIL_VERIFICATION_EXPIRED`, `MOBILE_VERIFICATION_EXPIRED` |
| Contacts already owned by different identities | `MERCHANT_IDENTITY_CONFLICT` |

Both grants are consumed atomically; a token request cannot succeed twice.

---

## Mobile-first flow (optional ordering)

The UI still shows email and mobile on one screen; only the order of OTP requests
changes. No extra endpoint is involved.

1. `POST /mobile-otp/send` with **only** `mobileNumber` → creates the session,
   returns `verificationSession`.
2. `POST /mobile-otp/verify` with mobile + OTP + session → `mobileVerificationGrant`.
3. `POST /email-otp/send` with `email` + **the same** `verificationSession` →
   reuses it.
4. `POST /email-otp/verify` with email + OTP + session → `emailVerificationGrant`.
5. `POST /token` with both grants + the same session → onboarding JWT.

The same session, the same guarantees and the same error codes apply.

---

## Legacy endpoint

`POST {{baseUrl}}/api/v1/auth/onboarding/verification-session` still exists for
backward compatibility and returns a session token with `expiresAt` /
`expiresInSeconds` (`1800`). New clients must not call it: the first OTP send
already returns everything it provides.
