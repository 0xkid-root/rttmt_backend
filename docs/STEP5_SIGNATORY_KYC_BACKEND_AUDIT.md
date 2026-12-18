# Step 5 Signatory KYC / PAN / Aadhaar / Document Backend Audit

**Repository root:** `C:\Users\techa\Desktop\RTTMT_PROJECT\rttmt-backend`  
**Report file:** `docs/STEP5_SIGNATORY_KYC_BACKEND_AUDIT.md`  
**Audit type:** Static, read-only source/config/migration review  
**Date:** 2026-12-18

All file paths below are repository-relative from the root above. No live third-party API calls were made. No secret values or real personal identity values are reproduced. Credential-like configuration values are referenced by property name only.

Evidence labels used in this report:

- **[Static-confirmed]** — directly observable in the checked-out Java/SQL/properties source.
- **[Runtime-unconfirmed]** — cannot be confirmed without executing the app or calling a provider; no such execution was performed in this audit.
- **[Design limitation]** — intentional/current behavior that does not provide a capability.
- **[Observed — values redacted]** — a configuration value pattern was observed, but its value is intentionally not shown.

---

## Part 1 — Scope, Method, and Read-Only Guarantee

### 1.1 Objective

Audit the current backend implementation of Step 5 — Authorized Signatory KYC — specifically:

- Signatory save/read APIs.
- Personal PAN verification.
- Aadhaar verification through DigiLocker.
- PAN/Aadhaar and other Step 5 document uploads.
- Director/DIN linkage and persistence.
- Step 5 completion/progression and downstream review effects.
- Security, ownership, configuration, migrations, and error handling.

### 1.2 Boundaries

This audit did **not** inspect or change OTP/CIN/GSTIN/company-PAN business functionality except where Step 5 reads director data or shares generic infrastructure. No API contracts were modified. No Java, SQL, migration, properties, or test files were changed during this audit.

The only file created is this report. `docs/` was verified to exist before creation.

### 1.3 Pre-existing working-tree state

At audit time, `git status --short` showed these already-modified files:

- `src/main/java/com/rttmt/modules/onboarding/service/companydetails/CompanyDetailsService.java`
- `src/main/java/com/rttmt/modules/onboarding/service/companydetails/GstinVerificationService.java`
- `src/test/java/com/rttmt/modules/onboarding/GstinVerificationServiceTest.java`

These are pre-existing working-tree changes and were **not** modified by this audit. **[Static-confirmed]**

### 1.4 Evidence basis

The audit is based on direct inspection of the relevant classes, DTO records, entities, repositories, enums, exception handling, security configuration, `application.properties`, `pom.xml` dependency evidence, Flyway migrations, and a static test-source inventory. The observed synchronous HTTP stack is Spring `RestClient` with `SimpleClientHttpRequestFactory` for Bharat PAN/DigiLocker providers, `java.net.http.HttpClient` for ImageKit signed-URL content retrieval, and the ImageKit Java SDK for upload/metadata/delete/signed-URL generation. No `WebClient` or `RestTemplate` usage was found in `src/main/java`. No provider response was invoked or observed, no tests were executed, and no live third-party calls were made. **[Runtime-unconfirmed]**

---

## Part 2 — Executive Summary and API Inventory

### 2.1 Headline status

| Area | Status | Summary |
|---|---|---|
| Signatory save/read | **Implemented** | `PUT`/`GET` signatory endpoints with validation, encrypted PAN, masked Aadhaar, and status response. |
| Personal PAN verification | **Implemented** | Live provider abstraction with configured Bharat Information PAN Details v1 implementation; strict holder-name match; no plaintext PAN returned. |
| Aadhaar / DigiLocker | **Implemented, partial capability** | Start/check state machine with provider result binding and masked value only; no independent UIDAI/XML signature verification is claimed. |
| PAN/Aadhaar document upload | **Implemented, partial verification** | Generic private document API with four required Step 5 types and signatory linkage; uploads count for completeness, but no OCR/authenticity verification. |
| Director/DIN persistence | **Implemented via Step 3** | Step 5 links existing directors; it does not create directors. DIN/name come from stored director records. |
| Step 5 completion | **Implemented** | Progress row and `currentStep`/`currentStage` progression exist; aggregate `kycStatus` uses a stricter rule than progress completion. |
| Dedicated Step 5 status endpoint | **Missing / not implemented** | Step 5 state is exposed through `GET .../signatory`, DigiLocker responses, and Step 9 review data. |

### 2.2 API count

**9 Step 5-relevant APIs identified:**

- **4** Signatory KYC APIs in `SignatoryKycController`.
- **5** reusable document APIs in `DocumentController` that handle the Step 5 PAN/Aadhaar/address documents.

Additionally, **2 Step 9 endpoints** expose Step 5 state but are not Step 5 APIs: `GET .../review` and `POST .../submit`.

### 2.3 Signatory KYC endpoints

Base path: `/api/v1/onboarding/{onboardingReference}/signatory`  
Class: `src/main/java/com/rttmt/modules/onboarding/signatory/controller/SignatoryKycController.java`

| # | Method | Endpoint | Controller method | Response type | Purpose |
|---|---|---|---|---|---|
| 1 | `PUT` | `/api/v1/onboarding/{onboardingReference}/signatory` | `saveSignatory(String, SignatoryRequest)` | `ApiResponse<SignatoryResponse>` | Save/update signatory, verify Personal PAN, refresh KYC/progress. |
| 2 | `GET` | `/api/v1/onboarding/{onboardingReference}/signatory` | `getSignatory(String)` | `ApiResponse<SignatoryResponse>` | Read saved signatory and KYC/PAN/Aadhaar statuses. |
| 3 | `POST` | `/api/v1/onboarding/{onboardingReference}/signatory/aadhaar/digilocker/start` | `startAadhaarDigiLocker(String, Authentication)` | `ApiResponse<DigiLockerStartResponse>` | Start DigiLocker Aadhaar verification. No request body. |
| 4 | `POST` | `/api/v1/onboarding/{onboardingReference}/signatory/aadhaar/digilocker/check` | `checkAadhaarDigiLocker(String, Authentication)` | `ApiResponse<DigiLockerCheckResponse>` | Fetch/check stored DigiLocker attempt. No request body. |

### 2.4 Reusable document endpoints used by Step 5

Base path: `/api/v1/onboarding/{onboardingReference}/documents`  
Class: `src/main/java/com/rttmt/modules/document/controller/DocumentController.java`

| # | Method | Endpoint | Controller method | Step 5 relevance |
|---|---|---|---|---|
| 5 | `POST` | `/api/v1/onboarding/{onboardingReference}/documents` | `upload(...)` | Uploads `SIGNATORY_AADHAAR_FRONT`, `SIGNATORY_AADHAAR_BACK`, `SIGNATORY_PAN`, `SIGNATORY_ADDRESS_PROOF`. |
| 6 | `GET` | `/api/v1/onboarding/{onboardingReference}/documents` | `list(...)` | Lists uploaded document metadata. |
| 7 | `GET` | `/api/v1/onboarding/{onboardingReference}/documents/{documentId}` | `getMetadata(...)` | Reads one document's metadata. |
| 8 | `DELETE` | `/api/v1/onboarding/{onboardingReference}/documents/{documentId}` | `delete(...)` | Deletes a document and recalculates Step 5 progress. |
| 9 | `GET` | `/api/v1/onboarding/{onboardingReference}/documents/{documentId}/content` | `download(...)` | Backend-controlled private preview/download. No public URL. |

### 2.5 Step 9 endpoints exposing Step 5 state

Class: `src/main/java/com/rttmt/modules/onboarding/controller/OnboardingReviewController.java`

- `GET /api/v1/onboarding/{onboardingReference}/review` — `ReviewResponse` includes `sections.signatoryKyc` and `stepProgress`.
- `POST /api/v1/onboarding/{onboardingReference}/submit` — `SubmitRequest`. Revalidates Step 5 consistency and required documents.

