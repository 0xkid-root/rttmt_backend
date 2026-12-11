# RTTMT Backend API Audit: Step 1 Account Verification and Step 2 Business Profile

Audit scope: actual backend source at `C:\Users\techa\Desktop\RTTMT_PROJECT\rttmt-backend`.
Audit date: 2026-12-11.

No source code was modified. This document describes endpoints that exist in the source and explicitly labels missing endpoints.

## 1. Project/module overview

The onboarding implementation is under `com.rttmt.modules.onboarding`. The main modules used here are:

- Email OTP: `onboarding/emailotp`
- Mobile OTP: `onboarding/mobileotp`
- Verification sessions and grants: `onboarding/auth/verification`
- Onboarding JWT: `onboarding/auth`
- Application creation: `onboarding/service/application`
- Step 2: `onboarding/controller/BusinessProfileController`, `onboarding/service/businessprofile/BusinessProfileService`
- Security and ownership: `shared/security` and `onboarding/security`

The backend is Spring Boot, Spring Security, Spring Data JPA, Bean Validation, and MySQL. API responses use the shared `ApiResponse<T>` envelope:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {},
  "timestamp": "2026-...",
  "traceId": "..."
}
```

Error responses use:

```json
{
  "success": false,
  "message": "Human-readable message",
  "error": {
    "code": "ERROR_CODE",
    "message": "Human-readable message",
    "details": []
  },
  "timestamp": "2026-...",
  "traceId": "..."
}
```

`data` and `error.details` may be omitted for some responses because of `JsonInclude.NON_NULL`. A successful Step 2 response includes `data`.

## 2. Complete Step 2 API inventory

| Operation | Method | URL | Auth |
|---|---|---|---|
| Save/create or update Business Profile | `PUT` | `/api/v1/onboarding/{onboardingReference}/business-profile` | Onboarding JWT required |
| Retrieve saved Business Profile | `GET` | `/api/v1/onboarding/{onboardingReference}/business-profile` | Onboarding JWT required |

Supporting application API used before Step 2:

| Operation | Method | URL | Auth |
|---|---|---|---|
| Create onboarding application and initialize steps | `POST` | `/api/v1/onboarding/applications` | Onboarding JWT required |

Step 2 master-data APIs:

| Operation | Method | URL | Auth |
|---|---|---|---|
| List business categories | `GET` | `/api/v1/master-data/business-categories` | Onboarding JWT required |
| List subcategories for a category | `GET` | `/api/v1/master-data/business-categories/{categoryCode}/subcategories` | Onboarding JWT required |
| List monthly transaction volumes | `GET` | `/api/v1/master-data/monthly-transaction-volumes` | Onboarding JWT required |

The category and subcategory maps remain in Java source data. `ExpectedMonthlyVolume` remains a Java enum. The new APIs expose the existing values; they do not add database tables or create new values.

## 3. Step 2 exact endpoint specifications

### 3.1 Save or update Business Profile

**Method and URL**

```http
PUT /api/v1/onboarding/{onboardingReference}/business-profile
```

**Required headers**

- `Authorization: Bearer {{accessToken}}`
- `Content-Type: application/json`

`Accept: application/json` is optional.

**Authentication and authorization**

- The route requires an onboarding JWT bearer token.
- The JWT must have:
  - `token_type = ONBOARDING_ACCESS`
  - current `ver` matching the merchant account
  - active merchant account
- The URL reference must belong to the authenticated merchant.
- Unknown, legacy unowned, or another merchant's reference resolves to `404`.

**Request body**

```json
{
  "brandName": "RTTMT",
  "businessCategory": "FINANCIAL_SERVICES_FINTECH",
  "subCategory": "Payment Intermediaries & Gateways",
  "websiteUrl": "https://rttmt.com",
  "mobileAppUrl": "https://play.google.com/store/apps/details?id=example",
  "businessDescription": "Next-generation unified payments.",
  "expectedMonthlyVolume": "TIER_3",
  "averageTransactionValue": 4500.00
}
```

All eight fields are part of the actual `BusinessProfileRequest`. Unknown JSON fields are not defined by the DTO contract.

**Field-by-field validation**

| Backend JSON field | Java type | Required | Validation / mapping |
|---|---|---|---|
| `brandName` | `String` | Yes | `@NotBlank`; trimmed before persistence; max 255 characters |
| `businessCategory` | `BusinessCategory` enum | Yes | `@NotNull`; exact enum code required; display labels are not a server submission format |
| `subCategory` | `String` | Yes | `@NotBlank`; trimmed; max 150 characters; must match an allowed subcategory for the selected category |
| `websiteUrl` | `String` | Yes | `@NotBlank`; Hibernate `@URL`; max 500 characters |
| `mobileAppUrl` | `String` | No | May be omitted or `null`; if blank, persisted as `null`; Hibernate `@URL`; max 500 characters |
| `businessDescription` | `String` | Yes | `@NotBlank`; trimmed; 1–1000 characters |
| `expectedMonthlyVolume` | `ExpectedMonthlyVolume` enum | Yes | `@NotNull`; exact enum code required |
| `averageTransactionValue` | `BigDecimal` | Yes | `@NotNull`; `@DecimalMin("0.01")`; `@Digits(integer=17,fraction=2)`; effectively positive and DECIMAL(19,2) compatible |

Database constraints additionally require the details row's Step 2 fields. The details table's average-transaction-value check is `>= 0`, but the DTO validation is stricter: it must be `>= 0.01`.

**Exact allowed category enum values**

| Enum code | Display label |
|---|---|
| `SOFTWARE_TECHNOLOGY_SAAS` | Software & Technology (SaaS) |
| `ECOMMERCE_DIGITAL_RETAIL` | E-Commerce & Digital Retail |
| `FINANCIAL_SERVICES_FINTECH` | Financial Services & FinTech |
| `EDUCATION_EDTECH` | Education & EdTech |
| `HEALTHCARE_PHARMACEUTICALS` | Healthcare & Pharmaceuticals |
| `LOGISTICS_SUPPLY_CHAIN_TRANSPORT` | Logistics, Supply Chain & Transport |
| `HOSPITALITY_TRAVEL_EVENTS` | Hospitality, Travel & Events |

**Exact subcategory mappings**

`SOFTWARE_TECHNOLOGY_SAAS`

- Enterprise SaaS Solutions
- Cloud Infrastructure & Hosting
- Developer Tools & APIs
- Consumer Web & Mobile Apps
- IT Consulting & Managed Services

`ECOMMERCE_DIGITAL_RETAIL`

- Apparel & Fashion Retail
- Electronics & Appliances
- Consumer Packaged Goods (FMCG)
- Books, Media & Stationery
- D2C Specialist Brands

`FINANCIAL_SERVICES_FINTECH`

- Payment Intermediaries & Gateways
- Lending & Credit Platforms
- InsurTech Solutions
- WealthTech & Investment Advisors
- Financial Analytics & Accounting

`EDUCATION_EDTECH`

- K-12 Online Learning
- Higher Education & Professional Upskilling
- Test Preparation & Coaching
- Vocational Training & Skill Certification

`HEALTHCARE_PHARMACEUTICALS`

- Telemedicine & Digital Consultations
- Pharmacy & Medical Supplies
- Diagnostics & Lab Test Booking
- Health & Wellness Platforms

`LOGISTICS_SUPPLY_CHAIN_TRANSPORT`

- On-demand Courier & Last-Mile Delivery
- Freight Forwarding & Trucking
- Fleet Management Platforms
- Warehousing & Fulfillment

`HOSPITALITY_TRAVEL_EVENTS`

- Hotel & Accommodation Booking
- Travel Agency & Tour Operations
- Ticketing & Event Management
- Food & Dining Reservations

**Expected-monthly-volume enum values**

| Enum code | UI description in source comments |
|---|---|
| `TIER_1` | Under ₹1 Lakh / month |
| `TIER_2` | ₹1 Lakh – ₹50 Lakhs / month |
| `TIER_3` | ₹50 Lakhs – ₹2 Crores / month |
| `TIER_4` | ₹2 Crores – ₹10 Crores / month |
| `TIER_5` | Above ₹10 Crores / month (Enterprise) |

**Successful response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-XXXXXXXX",
    "brandName": "RTTMT",
    "businessCategory": "FINANCIAL_SERVICES_FINTECH",
    "subCategory": "Payment Intermediaries & Gateways",
    "websiteUrl": "https://rttmt.com",
    "mobileAppUrl": "https://play.google.com/store/apps/details?id=example",
    "businessDescription": "Next-generation unified payments.",
    "expectedMonthlyVolume": "TIER_3",
    "averageTransactionValue": 4500.00,
    "completed": true
  },
  "timestamp": "2026-...",
  "traceId": "..."
}
```

