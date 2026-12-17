# RTTMT — Step 8 (Compliance & Policies) and Step 9 (Review & Submit) Backend API Reference

**Project:** RTTMT — Real-Time Transaction Monitoring & Threat Intelligence Platform
**Backend module:** Merchant Onboarding (`com.rttmt.modules.onboarding`)
**Document scope:** Backend analysis for frontend integration. No source code, migration, route, contract or Step 1–7 behavior was changed to produce this document.
**Source inspected:** the files listed in §18 on 2026-12-14.
**Base URL used in examples:** `{{baseUrl}}` = `http://localhost:8080`

---

## Evidence labels

Every behavioral claim below is tagged with one of these labels:

- **SOURCE-CONFIRMED** — directly visible in controller, service, DTO, entity, migration, security or configuration source.
- **TEST-COVERED** — an existing test asserts the behavior. Tests were **not re-executed** specifically for this document.
- **INFERRED** — follows from Spring/Jackson/framework defaults but was not exercised in a running server.
- **NOT VERIFIED** — the source does not let us confirm exact runtime behavior.
- **NOT IMPLEMENTED** — no backend code provides this behavior.

> All JSON bodies and IDs in this document are **illustrative examples**. Runtime values (references, timestamps, IDs, statuses) are produced by the running system. Examples are explicitly labelled where they matter.

---

## 1. Document overview

This reference documents the **actual, implemented** backend for:

- **Step 8 — Compliance, Public Policies & Declarations**
  - `POST /api/v1/onboarding/{onboardingReference}/compliance`
  - `PUT  /api/v1/onboarding/{onboardingReference}/compliance`
  - `GET  /api/v1/onboarding/{onboardingReference}/compliance`
- **Step 9 — Review & Submit**
  - `GET  /api/v1/onboarding/{onboardingReference}/review`
  - `POST /api/v1/onboarding/{onboardingReference}/submit`

Key facts established from source:

- Step 8 and Step 9 are implemented as **five** endpoints total. There are **no per-checkbox endpoints**, **no separate declaration endpoints**, and **no Step 10 endpoints** in this backend.
- Both modules **reuse existing tables**: Step 8 adds columns to `merchant_onboarding_details` (V11); Step 9 adds columns to `merchant_onboarding` (V12). No new tables.
- All five endpoints are **owner-scoped** (JWT merchant identity) and require the `ONBOARDING_ACCESS` authority.
- Step 8 persistence is an **upsert** of one compliance record per application. `POST` and `PUT` call the **same** service method and behave identically.
- Step 9 `GET /review` is **read-only** and never mutates. `POST /submit` is the only endpoint that changes the application lifecycle to `SUBMITTED`.
- Affirmative declarations are **never auto-accepted**: missing is not `true`; only explicit `true` is accepted.
- Sensitive identifiers (foreign tax ID, FATCA GIIN/TIN, PAN, bank account) are **never returned in full**; they are masked or represented by presence booleans.
- No external/mock "verification success" is fabricated: `externallyVerified` is always `false`; KYB corporate status is `UNAVAILABLE`; verification statuses are honest.
- There are **no** backend endpoints that move an application to `UNDER_REVIEW`, `APPROVED`, `REJECTED`, or `NEEDS_CORRECTION` (see §17).

---

## 2. Backend architecture and relevant classes

### 2.1 Module layout

| Concern | Class / file |
| --- | --- |
| Step 8 HTTP layer | `controller/ComplianceController.java` |
| Step 8 business logic | `service/ComplianceService.java` |
| Step 8 request | `dto/request/ComplianceRequest.java` (record) |
| Step 8 response | `dto/response/ComplianceResponse.java` (record) |
| Step 8 validation helpers | `service/validation/HttpsUrlValidator.java`, `service/validation/GrievancePhoneValidator.java` |
| Step 8 encryption | `service/security/PanEncryptionService.java` (AES-256-GCM) |
| Step 9 HTTP layer | `controller/OnboardingReviewController.java` |
| Step 9 business logic | `service/OnboardingReviewService.java` |
| Step 9 request | `dto/request/SubmitRequest.java` (record) |
| Step 9 responses | `dto/response/ReviewResponse.java`, `dto/response/SubmitResponse.java` (records) |
| Step / stage constants | `OnboardingSteps.java` |
| Entities | `entity/MerchantOnboarding.java`, `MerchantOnboardingDetails.java`, `MerchantOnboardingSignatory.java`, `MerchantOnboardingUBO.java`, `Address.java`, `BankDetails.java`, `MerchantOnboardingStepProgress.java` |
| Repositories | `repository/MerchantOnboardingRepository.java`, `MerchantOnboardingDetailsRepository.java`, `MerchantOnboardingStepProgressRepository.java`, `MerchantOnboardingSignatoryRepository.java`, `MerchantOnboardingUBORepository.java` |
| Documents | `modules/document/entity/MerchantOnboardingDocument.java`, `enums/DocumentType.java`, `enums/DocumentUploadStatus.java`, `enums/DocumentVerificationStatus.java`, `dto/DocumentResponse.java`, `validation/SignatoryDocumentPolicy.java` |
| KYB requirement matrix | `service/kyb/KybDocumentRequirements.java` |
| Masking | `service/validation/PanMasking.java`, `bank/BankAccountMasking.java` |
| Ownership | `security/OnboardingOwnershipGuard.java`, `OnboardingOwnershipInterceptor.java`, `OnboardingOwnershipWebConfig.java` |
| Auth | `shared/security/SecurityConfig.java`, `OnboardingJwtAuthenticationFilter.java`, `OnboardingAuthorities.java`, `OnboardingPrincipal.java` |
| Envelope / errors | `shared/response/ApiResponse.java`, `ApiError.java`, `FieldErrorDetail.java`, `shared/exception/GlobalExceptionHandler.java`, `BusinessException.java`, `ResourceNotFoundException.java`, `ErrorCode.java` |
| Migrations | `db/migration/V11__add_step8_compliance_policies.sql`, `V12__add_step9_final_declarations.sql` |

### 2.2 Persistence model (SOURCE-CONFIRMED)

- **One** `merchant_onboarding` row = one application (public `onboardingReference`, owner `merchant_id`).
- **One** `merchant_onboarding_details` row per application (`onboarding_id` unique) holds Steps 2–8 fields, including embedded `Address` (registered/operating) and embedded `BankDetails`.
- **One** `merchant_onboarding_step_progress` row per (application, step 1–9), unique on `(onboarding_id, step_number)`.
- **One** `merchant_onboarding_signatories` row per application (unique `onboarding_id`).
- **Zero or more** `merchant_onboarding_ubo` rows per application.
- **Zero or more** `merchant_onboarding_documents` rows per application.

### 2.3 Enumerations used by Step 8 / Step 9

| Enum | Values |
| --- | --- |
| `OnboardingStatus` | `DRAFT`, `SUBMITTED`, `UNDER_REVIEW`, `NEEDS_CORRECTION`, `APPROVED`, `REJECTED` |
| `OnboardingStepStatus` | `NOT_STARTED`, `IN_PROGRESS`, `COMPLETED` |
| `PepStatus` | `NO`, `YES`, `UNKNOWN` |
| `TaxResidencyStatus` | `INDIA_ONLY`, `OTHER` |
| `FatcaCrsClassification` | `NON_REPORTABLE`, `REPORTABLE_US`, `REPORTABLE_OTHER`, `EXEMPT` |
| `VerificationState` | `NOT_STARTED`, `PENDING`, `VERIFIED`, `NAME_MISMATCH`, `FAILED`, `SIMULATED`, `UNAVAILABLE` |
| `RegistryVerificationStatus` | `NOT_STARTED`, `PENDING`, `VERIFIED`, `FAILED`, `SIMULATED`, `UNAVAILABLE` |
| `DocumentUploadStatus` | `PENDING`, `UPLOADED`, `FAILED` |
| `DocumentVerificationStatus` | `NOT_STARTED`, `PENDING`, `VERIFIED`, `FAILED`, `UNAVAILABLE` |
| `BusinessEntityType` | `PRIVATE_LIMITED`, `PUBLIC_LIMITED`, `LLP`, `SOLE_PROPRIETORSHIP`, `PARTNERSHIP`, `TRUST_NGO` |
| `BusinessCategory` | `SOFTWARE_TECHNOLOGY_SAAS`, `ECOMMERCE_DIGITAL_RETAIL`, `FINANCIAL_SERVICES_FINTECH`, `EDUCATION_EDTECH`, `HEALTHCARE_PHARMACEUTICALS`, `LOGISTICS_SUPPLY_CHAIN_TRANSPORT`, `HOSPITALITY_TRAVEL_EVENTS` |
| `ExpectedMonthlyVolume` | `TIER_1`, `TIER_2`, `TIER_3`, `TIER_4`, `TIER_5` |

### 2.4 Step and stage constants (SOURCE-CONFIRMED)

`OnboardingSteps` defines `TOTAL_STEPS = 9` and this mapping (`current_step` → `current_stage`):

| Step | Meaning | Stage |
| --- | --- | --- |
| 1 | Account & Security Credentials | 1 |
| 2 | Commercial Profile & Forecasts | 2 |
| 3 | Entity Legal Details | 3 |
| 4 | Business Address | 3 |
| 5 | Signatory KYC | 4 |
| 6 | Corporate KYB | 4 |
| 7 | Settlement Account | 5 |
| 8 | Compliance & Policies | 6 |
| 9 | Statutory Final Declarations | 6 |

`stageForStep(9) = 6`. **Note:** a stale code comment in `OnboardingSteps.java` still reads "Step 9 NOT implemented"; the controller/service/endpoints for Step 9 **are implemented** (SOURCE-CONFIRMED).

---

## 3. Authentication and authorization requirements

### 3.1 Authentication (SOURCE-CONFIRMED)

- `SecurityConfig` requires authority `ONBOARDING_ACCESS` for every `/api/v1/onboarding/**` request.
- The bearer JWT is issued by `POST /api/v1/auth/onboarding/token` after email + mobile OTP verification (see `docs/account-verification-api-sequence.md`).
- `OnboardingJwtAuthenticationFilter` accepts a Bearer token only when:
  - `token_type` claim = `ONBOARDING_ACCESS`,
  - `sub` is a numeric merchant ID,
  - the merchant account exists and status = `ACTIVE`,
  - `ver` token-version claim matches the account's current token version.