### 2.6 Critical rule distinction

In `src/main/java/com/rttmt/modules/onboarding/signatory/service/SignatoryKycService.java`:

- `isStep5Complete(s, fourDocs)` returns `fourDocs && baseComplete(s)`.
- `isKycComplete(s, fourDocs)` returns `fourDocs && baseComplete(s) && panVerificationStatus == VerificationState.VERIFIED`.
- `baseComplete(s)` requires non-blank identity/contact fields, non-null encrypted PAN, and PAN status not `FAILED`.

Therefore:

- Step 5 **progress** can be `COMPLETED` while aggregate `kycStatus` remains `PENDING` if PAN is `SIMULATED`, `UNAVAILABLE`, or `PENDING` rather than `VERIFIED`.
- Aadhaar status is not part of either completion predicate. **[Static-confirmed]**

---

## Part 3 — HTTP Contracts, DTOs, and Concrete Examples

### 3.1 Common response envelope

Class: `src/main/java/com/rttmt/shared/response/ApiResponse.java`

Fields:

- `boolean success`
- `String message`
- `T data`
- `ApiError error`
- `Instant timestamp`
- `String traceId`

`ApiResponse.success(data)` uses message `"Operation completed successfully"`.

### 3.2 `SignatoryRequest` — exact fields

Path: `src/main/java/com/rttmt/modules/onboarding/signatory/dto/request/SignatoryRequest.java`  
Type: Java `record SignatoryRequest`

| Field | Type | Validation / handling |
|---|---|---|
| `directorId` | `Long` | Optional. If present, must belong to the same onboarding. |
| `fullName` | `String` | `@Size(max = 255)`. Required by service when no director is selected. |
| `designation` | `String` | `@NotBlank`, `@Size(max = 150)`. |
| `email` | `String` | `@NotBlank`, `@Email`, `@Size(max = 254)`. |
| `mobileNumber` | `String` | `@NotBlank`, `@Size(max = 20)`. Normalized server-side. |
| `personalPan` | `String` | `@NotBlank`, `@Pattern("[A-Za-z]{5}[0-9]{4}[A-Za-z]")`, `@Size(max = 11)`. |
| `aadhaarNumber` | `String` | Optional; `@Pattern("[0-9]{12}")`. Format-validated, masked, never stored full. |

No client-supplied `reqId`, verification flag, provider result, or verified timestamp is trusted. **[Static-confirmed]**

### 3.3 Example: `PUT .../signatory`

Request body — synthetic values only:

```json
{
  "directorId": 101,
  "fullName": "Example Signatory",
  "designation": "Authorized Signatory",
  "email": "signatory@example.com",
  "mobileNumber": "910000000000",
  "personalPan": "AAAAA0000A",
  "aadhaarNumber": "000000000000"
}
```

Response — shape from `SignatoryResponse`:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "demo-reference",
    "directorId": 101,
    "dinNumber": "DIN00001",
    "fullName": "Stored Director Name",
    "designation": "Authorized Signatory",
    "email": "signatory@example.com",
    "mobileNumber": "919100000000",
    "panMasked": "XXXXXXXXX",
    "panVerificationStatus": "VERIFIED",
    "panVerifiedName": "STORED DIRECTOR NAME",
    "nameDiscrepancy": false,
    "panVerifiedAt": "2026-12-18T10:15:30Z",
    "aadhaarMasked": "XXXX-XXXX-0000",
    "aadhaarVerificationStatus": "UNAVAILABLE",
    "kycStatus": "PENDING"
  },
  "timestamp": "2026-12-18T10:15:31Z",
  "traceId": "demo-trace-id"
}
```

Notes:

- `panMasked` is the constant `"XXXXXXXXX"` produced by `SignatoryKycService.maskedPan()`.
- `dinNumber` and `directorId` are derived from the linked `MerchantOnboardingDirector`.
- `aadhaarVerificationStatus` is set to `UNAVAILABLE` by `saveSignatory`; DigiLocker must be started separately. **[Static-confirmed]**

### 3.4 `SignatoryResponse` — exact fields

Path: `src/main/java/com/rttmt/modules/onboarding/signatory/dto/response/SignatoryResponse.java`

`String onboardingReference`, `Long directorId`, `String dinNumber`, `String fullName`, `String designation`, `String email`, `String mobileNumber`, `String panMasked`, `VerificationState panVerificationStatus`, `String panVerifiedName`, `boolean nameDiscrepancy`, `Instant panVerifiedAt`, `String aadhaarMasked`, `VerificationState aadhaarVerificationStatus`, `VerificationState kycStatus`.

Mapper: `SignatoryResponse.from(String onboardingReference, MerchantOnboardingSignatory s, String panMasked)`.

### 3.5 DigiLocker start/check DTOs and examples

#### `DigiLockerStartResponse`

Path: `src/main/java/com/rttmt/modules/onboarding/signatory/dto/response/DigiLockerStartResponse.java`

Fields: `String onboardingReference`, `VerificationState aadhaarVerificationStatus`, `String digilockerUrl`, `String verificationStatusMessage`, `boolean checkAgain`.

Example:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "demo-reference",
    "aadhaarVerificationStatus": "PENDING",
    "digilockerUrl": "https://example.invalid/digilocker/authorize",
    "verificationStatusMessage": "Open DigiLocker authorization URL; then check verification status.",
    "checkAgain": true
  },
  "timestamp": "2026-12-18T10:20:00Z",
  "traceId": "demo-trace-id"
}
```

The URL is temporary and returned only when the provider supplies it; the raw URL is not persisted. It is AES-GCM encrypted only for short-lived recovery. **[Static-confirmed]**

#### `DigiLockerCheckResponse`

Path: `src/main/java/com/rttmt/modules/onboarding/signatory/dto/response/DigiLockerCheckResponse.java`

Fields: `String onboardingReference`, `VerificationState aadhaarVerificationStatus`, `Boolean nameMatch`, `String aadhaarMasked`, `Instant aadhaarVerifiedAt`, `boolean checkAgain`, `String verificationStatusMessage`.

Example:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "demo-reference",
    "aadhaarVerificationStatus": "VERIFIED",
    "nameMatch": true,
    "aadhaarMasked": "XXXX-XXXX-0000",
    "aadhaarVerifiedAt": "2026-12-18T10:22:10Z",
    "checkAgain": false,
    "verificationStatusMessage": "Aadhaar provider verification + name match complete; independent XML signature check not claimed."
  },
  "timestamp": "2026-12-18T10:22:11Z",
  "traceId": "demo-trace-id"
}
```

`nameMatch` is `true` only for `VERIFIED`, `false` only for `NAME_MISMATCH`, and `null` otherwise. **[Static-confirmed]**

### 3.6 Document upload contract and example

Controller: `src/main/java/com/rttmt/modules/document/controller/DocumentController.java`

`POST /api/v1/onboarding/{onboardingReference}/documents` parameters:

- `@RequestParam("documentType") String documentType`
- `@RequestParam(value = "signatoryId", required = false) String signatoryId`
- `@RequestParam("file") MultipartFile file`

For Step 5, `documentType` must resolve to one of:

- `SIGNATORY_AADHAAR_FRONT`
- `SIGNATORY_AADHAAR_BACK`
- `SIGNATORY_PAN`
- `SIGNATORY_ADDRESS_PROOF`

`signatoryId` is effectively required for these types, even though the controller marks it `required = false`; `DocumentService.resolveSignatory(...)` rejects a missing/foreign id. **[Static-confirmed]**

Example multipart request fields:

```text
documentType=SIGNATORY_PAN
signatoryId=501
file=<PDF/PNG/JPG/JPEG/WEBP bytes, <= 5 MB>
```

Response DTO: `src/main/java/com/rttmt/modules/document/dto/DocumentResponse.java`

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "id": 901,
    "onboardingId": 301,
    "signatoryId": 501,
    "documentType": "SIGNATORY_PAN",
    "documentCategory": "KYC",
    "originalFilename": "pan-proof.pdf",
    "contentType": "application/pdf",
    "fileSize": 20480,
    "uploadStatus": "UPLOADED",
    "verificationStatus": "UNAVAILABLE",
    "uploadedAt": "2026-12-18T10:25:00Z"
  },
  "timestamp": "2026-12-18T10:25:01Z",
  "traceId": "demo-trace-id"
}
```