This is an illustrative response labeled by shape, but it matches the actual `BusinessProfileResponse` DTO.

**Operation behavior**

- Creates or updates Step 2 profile information.
- The details entity is a one-to-one record.
- Repeated `PUT` updates the existing record; it does not create a duplicate.
- The full request is required. This is not a partial-save/patch API.
- Saving does not silently mutate the URL.
- `brandName`, `subCategory`, and `businessDescription` are trimmed.
- Blank optional `mobileAppUrl` is persisted as `null`.
- Replaces stored values from the request; omitted optional `mobileAppUrl` becomes `null`.

**Progress behavior**

- The application must be `DRAFT` or `NEEDS_CORRECTION`.
- On successful persistence, Step 2 progress is `COMPLETED`, with `completedAt`.
- If `currentStep <= 2`, it advances `currentStep` to `3` and `currentStage` to `3`.
- Validation or persistence failure does not mark progress completed or advance the step.

**Duplicate behavior**

- Repeated `PUT` updates the same `merchant_onboarding_details` row and is not a duplicate insert.
- There is no `Idempotency-Key` handling for Step 2.
- Concurrent sends are protected by transactional locking and one-to-one database constraints.

**Possible errors**

| Status | Example `error.code` | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Missing/blank field, invalid URL, size violation, invalid enum/JSON value, invalid amount |
| `400` | `INVALID_CATEGORY_SUBCATEGORY` | Subcategory does not belong to selected category |
| `400` | `INVALID_BUSINESS_CATEGORY` | Category is null |
| `400` | `INVALID_BUSINESS_SUBCATEGORY` | Subcategory is null/blank |
| `400` | `MALFORMED_JSON` | Malformed JSON or unreadable enum/request body |
| `401` | `UNAUTHORIZED` | Missing/invalid/expired Bearer JWT |
| `404` | `RESOURCE_NOT_FOUND` | Unknown or unowned onboarding reference |
| `409` | `ONBOARDING_NOT_EDITABLE` | Status is not `DRAFT` or `NEEDS_CORRECTION` |
| `405` | `METHOD_NOT_ALLOWED` | Wrong HTTP method |
| `500` | `INTERNAL_SERVER_ERROR` | Unhandled server failure |