- Missing/invalid/expired/revoked token → **401 Unauthorized** (from the configured authentication entry point).
- Authenticated but lacking the authority → **403 Forbidden**.

### 3.2 Ownership validation (SOURCE-CONFIRMED)

- `OnboardingOwnershipInterceptor` is registered for `/api/v1/onboarding/**`, excluding `/api/v1/onboarding/applications`.
- For every path containing `{onboardingReference}`, the interceptor calls `OnboardingOwnershipGuard.requireOwnedApplication(...)` **before** the controller.
- Owner identity comes only from the validated JWT principal (`merchantId`); the URL reference is only a lookup key.
- Unknown reference, legacy record with no owner, and another merchant's reference all return **404 Not Found** (indistinguishable by design).
- Consequence for testing: an unknown/foreign reference is rejected with **404 before request-body validation**, while an unauthenticated request is rejected with **401 before the interceptor**.

> Observation: the controller/service queries themselves are not owner-scoped (`findByOnboardingReference`, `findByOnboardingReferenceForUpdate`); ownership is enforced by the interceptor. This is safe for HTTP traffic but means internal service calls bypass that check. Recorded as an architecture note, not changed.

### 3.3 Required headers

| Header | Required | Notes |
| --- | --- | --- |
| `Authorization: Bearer <accessToken>` | Yes | All Step 8/9 endpoints |
| `Content-Type: application/json` | Yes for `POST`/`PUT` | GET has no body |
| `Accept: application/json` | Optional | Default JSON |
| `Idempotency-Key` | No | Only used by `POST /api/v1/onboarding/applications`; **not** read by Step 8/9 endpoints |

### 3.4 CORS (SOURCE-CONFIRMED)

- Allowed origin: `http://localhost:3000`.
- Allowed methods: `GET, POST, PUT, PATCH, DELETE, OPTIONS`.
- Allowed request headers: `Authorization, Content-Type, X-Correlation-ID, Accept, Idempotency-Key`.
- `allowCredentials = false` (stateless Bearer API).

---

## 4. Step 8 — Compliance & Policies

### 4.1 Purpose and storage (SOURCE-CONFIRMED)

Step 8 captures:

1. Customer-facing **policy URLs** (refund, terms of service, privacy).
2. **Grievance/support contact** (email + phone).
3. **Prohibited & restricted activity declaration** (affirmative).
4. **PEP applicant declaration** (`NO` / `YES` / `UNKNOWN`) + conditional details.
5. **Entity tax residency** (`INDIA_ONLY` / `OTHER`) + conditional country and foreign tax ID.
6. **FATCA/CRS** classification + conditional GIIN/TIN + affirmative self-certification.
7. **Transaction monitoring consent** (explicit).
8. Audit metadata: policy versions + server timestamps.

Everything is stored as scalar columns on `merchant_onboarding_details`. There is **no** separate compliance table and no duplicate UBO table.

### 4.2 Sensitive data handling

- `foreignTaxIdNumber` and `fatcaCrsGiinOrTin` are **AES-256-GCM encrypted** into `VARBINARY(512)` columns via `PanEncryptionService` (SOURCE-CONFIRMED).
- They are **never logged** and **never returned** in any response. Responses return:
  - `hasForeignTaxId` / `hasFatcaCrsGiinOrTin` booleans, and
  - `foreignTaxIdNumberMasked` / `fatcaCrsGiinOrTinMasked` = `"****"` when a value is stored, otherwise `null`.
- Validation errors never echo the submitted sensitive value. `GlobalExceptionHandler.SENSITIVE_FIELDS` = `{foreignTaxIdNumber, fatcaCrsGiinOrTin, pepDetails}`; the field error's `rejectedValue` is nulled for these fields (SOURCE-CONFIRMED, TEST-COVERED).
- `pepDetails` is returned as applicant disclosure but is not echoed in validation errors.

### 4.3 Policy version (SOURCE-CONFIRMED)

- The backend policy version comes from `rttmt.compliance.policy-version` (`RTTMT_COMPLIANCE_POLICY_VERSION`, default `2026.1`).
- On every save, the server writes the configured version to:
  - `restrictedBusinessPolicyVersion`
  - `fatcaPolicyVersion`
  - `transactionMonitoringPolicyVersion`
  - `complianceVersion`
- A client-supplied `complianceVersion` is **accepted but ignored** (kept for backward compatibility; optional, max 50).
- All timestamps are generated from the server `Clock`; no client timestamp is accepted.

### 4.4 Lifecycle guard

- `POST` and `PUT` require the application to be **editable** (`DRAFT` or `NEEDS_CORRECTION`).
- Otherwise → **409 Conflict**, code `ONBOARDING_NOT_EDITABLE`.
- `GET` is read-only and works in **any** lifecycle status (including `SUBMITTED`).

---

## 5. Step 8 endpoint documentation

All three endpoints share the base path:

```
/api/v1/onboarding/{onboardingReference}/compliance
```

`{onboardingReference}` is the public reference (e.g. `RTTMT-ONB-CMPL1A2B3C4D`), **not** an authorization token.

### 5.1 Save compliance — `POST`

| Item | Value |
| --- | --- |
| Method / URL | `POST /api/v1/onboarding/{onboardingReference}/compliance` |
| Auth | Bearer `ONBOARDING_ACCESS`; must own the application |
| Body | `ComplianceRequest` JSON (`@Valid`) |
| Success | **200 OK**, `ApiResponse<ComplianceResponse>` |
| Effect | Insert/update the single compliance record; recompute Step 8 progress; may advance `currentStep` |
| Editable required | Yes (`DRAFT` / `NEEDS_CORRECTION`) else 409 `ONBOARDING_NOT_EDITABLE` |

- `POST` and `PUT` are **identical** in behavior (both call `ComplianceService.apply`). The distinction is a frontend convention only (SOURCE-CONFIRMED).
- Transactional; acquires `PESSIMISTIC_WRITE` on `merchant_onboarding` (`findByOnboardingReferenceForUpdate`) and relies on `@Version` on the details row.
- On validation failure, nothing is persisted (transaction rollback).

### 5.2 Update compliance — `PUT`

| Item | Value |
| --- | --- |
| Method / URL | `PUT /api/v1/onboarding/{onboardingReference}/compliance` |
| Auth | Bearer `ONBOARDING_ACCESS`; must own the application |
| Body | `ComplianceRequest` JSON (`@Valid`) |
| Success | **200 OK**, `ApiResponse<ComplianceResponse>` |
| Effect | Same upsert + progress recomputation as `POST` |
| Editable required | Yes, else 409 `ONBOARDING_NOT_EDITABLE` |

### 5.3 Retrieve compliance — `GET`

| Item | Value |
| --- | --- |
| Method / URL | `GET /api/v1/onboarding/{onboardingReference}/compliance` |
| Auth | Bearer `ONBOARDING_ACCESS`; must own the application |
| Body | None |
| Success | **200 OK**, `ApiResponse<ComplianceResponse>` |
| Effect | **Read-only** (`@Transactional(readOnly = true)`); no mutation, no progress change |
| Editable required | No; works for any lifecycle status |
| Missing details row | **404 Not Found** (message: onboarding details not found) |

### 5.4 Status codes summary (Step 8)

| Status | When |
| --- | --- |
| 200 | Successful save/update/read |
| 400 | Bean validation (`VALIDATION_ERROR`), malformed JSON (`MALFORMED_JSON`), or service validation (`INVALID_POLICY_URL`, `INVALID_GRIEVANCE_EMAIL`, `INVALID_GRIEVANCE_PHONE`, `INVALID_DECLARATION`, `CONDITIONAL_FIELD_REQUIRED`, `INVALID_FIELD_LENGTH`) |
| 401 | Missing/invalid/expired token |
| 403 | Authenticated without `ONBOARDING_ACCESS` |
| 404 | Unknown reference, legacy unowned reference, another merchant's reference, or missing details row |
| 405 | Wrong HTTP method |
| 409 | Application not editable (`ONBOARDING_NOT_EDITABLE`) |
| 500 | Unhandled server error (catch-all) |

---

## 6. Step 8 request and response examples

> **Illustrative only.** Values are fabricated; timestamps/versions are produced by the server at runtime.

### 6.1 Request body (`ComplianceRequest`)

```json
{
  "refundPolicyUrl": "https://brand.example/refunds",
  "termsOfServiceUrl": "https://brand.example/terms",
  "privacyPolicyUrl": "https://brand.example/privacy",
  "grievanceEmail": "grievance@brand.example",
  "grievancePhone": "9876543210",
  "restrictedBusinessDeclaration": true,
  "pepStatus": "NO",
  "pepDetails": null,
  "taxResidency": "INDIA_ONLY",
  "taxResidencyCountry": null,
  "foreignTaxIdNumber": null,
  "fatcaCrsClassification": "NON_REPORTABLE",
  "fatcaCrsGiinOrTin": null,
  "fatcaSelfCertificationConfirmed": true,
  "transactionMonitoringConsent": true,
  "complianceVersion": "client-value-ignored"
}
```

Conditional example (foreign tax residency + reportable):

```json
{
  "refundPolicyUrl": "https://brand.example/refunds",
  "termsOfServiceUrl": "https://brand.example/terms",
  "privacyPolicyUrl": "https://brand.example/privacy",
  "grievanceEmail": "grievance@brand.example",
  "grievancePhone": "+91 98765 43210",
  "restrictedBusinessDeclaration": true,
  "pepStatus": "UNKNOWN",
  "pepDetails": "Awaiting compliance confirmation",
  "taxResidency": "OTHER",
  "taxResidencyCountry": "United States",
  "foreignTaxIdNumber": "12-3456789",
  "fatcaCrsClassification": "REPORTABLE_US",
  "fatcaCrsGiinOrTin": "GIIN123456789",
  "fatcaSelfCertificationConfirmed": true,
  "transactionMonitoringConsent": true
}
```