`DocumentResponse` never includes `storageKey`, storage path, signed URL, or file bytes. `contentType` is backend-detected MIME, not the browser-supplied `Content-Type`. **[Static-confirmed]**

### 3.7 Notable error codes observed

| Code | Source | HTTP |
|---|---|---|
| `ONBOARDING_NOT_EDITABLE` | `OnboardingSteps.ONBOARDING_NOT_EDITABLE`; signatory/document services | 409 |
| `INVALID_DIRECTOR` | `SignatoryKycService.INVALID_DIRECTOR` | 400 |
| `INVALID_PAN` | `PanGstinValidator.INVALID_PAN` | 400 |
| `INVALID_SIGNATORY_NAME` | `SignatoryKycService` | 400 |
| `INVALID_AADHAAR` | `SignatoryKycService` | 400 |
| `SIGNATORY_NOT_FOUND` | `SignatoryKycService`, `DigiLockerKycService` | 400 / resource exception path |
| `UNAUTHENTICATED` | `DigiLockerKycService` | 401 |
| `ONBOARDING_OWNERSHIP_MISMATCH` | `DigiLockerKycService` | 403 |
| `DIGILOCKER_OPERATION_FAILED` | `DigiLockerKycService` | 503 |
| `SIGNATORY_REQUIRED`, `INVALID_SIGNATORY`, `SIGNATORY_NOT_IN_ONBOARDING` | `DocumentService` | 400 |
| `INVALID_DOCUMENT_TYPE`, `DOCUMENT_NOT_ALLOWED_FOR_ENTITY` | `DocumentService` | 400 |
| `INVALID_DOCUMENT` | `DocumentValidator` | 400 / 500 |
| `FILE_TOO_LARGE` | `GlobalExceptionHandler` | 413 |
| `DOCUMENT_DELETE_FAILED` | `DocumentService` | 503 |

---

## Part 4 — Signatory Save/Get Flow

Class: `src/main/java/com/rttmt/modules/onboarding/signatory/service/SignatoryKycService.java`

Methods audited:

- `saveSignatory(String onboardingReference, SignatoryRequest request)` — `@Transactional`
- `getSignatory(String onboardingReference)` — `@Transactional(readOnly = true)`
- `refreshKycAndProgress(MerchantOnboarding app, MerchantOnboardingSignatory s)` — `@Transactional`
- `reevaluate(String onboardingReference)` — `@Transactional`
- Internals: `hasAllFourDocuments`, `isKycComplete`, `isStep5Complete`, `baseComplete`, `findEditable`, `nameMatch`, `maskedPan`.

Dependencies injected: `MerchantOnboardingRepository`, `MerchantOnboardingDirectorRepository`, `MerchantOnboardingSignatoryRepository`, `MerchantOnboardingStepProgressRepository`, `MerchantOnboardingDocumentRepository`, `PanEncryptionService`, `PanVerificationProvider`.

### 4.1 `saveSignatory` sequence

1. `findEditable(onboardingReference)` loads the application using `MerchantOnboardingRepository.findByOnboardingReferenceForUpdate(...)`, a `@Lock(PESSIMISTIC_WRITE)` query. Non-editable applications raise `ONBOARDING_NOT_EDITABLE` / 409.
2. If `directorId` is present, `MerchantOnboardingDirectorRepository.findById(...)` is filtered to ensure the director belongs to the same onboarding; otherwise `INVALID_DIRECTOR` / 400.
3. Personal PAN is validated with `PanGstinValidator.isValidPan(...)`, then normalized with `trim().toUpperCase(Locale.ROOT)`.
4. Full legal name resolution: stored director name takes precedence when a director is selected; otherwise `request.fullName()` is used. Empty final name raises `INVALID_SIGNATORY_NAME` / 400.
5. `panVerificationProvider.verifyPan(pan, fullName)` is invoked.
6. Optional Aadhaar input is validated with `AadhaarMasking.isValidFormat(...)` and masked with `AadhaarMasking.mask(...)`. Full Aadhaar is not persisted.
7. The signatory is upserted via `MerchantOnboardingSignatoryRepository.findByOnboarding_Id(app.getId())`. One signatory per onboarding is enforced by `uk_signatory_onboarding`.
8. Identity/contact fields are stored: director link, full name, designation, lowercased email, and normalized mobile via `MobileNumberNormalizer.normalize(...)`.
9. Every prior PAN verification field is cleared on each save: encrypted PAN is replaced; `panVerifiedName`, `nameDiscrepancy`, provider IDs, `panVerifiedAt`, `panProviderType`, and aggregate `verifiedAt` are reset.
10. The provider status is converted using `VerificationState.valueOf(panResult.status().name())`; null status becomes `FAILED`.
11. For provider-successful states, a non-blank provider holder name is required; the service then performs its own strict `nameMatch(...)`. A match becomes `VERIFIED`; mismatch becomes `NAME_MISMATCH`; missing holder name becomes `FAILED`.
12. `nameDiscrepancy` is recomputed from the final `VerificationState`; `PanVerificationResult.nameDiscrepancy()` and `message` are not copied.
13. Aadhaar save-state is always `UNAVAILABLE`, `aadhaarReference` is set to `null`, and only the masked Aadhaar value is retained.
14. `signatoryRepository.save(s)` then `refreshKycAndProgress(app, s)` run before the response is returned. **[Static-confirmed]**

### 4.2 Repeat-save behavior

A repeated `PUT` re-invokes the PAN provider and clears prior PAN metadata even if the PAN is unchanged. A provider outage can therefore downgrade a previously verified signatory to `UNAVAILABLE` on resubmission. **[Static-confirmed]**

### 4.3 `getSignatory`

`getSignatory` uses a non-locking `findByOnboardingReference(...)` lookup and returns `SignatoryResponse.from(...)`. Missing onboarding or signatory produces `ResourceNotFoundException`. **[Static-confirmed]**

### 4.4 Injection observation

`MerchantOnboardingStepProgressRepository progressRepository` is injected into `SignatoryKycService` but is not used by any audited method. Progress is persisted through `onboardingRepository.save(app)` and the `MerchantOnboarding.stepProgress` cascade. **[Static-confirmed]**

---

## Part 5 — Personal PAN Verification

### 5.1 Provider contract

Paths:

- `src/main/java/com/rttmt/integration/providers/kyc/PanVerificationProvider.java`
- `src/main/java/com/rttmt/integration/providers/kyc/PanVerificationResult.java`
- `src/main/java/com/rttmt/integration/providers/kyc/PanVerificationStatus.java`
- `src/main/java/com/rttmt/integration/providers/kyc/BharatInformaticsPanVerificationProvider.java`
- `src/main/java/com/rttmt/integration/providers/kyc/BharatInformaticsConfiguration.java`
- `src/main/java/com/rttmt/integration/providers/kyc/BharatInformaticsProperties.java`
- `src/main/java/com/rttmt/integration/providers/kyc/UnavailablePanVerificationProvider.java`

Interface method: `PanVerificationResult verifyPan(String pan, String name)`.

`PanVerificationResult` fields: `PanVerificationStatus status`, `String panVerifiedName`, `boolean nameDiscrepancy`, `String message`, `String providerRequestId`, `String providerResponseId`, `Instant verifiedAt`, `String panType`.

`PanVerificationStatus` values: `NOT_STARTED`, `PENDING`, `VERIFIED`, `NAME_MISMATCH`, `FAILED`, `SIMULATED`, `UNAVAILABLE`.