### 3.2 Retrieve Business Profile

**Method and URL**

```http
GET /api/v1/onboarding/{onboardingReference}/business-profile
```

**Required headers**

- `Authorization: Bearer {{accessToken}}`
- `Accept: application/json` optional

**Authentication and authorization**

Same merchant ownership and JWT rules as the save endpoint.

**Operation behavior**

- Retrieves saved profile information by owner-scoped onboarding reference.
- Returns `completed=true` if Step 2 progress is `COMPLETED`; otherwise `false`.
- If no details row exists, returns the same DTO with all profile fields `null` and `completed=false`.
- `GET` does not check editable status.
- This API supports retrieving saved Step 2 information.

**Successful response with saved profile**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-XXXXXXXX",
    "brandName": "RTTMT",
    "businessCategory": "FINANCIAL_SERVICES_FINTECH",
    "subCategory": "Payment Intermediaries & Gateways",
    "websiteUrl": "https://rttmt.com",
    "mobileAppUrl": null,
    "businessDescription": "Next-generation unified payments.",
    "expectedMonthlyVolume": "TIER_3",
    "averageTransactionValue": 4500.00,
    "completed": true
  },
  "timestamp": "2026-...",
  "traceId": "..."
}
```

**Illustrative empty/not-started response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-XXXXXXXX",
    "brandName": null,
    "businessCategory": null,
    "subCategory": null,
    "websiteUrl": null,
    "mobileAppUrl": null,
    "businessDescription": null,
    "expectedMonthlyVolume": null,
    "averageTransactionValue": null,
    "completed": false
  },
  "timestamp": "2026-...",
  "traceId": "..."
}
```

`null` fields are returned because the response DTO sets them to `null`; the shared `ApiResponse` serialization includes the nested DTO fields despite `JsonInclude` unless Jackson null exclusion is also applied to the nested record by configuration.

**Possible errors**

| Status | Example `error.code` | Condition |
|---|---|---|
| `401` | `UNAUTHORIZED` | Missing/invalid/expired Bearer JWT |
| `404` | `RESOURCE_NOT_FOUND` | Unknown or unowned onboarding reference |
| `500` | `INTERNAL_SERVER_ERROR` | Unhandled server failure |

## 4. Supporting application creation API

This API is not Step 2 itself, but Step 2 requires an application reference created by it.

### `POST /api/v1/onboarding/applications`

**Required headers**

- `Authorization: Bearer {{accessToken}}`
- `Content-Type: application/json`
- `Idempotency-Key: <optional string>` optional

**Request body**

```json
{
  "email": "merchant@example.com",
  "mobileNumber": "916299349073"
}
```

| Field | Type | Required | Validation |
|---|---|---|---|
| `email` | `String` | Yes | `@NotBlank`, `@Email`, max 254 characters |
| `mobileNumber` | `String` | Yes | `@NotBlank`, max 20 characters at web validation; additionally normalized by backend |

The request contacts must exactly match the JWT merchant account.

The backend creates:

- `merchant_onboarding` with `DRAFT`
- unique `onboardingReference`
- `currentStep=2`
- `currentStage=2`
- Step 1 progress `COMPLETED`
- Step 2–9 progress `NOT_STARTED`

The application response includes:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-XXXXXXXX",
    "status": "DRAFT",
    "currentStage": 2,
    "currentStep": 2,
    "email": "merchant@example.com",
    "mobile": "916299349073",
    "emailVerifiedAt": "2026-...",
    "mobileVerifiedAt": "2026-...",
    "createdAt": "2026-...",
    "businessProfileStep": 2
  }
}
```

Illustrative response; the shape matches `OnboardingApplicationResponse`.

Duplicate protection:

- If `Idempotency-Key` already maps to the authenticated merchant and contacts, the existing application is returned.
- If the key belongs to another merchant or maps to different contacts, returns `409`.
- The key is unique in MySQL.

Relevant errors:

- `400 EMAIL_NOT_VERIFIED`
- `400 MOBILE_NOT_VERIFIED`
- `403 MERCHANT_CONTACT_MISMATCH`
- `409 IDEMPOTENCY_KEY_CONFLICT`
- `401 MERCHANT_ACCOUNT_NOT_FOUND`
- `401 MERCHANT_ACCOUNT_INACTIVE`

## 5. Master data and dropdown APIs

### 5.1 Business categories

**Endpoint**

```http
GET /api/v1/master-data/business-categories
Authorization: Bearer {{accessToken}}
```

Categories come from `BusinessCategory.all()`. No database category table is used.

Illustrative successful response:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": [
    {
      "code": "SOFTWARE_TECHNOLOGY_SAAS",
      "label": "Software & Technology (SaaS)"
    },
    {
      "code": "ECOMMERCE_DIGITAL_RETAIL",
      "label": "E-Commerce & Digital Retail"
    }
  ]
}
```