- `grievancePhone` accepts `+91`, `91`, leading `0`, spaces, dashes, parentheses; stored as normalized 10 digits (`9876543210`).
- Empty/blank optional conditionals should be sent as `null` or omitted.

### 6.2 Response body (`ComplianceResponse`)

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "refundPolicyUrl": "https://brand.example/refunds",
    "termsOfServiceUrl": "https://brand.example/terms",
    "privacyPolicyUrl": "https://brand.example/privacy",
    "grievanceEmail": "grievance@brand.example",
    "grievancePhone": "9876543210",

    "restrictedBusinessDeclaration": true,
    "restrictedBusinessDeclarationAt": "2026-12-14T10:15:30.123456Z",
    "restrictedBusinessPolicyVersion": "2026.1",

    "pepStatus": "NO",
    "pepDetails": null,
    "pepEnhancedReviewRequired": false,
    "pepDeclarationAt": "2026-12-14T10:15:30.123456Z",

    "taxResidency": "INDIA_ONLY",
    "taxResidencyCountry": null,
    "hasForeignTaxId": false,
    "foreignTaxIdNumberMasked": null,

    "fatcaCrsClassification": "NON_REPORTABLE",
    "hasFatcaCrsGiinOrTin": false,
    "fatcaCrsGiinOrTinMasked": null,
    "fatcaSelfCertificationConfirmed": true,
    "fatcaCertificationAt": "2026-12-14T10:15:30.123456Z",
    "fatcaPolicyVersion": "2026.1",
    "externallyVerified": false,

    "transactionMonitoringConsent": true,
    "transactionMonitoringConsentAt": "2026-12-14T10:15:30.123456Z",
    "transactionMonitoringPolicyVersion": "2026.1",

    "complianceVersion": "2026.1",
    "consentTimestamp": "2026-12-14T10:15:30.123456Z",
    "step8Status": "COMPLETED"
  },
  "timestamp": "2026-12-14T10:15:30.200000Z",
  "traceId": "optional-trace-id"
}
```

For the foreign/reportable example, the sensitive fields appear as:

```json
"hasForeignTaxId": true,
"foreignTaxIdNumberMasked": "****",
"hasFatcaCrsGiinOrTin": true,
"fatcaCrsGiinOrTinMasked": "****",
"pepEnhancedReviewRequired": true,
"externallyVerified": false
```

**Null inclusion note (SOURCE-CONFIRMED annotations):**
- `ApiResponse` is `@JsonInclude(NON_NULL)`, so null top-level members (`data` on error, `error` on success, `traceId` if absent) are omitted.
- `ComplianceResponse` has **no** class-level inclusion annotation and there is no global `spring.jackson.default-property-inclusion` setting, so its null fields are serialized as JSON `null` (e.g. `"pepDetails": null`).
- `step8Status` is `NOT_STARTED` when no Step 8 progress row exists, else the stored status name (`IN_PROGRESS` / `COMPLETED`).

### 6.3 Field reference — request

| Field | Type | Required | Validation / behavior |
| --- | --- | --- | --- |
| `refundPolicyUrl` | string | Yes | `@NotBlank`, max 500, `@Pattern("https://.*")`; service requires a well-formed HTTPS URI with host, no user-info, no whitespace. `http://` → 400 `VALIDATION_ERROR`; malformed HTTPS → 400 `INVALID_POLICY_URL` |
| `termsOfServiceUrl` | string | Yes | Same rules as `refundPolicyUrl` |
| `privacyPolicyUrl` | string | Yes | Same rules as `refundPolicyUrl` |
| `grievanceEmail` | string | Yes | `@NotBlank`, `@Email`, max 254; additionally service regex `^[^@\s]+@[^@\s]+\.[^@\s]+$` → 400 `INVALID_GRIEVANCE_EMAIL`; stored trimmed + lowercase |
| `grievancePhone` | string | Yes | `@NotBlank`, max 20; normalized to 10 digits else 400 `INVALID_GRIEVANCE_PHONE` |
| `restrictedBusinessDeclaration` | boolean | Yes | `@NotNull` + `@AssertTrue`; must be `true`; stored plus server timestamp + backend policy version |
| `pepStatus` | enum | Yes | `@NotNull`; `NO` / `YES` / `UNKNOWN` |
| `pepDetails` | string | Conditional | Required when `YES` or `UNKNOWN` → 400 `CONDITIONAL_FIELD_REQUIRED`; cleared to null when `NO`; trimmed |
| `taxResidency` | enum | Yes | `@NotNull`; `INDIA_ONLY` / `OTHER` |
| `taxResidencyCountry` | string | Conditional | Max 100; required when `OTHER`; cleared when not `OTHER` |
| `foreignTaxIdNumber` | string | Conditional | Max 100; required when `OTHER`; encrypted; cleared when not `OTHER`; over-length → 400 `INVALID_FIELD_LENGTH` (value never echoed) |
| `fatcaCrsClassification` | enum | Yes | `@NotNull`; `NON_REPORTABLE` / `REPORTABLE_US` / `REPORTABLE_OTHER` / `EXEMPT` |
| `fatcaCrsGiinOrTin` | string | Conditional | Max 100; required when `REPORTABLE_US` or `REPORTABLE_OTHER`; encrypted; cleared otherwise; over-length → 400 `INVALID_FIELD_LENGTH` |
| `fatcaSelfCertificationConfirmed` | boolean | Yes | `@NotNull` + `@AssertTrue`; must be `true` |
| `transactionMonitoringConsent` | boolean | Yes | `@NotNull` + `@AssertTrue`; must be `true` |
| `complianceVersion` | string | No | Max 50; legacy/ignored; backend writes configured version |

### 6.4 Field reference — response

| Field | Type | Meaning |
| --- | --- | --- |
| `refundPolicyUrl` | string | Saved value |
| `termsOfServiceUrl` | string | Saved value |
| `privacyPolicyUrl` | string | Saved value |
| `grievanceEmail` | string | Saved (lowercase) |
| `grievancePhone` | string | Saved normalized 10 digits |
| `restrictedBusinessDeclaration` | boolean | Saved affirmative flag |
| `restrictedBusinessDeclarationAt` | instant | Server timestamp of last save |
| `restrictedBusinessPolicyVersion` | string | Backend policy version |
| `pepStatus` | enum | Saved PEP declaration |
| `pepDetails` | string/null | Applicant disclosure (not screening) |
| `pepEnhancedReviewRequired` | boolean | `true` only when `pepStatus == UNKNOWN` |
| `pepDeclarationAt` | instant | Server timestamp of last save |
| `taxResidency` | enum | Saved residency |
| `taxResidencyCountry` | string/null | Present only for `OTHER` |
| `hasForeignTaxId` | boolean | Encrypted foreign tax ID stored? |
| `foreignTaxIdNumberMasked` | string/null | `"****"` if stored, else null |
| `fatcaCrsClassification` | enum | Saved classification |
| `hasFatcaCrsGiinOrTin` | boolean | Encrypted GIIN/TIN stored? |
| `fatcaCrsGiinOrTinMasked` | string/null | `"****"` if stored, else null |
| `fatcaSelfCertificationConfirmed` | boolean | Saved affirmative flag |
| `fatcaCertificationAt` | instant | Server timestamp of last save |
| `fatcaPolicyVersion` | string | Backend policy version |
| `externallyVerified` | boolean | **Always `false`** (no external FATCA/CRS verification) |
| `transactionMonitoringConsent` | boolean | Saved consent |
| `transactionMonitoringConsentAt` | instant | Server timestamp of last save |
| `transactionMonitoringPolicyVersion` | string | Backend policy version |
| `complianceVersion` | string | Backend policy version persisted |
| `consentTimestamp` | instant | Server timestamp of last save |
| `step8Status` | string | `NOT_STARTED` / `IN_PROGRESS` / `COMPLETED` |

---

## 7. Step 8 validation and persistence

### 7.1 Validation order (SOURCE-CONFIRMED)

1. Security authentication (401) and `ONBOARDING_ACCESS` (403).
2. Ownership interceptor (404 for unknown/unowned).
3. Jackson deserialization — an unknown enum string yields **400 `MALFORMED_JSON`**; malformed JSON yields **400 `MALFORMED_JSON`**.
4. Bean validation (`@Valid`) — failures yield **400 `VALIDATION_ERROR`** with field details.
5. Service validation:
   - `HttpsUrlValidator` for each URL → `INVALID_POLICY_URL`
   - grievance email regex → `INVALID_GRIEVANCE_EMAIL`
   - `GrievancePhoneValidator.require` → `INVALID_GRIEVANCE_PHONE`
   - affirmative declarations → `INVALID_DECLARATION` (defensive; normally pre-empted by `@AssertTrue`)
   - conditional requirements → `CONDITIONAL_FIELD_REQUIRED`
   - sensitive length guards → `INVALID_FIELD_LENGTH`
6. Editable lifecycle check (`findEditable`) → 409 `ONBOARDING_NOT_EDITABLE`.

> Because `@AssertTrue` runs before the service, an HTTP request with a `false` boolean is rejected at step 4 as `VALIDATION_ERROR`, not `INVALID_DECLARATION`. `INVALID_DECLARATION` is reachable only if bean validation is bypassed (e.g., a direct service call).

### 7.2 Persistence mapping (V11 columns on `merchant_onboarding_details`)