The provider contract requires implementations to return a non-null result and translate expected provider failures internally. **[Static-confirmed]**

### 5.2 Configured implementation

`BharatInformaticsConfiguration.panVerificationProvider(BharatInformaticsProperties, ObjectMapper)` registers exactly one `PanVerificationProvider` bean: `BharatInformaticsPanVerificationProvider`. `UnavailablePanVerificationProvider` exists but is not registered by this configuration. **[Static-confirmed]**

Provider behavior in `BharatInformaticsPanVerificationProvider.verifyPan(...)`:

- Validates PAN and holder name locally.
- Returns `UNAVAILABLE` when `customer-id` or `private-api-key` is blank.
- Sends `POST {baseUrl}{panDetailsPath}` with JSON body containing exactly `request_id` (fresh UUID) and `pan`. The holder name is **not** sent to the provider.
- Sends headers `Content-Type`, `Accept`, `customer-id`, `private-api-key`. Values are server-side only.
- Requires provider `status=success`, integer `code=200`, an object `data`, returned PAN equal to submitted PAN, and non-blank `data.fullname`.
- Performs strict local name matching: trim, collapse whitespace, lowercase `Locale.ROOT`; no fuzzy matching.
- Maps HTTP 429/5xx and transport failures to `UNAVAILABLE`; other provider rejections/malformed responses to `FAILED`.
- Does not log raw PAN, raw provider body, or credentials. **[Static-confirmed]**

`BharatInformaticsPanVerificationProvider.validateAndMap(...)` reads `meta.request_id`, `meta.response_id`, `meta.completed_at`, `data.fullname`, and `data.pan_type`. Those values are mapped into `PanVerificationResult` and then into the signatory entity. **[Static-confirmed]**

### 5.3 Configuration property names

Declarations in `src/main/resources/application.properties` and binding class `BharatInformaticsProperties`:

- `rttmt.bharat-informatics.base-url`
- `rttmt.bharat-informatics.pan-details-path`
- `rttmt.bharat-informatics.customer-id`
- `rttmt.bharat-informatics.private-api-key`
- `rttmt.bharat-informatics.connect-timeout`
- `rttmt.bharat-informatics.read-timeout`

Credential-like literal values are present in the checked-in properties file. Values are intentionally not reproduced here. **[Observed — values redacted]**

`BharatInformaticsProperties.toString()` masks `customerId` and `privateApiKey`. **[Static-confirmed]**

### 5.4 Persistence and migration references

Entity fields in `MerchantOnboardingSignatory`: `panNumberEncrypted`, `panVerificationStatus`, `panVerifiedName`, `nameDiscrepancy`, `panProviderRequestId`, `panProviderResponseId`, `panVerifiedAt`, `panProviderType`.

Migration references:

- `src/main/resources/db/migration/V8__create_step5_signatory_and_documents.sql` — creates `pan_number_encrypted VARBINARY(512)`, `pan_verification_status`, `pan_verified_name`, `name_discrepancy`.
- `src/main/resources/db/migration/V18__add_signatory_pan_verification.sql` — adds `pan_provider_request_id`, `pan_provider_response_id`, `pan_verified_at`, `pan_provider_type`.

PAN encryption uses `PanEncryptionService` with `rttmt.security.encryption-key`. Value is intentionally not reproduced. **[Static-confirmed]**

### 5.5 Company PAN separation

Personal PAN is distinct from company PAN:

- Step 5 uses `SignatoryRequest.personalPan` and `MerchantOnboardingSignatory.panNumberEncrypted`.
- Company PAN handling belongs to `src/main/java/com/rttmt/modules/onboarding/service/companydetails/CompanyDetailsService.java` and `MerchantOnboardingDetails.companyPanEncrypted` from `V6__create_merchant_onboarding_step3_company_details.sql`.
- `DocumentType.SIGNATORY_PAN` is distinct from `DocumentType.COMPANY_PAN`. **[Static-confirmed]**

#### Supporting PAN security components

- `src/main/java/com/rttmt/modules/onboarding/service/security/PanEncryptionService.java` uses AES-256-GCM (`AES/GCM/NoPadding`), a 12-byte IV, a 128-bit tag, and a 32-byte key from `rttmt.security.encryption-key`; startup fails when the key is missing or invalid. Stored bytes are `IV || ciphertext + tag`.
- `src/main/java/com/rttmt/modules/onboarding/service/validation/PanMasking.java` defines `MASKED = "XXXXXXXXX"`.
- `src/main/java/com/rttmt/modules/onboarding/service/security/PanFingerprintService.java` implements a deterministic HMAC-SHA-256 fingerprint using `rttmt.security.pan-fingerprint-key` or a fallback to `rttmt.security.encryption-key`. No usage was observed in the Step 5 save path. **[Static-confirmed]**

The Bharat PAN provider call is synchronous/blocking through `RestClient`; no automatic retry is coded. **[Static-confirmed]**

### 5.6 Status

**Personal PAN verification: Implemented.** Static evidence is complete for code wiring, field persistence, status mapping, and local masking/encryption. The live provider response contract remains **[Runtime-unconfirmed]** because no third-party call was made.

---

## Part 6 — Aadhaar Verification via DigiLocker

### 6.1 Components

Paths:

- `src/main/java/com/rttmt/modules/onboarding/signatory/service/DigiLockerKycService.java`
- `src/main/java/com/rttmt/modules/onboarding/signatory/validation/AadhaarMasking.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerVerificationProvider.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerInitiateRequest.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerInitiateResponse.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerFetchRequest.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerFetchResponse.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerStatus.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerConfiguration.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerProperties.java`
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/BharatInformaticsDigiLockerProvider.java`

Public methods: `start(String onboardingReference, Authentication authentication)` and `check(String onboardingReference, Authentication authentication)`.

### 6.2 Start flow

`DigiLockerKycService.start(...)` uses three manual transaction phases via `TransactionTemplate`:

1. `reserveStart(...)` — pessimistic application-row lock, editable check, service-level authentication/ownership check, signatory existence check, and persisted `INITIATING` reservation with a backend UUID `aadhaarOperationId`.
2. External `DigiLockerVerificationProvider.initiate(DigiLockerInitiateRequest.fresh())` — executed **outside** any DB transaction or row lock.
3. `finalizeStart(...)` — re-locks/rechecks, requires the matching reservation token, stores provider IDs/result URL state, clears the operation, saves, and calls `SignatoryKycService.refreshKycAndProgress(...)`.

Start-state handling:

- Already `VERIFIED`: returns stored success without a provider call.
- Fresh `INITIATING` or `CHECKING`: returns pending; no duplicate provider call.
- Stale reservation: clears operation/verification and returns `UNAVAILABLE` with explicit retry required.
- `PENDING` with stored result id and unexpired encrypted URL: returns recovered URL when decryptable.
- Terminal/failed/not-started states: explicit start starts one new attempt. No automatic retry. **[Static-confirmed]**

Provider result mapping in `finalizeStart(...)`:

- `PROVIDER_SUCCESS`: requires non-null `resultId` and safe `digilockerUrl`; stores encrypted URL with local expiry; status remains `PENDING` because merchant authorization and fetch are still required.
- `PENDING`: stores result id if present; status `PENDING`.
- `UNAVAILABLE`: status `UNAVAILABLE`.
- Otherwise/Failed: status `FAILED`. **[Static-confirmed]**

### 6.3 Check flow

`DigiLockerKycService.check(...)` uses the same reserve/external/finalize pattern:

1. `reserveCheck(...)` returns stored outcomes for `VERIFIED`, `NAME_MISMATCH`, `NOT_STARTED`, active `INITIATING`, or active `CHECKING`; otherwise persists a `CHECKING` reservation.
2. External `DigiLockerVerificationProvider.fetch(DigiLockerFetchRequest.fresh(plan.resultId()))` runs outside a DB transaction/lock. The `resultId` comes only from stored provider output, never from the client.
3. `finalizeCheck(...)` requires the matching operation token and validates result-id consistency: persisted id equals requested id; provider-returned id is null or equal; success requires a non-null returned id.

Fetch result mapping:

- `PENDING`: retains `PENDING`, clears masked/verified values, keeps provider IDs/result id.
- `PROVIDER_SUCCESS`: clears authorization URL recovery, performs strict `nameMatch(s.getFullName(), result.name())`, sets `VERIFIED` or `NAME_MISMATCH`, stores only masked Aadhaar via `safeMaskedAadhaar(...)`, and sets `aadhaarVerifiedAt`.
- `UNAVAILABLE`: sets `UNAVAILABLE`, clears masked/verified data.
- `FAILED` or result-id mismatch: sets `FAILED`, clears masked/verified data, retains the original `aadhaarResultId`. **[Static-confirmed]**

### 6.4 Data minimization

`DigiLockerFetchResponse` contains `status`, `resultId`, `uniqueId`, `maskedAdharNumber`, `name`, provider request/response IDs, `completedAt`, and `safeMessage`.

`DigiLockerKycService.finalizeCheck(...)` explicitly does **not** persist provider `name`, `uniqueId`, `gender`, `dob`, `careOf`, `address`, `image`, `xmlResponse`, or `digilockerFiles`. `safeMaskedAadhaar(...)` rejects unknown strings and masks accidental full 12-digit values. **[Static-confirmed]**

The response message for success states: `"Aadhaar provider verification + name match complete; independent XML signature check not claimed."` Therefore no independent UIDAI/XML signature verification is claimed. **[Design limitation]**

### 6.5 Provider HTTP contract

`BharatInformaticsDigiLockerProvider`:

- Initiate: `POST {baseUrl}{initiatePath}` with body `{ request_id }`.
- Fetch: `POST {baseUrl}{fetchPath}` with body `{ request_id, result_id }`.
- Headers include `customer-id` and `private-api-key`.
- Initiate success requires `status=success`, `code=200`, `data.result_id`, and a safe http/https `data.digilocker_url`.
- Fetch success requires `status=success`, `code=200`, result-id consistency, and non-blank `data.name`.
- HTTP 202/pending and 429/5xx/transport outcomes are mapped conservatively.
- No retry; no sensitive logging. **[Static-confirmed]**

### 6.6 Configuration property names

From `DigiLockerProperties` (`@ConfigurationProperties(prefix = "rttmt.bharat-informatics.digilocker")`) and `application.properties`:

- `rttmt.bharat-informatics.digilocker.base-url`
- `rttmt.bharat-informatics.digilocker.initiate-path`
- `rttmt.bharat-informatics.digilocker.fetch-path`
- `rttmt.bharat-informatics.digilocker.customer-id`
- `rttmt.bharat-informatics.digilocker.private-api-key`
- `rttmt.bharat-informatics.digilocker.connect-timeout`
- `rttmt.bharat-informatics.digilocker.read-timeout`
- `rttmt.bharat-informatics.digilocker.url-recovery-ttl`
- `rttmt.bharat-informatics.digilocker.operation-reservation-ttl`

Credential-like literal values are present in the checked-in properties file. Values are intentionally not reproduced. **[Observed — values redacted]**

`DigiLockerProperties.toString()` masks `customerId` and `privateApiKey`. **[Static-confirmed]**

### 6.7 Migration references

- `src/main/resources/db/migration/V19__add_signatory_digilocker_verification.sql` — `aadhaar_result_id`, `aadhaar_provider_request_id`, `aadhaar_provider_response_id`, `aadhaar_verified_at`.
- `src/main/resources/db/migration/V20__add_digilocker_authorization_url_recovery.sql` — `aadhaar_digilocker_url_encrypted VARBINARY(2048)`, `aadhaar_digilocker_url_expires_at`.
- `src/main/resources/db/migration/V21__add_digilocker_operation_reservation.sql` — `aadhaar_operation_state` default `IDLE`, `aadhaar_operation_id`, `aadhaar_operation_started_at`.

### 6.8 Status

**Aadhaar/DigiLocker: Implemented but partial capability.** Provider-based holder verification, masking, correlation IDs, reservation/concurrency handling, and recovery are implemented. Independent UIDAI/XML signature verification and persistence of Aadhaar document data are not implemented and are explicitly not claimed. Live provider behavior remains **[Runtime-unconfirmed]**.

---

## Part 7 — PAN/Aadhaar and Step 5 Document Uploads

### 7.1 Components

Paths:

- `src/main/java/com/rttmt/modules/document/controller/DocumentController.java`
- `src/main/java/com/rttmt/modules/document/service/DocumentService.java`
- `src/main/java/com/rttmt/modules/document/dto/DocumentResponse.java`
- `src/main/java/com/rttmt/modules/document/entity/MerchantOnboardingDocument.java`
- `src/main/java/com/rttmt/modules/document/repository/MerchantOnboardingDocumentRepository.java`
- `src/main/java/com/rttmt/modules/document/enums/DocumentType.java`
- `src/main/java/com/rttmt/modules/document/validation/DocumentValidator.java`
- `src/main/java/com/rttmt/modules/document/validation/SignatoryDocumentPolicy.java`
- `src/main/java/com/rttmt/modules/document/storage/FileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/LocalFileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/ImageKitFileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/ImageKitProperties.java`
- `src/main/java/com/rttmt/modules/document/storage/ImageKitConfiguration.java`

### 7.2 Upload behavior

`DocumentService.upload(String onboardingReference, String documentType, String signatoryId, MultipartFile file)` is `@Transactional` and:

1. Loads the onboarding with `findByOnboardingReference(...)` and requires `app.isEditable()`.
2. Resolves `DocumentType.from(documentType)`.
3. For Step 5 types, `resolveSignatory(...)` requires a valid signatory belonging to the same onboarding:
   - Missing id → `SIGNATORY_REQUIRED`.
   - Non-numeric id → `INVALID_SIGNATORY`.
   - Foreign/unknown signatory → `SIGNATORY_NOT_IN_ONBOARDING`.
4. Calls `DocumentValidator.validate(file, content)`:
   - Max size `5 MB` (`DocumentValidator.MAX_SIZE_BYTES`).
   - Allowed extensions: `pdf`, `png`, `jpg`, `jpeg`, `webp`.
   - Allowed MIME: `application/pdf`, `image/png`, `image/jpeg`, `image/webp`.
   - Rejects empty files, path traversal (`..`, `/`, `\`), and magic-byte/extension mismatches.
5. Uses `LocalFileStorageServiceKey.generate(...)` for the storage key and stores bytes via the active provider.
6. Replaces any existing document for `(onboarding, documentType)`: old rows are deleted only after the new file is stored; `afterCompletion` cleanup deletes old assets on commit and the new asset on rollback.
7. Persists metadata: `documentCategory = KYC`, backend-detected MIME, file size, `uploadStatus = UPLOADED`, `verificationStatus = UNAVAILABLE`, `uploadedAt = now`.
8. Calls `SignatoryKycService.reevaluate(onboardingReference)` inside the transaction. **[Static-confirmed]**

### 7.3 Required Step 5 document policy

`DocumentType.SIGNATORY_KYC_TYPES`:

- `SIGNATORY_AADHAAR_FRONT`
- `SIGNATORY_AADHAAR_BACK`
- `SIGNATORY_PAN`
- `SIGNATORY_ADDRESS_PROOF`

`SignatoryDocumentPolicy.hasAllRequiredSignatoryDocuments(Collection<MerchantOnboardingDocument> docs, Long signatoryId)` returns true only when all four types are present with `uploadStatus == UPLOADED` and `doc.signatory.id == signatoryId`.

Document `verificationStatus` is not considered by this policy. **[Static-confirmed]**

### 7.4 Delete/list/download

- `delete(...)` requires an editable onboarding, same-onboarding document association, and same-onboarding signatory association for Step 5 docs. It deletes storage first, then the DB row, then calls `SignatoryKycService.reevaluate(...)`.
- `list(...)`, `getMetadata(...)`, and `download(...)` are read-only and scoped by `findByOnboarding_Id` / `findByIdAndOnboarding_Id`.
- `download(...)` streams backend-controlled bytes; no storage key or public URL is returned. **[Static-confirmed]**

### 7.5 Storage configuration property names

- `rttmt.storage.provider` — active provider; service default is `imagekit`.
- `rttmt.document.storage.root` — local private root.
- `rttmt.imagekit.public-key`
- `rttmt.imagekit.private-key`
- `rttmt.imagekit.url-endpoint`
- `rttmt.imagekit.folder`
- `rttmt.imagekit.signed-url-expiry-seconds`
- `spring.servlet.multipart.max-file-size`
- `spring.servlet.multipart.max-request-size`

Credential-like ImageKit literals are present in `application.properties`. Values are intentionally not reproduced. **[Observed — values redacted]**

#### Storage implementation details

- Upload uses the active provider selected by `rttmt.storage.provider`; read/delete use `DocumentService.storageFor(doc)` with the persisted `storage_provider`, treating null/blank as `local` for legacy compatibility.
- `src/main/java/com/rttmt/modules/document/storage/ImageKitFileStorageService.java` uploads private files (`isPrivateFile(true)`, `useUniqueFileName(false)`) and exposes no public URL. Downloads generate a signed URL from ImageKit file metadata (`filePath`, with no `fileId` fallback) and retrieve bytes through `java.net.http.HttpClient` with a 5-second connect timeout and 15-second request timeout. Failures map to `DOCUMENT_STORAGE_UNAVAILABLE`.
- `src/main/java/com/rttmt/modules/document/storage/LocalFileStorageService.java` writes under the private configured root with path-traversal protection and an atomic file move. **[Static-confirmed]**

### 7.6 Migration references

- `src/main/resources/db/migration/V8__create_step5_signatory_and_documents.sql` — creates `merchant_onboarding_documents`.
- `src/main/resources/db/migration/V17__add_document_storage_provider.sql` — adds `storage_provider VARCHAR(50) NULL`.

### 7.7 Status

**PAN/Aadhaar document upload: Implemented for upload/completeness; partial for verification.** The backend enforces type, size, MIME/magic bytes, private storage, signatory linkage, and replacement safety. It does not perform OCR, PAN/Aadhaar extraction, document authenticity checks, or provider-backed document verification. Uploaded documents persist `verificationStatus = UNAVAILABLE` and count toward Step 5 only by `UPLOADED` status. **[Design limitation]**

---

## Part 8 — Entities, Repositories, Enums, and Schema

### 8.1 Step 5 entities

#### `MerchantOnboardingSignatory`

Path: `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingSignatory.java`  
Table: `merchant_onboarding_signatories`  
Constraint: `uk_signatory_onboarding` on `onboarding_id`.

Fields audited: `id`, `onboarding`, `director`, `fullName`, `designation`, `email`, `mobileNumber`, `panNumberEncrypted`, `panVerificationStatus`, `panVerifiedName`, `nameDiscrepancy`, `panProviderRequestId`, `panProviderResponseId`, `panVerifiedAt`, `panProviderType`, `aadhaarResultId`, `aadhaarProviderRequestId`, `aadhaarProviderResponseId`, `aadhaarVerifiedAt`, `aadhaarDigilockerUrlEncrypted`, `aadhaarDigilockerUrlExpiresAt`, `aadhaarOperationState`, `aadhaarOperationId`, `aadhaarOperationStartedAt`, `aadhaarReference`, `aadhaarMasked`, `aadhaarVerificationStatus`, `kycStatus`, `verifiedAt`.

`aadhaarReference` exists in the entity and schema but is only ever set to `null` in audited main-source paths. **[Static-confirmed]**

All listed entities extend `src/main/java/com/rttmt/shared/audit/AuditableEntity.java`, which provides `createdAt`, `updatedAt`, `createdBy`, `updatedBy`, and `@Version Long version`.

#### `MerchantOnboardingDocument`

Path: `src/main/java/com/rttmt/modules/document/entity/MerchantOnboardingDocument.java`  
Table: `merchant_onboarding_documents`.

Fields audited: `id`, `onboarding`, nullable `signatory`, `documentType`, `documentCategory`, `originalFilename`, `storageKey`, `storageProvider`, `mimeType`, `fileSize`, `uploadStatus`, `verificationStatus`, `uploadedAt`.

#### Director/DIN entities

Paths:

- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingDirector.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboarding.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingStepProgress.java`