The response contains all seven existing category enums.

### 5.2 Subcategories

**Endpoint**

```http
GET /api/v1/master-data/business-categories/{categoryCode}/subcategories
Authorization: Bearer {{accessToken}}
```

Subcategories come from `BusinessCategoryMapping.subcategoriesFor(category)`. Exact existing text is returned in both `value` and `label`.

Example for `FINANCIAL_SERVICES_FINTECH`:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": [
    {
      "value": "Payment Intermediaries & Gateways",
      "label": "Payment Intermediaries & Gateways"
    },
    {
      "value": "Lending & Credit Platforms",
      "label": "Lending & Credit Platforms"
    }
  ]
}
```

An unknown or non-exact category code returns `400 INVALID_BUSINESS_CATEGORY`. The Step 2 PUT API continues to validate category/subcategory combinations.

### 5.3 Monthly-volume tiers

**Endpoint**

```http
GET /api/v1/master-data/monthly-transaction-volumes
Authorization: Bearer {{accessToken}}
```

Values come from `ExpectedMonthlyVolume.all()`.

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": [
    {
      "code": "TIER_1",
      "label": "Under ₹1 Lakh / month"
    },
    {
      "code": "TIER_2",
      "label": "₹1 Lakh – ₹50 Lakhs / month"
    },
    {
      "code": "TIER_3",
      "label": "₹50 Lakhs – ₹2 Crores / month"
    },
    {
      "code": "TIER_4",
      "label": "₹2 Crores – ₹10 Crores / month"
    },
    {
      "code": "TIER_5",
      "label": "Above ₹10 Crores / month (Enterprise)"
    }
  ]
}
```

### 5.4 Other supporting/master APIs

- No dropdown API or enum metadata API was found for Step 2.
- Frontend must duplicate or retrieve source-defined enum values; categories and subcategories are not database-driven.

## 6. Database entities and relationships

Step 2 uses:

| Table/entity | Relationship / purpose |
|---|---|
| `merchant_onboarding` / `MerchantOnboarding` | Parent application, public reference, status, stage, step, verified contacts, owner |
| `merchant_onboarding_details` / `MerchantOnboardingDetails` | One-to-one with parent; stores Business Profile fields |
| `merchant_onboarding_step_progress` / `MerchantOnboardingStepProgress` | Unique per `(onboarding_id, step_number)`; Step 2 status |
| `merchant_account` / `MerchantAccount` | Stable JWT identity/owner |

Exact Step 2 entity fields:

| DTO/API field | Entity field | Database column |
|---|---|---|
| `brandName` | `businessOperatingName` | `business_operating_name` |
| `businessCategory` | `businessCategory` | `business_category` |
| `subCategory` | `businessSubcategory` | `business_subcategory` |
| `websiteUrl` | `websiteUrl` | `website_url` |
| `mobileAppUrl` | `mobileAppUrl` | `mobile_app_url` |
| `businessDescription` | `businessDescription` | `business_description` |
| `expectedMonthlyVolume` | `expectedMonthlyVolume` | `expected_monthly_volume` |
| `averageTransactionValue` | `averageTransactionValue` | `average_transaction_value` |

Relationships:

- `MerchantOnboarding` to `MerchantOnboardingDetails`: one-to-one, cascade all, orphan removal.
- `MerchantOnboardingDetails` to `MerchantOnboarding`: required and unique `onboarding_id`.
- `MerchantOnboarding` to `MerchantOnboardingStepProgress`: one-to-many; unique `(onboarding_id, step_number)`.
- Step 2 details are not exposed directly in the public DTO.

## 7. Authentication and authorization

Public endpoints:

- `/api/v1/auth/onboarding/**`

Protected onboarding endpoints:

- `/api/v1/onboarding/**`
- `/api/v1/master-data/**`
- require authority `ONBOARDING_ACCESS`
- require valid JWT, active merchant account, matching token version

For application-reference routes, ownership is additionally enforced by `OnboardingOwnershipInterceptor`.

Unknown, unowned, and cross-owner references are deliberately masked as `404 RESOURCE_NOT_FOUND`.

## 8. Step 2 Postman testing sequence

### Environment variables

Create these variables:

| Variable | Example use |
|---|---|
| `baseUrl` | `http://localhost:8080` |
| `accessToken` | Value from onboarding token API |
| `onboardingReference` | Value from application creation |
| `verificationSession` | Value from OTP send/verify flow |

Do not save real OTP values or secrets in the collection.

### Sequence

1. Set `baseUrl`.
2. Complete Step 1 and obtain `accessToken`.
3. Call `POST {{baseUrl}}/api/v1/onboarding/applications` with the verified email and mobile.
4. Save `data.onboardingReference` to `onboardingReference`.
5. Call `GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/business-profile` with Bearer token; initially `completed=false` and fields `null`.
6. Call `PUT` with a complete valid body; save no secret data.
7. Verify `data.completed=true`.
8. Call `GET` again and compare values.
9. Repeat the same `PUT` body to verify it updates rather than duplicates.
10. Call with invalid enum, invalid subcategory, invalid URL, missing field, zero/negative amount, or overlong description and verify `400`.
11. Call without `Authorization`, and then with an invalid/expired JWT, verify `401`.
12. Call with a reference owned by another merchant or an invented reference, verify `404`.