| Logical value | Column | Notes |
| --- | --- | --- |
| Refund policy URL | `refund_policy_url VARCHAR(500)` | Truncated? No — validated max 500; trimmed |
| Terms of service URL | `terms_of_service_url VARCHAR(500)` | trimmed |
| Privacy policy URL | `privacy_policy_url VARCHAR(500)` | trimmed |
| Grievance email | `grievance_email VARCHAR(254)` | trimmed, lowercased |
| Grievance phone | `grievance_phone VARCHAR(20)` | normalized 10 digits |
| Restricted declaration | `restricted_business_declaration BOOLEAN NOT NULL DEFAULT FALSE` | must be true to save |
| Restricted declaration timestamp | `restricted_business_declaration_at DATETIME(6)` | server Clock |
| Restricted policy version | `restricted_business_policy_version VARCHAR(50)` | configured version |
| PEP status | `pep_status VARCHAR(30)` | enum name |
| PEP details | `pep_details TEXT` | null when `NO`; not logged |
| PEP declaration timestamp | `pep_declaration_at DATETIME(6)` | server Clock |
| Tax residency | `tax_residency VARCHAR(30)` | enum name |
| Tax residency country | `tax_residency_country VARCHAR(100)` | only for `OTHER` |
| Foreign tax ID | `foreign_tax_id_number_encrypted VARBINARY(512)` | AES-256-GCM; only for `OTHER` |
| FATCA classification | `fatca_crs_classification VARCHAR(30)` | enum name |
| GIIN/TIN | `fatca_crs_giin_or_tin_encrypted VARBINARY(512)` | AES-256-GCM; reportable only |
| FATCA self-certification | `fatca_self_certification_confirmed BOOLEAN NOT NULL DEFAULT FALSE` | must be true |
| FATCA timestamp | `fatca_certification_at DATETIME(6)` | server Clock |
| FATCA policy version | `fatca_policy_version VARCHAR(50)` | configured version |
| Monitoring consent | `transaction_monitoring_consent BOOLEAN NOT NULL DEFAULT FALSE` | must be true |
| Monitoring consent timestamp | `transaction_monitoring_consent_at DATETIME(6)` | server Clock |
| Monitoring policy version | `transaction_monitoring_policy_version VARCHAR(50)` | configured version |
| Compliance version | `compliance_version VARCHAR(50)` | configured version |
| Consent timestamp | `consent_timestamp DATETIME(6)` | server Clock |

Index added: `idx_onboarding_details_pep_status (pep_status)`.

### 7.3 What "Step 8 complete" means (SOURCE-CONFIRMED)

`ComplianceService.isStep8Complete(details)` requires **all** of:

- all three policy URLs non-blank and valid HTTPS;
- grievance email non-blank and matching the email regex;
- grievance phone non-blank;
- restricted declaration `true`, with timestamp and policy version present;
- PEP status present, and details present when `YES`/`UNKNOWN`;
- tax residency present, and for `OTHER` a country + encrypted foreign tax ID;
- FATCA classification present, and for `REPORTABLE_US`/`REPORTABLE_OTHER` an encrypted GIIN/TIN;
- FATCA self-certification `true`, with timestamp and policy version;
- monitoring consent `true`, with timestamp and policy version;
- `complianceVersion` non-blank and `consentTimestamp` present.

When complete, Step 8 progress becomes `COMPLETED`; otherwise `IN_PROGRESS` with `completedAt = null`.

### 7.4 Progress effect of a Step 8 save (SOURCE-CONFIRMED)

- If Step 8 is complete **and** Steps 1–7 are all `COMPLETED`:
  - if `currentStep <= 8`, set `currentStep = 9`, `currentStage = 6`.
- If Step 8 is complete but any of Steps 1–7 is not `COMPLETED`:
  - if `currentStep > 8`, roll back `currentStep = 8`, `currentStage = 6`.
  - Step 8 itself is still marked `COMPLETED`.
- If Step 8 is incomplete:
  - Step 8 progress = `IN_PROGRESS`, `completedAt = null`;
  - if `currentStep > 8`, roll back to `currentStep = 8`, `currentStage = 6`.
- **Lifecycle status is never changed by Step 8** (never `SUBMITTED`). (TEST-COVERED: `ComplianceControllerTest`.)

---

## 8. Step 9 — Review & Submit

### 8.1 Purpose (SOURCE-CONFIRMED)

- `GET /review` builds a consolidated, read-only review of Steps 1–9 from persisted data, computes completeness/missing items, and reports whether submission is currently allowed.
- `POST /submit` performs the final transactional submission under a pessimistic lock: re-checks lifecycle, Steps 1–8, documents, UBO, bank, compliance and signatory consistency, then records final declarations and transitions to `SUBMITTED`.

### 8.2 No mutation on GET

`getReview` is `@Transactional(readOnly = true)` and only reads repositories/entities. It does **not** save, and does **not** mark Step 9 complete. (TEST-COVERED: `OnboardingReviewServiceTest.reviewCompleteDraftNoMutation`.)

### 8.3 Data sources for the review

| Review section | Source |
| --- | --- |
| `accountVerification` | `MerchantOnboarding` (`email`, `mobile`, verified timestamps) |
| `businessProfile` | `MerchantOnboardingDetails` Step 2 columns |
| `companyDetails` | `MerchantOnboardingDetails` Step 3 columns |
| `businessAddress` | `MerchantOnboardingDetails.registeredAddress` / `operatingAddress` |
| `signatoryKyc` | `MerchantOnboardingSignatory` + signatory `DocumentResponse` docs |
| `kybDocuments` | KYB documents + `MerchantOnboardingUBO` + `KybDocumentRequirements` |
| `settlementBank` | `MerchantOnboardingDetails.bankDetails` (masked) |
| `compliancePolicies` | `MerchantOnboardingDetails` Step 8 columns (masked IDs) |
| `finalDeclarations` | `MerchantOnboarding` Step 9 columns |
| `stepProgress` | `merchant_onboarding_step_progress` |
| `completion` | calculated: completed-step count, missing-item scan, `canSubmit` |

---

## 9. Step 9 endpoint documentation

### 9.1 Review — `GET /api/v1/onboarding/{ref}/review`

| Item | Value |
| --- | --- |
| Method / URL | `GET /api/v1/onboarding/{onboardingReference}/review` |
| Auth | Bearer `ONBOARDING_ACCESS`; must own the application |
| Body | None |
| Success | **200 OK**, `ApiResponse<ReviewResponse>` |
| Effect | Read-only; no mutation; no progress change |
| Editable required | No; works in any lifecycle status |
| Missing details row | Tolerated: sections that need details are `null`; missing items reported |

`completion.canSubmit` is true only when:

```
app.isEditable()                      // DRAFT or NEEDS_CORRECTION
&& app.status != SUBMITTED
&& no missing item with step < 9      // Steps 1–8
```

Step 9 final declarations are **not** part of `canSubmit` on GET (they are enforced on POST).

### 9.2 Submit — `POST /api/v1/onboarding/{ref}/submit`

| Item | Value |
| --- | --- |
| Method / URL | `POST /api/v1/onboarding/{onboardingReference}/submit` |
| Auth | Bearer `ONBOARDING_ACCESS`; must own the application |
| Body | `SubmitRequest` JSON (`@Valid`) |
| Success | **200 OK**, `ApiResponse<SubmitResponse>` |
| Effect | Final declarations, Step 9 progress `COMPLETED`, lifecycle `SUBMITTED`, `submittedAt`, `currentStep = 9`, `currentStage = 6` |
| Locking | `findByOnboardingReferenceForUpdate` (`PESSIMISTIC_WRITE`) + `@Version` |
| Already submitted | **200 OK** with `alreadySubmitted = true`; no changes; `submittedAt` not reset |

#### Request body

```json
{
  "declarationAccepted": true,
  "authorizedSignatoryConfirmation": true
}
```

Both are `@NotNull` + `@AssertTrue` (SOURCE-CONFIRMED). Missing → 400 `VALIDATION_ERROR`; `false` → 400 `VALIDATION_ERROR`. The service also defensively checks both and throws `MISSING_DECLARATION`, but that path is not normally reachable over HTTP because `@Valid` runs first.

#### Submit decision order (SOURCE-CONFIRMED)

1. Load and lock the application (404 if missing/unknown to interceptor).
2. If `status == SUBMITTED` → return 200 `alreadySubmitted = true`.
3. If not editable (`DRAFT` / `NEEDS_CORRECTION` only) → **409 `INVALID_LIFECYCLE`**.
4. If either declaration is not `true` → **400 `MISSING_DECLARATION`** (defensive).
5. Compute missing items for Steps 1–8; if any → **400 `SUBMISSION_INCOMPLETE`**.
6. Re-check every step 1–8 progress is `COMPLETED` → else **400 `SUBMISSION_INCOMPLETE`** ("Step N is not complete.").
7. Verify signatory exists, belongs to the application, and has non-blank name/designation → else **400 `SIGNATORY_INCONSISTENT`**.
8. Set final declarations + server timestamps + `declarationPolicyVersion` (from `details.complianceVersion`, may be null).
9. Upsert Step 9 progress = `COMPLETED` with server timestamp.
10. Set `status = SUBMITTED`, `submittedAt = now`, `currentStep = 9`, `currentStage = 6`.
11. Commit (single transaction); return `SubmitResponse`.