`MerchantOnboardingDirector` fields include `dinNumber`, `fullName`, `designation`, `appointmentDate`, `directorStatus`, `source`, `retrievedAt`, `disqualified1642`, `dinDeactivated`.

DIN persistence is owned by `src/main/java/com/rttmt/modules/onboarding/service/companydetails/CompanyDetailsService.java` methods including `persistDirectors(...)` / reconciliation logic; Step 5 only validates and links an existing `directorId`. **[Static-confirmed]**

### 8.2 Repositories

| Repository | Path | Relevant methods |
|---|---|---|
| `MerchantOnboardingSignatoryRepository` | `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingSignatoryRepository.java` | `Optional<MerchantOnboardingSignatory> findByOnboarding_Id(Long onboardingId)` |
| `MerchantOnboardingRepository` | `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingRepository.java` | `findByOnboardingReference(String)`, `findByOnboardingReferenceForUpdate(String)` with `@Lock(PESSIMISTIC_WRITE)`, owner-scoped lookups. |
| `MerchantOnboardingDirectorRepository` | `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingDirectorRepository.java` | `findByOnboarding_Id(Long)`, `findByOnboarding_IdAndDinNumber(Long, String)`, `deleteByOnboarding_Id(Long)`. |
| `MerchantOnboardingStepProgressRepository` | `src/main/java/com/rttmt/modules/onboarding/repository/MerchantOnboardingStepProgressRepository.java` | `findByOnboarding_IdAndStepNumber(Long, int)`; injected but unused by `SignatoryKycService`. |
| `MerchantOnboardingDocumentRepository` | `src/main/java/com/rttmt/modules/document/repository/MerchantOnboardingDocumentRepository.java` | `findByOnboarding_Id(Long)`, `findByOnboarding_IdAndDocumentType(Long, String)`, `findByIdAndOnboarding_Id(Long, Long)`. |

### 8.3 Enums

Paths:

- `src/main/java/com/rttmt/modules/onboarding/enums/VerificationState.java` — `NOT_STARTED`, `PENDING`, `VERIFIED`, `NAME_MISMATCH`, `FAILED`, `SIMULATED`, `UNAVAILABLE`.
- `src/main/java/com/rttmt/modules/onboarding/enums/DigiLockerOperationState.java` — `IDLE`, `INITIATING`, `CHECKING`.
- `src/main/java/com/rttmt/modules/document/enums/DocumentType.java` — Step 5 types plus Step 6 KYB types; `SIGNATORY_KYC_TYPES`, `from(String)`, `isSignatoryKyc()`, `isKyb()`.
- `src/main/java/com/rttmt/modules/document/enums/DocumentUploadStatus.java` — `PENDING`, `UPLOADED`, `FAILED`.
- `src/main/java/com/rttmt/modules/document/enums/DocumentVerificationStatus.java` — `NOT_STARTED`, `PENDING`, `VERIFIED`, `FAILED`, `UNAVAILABLE`.
- `src/main/java/com/rttmt/integration/providers/kyc/PanVerificationStatus.java`.
- `src/main/java/com/rttmt/integration/providers/kyc/digilocker/DigiLockerStatus.java` — `PENDING`, `PROVIDER_SUCCESS`, `FAILED`, `UNAVAILABLE`.