### Missing/invalid JWT test

Send no Authorization header or `Authorization: Bearer invalid-value`.

Expected:

- `401 Unauthorized`
- `success=false`
- `error.code=UNAUTHORIZED`

### Invalid onboardingReference test

Use a value not generated by the backend.

Expected:

- `404 Not Found`
- `success=false`
- `error.code=RESOURCE_NOT_FOUND`

### MySQL verification

After successful `PUT`, inspect:

- `merchant_onboarding_details`:
  - exactly one row with `onboarding_id` matching the application
  - Step 2 column values match the request
- `merchant_onboarding_step_progress`:
  - exactly one row for `step_number=2`
  - `step_status=COMPLETED`
  - `completed_at` is set
- `merchant_onboarding`:
  - `current_step=3`
  - `current_stage=3`
  - status remains `DRAFT` or `NEEDS_CORRECTION`

Repeated `PUT` should not increase details or Step 2 progress row counts.

## 9. Step 1 Email OTP and Mobile OTP API documentation

### 9.1 Email OTP send

**Method and URL**

```http
POST /api/v1/auth/onboarding/email-otp/send
```

**Authentication:** None.

**Headers**

- `Content-Type: application/json`
- `Accept: application/json` optional

**Request body**

```json
{
  "email": "merchant@example.com",
  "verificationSession": "{{verificationSession}}"
}
```

`verificationSession` is optional. Omit it on the first send to let the backend create it.

| Field | Type | Required | Validation |
|---|---|---|---|
| `email` | `String` | Yes | `@NotBlank`, `@Email` |
| `verificationSession` | `String` | No | If supplied, must be active and known |

**Response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "message": "If the email address is valid, a verification code has been sent.",
    "expiresInSeconds": 300,
    "resendCooldownSeconds": 60,
    "verificationSession": "<opaque-session-token>",
    "sessionExpiresAt": "2026-...",
    "sessionExpiresInSeconds": 1800
  }
}
```

Illustrative response; no OTP or secret is returned.

**Policy**

- OTP expires after 5 minutes by default.
- Resend cooldown is 60 seconds.
- Maximum verification attempts is 5.
- Per-email send limit is 5 sends per 1-hour window.
- Per-IP send limit is 20 send requests per 1-hour window.
- A new challenge replaces/invalidate the previous email OTP.
- Sending a new challenge invalidates unused email verification grants.

**Possible errors**

| Status | Code | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Missing or invalid email |
| `400` | `VERIFICATION_SESSION_INVALID` | Supplied unknown session |
| `400` | `VERIFICATION_SESSION_EXPIRED` | Supplied expired session |
| `429` | `OTP_RESEND_COOLDOWN` | Resend cooldown not elapsed |
| `429` | `OTP_SEND_RATE_LIMIT_EXCEEDED` | Email or IP send limit exceeded |
| `409` | `CONFLICT` | Retry/concurrency limit exhausted |
| `502/503` | Provider-specific | Email delivery provider failure |

### 9.2 Email OTP verify

**Method and URL**

```http
POST /api/v1/auth/onboarding/email-otp/verify
```

**Authentication:** None.

**Request body**

```json
{
  "email": "merchant@example.com",
  "otp": "<6-digit-code>",
  "verificationSession": "{{verificationSession}}"
}
```

| Field | Type | Required | Validation |
|---|---|---|---|
| `email` | `String` | Yes | `@NotBlank`, `@Email` |
| `otp` | `String` | Yes | `@NotBlank`; exactly 6 digits in service |
| `verificationSession` | `String` | Yes | Active server-issued session |

**Successful response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "verified": true,
    "message": "Email verified successfully.",
    "verificationGrant": "<opaque-email-verification-grant>"
  }
}
```

Illustrative; save the grant and it is single-use.

**Policy and errors**

| Status | Code | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Missing email/session/OTP or invalid email |
| `400` | `OTP_INVALID` | Wrong/invalid/inactive OTP |
| `400` | `OTP_EXPIRED` | OTP expired |
| `400` | `VERIFICATION_SESSION_REQUIRED/INVALID/EXPIRED` | Session problem |
| `429` | `OTP_MAX_ATTEMPTS_EXCEEDED` | 5 incorrect verification attempts |
| `409` | `OTP_ALREADY_VERIFIED` | OTP/record already verified |

Per-IP email verification limit is 20 requests per 1-hour window. The email verify controller reuses the `OtpRateLimiter` key for verification. The source does not expose a distinct public code for IP verification limit: it currently uses `OTP_SEND_RATE_LIMIT_EXCEEDED`/`MSG_SEND_RATE_LIMIT` for email IP limit failure.

### 9.3 Mobile OTP send

**Method and URL**

```http
POST /api/v1/auth/onboarding/mobile-otp/send
```

**Authentication:** None.

**Request body**

```json
{
  "mobileNumber": "9876543210",
  "verificationSession": "{{verificationSession}}"
}
```

`verificationSession` is optional on first mobile-first send and should be reused after email verification.

| Field | Type | Required | Validation |
|---|---|---|---|
| `mobileNumber` | `String` | Yes | `@NotBlank`, max 20 chars; normalized by backend |
| `verificationSession` | `String` | No | If supplied, must be active |

Accepted mobile forms include:

- `9876543210`
- `919876543210`
- `+919876543210`
- reasonable spacing/dashes/parentheses

The backend normalizes to `91XXXXXXXXXX`. The final Indian mobile pattern is `91` plus a 10-digit number starting 6–9.

**Successful response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "message": "A verification code has been sent to your mobile number.",
    "expiresInSeconds": 300,
    "resendCooldownSeconds": 60,
    "verificationSession": "<opaque-session-token>",
    "sessionExpiresAt": "2026-...",
    "sessionExpiresInSeconds": 1800
  }
}
```

Illustrative response; no MSG91 token or reqId is returned.

**Policy**

- Resend cooldown: 60 seconds.
- OTP lifetime: 5 minutes.
- Maximum verification attempts: 5.
- Per-mobile send limit: 5 per 1-hour window.
- Per-IP send limit: 20 send requests per 1-hour window.
- A fresh challenge replaces the previous server-side reqId.

**Possible errors**

| Status | Code | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR`/`MOBILE_INVALID` | Invalid/missing mobile |
| `400` | `VERIFICATION_SESSION_INVALID/EXPIRED` | Supplied session problem |
| `409` | `MOBILE_ALREADY_VERIFIED` | Mobile is currently verified and verification proof is still fresh |
| `429` | `MOBILE_OTP_RESEND_COOLDOWN` | Resend cooldown |
| `429` | `MOBILE_OTP_RATE_LIMITED` | Mobile/IP send limit |
| `422` | `MOBILE_OTP_CAPTCHA_REJECTED` | MSG91 captcha rejected |
| `503` | `MSG91_PROVIDER_ERROR` | MSG91/provider unavailable |

### 9.4 Mobile OTP verify

**Method and URL**

```http
POST /api/v1/auth/onboarding/mobile-otp/verify
```

**Authentication:** None.

**Request body**

```json
{
  "mobileNumber": "9876543210",
  "otp": "<4-to-8-digit-code>",
  "verificationSession": "{{verificationSession}}"
}
```

| Field | Type | Required | Validation |
|---|---|---|---|
| `mobileNumber` | `String` | Yes | Backend normalizes and validates Indian mobile |
| `otp` | `String` | Yes | Exactly 4–8 digits |
| `verificationSession` | `String` | Yes | Active server-issued session |

**Successful response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "verified": true,
    "message": "Mobile verified successfully.",
    "verificationGrant": "<opaque-mobile-verification-grant>"
  }
}
```

Illustrative; save the mobile grant and it is single-use.

**Provider flow**

1. Validate active session.
2. Validate OTP format.
3. Apply per-IP verify rate limit.
4. Load normalized mobile state with locking.
5. Call MSG91 `verifyOtp` using server-stored reqId.
6. On success, extract provider access token.
7. Call MSG91 access-token verification.
8. Confirm provider identifier matches the submitted normalized mobile.
9. Mark mobile OTP `VERIFIED` and clear server reqId.
10. Issue an opaque mobile verification grant bound to channel, contact, and session.

**Possible errors**

| Status | Code | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR`/`MOBILE_INVALID` | Missing/invalid mobile or OTP format |
| `400` | `MOBILE_OTP_INVALID` | Wrong OTP or invalid state |
| `400` | `MOBILE_OTP_EXPIRED` | Expired code |
| `400` | `MOBILE_OTP_NOT_FOUND` | No server state |
| `400` | `MOBILE_OTP_IDENTIFIER_MISMATCH` | Provider verified identifier differs |
| `400` | `VERIFICATION_SESSION_REQUIRED/INVALID/EXPIRED` | Session problem |
| `429` | `MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED` | 5 incorrect attempts |
| `429` | `MOBILE_OTP_RATE_LIMITED` | Per-IP verification send limit |
| `409` | `MOBILE_ALREADY_VERIFIED` | OTP already verified |
| `503` | `MSG91_PROVIDER_ERROR` | Provider unavailable |

### 9.5 Legacy/optional verification-session creation

**Method and URL**

```http
POST /api/v1/auth/onboarding/verification-session
```

**Authentication:** None.

**Headers:** `Content-Type: application/json` optional; no request body.