#### Response body (`SubmitResponse`)

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-CMPL1A2B3C4D",
    "lifecycleStatus": "SUBMITTED",
    "step9Status": "COMPLETED",
    "currentStep": 9,
    "currentStage": 6,
    "submittedAt": "2026-12-14T10:45:00.123456Z",
    "declarationAccepted": true,
    "authorizedSignatoryConfirmation": true,
    "declarationAcceptedAt": "2026-12-14T10:45:00.123456Z",
    "authorizedSignatoryConfirmedAt": "2026-12-14T10:45:00.123456Z",
    "declarationPolicyVersion": "2026.1",
    "alreadySubmitted": false
  },
  "timestamp": "2026-12-14T10:45:00.200000Z",
  "traceId": "optional-trace-id"
}
```

On a repeat submit, `alreadySubmitted` is `true` and `submittedAt`, declaration timestamps and version are unchanged.

### 9.3 Status codes summary (Step 9)

| Status | When |
| --- | --- |
| 200 | Review succeeded; submission succeeded; repeat submission (`alreadySubmitted = true`) |
| 400 | Bean validation (`VALIDATION_ERROR`); malformed JSON (`MALFORMED_JSON`); `SUBMISSION_INCOMPLETE`; `SIGNATORY_INCONSISTENT`; defensive `MISSING_DECLARATION` |
| 401 | Missing/invalid/expired token |
| 403 | Authenticated without `ONBOARDING_ACCESS` |
| 404 | Unknown/unowned reference |
| 405 | Wrong HTTP method |
| 409 | Application not editable and not submitted (`INVALID_LIFECYCLE`) |
| 500 | Unhandled server error |

---

## 10. Complete review response structure

> `ReviewResponse` is annotated `@JsonInclude(NON_NULL)` at the top level. Its **nested** records do not carry their own `@JsonInclude`, so null members inside a section are serialized as JSON `null` (no global inclusion setting is configured). Fields documented below are exactly those on the records.

### 10.1 Top level

```json
{
  "onboardingReference": "RTTMT-ONB-CMPL1A2B3C4D",
  "currentStep": 9,
  "currentStage": 6,
  "lifecycleStatus": "DRAFT",
  "completion": { },
  "sections": { },
  "finalDeclarations": { },
  "stepProgress": [ ]
}
```

### 10.2 `completion`

```json
{
  "completedSteps": 8,
  "totalSteps": 9,
  "canSubmit": true,
  "missingItems": []
}
```

- `completedSteps` = count of step-progress rows whose status is `COMPLETED` (0–9).
- `totalSteps` = `OnboardingSteps.TOTAL_STEPS` = 9.
- `canSubmit` = editable && status != `SUBMITTED` && no missing item for steps < 9.
- Missing item shape: `{ "step": <int 1-8>, "label": "<step label>", "message": "<reason>" }`.

Missing-item rules (only steps 1–8; step 9 excluded from GET blockers):

| Step | Added when |
| --- | --- |
| 1 | Progress not complete, or email/mobile verified timestamps missing, or email/mobile blank |
| 2 | Progress not complete, or details missing, or operating name/category/subcategory/description/volume/average value missing |
| 3 | Progress not complete, or legal name/entity type/encrypted company PAN missing, or CIN missing for CIN-required entity types |
| 4 | Progress not complete, or registered/operating address incomplete (address line, city, state, PIN required) |
| 5 | Progress not complete, or signatory missing/name/designation/encrypted PAN missing, required KYC docs missing, or KYC status `FAILED` |
| 6 | Progress not complete, or entity type missing, required KYB docs missing, or UBO unsatisfied |
| 7 | Progress not complete, or bank details missing, or bank completeness/verification check fails |
| 8 | Progress not complete, or `ComplianceService.isStep8Complete` is false |

### 10.3 `sections.accountVerification`

```json
{
  "email": "owner@brand.example",
  "mobile": "919876543210",
  "emailVerified": true,
  "mobileVerified": true,
  "emailVerifiedAt": "2026-12-01T09:00:00Z",
  "mobileVerifiedAt": "2026-12-01T09:00:00Z",
  "agreementConsentStatus": null
}
```

- Source: `MerchantOnboarding`. No OTP or secrets.
- `agreementConsentStatus` is **always `null`** — no backend field exists for it (see §17).

### 10.4 `sections.businessProfile`

```json
{
  "brandName": "Brand",
  "businessCategory": "ECOMMERCE_DIGITAL_RETAIL",
  "industrySubcategory": "Retail",
  "websiteUrl": "https://brand.example",
  "mobileAppUrl": null,
  "businessDescription": "desc",
  "expectedMonthlyVolume": "TIER_1",
  "averageTransactionValue": 100.00
}
```

`null` when the details row does not exist.

### 10.5 `sections.companyDetails`

```json
{
  "legalEntityName": "Acme Private Limited",
  "entityType": "PRIVATE_LIMITED",
  "cinOrLlpin": "L12345MH2020PLC123456",
  "entityPanMasked": "XXXXXXXXX",
  "gstin": "27ABCDE1234F1Z5",
  "incorporationDate": "2020-01-01",
  "registryVerificationStatus": "SIMULATED",
  "registryProvider": "CRIMESCAN",
  "registryVerifiedAt": "2026-12-01T09:00:00Z",
  "companyStatus": "ACTIVE"
}
```

- Company PAN is **always masked** as `XXXXXXXXX` when stored; never the encrypted bytes.
- `registryVerificationStatus` is whatever the provider honestly returned (`SIMULATED`/`UNAVAILABLE`/...).

### 10.6 `sections.businessAddress`

```json
{
  "registeredAddress": {
    "addressLine": "1 Street",
    "addressLine2": null,
    "landmark": null,
    "city": "Mumbai",
    "state": "MH",
    "pinCode": "400001"
  },
  "operatingAddress": {
    "addressLine": "1 Street",
    "addressLine2": null,
    "landmark": null,
    "city": "Mumbai",
    "state": "MH",
    "pinCode": "400001"
  },
  "operatingAddressSame": true
}
```

### 10.7 `sections.signatoryKyc`

```json
{
  "signatoryName": "Aditya Sharma",
  "designation": "Director",
  "kycStatus": "PENDING",
  "panVerificationStatus": "UNAVAILABLE",
  "aadhaarVerificationStatus": "UNAVAILABLE",
  "panMasked": "XXXXXXXXX",
  "aadhaarMasked": "XXXX-XXXX-1234",
  "signatoryPanDocumentName": "signatory_pan.pdf",
  "requiredKycDocumentsPresent": true,
  "documents": [
    {
      "id": 101,
      "onboardingId": 11,
      "signatoryId": 7,
      "documentType": "SIGNATORY_AADHAAR_FRONT",
      "documentCategory": "KYC",
      "originalFilename": "aadhaar_front.pdf",
      "contentType": "application/pdf",
      "fileSize": 12345,
      "uploadStatus": "UPLOADED",
      "verificationStatus": "UNAVAILABLE",
      "uploadedAt": "2026-12-01T09:00:00Z"
    }
  ]
}
```

- `null` when no signatory exists.
- `requiredKycDocumentsPresent` requires all four `SIGNATORY_*` document types uploaded **and linked to this signatory**.
- `documents` contains only Step 5 signatory KYC documents. No storage key/path/URL/bytes.

### 10.8 `sections.kybDocuments`

```json
{
  "corporateKybStatus": "UNAVAILABLE",
  "certificateOfIncorporation": true,
  "moaAoa": true,
  "boardResolution": true,
  "companyPan": true,
  "gstRegistrationCertificate": false,
  "kybDocuments": [ ],
  "beneficialOwnerSummary": {
    "numberOfDeclaredUbos": 1,
    "totalHolding": 100.00,
    "noSingleIndividualHoldsThreshold": false
  },
  "numberOfDeclaredUbos": 1,
  "totalUboHolding": 100.00,
  "noSingleIndividualHoldsThreshold": false,
  "ubos": [
    {
      "id": 21,
      "fullName": "Aditya Sharma",
      "panMasked": "XXXXXXXXX",
      "ownershipPercentage": 100.00,
      "pep": false,
      "directorId": null
    }
  ],
  "entityType": "PRIVATE_LIMITED",
  "companySpecificDocumentFlagsApplicable": true,
  "documentRequirements": [
    {
      "documentType": "COMPANY_CERTIFICATE_OF_INCORPORATION",
      "label": "Certificate of Incorporation",
      "required": true,
      "uploaded": true
    }
  ]
}
```

- `corporateKybStatus` is **hardcoded `UNAVAILABLE`** (no aggregated live KYB provider here).
- The five company-specific booleans are meaningful **only** when `entityType` is `PRIVATE_LIMITED` or `PUBLIC_LIMITED`; `companySpecificDocumentFlagsApplicable` reflects that. For other entity types, use `documentRequirements`.
- `documentRequirements` comes from `KybDocumentRequirements.forEntity(entityType)`; `required` uses `isRequired(gstRegistered)` where `gstRegistered` = GSTIN present; `uploaded` = an `UPLOADED` document of that exact type exists.
- `kybDocuments` contains only KYB-type documents allowed for the entity type.
- `ubos` PAN is always `XXXXXXXXX`; totals are computed by summing `ownershipPercentage` (2-dp `HALF_UP`).
- All UBO fields come from `MerchantOnboardingUBO`; `pep` is a declaration, not screening.

### 10.9 `sections.settlementBank`

```json
{
  "bankName": "HDFC Bank",
  "accountType": "CURRENT",
  "accountNumberMasked": "****9012",
  "ifsc": "HDFC0001234",
  "branchName": "Kopar Khairane",
  "bankVerificationStatus": "SIMULATED",
  "bankVerificationProvider": "SIMULATED",
  "bankVerificationReference": "SIM-123",
  "verifiedAt": "2026-12-01T09:00:00Z"
}
```

- `null` when no bank details exist.
- Full account number is **never returned**; mask is `****` + last 4 (or `****` for ≤4 digits).
- Verification status is the persisted provider status (`VERIFIED`/`SIMULATED`/...), never fabricated.

### 10.10 `sections.compliancePolicies`

```json
{
  "pepStatus": "UNKNOWN",
  "pepDetails": "Pending review",
  "pepEnhancedReviewRequired": true,
  "pepDeclarationAt": "2026-12-14T10:15:30Z",
  "taxResidency": "OTHER",
  "taxResidencyCountry": "United States",
  "hasForeignTaxId": true,
  "foreignTaxIdNumberMasked": "****",
  "refundPolicyUrl": "https://brand.example/refunds",
  "termsOfServiceUrl": "https://brand.example/terms",
  "privacyPolicyUrl": "https://brand.example/privacy",
  "grievanceEmail": "grievance@brand.example",
  "grievancePhone": "9876543210",
  "fatcaCrsClassification": "REPORTABLE_US",
  "hasFatcaCrsGiinOrTin": true,
  "fatcaCrsGiinOrTinMasked": "****",
  "fatcaSelfCertificationConfirmed": true,
  "fatcaCertificationAt": "2026-12-14T10:15:30Z",
  "fatcaPolicyVersion": "2026.1",
  "restrictedBusinessDeclaration": true,
  "restrictedBusinessDeclarationAt": "2026-12-14T10:15:30Z",
  "restrictedBusinessPolicyVersion": "2026.1",
  "transactionMonitoringConsent": true,
  "transactionMonitoringConsentAt": "2026-12-14T10:15:30Z",
  "transactionMonitoringPolicyVersion": "2026.1",
  "complianceVersion": "2026.1",
  "consentTimestamp": "2026-12-14T10:15:30Z",
  "externallyVerified": false
}
```

- `null` when the details row does not exist.
- Sensitive tax identifiers appear only as presence boolean + `"****"`; never the encrypted/plaintext value.
- `externallyVerified` is **always `false`**.

### 10.11 `finalDeclarations`

```json
{
  "declarationAccepted": false,
  "authorizedSignatoryConfirmation": false,
  "declarationAcceptedAt": null,
  "authorizedSignatoryConfirmedAt": null,
  "declarationPolicyVersion": null
}
```

Read from `MerchantOnboarding`. Not preselected; false until submission.

### 10.12 `stepProgress`

Sorted ascending by `stepNumber`:

```json
[
  { "stepNumber": 1, "stepStatus": "COMPLETED", "completedAt": "2026-12-01T09:00:00Z" },
  { "stepNumber": 8, "stepStatus": "COMPLETED", "completedAt": "2026-12-14T10:15:30Z" },
  { "stepNumber": 9, "stepStatus": "NOT_STARTED", "completedAt": null }
]
```

Only existing progress rows are returned; GET does not create a Step 9 row.

### 10.13 Missing-data and sensitivity summary

| Aspect | Representation |
| --- | --- |
| Absent details row | Sections needing details are `null`; `completion.missingItems` explains gaps |
| Absent signatory | `signatoryKyc` is `null` |
| Absent bank details | `settlementBank` is `null` |
| Company PAN | `XXXXXXXXX` or `null` |
| Signatory PAN | `XXXXXXXXX` or `null` |
| Aadhaar | masked string from DB (`aadhaarMasked`) or `null` |
| Foreign tax ID / GIIN-TIN | presence boolean + `"****"`/`null` |
| Bank account | `****1234` / `****` / `null` |
| Documents | metadata only (`DocumentResponse`), no storage key/path/bytes |
| Verification status | honest persisted enum; `SIMULATED`/`UNAVAILABLE` preserved |
| External verification | `externallyVerified=false`, `corporateKybStatus=UNAVAILABLE` |

---

## 11. Submission validation rules

### 11.1 Implemented checks (SOURCE-CONFIRMED, TEST-COVERED)

| # | Check | Failure |
| --- | --- | --- |
| 1 | Application exists and is owned | 404 |
| 2 | Status is not already `SUBMITTED` (idempotent success) | 200 `alreadySubmitted=true` |
| 3 | Status is editable (`DRAFT`/`NEEDS_CORRECTION`) | 409 `INVALID_LIFECYCLE` |
| 4 | `declarationAccepted == true` and `authorizedSignatoryConfirmation == true` | 400 `VALIDATION_ERROR` (HTTP) / `MISSING_DECLARATION` (service) |
| 5 | No missing item for Steps 1–8 | 400 `SUBMISSION_INCOMPLETE` |
| 6 | Each Step 1–8 progress = `COMPLETED` | 400 `SUBMISSION_INCOMPLETE` |
| 7 | Signatory exists, same application, non-blank name/designation | 400 `SIGNATORY_INCONSISTENT` |

### 11.2 Step-by-step completeness rules used by submit

- **Step 1** — Step 1 progress `COMPLETED`; email/mobile present; both verified timestamps non-null.
- **Step 2** — Step 2 progress `COMPLETED`; details present; operating name, category, subcategory, description, monthly volume, average transaction value present.
- **Step 3** — Step 3 progress `COMPLETED`; legal entity name, entity type, encrypted company PAN present; CIN present for `PRIVATE_LIMITED`/`PUBLIC_LIMITED`/`LLP` (`isCinRequired`).
- **Step 4** — Step 4 progress `COMPLETED`; registered and operating addresses present; each has address line, city, state, PIN.
- **Step 5** — Step 5 progress `COMPLETED`; signatory present with name, designation, encrypted PAN; all four `SIGNATORY_*` documents `UPLOADED` for that signatory; `kycStatus != FAILED`.
  - Note: signatory KYC **verification status need not be `VERIFIED`**; `PENDING`, `SIMULATED`, `UNAVAILABLE`, `NAME_MISMATCH` are not treated as blockers (only `FAILED` blocks). This is the implemented rule.
- **Step 6** — Step 6 progress `COMPLETED`; all entity/GST-conditional required KYB documents `UPLOADED`; UBO satisfied:
  - `SOLE_PROPRIETORSHIP` → always satisfied (UBO N/A);
  - otherwise → at least one UBO **or** `noSingleIndividualHoldsThreshold = true`.
  - UBO total ownership is **not** re-validated in submit (delegated to Step 6).
- **Step 7** — Step 7 progress `COMPLETED`; bank name, account number, IFSC, account type present; verification status is `VERIFIED` or `SIMULATED`; verification reference present; `bankVerifiedAt` non-null.
- **Step 8** — Step 8 progress `COMPLETED` and full `isStep8Complete` (see §7.3).
- **Step 9** — Final declaration flags in the request; Step 9 progress is created/marked by submit itself.

### 11.3 Not-required / not-checked before submission

- Step 9 progress does **not** need to exist before submit.
- Signatory KYC `VERIFIED` is **not** required (only non-`FAILED` + documents).
- Registry/KYC provider verification `VERIFIED` is **not** required for submission.
- External FATCA/CRS verification is **not** performed.
- UBO ownership total is not re-summed at submit.
- Final declarations are **not** required to view `canSubmit=true` (only to submit).

### 11.4 Submission side effects

- `declarationAccepted = true`, `authorizedSignatoryConfirmation = true`
- `declarationAcceptedAt = now`, `authorizedSignatoryConfirmedAt = now`
- `declarationPolicyVersion = details.complianceVersion` (may be null)
- Step 9 progress = `COMPLETED`, `completedAt = now`
- `status = SUBMITTED`
- `submittedAt = now`
- `currentStep = 9`, `currentStage = 6`
- Atomic commit; no partial state on failure.

### 11.5 Post-submission locking

- Once `status = SUBMITTED`, `MerchantOnboarding.isEditable()` is false.
- Step 8 `POST`/`PUT` → 409 `ONBOARDING_NOT_EDITABLE`.
- Other step mutation services use the same editable rule (out of scope for this document; Step 1–7 unchanged).
- A repeat `POST /submit` returns 200 with `alreadySubmitted = true`; it does **not** reset `submittedAt` or timestamps.
- There is **no** backend endpoint to unlock/reopen a submitted application (see §17).

### 11.6 `NEEDS_CORRECTION` resubmission

- `isEditable()` is true for `DRAFT` and `NEEDS_CORRECTION`.
- A `NEEDS_CORRECTION` application can edit Step 8 (`POST`/`PUT`) and submit again.
- Resubmission sets `status = SUBMITTED` and overwrites `submittedAt` with the new server time (TEST-COVERED: `OnboardingReviewServiceTest.needsCorrectionAllowed`).
- Nothing in this backend transitions an application **into** `NEEDS_CORRECTION` (no admin/underwriter endpoints).

---

## 12. Application lifecycle and step progression

### 12.1 Three independent concepts

| Concept | Stored in | Values |
| --- | --- | --- |
| Lifecycle status | `merchant_onboarding.status` | `DRAFT`, `SUBMITTED`, `UNDER_REVIEW`, `NEEDS_CORRECTION`, `APPROVED`, `REJECTED` |
| Current position | `merchant_onboarding.current_step` (1–9) + `current_stage` (1–6) | See §2.4 |
| Per-step progress | `merchant_onboarding_step_progress` | `NOT_STARTED`, `IN_PROGRESS`, `COMPLETED` |

`current_stage` is **derived from** `current_step` via `stageForStep`. Lifecycle status is independent of step progress.

### 12.2 What each action does

| Action | Persists | Step progress | Lifecycle | Position |
| --- | --- | --- | --- | --- |
| Save compliance (`POST`/`PUT`) | Step 8 columns, timestamps/versions | Step 8 → `COMPLETED` or `IN_PROGRESS` | unchanged | May advance 8→9 only if Steps 1–7 complete; may roll back 9→8 |
| Load compliance (`GET`) | nothing | unchanged | unchanged | unchanged |
| Load review (`GET /review`) | nothing | unchanged | unchanged | unchanged |
| Submit (`POST /submit`) | final declaration columns, `submittedAt` | Step 9 → `COMPLETED` | `SUBMITTED` | 9 / stage 6 |

### 12.3 Guardrails

- Step 8 completion cannot skip earlier steps: it only advances to Step 9 when Steps 1–7 are all `COMPLETED`.
- If earlier steps regress, a later Step 8 save rolls `currentStep` back to 8.
- `GET /review` never mutates progress or status.
- `POST /submit` is the only endpoint that sets `SUBMITTED` and `submitted_at`.

---

## 13. Error response examples

### 13.1 Standard envelope

```json
{
  "success": false,
  "message": "Application is not editable.",
  "error": {
    "code": "ONBOARDING_NOT_EDITABLE",
    "message": "Application is not editable.",
    "details": []
  },
  "timestamp": "2026-12-14T11:00:00Z",
  "traceId": "optional-trace-id"
}
```

`ApiError.details` defaults to an empty list. `FieldErrorDetail` = `{field, rejectedValue, message}`; `rejectedValue` is omitted (NON_NULL) for sensitive fields.

### 13.2 Bean validation (400)

```json
{
  "success": false,
  "message": "PEP status is required",
  "error": {
    "code": "VALIDATION_ERROR",
    "message": "PEP status is required",
    "details": [
      { "field": "pepStatus", "rejectedValue": null, "message": "PEP status is required" }
    ]
  },
  "timestamp": "2026-12-14T11:00:00Z",
  "traceId": "optional-trace-id"
}
```

### 13.3 Error codes used by Step 8 / Step 9

| Code | HTTP | Origin |
| --- | --- | --- |
| `VALIDATION_ERROR` | 400 | Bean validation (`@Valid`) |
| `MALFORMED_JSON` | 400 | Unreadable body / unknown enum value |
| `INVALID_POLICY_URL` | 400 | `HttpsUrlValidator` |
| `INVALID_GRIEVANCE_EMAIL` | 400 | `ComplianceService` |
| `INVALID_GRIEVANCE_PHONE` | 400 | `GrievancePhoneValidator` |
| `INVALID_DECLARATION` | 400 | `ComplianceService` (defensive) |
| `CONDITIONAL_FIELD_REQUIRED` | 400 | `ComplianceService` |
| `INVALID_FIELD_LENGTH` | 400 | `ComplianceService` sensitive length guard |
| `MISSING_DECLARATION` | 400 | `OnboardingReviewService` (defensive) |
| `SUBMISSION_INCOMPLETE` | 400 | `OnboardingReviewService` |
| `SIGNATORY_INCONSISTENT` | 400 | `OnboardingReviewService` |
| `RESOURCE_NOT_FOUND` | 404 | `ResourceNotFoundException` / ownership |
| `ONBOARDING_NOT_EDITABLE` | 409 | `ComplianceService.findEditable` |
| `INVALID_LIFECYCLE` | 409 | `OnboardingReviewService.submit` |
| `UNAUTHORIZED` | 401 | Security / ownership guard |
| `ACCESS_DENIED` | 403 | Security |
| `METHOD_NOT_ALLOWED` | 405 | `GlobalExceptionHandler` |
| `INTERNAL_SERVER_ERROR` | 500 | Catch-all |

Security-layer 401/403 responses use a slightly reduced body (`success`, `message`, `error.code`, `error.message`, `timestamp`, `traceId`) written by `SecurityConfig` entry point/handler.

---

## 14. Postman testing guide

### 14.1 Environment variables

| Variable | Example | Source |
| --- | --- | --- |
| `baseUrl` | `http://localhost:8080` | environment |
| `accessToken` | `eyJ...` | `POST /api/v1/auth/onboarding/token` |
| `onboardingReference` | `RTTMT-ONB-CMPL1A2B3C4D` | `POST /api/v1/onboarding/applications` |
| `email` | `merchant@example.com` | Step 1 form |
| `mobileNumber` | `919876543210` | Step 1 form |