### 8.4 Migration inventory

| Migration | Step 5 relevance |
|---|---|
| `src/main/resources/db/migration/V3__create_merchant_onboarding.sql` | Parent application table: `onboarding_reference`, email/mobile, status, `current_stage`, `current_step`, audit/version. |
| `src/main/resources/db/migration/V5__create_merchant_onboarding_step_progress.sql` | `merchant_onboarding_step_progress`; unique `(onboarding_id, step_number)`. |
| `src/main/resources/db/migration/V6__create_merchant_onboarding_step3_company_details.sql` | Creates `merchant_onboarding_directors` with `din_number`, `full_name`, etc. |
| `src/main/resources/db/migration/V8__create_step5_signatory_and_documents.sql` | Core Step 5 tables: signatory and reusable documents. |
| `src/main/resources/db/migration/V13__add_crimescan_cin_verification.sql` | Adds director raw fields `disqualified_164_2`, `din_deactivated`. |
| `src/main/resources/db/migration/V17__add_document_storage_provider.sql` | Adds `storage_provider` to documents. |
| `src/main/resources/db/migration/V18__add_signatory_pan_verification.sql` | Adds PAN provider metadata columns. |
| `src/main/resources/db/migration/V19__add_signatory_digilocker_verification.sql` | Adds DigiLocker correlation/verification columns. |
| `src/main/resources/db/migration/V20__add_digilocker_authorization_url_recovery.sql` | Adds encrypted URL recovery columns. |
| `src/main/resources/db/migration/V21__add_digilocker_operation_reservation.sql` | Adds operation reservation columns. |
| `src/main/resources/db/migration/V23__create_merchant_account.sql` | Merchant identity table backing JWT principal/ownership. |
| `src/main/resources/db/migration/V26__add_onboarding_merchant_ownership.sql` | Adds `merchant_id` and backfills by exact email+mobile pair. |
| `src/main/resources/db/migration/V27__correct_historical_signatory_kyc_status.sql` | Corrects historical aggregate `kyc_status`/`verified_at` to mirror `SignatoryKycService.isKycComplete`. |

Flyway settings observed in `application.properties`: `spring.flyway.enabled`, `spring.flyway.locations`, `spring.flyway.baseline-on-migrate`, `spring.flyway.baseline-version`, `spring.flyway.validate-on-migrate`. Hibernate validation: `spring.jpa.hibernate.ddl-auto=validate`. **[Static-confirmed]**

---

## Part 9 — Step 5 Completion, Progression, and Downstream Review

### 9.1 Step constants

Path: `src/main/java/com/rttmt/modules/onboarding/OnboardingSteps.java`

- `KYC_STEP = 5`
- `KYB_STEP = 6`
- `stageForStep(5) = 4`
- `stageForStep(6) = 4`
- `TOTAL_STEPS = 9`
- `ONBOARDING_NOT_EDITABLE = "ONBOARDING_NOT_EDITABLE"`

### 9.2 Progress update logic

`SignatoryKycService.refreshKycAndProgress(...)`:

- Finds or creates `MerchantOnboardingStepProgress` with `stepNumber = 5`.
- Sets `COMPLETED` and `completedAt = now` when `isStep5Complete(...)` is true; otherwise `IN_PROGRESS` with `completedAt = null`.
- When complete and `app.getCurrentStep() <= 5`, sets `currentStep = 6` and `currentStage = OnboardingSteps.stageForStep(6) = 4`.
- Does not modify Step 6 progress.
- Saves via `onboardingRepository.save(app)`; `stepProgress` cascades from `MerchantOnboarding`. **[Static-confirmed]**

### 9.3 Aggregate KYC status

`refreshKycAndProgress(...)` sets `kycStatus`:

- `VERIFIED` and `verifiedAt = now` when `isKycComplete(...)`.
- `PENDING` and `verifiedAt = null` otherwise.

A document deletion or PAN status change therefore invalidates a previously complete aggregate KYC. **[Static-confirmed]**

### 9.4 Review/submit behavior

Path: `src/main/java/com/rttmt/modules/onboarding/service/OnboardingReviewService.java`

Step 5 missing-item rule:

```text
!stepCompleted(progress, 5)
|| s == null
|| blank fullName/designation
|| s.panNumberEncrypted == null
|| !kycDocsPresent(docs, s.id)
|| s.kycStatus == VerificationState.FAILED
```

Message: `"Signatory KYC documents are incomplete"`.

`requireConsistentSignatory(...)` validates signatory presence/association and identity at submit. `buildSections(...)` exposes masked PAN/Aadhaar and Step 5 document metadata only. **[Static-confirmed]**

### 9.5 No dedicated Step 5 status endpoint

No controller endpoint matching `/step5/status`, `/step5`, or similar was found. Step 5 state is available through:

1. `GET .../signatory` → `SignatoryResponse`.
2. DigiLocker start/check responses.
3. Step 9 review `stepProgress` and `sections.signatoryKyc`.

**[Static-confirmed]**

---

## Part 10 — Security, Ownership, Privacy, and Error Handling

### 10.1 Authentication and authorization

Path: `src/main/java/com/rttmt/shared/security/SecurityConfig.java`

- Stateless JWT; CSRF disabled.
- `/api/v1/onboarding/**` requires `hasAuthority(OnboardingAuthorities.ONBOARDING_ACCESS)`.
- Public paths are limited to actuator health/info, `/api/v1/auth/onboarding/**`, `/api/v1/public/**`, `/error`, and OPTIONS.
- `OnboardingJwtAuthenticationFilter` validates `ONBOARDING_ACCESS` token type, merchant subject, active `MerchantAccount`, and token version.

All Step 5 and document endpoints are under `/api/v1/onboarding/**`. **[Static-confirmed]**

### 10.2 Merchant ownership

Paths:

- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipWebConfig.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipInterceptor.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipGuard.java`

The interceptor is registered for `/api/v1/onboarding/**` excluding application creation paths. It extracts `onboardingReference` and calls `OnboardingOwnershipGuard.requireOwnedApplication(...)` before controller/service/storage/provider execution.

The guard resolves the merchant ID only from `SecurityContextHolder` (`OnboardingPrincipal.merchantId()` or numeric authentication name). Unknown, legacy unowned, and cross-merchant references resolve to `404` to avoid existence probing. **[Static-confirmed]**

### 10.3 DigiLocker service-level checks

`DigiLockerKycService.verifyMerchantOwnership(...)` additionally requires an authenticated non-anonymous principal and matches `OnboardingPrincipal.email()`/`mobile()` (server-side values) or legacy authentication name against stored onboarding contacts. `requireSignatory(...)` also checks signatory-onboarding association. **[Static-confirmed]**

### 10.4 Sensitive-data handling

- PAN is stored only as AES-GCM bytes via `PanEncryptionService.encrypt(...)`; responses expose constant mask `"XXXXXXXXX"`.
- Aadhaar input is validated/masked; full Aadhaar is not persisted or returned.
- DigiLocker provider DOB/address/photo/XML/uniqueId are discarded by the normalized DTO and service.
- DigiLocker authorization URL is returned only transiently and stored encrypted for short-lived recovery.
- Provider credentials are sent server-side and masked in `toString()` implementations. **[Static-confirmed]**

### 10.5 Exception handling

Path: `src/main/java/com/rttmt/shared/exception/GlobalExceptionHandler.java`

- `BusinessException` → its status and error code.
- Validation failures → `VALIDATION_ERROR` / 400 with field errors.
- Malformed JSON is logged without body fragments.
- Upload size exceeded → `FILE_TOO_LARGE` / 413.
- Generic exceptions → safe 500 message.

`SENSITIVE_FIELDS` in the handler covers `foreignTaxIdNumber`, `fatcaCrsGiinOrTin`, `pepDetails`; it does not list `personalPan` or `aadhaarNumber`. However, the audited Step 5 request DTO has no `@NotBlank` on `aadhaarNumber` and PAN/Aadhaar validation messages are fixed strings, so no rejected PAN/Aadhaar value was observed in the Step 5 response path. **[Static-confirmed]**

---

## Part 11 — Findings, Gaps, and Final Status

### 11.1 Capability matrix

| Capability | Status | Evidence |
|---|---|---|
| Signatory save/read APIs | Implemented | `SignatoryKycController.saveSignatory`, `getSignatory`. |
| Editable/locked save | Implemented | `findByOnboardingReferenceForUpdate` + `isEditable()` check. |
| Director selection and DIN response | Implemented | `SignatoryKycService` director validation; `SignatoryResponse.dinNumber`; Step 3 director persistence. |
| Personal PAN format validation | Implemented | `PanGstinValidator.isValidPan`; `SignatoryRequest.@Pattern`. |
| Personal PAN live verification | Implemented | `PanVerificationProvider`, `BharatInformaticsPanVerificationProvider`, configured bean. |
| PAN encrypted at rest | Implemented | `panNumberEncrypted VARBINARY(512)`, `PanEncryptionService`. |
| PAN masked in API | Implemented | `SignatoryResponse.panMasked = "XXXXXXXXX"`. |
| Aadhaar input masking | Implemented | `AadhaarMasking.mask`; only `aadhaarMasked` persisted. |
| Aadhaar provider verification | Implemented, partial | DigiLocker start/check with name match and masked result. |
| Independent UIDAI/XML signature verification | Not implemented / not claimed | Success message explicitly says it is not claimed. |
| PAN/Aadhaar document upload | Implemented | `DocumentController.upload`; four `SIGNATORY_*` types. |
| Document authenticity/OCR verification | Not implemented | `verificationStatus = UNAVAILABLE`; completeness uses `UPLOADED` only. |
| Step 5 progress completion | Implemented | `refreshKycAndProgress`, `isStep5Complete`. |
| Aggregate KYC verification | Implemented | `isKycComplete` requires genuine PAN `VERIFIED`. |
| Dedicated Step 5 status endpoint | Not implemented | State via signatory GET, DigiLocker responses, Step 9 review. |

### 11.2 Confirmed observations and gaps

1. **[Static-confirmed]** Step 5 progress and aggregate KYC use different thresholds. Progress accepts any PAN status except `FAILED` when encrypted PAN and identity are present; aggregate KYC requires `VERIFIED`.
2. **[Static-confirmed]** Aadhaar status does not gate Step 5 progress or aggregate KYC.
3. **[Static-confirmed]** Uploaded document `verificationStatus` does not gate Step 5 progress; only `uploadStatus = UPLOADED` and correct signatory linkage matter.
4. **[Static-confirmed]** `saveSignatory` re-verifies PAN and clears all prior PAN metadata on every PUT, including identical resubmissions.
5. **[Static-confirmed]** `MerchantOnboardingStepProgressRepository` is injected into `SignatoryKycService` but unused.
6. **[Static-confirmed]** `aadhaarReference` exists in entity/schema but is never set to a non-null value in audited main-source paths.
7. **[Static-confirmed]** `PanVerificationResult.message` and `PanVerificationResult.nameDiscrepancy()` are not copied to persistence; discrepancy is recomputed from final `VerificationState`.
8. **[Static-confirmed]** `DigiLockerKycService` uses a legacy email/mobile principal bridge in addition to the global merchant-ID ownership interceptor.
9. **[Static-confirmed]** No dedicated Step 5 status/progress endpoint exists.
10. **[Static-confirmed]** `application.properties` declares `rttmt.bharat-informatics.digilocker.url-recovery-ttl`, but `DigiLockerProperties` exposes `authorizationUrlRecoveryTtl`; relaxed binding would require `authorization-url-recovery-ttl`. The configured value is therefore statically expected to be ignored and the Java default `Duration.ofMinutes(5)` used. Runtime binding was not exercised in this audit. **[Runtime-unconfirmed for actual deployed binding]**
11. **[Observed — values redacted]** Credential-like literals are present in `application.properties` for PAN, DigiLocker, ImageKit, and other integrations. Values are not reproduced here.
12. **[Design limitation]** No OCR, PAN/Aadhaar document data extraction, document authenticity check, or independent UIDAI/XML signature verification exists.
13. **[Static-confirmed]** `DocumentService` class comments describe ownership as not enforced, but current global `OnboardingOwnershipWebConfig`/`OnboardingOwnershipInterceptor` enforce ownership for `/api/v1/onboarding/**`. The comments appear stale relative to the current security wiring.

### 11.3 Relevant tests observed

Static test inventory only; no tests were executed during this audit:

- `src/test/java/com/rttmt/integration/providers/kyc/BharatInformaticsPanVerificationProviderTest.java`
- `src/test/java/com/rttmt/integration/providers/kyc/UnavailablePanVerificationProviderTest.java`
- `src/test/java/com/rttmt/modules/onboarding/PanEncryptionServiceTest.java`
- `src/test/java/com/rttmt/modules/onboarding/PanFingerprintServiceTest.java`
- `src/test/java/com/rttmt/modules/onboarding/SignatoryKycServiceTest.java`
- `src/test/java/com/rttmt/modules/onboarding/SignatoryKycPanVerificationTest.java`
- `src/test/java/com/rttmt/modules/onboarding/SignatoryKycDigiLockerTest.java`
- `src/test/java/com/rttmt/modules/onboarding/DigiLockerKycServiceConcurrencyTest.java`
- `src/test/java/com/rttmt/modules/onboarding/OnboardingReviewServiceTest.java`
- `src/test/java/com/rttmt/modules/onboarding/HistoricalKycCorrectionMigrationTest.java`
- `src/test/java/com/rttmt/modules/document/DocumentServiceSignatoryAndDeleteTest.java`
- `src/test/java/com/rttmt/modules/document/DocumentValidatorTest.java`
- `src/test/java/com/rttmt/modules/document/DocumentReplacementTransactionTest.java`
- `src/test/java/com/rttmt/modules/document/DocumentMultipartConfigTest.java`
- `src/test/java/com/rttmt/modules/document/DocumentTypeTest.java`
- `src/test/java/com/rttmt/modules/document/storage/ImageKitFileStorageServiceTest.java`
- `src/test/java/com/rttmt/integration/providers/kyc/digilocker/BharatInformaticsDigiLockerProviderTest.java`

Observed static assertions cover request headers/body, strict name matching, provider failure/timeout mapping, no PAN/secret leakage, DigiLocker initiate/fetch parsing and sensitive-field filtering, reservation/persistence-failure recovery, signatory document validation and replacement cleanup, and ImageKit private upload/signed-URL behavior. **[Static-confirmed]**

### 11.4 Final audit conclusion

- **APIs identified:** 9 Step 5-relevant endpoints (4 Signatory KYC, 5 document), plus 2 Step 9 endpoints that expose Step 5 state.
- **Personal PAN:** Implemented end-to-end in code, with encrypted persistence and masked responses.
- **Aadhaar/DigiLocker:** Implemented for provider-based verification with strict name match and masking; not an independent UIDAI/XML verification.
- **PAN/Aadhaar document upload:** Implemented via the reusable private document API; verification is limited to upload status and file validation.
- **Director/DIN:** Persisted in Step 3 and referenced by Step 5; Step 5 does not create directors.
- **Missing capabilities:** No dedicated Step 5 status endpoint, no document OCR/authenticity verification, no independent UIDAI/XML signature verification, and a statically detected DigiLocker recovery-TTL property-name mismatch.
- **Read-only confirmation:** No Java source, database schema, migration, API contract, configuration, or test file was changed during this audit. The only created file is `docs/STEP5_SIGNATORY_KYC_BACKEND_AUDIT.md`. Pre-existing working-tree modifications were left untouched.