**Response**

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "verificationSession": "<opaque-session-token>",
    "expiresAt": "2026-...",
    "expiresInSeconds": 1800
  }
}
```

This endpoint is backward-compatible/optional. The email or mobile first send also creates the session automatically.

The raw session token is returned in the response; only its SHA-256 hash is stored. Session expiry is 30 minutes by default.

## 10. Onboarding JWT API

### `POST /api/v1/auth/onboarding/token`

**Authentication:** None on this public pre-authentication route.

**Headers**

- `Content-Type: application/json`
- `Accept: application/json` optional

**Request body**

```json
{
  "email": "merchant@example.com",
  "mobileNumber": "9876543210",
  "emailVerificationGrant": "{{emailVerificationGrant}}",
  "mobileVerificationGrant": "{{mobileVerificationGrant}}",
  "verificationSession": "{{verificationSession}}"
}
```

| Field | Type | Required | Validation |
|---|---|---|---|
| `email` | `String` | Yes | `@NotBlank`, `@Email`, max 254 |
| `mobileNumber` | `String` | Yes | `@NotBlank`, max 20; backend validates/normalizes |
| `emailVerificationGrant` | `String` | Yes | `@NotBlank`; must match email |
| `mobileVerificationGrant` | `String` | Yes | `@NotBlank`; must match mobile |
| `verificationSession` | `String` | Yes | Active session shared by both grants |

**Successful response**

```json
{
  "success": true,
  "message": "Onboarding access token issued.",
  "data": {
    "merchantId": 123,
    "accessToken": "<onboarding-jwt>",
    "tokenType": "Bearer",
    "expiresAt": "2026-...",
    "expiresInSeconds": 900,
    "authority": "ONBOARDING_ACCESS"
  }
}
```

The exact JWT value must not be copied into documentation or collection examples. It is a secret-like bearer credential.

**JWT format and claims**

- Algorithm: HS256
- Issuer: `rttmt-onboarding` by default
- Lifetime: 15 minutes
- Subject: stable `merchant_account.id`
- Claims:
  - `iss`
  - `sub`
  - `iat`
  - `exp`
  - `token_type=ONBOARDING_ACCESS`
  - `ver=<merchant account token version>`

The JWT is required for application creation and all protected Step 2 requests.

**Grant and verification behavior**

- Email and mobile grants must be from the same active verification session.
- Grants are bound to normalized contact and channel.
- Grants are only valid within the 15-minute verification freshness window and never beyond session expiry.
- Both grants are consumed atomically before merchant identity resolution.
- A replay or already-consumed grant returns `409 VERIFICATION_GRANT_ALREADY_USED`.
- Grant values are stored only as SHA-256 hashes.

**Possible errors**

| Status | Code | Condition |
|---|---|---|
| `400` | `VALIDATION_ERROR` | Missing/invalid body fields |
| `400` | `VERIFICATION_SESSION_REQUIRED/INVALID/EXPIRED/MISMATCH` | Session missing, unknown, expired, or mismatch |
| `400` | `VERIFICATION_GRANT_REQUIRED/INVALID/EXPIRED/CONTACT_MISMATCH` | Grant missing, unknown, expired, or wrong contact/channel |
| `409` | `VERIFICATION_GRANT_ALREADY_USED` | Replay/consumed grant |
| `400` | `EMAIL_NOT_VERIFIED` | Email OTP state is not verified |
| `400` | `MOBILE_NOT_VERIFIED` | Mobile OTP state is not verified |
| `400` | `EMAIL_VERIFICATION_EXPIRED` | Email verification older than verification TTL |
| `400` | `MOBILE_VERIFICATION_EXPIRED` | Mobile verification older than verification TTL |
| `403` | `MERCHANT_ACCOUNT_DISABLED` | Merchant account disabled |

## 11. Complete real Step 1 execution flow

1. Recommended: call `POST /api/v1/auth/onboarding/verification-session` and save `data.verificationSession`, or let the first OTP send create it.
2. Call email send:
   - `POST /api/v1/auth/onboarding/email-otp/send`
   - Save `data.verificationSession` if it was not already saved.
3. Call email verify:
   - `POST /api/v1/auth/onboarding/email-otp/verify`
   - Use the same `verificationSession`.
   - Save `data.verificationGrant` as `emailVerificationGrant`.
4. Call mobile send:
   - `POST /api/v1/auth/onboarding/mobile-otp/send`
   - Reuse the same `verificationSession`.
5. Call mobile verify:
   - `POST /api/v1/auth/onboarding/mobile-otp/verify`
   - Reuse the same `verificationSession`.
   - Save `data.verificationGrant` as `mobileVerificationGrant`.
6. Call:
   - `POST /api/v1/auth/onboarding/token`
   - Submit both grants and the same session.
7. Save `data.accessToken` as `accessToken`.
8. Use `Authorization: Bearer {{accessToken}}` for:
   - `POST /api/v1/onboarding/applications`
   - `PUT /api/v1/onboarding/{reference}/business-profile`
   - `GET /api/v1/onboarding/{reference}/business-profile`

The JWT is required for Application Creation and Step 2. The source has no unauthenticated application creation or Business Profile endpoint.

Email and mobile **must use the same verification session** for final token issuance.

Both verification grants are single-use. A successful token request consumes both. A second token request using the same grants returns `409 VERIFICATION_GRANT_ALREADY_USED`.

New OTP sends invalidate older unused grants for that channel. If a grant is not fresh or the verification expires, re-run that contact verification.

## 12. Step 1 Postman sequence

1. Set `baseUrl`.
2. Optional: call verification-session creation.
3. Send email OTP.
4. Copy `data.verificationSession` to `{{verificationSession}}`.
5. Verify email OTP.
6. Copy `data.verificationGrant` to `{{emailVerificationGrant}}`.
7. Send mobile OTP using the same session.
8. Verify mobile OTP using the same session.
9. Copy `data.verificationGrant` to `{{mobileVerificationGrant}}`.
10. Call onboarding token issuance with email, normalized mobile, both grants, and session.
11. Copy `data.accessToken` to `{{accessToken}}`.
12. Keep grants as fresh values. Do not reuse them after token issuance.
13. Call application creation with:
    - Authorization Bearer `accessToken`
    - exact JWT-account email and mobile
14. Copy `data.onboardingReference` and use it for Step 2.

If testing from Postman, use environment variables. Do not use real secrets or paste production bearer tokens into team-visible collection files.

## 13. Backend implementation gaps and inconsistencies

1. **Step 2 validation is full-object only**
   - The endpoint is `PUT`, not `PATCH`.
   - No partial save API exists.
   - The GET endpoint can return an empty/not-started profile, but the save endpoint requires all required fields.

2. **Category/subcategory values remain hardcoded**
   - `BusinessCategory` and `BusinessCategoryMapping` remain the source of truth.
   - Database-driven category editing is not implemented.
   - The master-data APIs expose these existing values read-only.

3. **Application creation freshness consistency**
   - `/api/v1/onboarding/applications` now rechecks both OTP statuses and verification timestamps.
   - It uses the same `rttmt.auth.onboarding.verification-ttl` property and 15-minute default as `/auth/onboarding/token`.
   - Missing timestamps and expired email/mobile verifications are rejected before onboarding record creation.

4. **Grant consumption occurs before final merchant account resolution**
   - Token issuance consumes both grants before `MerchantIdentityService.resolveOrCreate`.
   - Disabled accounts are resolved after consumption and may result in consumed grants plus `403`.

5. **Email send IP and verification IP limit implementation**
   - Email verification IP limiting uses the send rate-limiter and the send-limit exception code in the controller.
   - The response code may be `OTP_SEND_RATE_LIMIT_EXCEEDED` rather than a distinct verify code.

6. **Mobile send already-verified behavior**
   - A fresh mobile verification (<15m) cannot be resent and returns `409 MOBILE_ALREADY_VERIFIED`.
   - After freshness expires, a new challenge can be issued.

7. **Mobile provider resends**
   - The provider controls actual OTP delivery and reqId handling.
   - The backend replacement policy stores only the newest reqId.

8. **Test inconsistency in existing validation tests**
   - Some tests use entity-style field names (`businessOperatingName`, `businessSubcategory`) rather than the actual contract names (`brandName`, `subCategory`) in invalid-body cases. Those tests still expect `400`, but do not prove the same field-name mapping for every validation case.

9. **Stale service comment**
   - `BusinessProfileService` Javadoc says no ownership check exists. Actual runtime ownership is enforced by `OnboardingOwnershipInterceptor` and owner-scoped repository paths.

10. **Partial/legacy rows**
   - Legacy onboarding applications with `merchant_id=NULL` are intentionally inaccessible through merchant APIs and return `404`.

## 14. API missing/not implemented

- Step 2 partial-save/PATCH API: NOT IMPLEMENTED
- Step 2 without JWT: NOT IMPLEMENTED; route requires JWT
- Email/mobile OTP send/verify with access JWT: not required; public
- Separate grant revoke endpoint: NOT IMPLEMENTED
- Session status/reuse lookup endpoint: NOT IMPLEMENTED beyond optional creation
- JWT refresh endpoint: NOT IMPLEMENTED
- Application GET endpoint was not part of this audit and no such endpoint is documented here unless it exists elsewhere

## 15. Error response quick reference

Common HTTP statuses:

| Status | Meaning |
|---|---|
| `400` | Validation, malformed JSON, invalid OTP/grant/session, stale verification |
| `401` | Missing/invalid JWT or authentication |
| `403` | JWT merchant mismatch or inactive/disabled account |
| `404` | Unknown or unowned onboarding reference/resource |
| `409` | Already verified, not editable, already used grant, duplicate/idempotency conflict |
| `422` | Mobile provider captcha rejection |
| `429` | Cooldown or attempt/send/IP limits |
| `500` | Unhandled platform error |
| `503` | Mobile provider unavailable |

## 16. Readiness checklist

### Step 2 readiness

- [x] Exact save endpoint exists
- [x] Exact get/retrieve endpoint exists
- [x] Request DTO fields match actual backend contract
- [x] Entity-to-DTO field mapping is documented
- [x] Category/subcategory combination validation exists
- [x] DRAFT and NEEDS_CORRECTION are editable
- [x] Owner-scoped JWT protection exists
- [x] Repeated PUT updates one record
- [x] Step 2 progress and current step/stage updates exist
- [x] Saved data can be retrieved
- [x] Business-category master-data HTTP endpoint exists
- [x] Subcategory master-data HTTP endpoint exists
- [x] Monthly-volume master-data HTTP endpoint exists
- [ ] Partial-save/PATCH API is missing

**Postman readiness:** Step 2 is ready for Postman testing once Step 1 creates a valid JWT and application, because both required Step 2 endpoints exist and field contracts are implemented.

### Step 1 readiness

- [x] Email send endpoint exists
- [x] Email verify endpoint exists
- [x] Mobile send endpoint exists
- [x] Mobile verify endpoint exists
- [x] Verification-session creation/reuse exists
- [x] Verification grants exist
- [x] Onboarding JWT endpoint exists
- [x] JWT used for application creation
- [x] JWT used for protected onboarding routes
- [x] Grants are single-use and session-bound
- [ ] Application creation does not recheck verification freshness
- [ ] Some rate-limit and stale-state inconsistencies should be confirmed with environment-specific load testing

**Implementation assessment:** The core Email OTP, Mobile OTP, verification-session, grant, and onboarding-JWT flow is implemented and matches the requested security design. However, application creation should be tightened to enforce the same verification freshness policy as token issuance before frontend integration if stale OTP acceptance is considered a defect.