### 14.2 Pre-requisite: obtain the onboarding access token

1. Send and verify Email OTP, send and verify Mobile OTP (same `verificationSession`) — see `docs/account-verification-api-sequence.md`.
2. `POST {{baseUrl}}/api/v1/auth/onboarding/token`

```json
{
  "email": "{{email}}",
  "mobileNumber": "{{mobileNumber}}",
  "emailVerificationGrant": "<email grant>",
  "mobileVerificationGrant": "<mobile grant>",
  "verificationSession": "<session>"
}
```

3. Save `data.accessToken` as `{{accessToken}}`.

### 14.3 Create the application (if not already created)

`POST {{baseUrl}}/api/v1/onboarding/applications`
Headers: `Authorization: Bearer {{accessToken}}`, `Content-Type: application/json`, optional `Idempotency-Key`.

```json
{ "email": "{{email}}", "mobileNumber": "{{mobileNumber}}" }
```

Save `data.onboardingReference`. Response fields: `onboardingReference`, `status`, `currentStage`, `currentStep`, `email`, `mobile`, `emailVerifiedAt`, `mobileVerifiedAt`, `createdAt`, `businessProfileStep`.

### 14.4 Step 8 endpoints

#### A. Load compliance (before saving)

```
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/compliance
Authorization: Bearer {{accessToken}}
```

- Expected: 200 with `data.step8Status` = `NOT_STARTED` and null fields if never saved.
- If the details row is absent: 404.

#### B. Save compliance declarations (`POST`)

```
POST {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/compliance
Authorization: Bearer {{accessToken}}
Content-Type: application/json
```

Body: see §6.1. Expected 200 with `step8Status` = `IN_PROGRESS` or `COMPLETED` (invalid earlier steps do not prevent Step 8 itself completing).

Expected failures:
- `false` affirmative → 400 `VALIDATION_ERROR`
- `http://...` URL → 400 `VALIDATION_ERROR`
- `pepStatus=YES/UNKNOWN` without details → 400 `CONDITIONAL_FIELD_REQUIRED`
- `taxResidency=OTHER` without country/tax ID → 400 `CONDITIONAL_FIELD_REQUIRED`
- `REPORTABLE_*` without GIIN/TIN → 400 `CONDITIONAL_FIELD_REQUIRED`
- invalid phone → 400 `INVALID_GRIEVANCE_PHONE`
- non-editable status → 409 `ONBOARDING_NOT_EDITABLE`

#### C. Load saved declarations (`GET`)

Same as A. Expected 200 with persisted values, masked tax IDs, backend policy version.

#### D. Update declarations (`PUT`)

```
PUT {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/compliance
Authorization: Bearer {{accessToken}}
Content-Type: application/json
```

Body: full `ComplianceRequest` (same fields). Expected 200 with updated values. Change selections to verify conditional clearing (e.g., switch `OTHER`→`INDIA_ONLY` and observe `hasForeignTaxId=false`, masked field null).

### 14.5 Step 9 endpoints

#### E. Load review

```
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/review
Authorization: Bearer {{accessToken}}
```

Expected 200. Inspect:
- `data.completion.canSubmit`
- `data.completion.missingItems[]` (`step`, `label`, `message`)
- `data.sections.*` masked values
- `data.finalDeclarations` (false until submitted)
- `data.stepProgress[]`

#### F. Submit

```
POST {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/submit
Authorization: Bearer {{accessToken}}
Content-Type: application/json
```

```json
{ "declarationAccepted": true, "authorizedSignatoryConfirmation": true }
```

Expected:
- 200 with `lifecycleStatus=SUBMITTED`, `step9Status=COMPLETED`, `submittedAt`, `alreadySubmitted=false` — only if all Steps 1–8 are complete.
- 400 `SUBMISSION_INCOMPLETE` if any step/data is missing.
- 409 `INVALID_LIFECYCLE` if status is not editable and not submitted.
- 400 `VALIDATION_ERROR` if either declaration is false/missing.

#### G. Verify final status

- Repeat `POST /submit` → 200 with `alreadySubmitted=true` and unchanged `submittedAt`.
- `GET /review` → `lifecycleStatus=SUBMITTED`, Step 9 `COMPLETED`, declarations true.
- `GET /compliance` → still readable (read-only), demonstrating post-submit read access.
- `POST`/`PUT /compliance` → 409 `ONBOARDING_NOT_EDITABLE`.

---

## 15. Expected testing sequence

A practical, repeatable sequence (values illustrative):

1. **Token** — complete Step 1 OTPs, call `/token`, store `accessToken`.
2. **Application** — create or reuse an application; store `onboardingReference`.
3. **Load compliance** — `GET /compliance`; expect `NOT_STARTED`/nulls if new.
4. **Save declarations** — `POST /compliance` with valid body and `pepStatus=NO`, `taxResidency=INDIA_ONLY`, `NON_REPORTABLE`; expect 200.
5. **Load saved** — `GET /compliance`; confirm backend policy version and masked/absent IDs.
6. **Update** — `PUT /compliance` with `pepStatus=UNKNOWN` + details, `OTHER` + country + tax ID, `REPORTABLE_US` + GIIN; confirm `externallyVerified=false`, `pepEnhancedReviewRequired=true`, masked IDs.
7. **Review** — `GET /review`; inspect `missingItems` and `canSubmit`.
8. **Complete gaps** — call the Step 1–7 endpoints for any reported missing items (out of scope of this doc; Step behavior unchanged).
9. **Review again** — `canSubmit` should become true when Steps 1–8 are complete (final declarations still false).
10. **Submit** — `POST /submit` with both declarations true; expect `SUBMITTED` and `submittedAt`.
11. **Verify** — repeat submit (`alreadySubmitted=true`); `GET /review` shows `SUBMITTED`; `POST /compliance` returns 409.

Testing `NEEDS_CORRECTION` resubmission requires the row to already be in `NEEDS_CORRECTION` (there is no API to set it; use test data/DB seeding). Label such a test **NOT VERIFIED via public API**.

---

## 16. Frontend integration contract

> Derived directly from the Java records. Enumerations serialize as their names.

### 16.1 Step 8

```ts
type PepStatus = 'NO' | 'YES' | 'UNKNOWN';
type TaxResidencyStatus = 'INDIA_ONLY' | 'OTHER';
type FatcaCrsClassification = 'NON_REPORTABLE' | 'REPORTABLE_US' | 'REPORTABLE_OTHER' | 'EXEMPT';

interface ComplianceRequest {
  refundPolicyUrl: string;                 // https, <=500
  termsOfServiceUrl: string;               // https, <=500
  privacyPolicyUrl: string;                // https, <=500
  grievanceEmail: string;                  // <=254
  grievancePhone: string;                  // <=20, normalized to 10 digits
  restrictedBusinessDeclaration: true;     // must be true
  pepStatus: PepStatus;
  pepDetails?: string | null;              // required if YES/UNKNOWN
  taxResidency: TaxResidencyStatus;
  taxResidencyCountry?: string | null;     // required if OTHER
  foreignTaxIdNumber?: string | null;      // required if OTHER, <=100, never returned
  fatcaCrsClassification: FatcaCrsClassification;
  fatcaCrsGiinOrTin?: string | null;       // required if REPORTABLE_*, <=100, never returned
  fatcaSelfCertificationConfirmed: true;   // must be true
  transactionMonitoringConsent: true;      // must be true
  complianceVersion?: string | null;       // legacy, ignored by backend
}

interface ComplianceResponse {
  refundPolicyUrl: string | null;
  termsOfServiceUrl: string | null;
  privacyPolicyUrl: string | null;
  grievanceEmail: string | null;
  grievancePhone: string | null;
  restrictedBusinessDeclaration: boolean;
  restrictedBusinessDeclarationAt: string | null;
  restrictedBusinessPolicyVersion: string | null;
  pepStatus: PepStatus | null;
  pepDetails: string | null;
  pepEnhancedReviewRequired: boolean;
  pepDeclarationAt: string | null;
  taxResidency: TaxResidencyStatus | null;
  taxResidencyCountry: string | null;
  hasForeignTaxId: boolean;
  foreignTaxIdNumberMasked: string | null;   // "****"
  fatcaCrsClassification: FatcaCrsClassification | null;
  hasFatcaCrsGiinOrTin: boolean;
  fatcaCrsGiinOrTinMasked: string | null;    // "****"
  fatcaSelfCertificationConfirmed: boolean;
  fatcaCertificationAt: string | null;
  fatcaPolicyVersion: string | null;
  externallyVerified: boolean;               // always false
  transactionMonitoringConsent: boolean;
  transactionMonitoringConsentAt: string | null;
  transactionMonitoringPolicyVersion: string | null;
  complianceVersion: string | null;
  consentTimestamp: string | null;
  step8Status: 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED';
}
```

Important UI rules:
- Never attempt to display full tax IDs — the backend only returns `****` and a presence boolean.
- Send `true` explicitly for the three affirmative checkboxes; do not rely on defaults.
- Use `step8Status` to decide the Step 8 completion badge; `currentStep`/`currentStage` come from review/application endpoints.

### 16.2 Step 9

```ts
interface SubmitRequest {
  declarationAccepted: true;
  authorizedSignatoryConfirmation: true;
}

type OnboardingStatus =
  | 'DRAFT' | 'SUBMITTED' | 'UNDER_REVIEW' | 'NEEDS_CORRECTION' | 'APPROVED' | 'REJECTED';
type StepStatus = 'NOT_STARTED' | 'IN_PROGRESS' | 'COMPLETED';

interface SubmitResponse {
  onboardingReference: string;
  lifecycleStatus: OnboardingStatus;
  step9Status: StepStatus;
  currentStep: number;
  currentStage: number;
  submittedAt: string | null;
  declarationAccepted: boolean;
  authorizedSignatoryConfirmation: boolean;
  declarationAcceptedAt: string | null;
  authorizedSignatoryConfirmedAt: string | null;
  declarationPolicyVersion: string | null;
  alreadySubmitted: boolean;
}
```

Review response interfaces (fields exactly as §10):

```ts
interface ReviewResponse {
  onboardingReference: string;
  currentStep: number;
  currentStage: number;
  lifecycleStatus: OnboardingStatus;
  completion: {
    completedSteps: number;
    totalSteps: number;
    canSubmit: boolean;
    missingItems: { step: number; label: string; message: string }[];
  };
  sections: {
    accountVerification: AccountVerificationReview | null;
    businessProfile: BusinessProfileReview | null;
    companyDetails: CompanyDetailsReview | null;
    businessAddress: BusinessAddressReview | null;
    signatoryKyc: SignatoryKycReview | null;
    kybDocuments: KybDocumentsReview | null;
    settlementBank: SettlementBankReview | null;
    compliancePolicies: CompliancePoliciesReview | null;
  };
  finalDeclarations: {
    declarationAccepted: boolean;
    authorizedSignatoryConfirmation: boolean;
    declarationAcceptedAt: string | null;
    authorizedSignatoryConfirmedAt: string | null;
    declarationPolicyVersion: string | null;
  };
  stepProgress: { stepNumber: number; stepStatus: StepStatus; completedAt: string | null }[];
}
```

Refer to §10.3–§10.12 for each section's exact fields.

### 16.3 UI behavior guidance grounded in backend

- Enable Submit only when `completion.canSubmit === true` **and** the user has checked both declarations locally. (`canSubmit` does not include declarations.)
- Render `missingItems` as the authoritative incomplete list; link each to its step.
- Do not treat `pepEnhancedReviewRequired=true` as an error; submission is still allowed (PEP is a declaration, review happens later).
- Do not render company-specific KYB booleans for non-`PRIVATE_LIMITED`/`PUBLIC_LIMITED`; use `documentRequirements`.
- After submit, switch the UI to a read-only/submitted state; `POST /compliance` will 409.
- Treat `alreadySubmitted=true` as success/idempotent.

---

## 17. Known limitations and missing functionality

The following are observed from source. Items marked **NOT IMPLEMENTED** have no backend code.

1. **No per-declaration / per-checkbox endpoints** — Step 8 is one aggregate `ComplianceRequest`. NOT IMPLEMENTED (by design).
2. **No Step 10 endpoints** in this backend. NOT IMPLEMENTED.
3. **No admin/underwriter endpoints** to transition lifecycle to `UNDER_REVIEW`, `APPROVED`, `REJECTED`, or `NEEDS_CORRECTION`. NOT IMPLEMENTED. Consequently, `NEEDS_CORRECTION` resubmission is supported by the service but cannot be triggered through a public endpoint in this codebase.
4. **`agreementConsentStatus` is always null** — no backend field stores the merchant agreement/T&C acceptance for review. NOT IMPLEMENTED in Step 9 review.
5. **`corporateKybStatus` is hardcoded `UNAVAILABLE`** — no aggregated live KYB status. NOT IMPLEMENTED.
6. **`externallyVerified` is always `false`** — no external FATCA/CRS verification. NOT IMPLEMENTED.
7. **No submission snapshot / audit history** — the review reads live entities; there is no immutable submission snapshot table. NOT IMPLEMENTED.
8. **Signatory KYC `VERIFIED` is not required to submit** — only non-`FAILED` status + required documents. This is the implemented rule; flag for product review.
9. **UBO total ownership is not re-validated at submit** — delegated to Step 6. Implementation observation.
10. **`GET /review` can report `canSubmit=true` before final declarations are accepted** — declarations are enforced only on POST. By design; frontend must gate on checkboxes.
11. **Null-inclusion inconsistency** — `ApiResponse`/`ReviewResponse` use `@JsonInclude(NON_NULL)`, but `ComplianceResponse` and nested review records do not, so nulls may appear as JSON `null`. SOURCE-CONFIRMED; not a functional bug.
12. **Stale comments** — `OnboardingSteps.java`, `ComplianceController`, and `ComplianceService` still say "Step 9 NOT implemented" although Step 9 is implemented. Documentation-only issue.
13. **Case-sensitive URL pattern** — `@Pattern("https://.*")` is case-sensitive, so `HTTPS://...` is rejected as `VALIDATION_ERROR` even though URI schemes are case-insensitive. Implementation observation.
14. **Catch-all exception handler** — `GlobalExceptionHandler` maps unhandled framework exceptions (those without a dedicated handler, e.g. unsupported media type) to 500. Exact runtime status for such cases is **NOT VERIFIED**.
15. **Ownership is interceptor-only** — controllers/services use non-owner-scoped repository lookups; HTTP is protected by the interceptor, internal service calls are not. Architecture observation.
16. **`POST` and `PUT` are behaviorally identical** — no create-vs-update distinction. By design.
17. **No application-list or application-status endpoint documented here** — outside Step 8/9 scope.

---

## 18. Backend source-file reference list

### Step 8
- `src/main/java/com/rttmt/modules/onboarding/controller/ComplianceController.java`
- `src/main/java/com/rttmt/modules/onboarding/service/ComplianceService.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/request/ComplianceRequest.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/response/ComplianceResponse.java`
- `src/main/java/com/rttmt/modules/onboarding/service/validation/HttpsUrlValidator.java`
- `src/main/java/com/rttmt/modules/onboarding/service/validation/GrievancePhoneValidator.java`
- `src/main/java/com/rttmt/modules/onboarding/service/security/PanEncryptionService.java`
- `src/main/resources/db/migration/V11__add_step8_compliance_policies.sql`
- `src/test/java/com/rttmt/modules/onboarding/ComplianceControllerTest.java`
- `src/test/java/com/rttmt/modules/onboarding/ComplianceServiceTest.java`

### Step 9
- `src/main/java/com/rttmt/modules/onboarding/controller/OnboardingReviewController.java`
- `src/main/java/com/rttmt/modules/onboarding/service/OnboardingReviewService.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/request/SubmitRequest.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/response/ReviewResponse.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/response/SubmitResponse.java`
- `src/main/resources/db/migration/V12__add_step9_final_declarations.sql`
- `src/test/java/com/rttmt/modules/onboarding/OnboardingReviewServiceTest.java`
- `src/test/java/com/rttmt/modules/onboarding/Step7ToStep9IntegrationTest.java`

### Shared / supporting
- `src/main/java/com/rttmt/modules/onboarding/OnboardingSteps.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboarding.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingDetails.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingSignatory.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingUBO.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingStepProgress.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/Address.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/BankDetails.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/OnboardingStatus.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/OnboardingStepStatus.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/VerificationState.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/RegistryVerificationStatus.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/PepStatus.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/TaxResidencyStatus.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/FatcaCrsClassification.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/BusinessEntityType.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/BusinessCategory.java`
- `src/main/java/com/rttmt/modules/onboarding/enums/ExpectedMonthlyVolume.java`
- `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingRepository.java`
- `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingDetailsRepository.java`
- `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingStepProgressRepository.java`
- `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingSignatoryRepository.java`
- `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingUBORepository.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipGuard.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipInterceptor.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipWebConfig.java`
- `src/main/java/com/rttmt/modules/onboarding/service/kyb/KybDocumentRequirements.java`
- `src/main/java/com/rttmt/modules/onboarding/service/validation/PanMasking.java`
- `src/main/java/com/rttmt/modules/onboarding/bank/BankAccountMasking.java`
- `src/main/java/com/rttmt/modules/document/entity/MerchantOnboardingDocument.java`
- `src/main/java/com/rttmt/modules/document/enums/DocumentType.java`
- `src/main/java/com/rttmt/modules/document/enums/DocumentUploadStatus.java`
- `src/main/java/com/rttmt/modules/document/enums/DocumentVerificationStatus.java`
- `src/main/java/com/rttmt/modules/document/dto/DocumentResponse.java`
- `src/main/java/com/rttmt/modules/document/validation/SignatoryDocumentPolicy.java`
- `src/main/java/com/rttmt/shared/security/SecurityConfig.java`
- `src/main/java/com/rttmt/shared/security/OnboardingJwtAuthenticationFilter.java`
- `src/main/java/com/rttmt/shared/security/OnboardingAuthorities.java`
- `src/main/java/com/rttmt/shared/response/ApiResponse.java`
- `src/main/java/com/rttmt/shared/response/ApiError.java`
- `src/main/java/com/rttmt/shared/response/FieldErrorDetail.java`
- `src/main/java/com/rttmt/shared/exception/GlobalExceptionHandler.java`
- `src/main/java/com/rttmt/shared/exception/BusinessException.java`
- `src/main/java/com/rttmt/shared/exception/ResourceNotFoundException.java`
- `src/main/java/com/rttmt/shared/exception/ErrorCode.java`
- `src/main/resources/application.properties` (`rttmt.compliance.policy-version`)
- `docs/account-verification-api-sequence.md` (token acquisition for Postman)
