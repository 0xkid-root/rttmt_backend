# RTTMT Step 7 — Settlement Account Backend Audit

**Scope:** Step 7 source and test review, including the verify-before-persist correction. Automated tests use provider mocks; no live CrimeScan request or bank transaction was executed. Examples are illustrative and use fabricated data only.

## Evidence labels

- **SOURCE-CONFIRMED**: directly visible in source, config, or migration.
- **TEST-COVERED**: an existing test asserts the behavior; tests were not run here.
- **INFERRED**: derived from framework/configuration but not exercised in a running environment.
- **RUNTIME-VERIFIED**: exercised against the backend. None in this audit.

## 1. Backend implementation overview

Step 7 code is primarily under `com.rttmt.modules.onboarding.bank`. HTTP mapping is in `SettlementBankController`; input/output records are nested `SettlementBankController.SettlementBankRequest` and `SettlementBankResponse`; save/get/progression behavior is `SettlementBankService`; format checks are `BankAccountValidator`; account masking is `BankAccountMasking`; bank fields are the embedded `BankDetails` value object on `MerchantOnboardingDetails`. Provider abstractions/results are `BankVerificationProvider`, `BankVerificationRequest`, and `BankVerificationResult`. Current Spring configuration registers `CrimeScanBankVerificationProvider` from `CrimeScanConfiguration`. **SOURCE-CONFIRMED**

There is no separate bank table. Bank data is embedded as columns on `merchant_onboarding_details`, which is one-to-one with `merchant_onboarding`. Step progress lives in `merchant_onboarding_step_progress`. Migrations: `V10__add_step7_settlement_bank.sql` adds initial bank fields; `V16__add_penny_drop_bank_verification.sql` adds provider metadata. **SOURCE-CONFIRMED**

## 2. API contract

All URLs below are application-specific onboarding routes. They require an `ONBOARDING_ACCESS` Bearer JWT under `SecurityConfig`. `OnboardingOwnershipWebConfig` applies `OnboardingOwnershipInterceptor` to `/api/v1/onboarding/**` except application creation; the guard derives merchant identity from the validated principal and returns 404 for missing, legacy-unowned, or other-merchant references. **SOURCE-CONFIRMED**

Required JSON headers:

```http
Authorization: Bearer {{accessToken}}
Accept: application/json
Content-Type: application/json
```

The controller wraps JSON success in `ApiResponse<T>`: `success`, `message`, `data`, `error`, `timestamp`, `traceId`; null-valued properties are omitted. Save/get success status is HTTP 200. Errors are handled via `GlobalExceptionHandler`; business exceptions carry status/code/message. **SOURCE-CONFIRMED**

### POST create/save — `POST /api/v1/onboarding/{onboardingReference}/settlement-bank`

Controller: `SettlementBankController.create`; request DTO `SettlementBankRequest`; service `SettlementBankService.saveSettlementBank`; response `ApiResponse<SettlementBankResponse>`. Despite the controller method name `create`, service saves into the embedded bank object and can replace a previous account. HTTP 200 on verified success. **SOURCE-CONFIRMED**

### PUT update/re-verify — `PUT /api/v1/onboarding/{onboardingReference}/settlement-bank`

Controller: `SettlementBankController.update`; same full request DTO, service, response, and verification behavior as POST. It is not a partial update: all required fields are sent again. Each POST or PUT explicitly invokes the provider once; there is no automatic retry. **SOURCE-CONFIRMED**

Request body (illustrative, fabricated account data):

```json
{
  "accountHolderName": "Example Merchant Account",
  "accountNumber": "123456789012",
  "confirmAccountNumber": "123456789012",
  "ifsc": "HDFC0001234",
  "bankName": "Example Bank",
  "branchName": "Example Branch",
  "accountType": "CURRENT"
}
```

`SettlementBankRequest` fields and rules:

| Field | Java type | Required/constraints | Normalization/storage |
|---|---|---|---|
| `accountHolderName` | `String` | `@NotBlank`, max 255 | trimmed; compared strictly to provider returned name; stored as merchant value |
| `accountNumber` | `String` | `@NotBlank`, 9–18 digits | trimmed; stored as plaintext after successful provider verification; never returned raw |
| `confirmAccountNumber` | `String` | `@NotBlank`; must equal account number after trim | checked server-side; not persisted or sent to provider |
| `ifsc` | `String` | `@NotBlank`, four letters + `0` + six alphanumeric | trimmed and uppercased before persistence/provider |
| `bankName` | `String` | `@NotBlank`, max 255 | trimmed and retained as merchant-submitted value; provider bank name does not overwrite it |
| `branchName` | `String` | optional | trimmed; provider branch fills only when this value is blank and verification succeeds |
| `accountType` | `String` | `@NotNull`; only `CURRENT` or `SAVINGS` | normalized enum uppercase; stored as string |

No separate account-holder/company ownership match is performed. No bank-account duplicate constraint is implemented; repeated saves replace the single embedded account value. **SOURCE-CONFIRMED; TEST-COVERED**

Successful illustrative response object (`SettlementBankResponse`):

```json
{
  "accountHolderName": "Example Merchant Account",
  "accountNumberMasked": "****9012",
  "ifsc": "HDFC0001234",
  "bankName": "Example Bank",
  "branchName": "Example Branch",
  "accountType": "CURRENT",
  "verificationStatus": "VERIFIED",
  "verificationProvider": "CRIMESCAN",
  "verificationReference": "provider-reference-example",
  "verifiedAt": "2026-12-14T10:00:00Z",
  "providerBeneficiaryName": "Example Merchant Account",
  "nameMatch": true,
  "accountExists": true,
  "transactionId": "transaction-example",
  "providerTimestamp": "2026-12-14T10:00:00Z",
  "verificationAttemptedAt": "2026-12-14T10:00:00Z",
  "providerStatus": "success",
  "failureReason": null
}
```

Wrapped example:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": { "accountHolderName": "Example Merchant Account", "accountNumberMasked": "****9012", "ifsc": "HDFC0001234", "bankName": "Example Bank", "branchName": "Example Branch", "accountType": "CURRENT", "verificationStatus": "VERIFIED", "verificationProvider": "CRIMESCAN", "verificationReference": "provider-reference-example", "verifiedAt": "2026-12-14T10:00:00Z", "providerBeneficiaryName": "Example Merchant Account", "nameMatch": true, "accountExists": true, "transactionId": "transaction-example", "providerTimestamp": "2026-12-14T10:00:00Z", "verificationAttemptedAt": "2026-12-14T10:00:00Z", "providerStatus": "success", "failureReason": null },
  "timestamp": "2026-12-14T10:00:01Z",
  "traceId": "example-trace"
}
```

`SettlementBankResponse` includes every property shown: `accountHolderName`, `accountNumberMasked`, `ifsc`, `bankName`, `branchName`, `accountType`, `verificationStatus`, `verificationProvider`, `verificationReference`, `verifiedAt`, `providerBeneficiaryName`, `nameMatch`, `accountExists`, `transactionId`, `providerTimestamp`, `verificationAttemptedAt`, `providerStatus`, `failureReason`. Account number reveals only last four (`****1234`); confirmation and full number are absent. Nullable properties may serialize as null because this record has no `NON_NULL` annotation. **SOURCE-CONFIRMED / INFERRED**

Local validation errors: HTTP 400 for invalid account number/IFSC/type, confirmation mismatch, invalid/missing names, or missing bank name. Non-editable application returns HTTP 409; missing application/details returns 404. Provider failure returns HTTP 400 `BANK_VERIFICATION_FAILED` before any bank-account write; exact serialized error envelope is controlled by `GlobalExceptionHandler`. Storage has no Spring-profile gate. **SOURCE-CONFIRMED; TEST-COVERED**

### GET — `GET /api/v1/onboarding/{onboardingReference}/settlement-bank`

Controller: `SettlementBankController.get`; service `getSettlementBank`; no body or query parameters; HTTP 200 `ApiResponse<SettlementBankResponse>`. It is read-only and does not call the provider. If no bank account is saved, returns 404. It returns masked account details and stored verification fields. **SOURCE-CONFIRMED**

No separate verify endpoint exists. Provider verification is part of each POST/PUT. No delete endpoint is mapped. **SOURCE-CONFIRMED**

## 3. Security and sensitive data

- JWT authentication requires `ONBOARDING_ACCESS`; ownership interceptor authorizes onboarding reference against authenticated merchant, independently of client-supplied identifiers. **SOURCE-CONFIRMED**
- POST/PUT checks editability before the provider call. After successful verification, a short transaction obtains the existing pessimistic onboarding-row lock, rechecks editability and compares the onboarding/details optimistic versions captured before the call; stale requests are rejected. No database transaction is held during the provider HTTP request. **SOURCE-CONFIRMED; TEST-COVERED**
- The bank account number is **not encrypted** and is stored as plaintext after successful verification, regardless of active Spring profiles. Profile configuration does not gate storage. **SOURCE-CONFIRMED; TEST-COVERED**
- Full account number and confirmation are not returned; response masks all but last four. Confirmation is not stored or sent to CrimeScan. Service/provider comments state account values are never logged; provider logging avoids body/token/account. **SOURCE-CONFIRMED**
- The versioned `V10` and `V16` migration comments describe the former development-only restriction; those historical migrations remain unchanged to avoid Flyway checksum changes. No runtime profile guard is present. **SOURCE-CONFIRMED**
- **Credential hygiene finding:** `src/main/resources/application.properties` contains a non-empty CrimeScan auth-token property in source. Its value is deliberately omitted here. Treat it as a credential exposure, rotate/revoke it and move runtime credentials to a secret store/environment configuration. Do not copy or expose that value. **SOURCE-CONFIRMED**

## 4. Penny Drop verification

A real provider integration exists in source. `CrimeScanConfiguration.bankVerificationProvider` injects `CrimeScanBankVerificationProvider` as the `BankVerificationProvider` bean. The provider uses configured CrimeScan base/path, default path `/v1/api/bank_verification_penny_drop`, and timeout-configured `RestClient`. The service calls it for every valid POST/PUT, once, without automatic retry; GET does not call it. No webhook/callback route was found. **SOURCE-CONFIRMED**

The backend sends exactly `{"account_number":"…","ifsc":"…"}` to CrimeScan with JSON content/accept and raw configured authorization header (not Bearer). The app request's account holder name is compared locally with provider `data.full_name`; bank name, account type, branch and confirmation are not in provider request. Verification requires actual HTTP 200, numeric envelope `_http_status_code=200`, `_response_data.status="success"`, transaction `data.status=true`, `account_exists=true`, nonblank provider full name, strict normalized name match (trim/collapse whitespace/case-insensitive, no fuzzy match), and nonblank `verify_id`. Only then the result is `VERIFIED`. **SOURCE-CONFIRMED**

The reported `PROVIDER_UNEXPECTED_RESPONSE` message `"Bank verification provider returned an unsuccessful status."` is returned when actual HTTP status is not 200 or the body `_http_status_code` is missing, non-numeric, or not 200. No sanitized live CrimeScan response body was present in the local logs, so the exact failing field/value cannot be determined from this checkout. The provider now logs only the numeric HTTP status and a coarse envelope-rejection reason; it never logs the response body. **SOURCE-CONFIRMED; LIVE RESPONSE UNAVAILABLE**

Provider maps only safe fields: beneficiary name, name match, account-exists Boolean, transaction ID, provider timestamp, verify ID/reference, provider status, and branch. Provider bank name is not used to overwrite merchant bank name. Branch may fill a blank merchant branch on verified success. No raw provider body or credential is returned/stored. **SOURCE-CONFIRMED**

Failures include bad credentials/access, bad request, invalid account (HTTP 422), rate limit/insufficient credits (HTTP 429), provider unavailable, timeout/network, malformed or incomplete response, failed provider transaction, missing ID/name, and beneficiary name mismatch. There is no automatic retry; merchant must explicitly POST/PUT again. Failed attempts are not written to the active settlement-bank record: a first failure creates no active account, and a failed replacement leaves the prior account and verification metadata unchanged. Only a complete VERIFIED result enters persistence. The request returns an error, not a success DTO, on failed verification. **SOURCE-CONFIRMED; TEST-COVERED**

`SimulatedBankVerificationProvider` exists as a class but no production bean registration/reference to instantiate it was found. Configuration registers CrimeScan. Also, `BankVerificationProvider` JavaDoc still says only simulated exists, conflicting with actual CrimeScan bean configuration. Do not infer that simulated behavior is active. **SOURCE-CONFIRMED**

## 5. Database and persistence

`MerchantOnboardingDetails` has one-to-one `onboarding_id` relation to `merchant_onboarding`; `BankDetails` is `@Embeddable`/`@Embedded`. No separate settlement bank table or unique account constraint. `V10` adds:

- `bank_account_holder_legal_name VARCHAR(255)`
- `bank_account_number VARCHAR(32)` — plaintext, stored after successful verification
- `bank_ifsc VARCHAR(11)`
- `bank_name VARCHAR(255)`
- `bank_branch_name VARCHAR(255)`
- `bank_account_type VARCHAR(20)`
- `bank_verification_status VARCHAR(30)`
- `bank_verification_provider VARCHAR(50)`
- `bank_verification_reference VARCHAR(255)`
- `bank_verified_at DATETIME(6)`

`V16` adds:

- `bank_provider_beneficiary_name VARCHAR(255)`
- `bank_name_match BOOLEAN`
- `bank_account_exists BOOLEAN`
- `bank_transaction_id VARCHAR(100)`
- `bank_provider_timestamp DATETIME(6)`
- `bank_verification_failure_reason VARCHAR(500)`
- `bank_provider_status VARCHAR(50)`
- `bank_verification_attempted_at DATETIME(6)`

These columns are nullable as declared in migrations; there is no bank table index or unique constraint. `confirmAccountNumber` is never a DB field. Auditing timestamps/version come from inherited `AuditableEntity` on `MerchantOnboardingDetails`; `BankDetails` itself does not have independent audit columns. **SOURCE-CONFIRMED**

Privacy-safe SQL (does not select full account number):

```sql
SELECT o.onboarding_reference,
       d.bank_account_holder_legal_name,
       CONCAT('****', RIGHT(d.bank_account_number, 4)) AS account_number_masked,
       d.bank_ifsc, d.bank_name, d.bank_branch_name, d.bank_account_type,
       d.bank_verification_status, d.bank_verification_provider,
       d.bank_verification_reference, d.bank_verified_at,
       d.bank_provider_beneficiary_name, d.bank_name_match, d.bank_account_exists,
       d.bank_transaction_id, d.bank_provider_timestamp,
       d.bank_verification_attempted_at, d.bank_provider_status,
       d.bank_verification_failure_reason
FROM merchant_onboarding_details d
JOIN merchant_onboarding o ON o.id = d.onboarding_id
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>';
```

```sql
SELECT o.onboarding_reference, o.current_step, o.current_stage,
       p.step_number, p.step_status, p.completed_at
FROM merchant_onboarding o
LEFT JOIN merchant_onboarding_step_progress p
  ON p.onboarding_id = o.id AND p.step_number = 7
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>';
```

Do not query or display raw account number outside controlled database administration procedures.

## 6. Step 7 completion and progression

`SettlementBankService.saveSettlementBank` calls `recomputeStep7Progress` only when provider result status is exactly `VERIFIED`. It creates/updates progress row step 7 as `COMPLETED`, sets completion timestamp, then if `currentStep <= 7`, sets `currentStep=8` and `currentStage=6`. `OnboardingSteps.stageForStep(7)=5`; `stageForStep(8)=6`. **SOURCE-CONFIRMED; TEST-COVERED**

A valid save is not sufficient: actual provider verification must return `VERIFIED` for Step 7 to complete. `SIMULATED`, `FAILED`, and `UNAVAILABLE` do not complete it in current service code. The simulated provider class returns `SIMULATED`, but is not registered by current configuration. **SOURCE-CONFIRMED**

An update that fails verification does not alter the active account or its metadata. Successful updates replace the embedded bank object and update progress in the same short transaction. A failure leaves prior Step 7 progress and data untouched; frontend should use `verificationStatus` and review `stepProgress`, not assume a failed replacement succeeded. **SOURCE-CONFIRMED; TEST-COVERED**

Verify through `GET /api/v1/onboarding/{reference}/review`. `ReviewResponse.stepProgress` contains `{stepNumber, stepStatus, completedAt}`. Step 7 is complete when entry 7 is `COMPLETED`; `sections.settlementBank` exposes masked bank data and status. Review `completion.canSubmit` further depends on all Steps 1–8 and editable lifecycle; it is not a Step 7-only flag. **SOURCE-CONFIRMED**

## 7. Postman testing guide

Examples are illustrative only. Do not use real account data in shared Postman collections. A POST/PUT invokes a real verification integration when the configured CrimeScan credentials are active; do not send test requests unless explicitly prepared to trigger an external verification transaction. This audit did not call the provider.

### Environment

Set `baseUrl`, `onboardingReference`, and `accessToken` for an owned test application and valid access JWT.

### Read current details (no provider transaction)

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/settlement-bank
Authorization: Bearer {{accessToken}}
Accept: application/json
```

Expected HTTP 200 `ApiResponse<SettlementBankResponse>` if a bank record exists; 404 if none. GET does not call Penny Drop.

### Save/reverify (external provider transaction)

```http
POST {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/settlement-bank
Authorization: Bearer {{accessToken}}
Accept: application/json
Content-Type: application/json
```

Use the request body above with only authorized test bank data. A verified provider response returns HTTP 200 and the masked DTO. Provider/local failures return an error; failed verification does not persist or replace the active bank account. Do not run real requests unless prepared to trigger an external verification transaction.

Use PUT with the same URL/body to replace/reverify; it is full update, not a partial patch.

### Negative checks (proposed, not executed)

- Missing/blank holder name, account number, confirmation, IFSC, bank name, or account type.
- Account number nonnumeric or outside 9–18 digits.
- Confirmation mismatch after trim.
- Invalid IFSC or account type other than `CURRENT`/`SAVINGS`.
- Use any active Spring profile or no active profile: valid request plus successful provider verification should persist.
- Missing, expired, or wrong-authority JWT: expect 401.
- Reference not owned by JWT merchant: ownership guard returns 404.
- Submitted onboarding not editable: 409.
- Provider invalid account/name mismatch/rate limit/unavailable: safe business error; verify no active account was created, or that a prior verified account remains unchanged.
- Repeated save uses one embedded account slot; no duplicate-account constraint exists.

### Verify progression

After authorized successful verification, call GET details and GET review; compare `verificationStatus` and review `stepProgress` step 7. Confirm step/current stage through review response; do not rely on undocumented UI state.

## 8. Frontend integration contract

TypeScript response shape (illustrative; nullable fields should be modeled as nullable):

```ts
interface ApiResponse<T> {
  success: boolean;
  message: string;
  data?: T;
  error?: { code: string; message: string; details?: unknown[] };
  timestamp: string;
  traceId?: string;
}

type BankVerificationStatus =
  | 'NOT_STARTED' | 'PENDING' | 'VERIFIED' | 'NAME_MISMATCH'
  | 'FAILED' | 'SIMULATED' | 'UNAVAILABLE';

interface SettlementBankResponse {
  accountHolderName: string;
  accountNumberMasked: string;
  ifsc: string;
  bankName: string;
  branchName: string | null;
  accountType: 'CURRENT' | 'SAVINGS';
  verificationStatus: BankVerificationStatus | string | null;
  verificationProvider: string | null;
  verificationReference: string | null;
  verifiedAt: string | null;
  providerBeneficiaryName: string | null;
  nameMatch: boolean | null;
  accountExists: boolean | null;
  transactionId: string | null;
  providerTimestamp: string | null;
  verificationAttemptedAt: string | null;
  providerStatus: string | null;
  failureReason: string | null;
}

interface SettlementBankRequest {
  accountHolderName: string;
  accountNumber: string;
  confirmAccountNumber: string;
  ifsc: string;
  bankName: string;
  branchName?: string | null;
  accountType: 'CURRENT' | 'SAVINGS';
}
```

Operations: `GET` hydrates saved masked response after page reload; `POST` create/save; `PUT` full update/reverify. Both mutations perform provider verification and may consume provider limits. No partial update or delete route exists. Never hydrate the masked account number into `accountNumber` as if it were the full value; user must re-enter the full number to update. Never persist the raw number in frontend logs/analytics. Use response `verificationStatus`, not HTTP 200 alone, as verification state (although current successful controller response is returned only for `VERIFIED`). On provider error surface safe `error.message` and permit explicit user retry; there is no automatic provider retry. **SOURCE-CONFIRMED / INFERRED**

Completion: inspect review `stepProgress` item with `stepNumber === 7` and status `COMPLETED`; use `currentStep/currentStage` for navigation display only. GET settlement-bank 404 can mean no saved record. **SOURCE-CONFIRMED**

Frontend integration is contractually possible for any active Spring profile, subject to an owned onboarding JWT and a successful CrimeScan verification. Account numbers are stored as plaintext under the current requirement; provider credentials must be handled safely. **SOURCE-CONFIRMED**

## 9. Backend gaps and risks

| Area | Status | Finding |
|---|---|---|
| Save/get APIs | Implemented | POST/PUT/GET at settlement-bank base path |
| Penny Drop | Implemented in source | CrimeScan bean configured; provider calls require runtime credentials/availability |
| Verification separate endpoint | Not implemented | Verification is coupled to every POST/PUT |
| Delete endpoint | Not implemented | No mapping exists |
| Account encryption | Not implemented | Plaintext persistence is profile-independent under the current requirement |
| Confirm account persistence | Not implemented by design | Confirm field is checked only and discarded |
| Unique account constraint | Not implemented | Existing test confirms successive accounts overwrite same embedded record |
| Retry | Manual only | No automatic retry; each POST/PUT calls provider once |
| Webhook/callback | Not implemented | No callback route found |
| Provider selection | Partially implemented/docs inconsistent | Configuration selects CrimeScan, interface JavaDoc claims only simulated provider |
| Runtime behavior | Requires runtime verification | No API/database/provider runtime call made |
| Secret configuration | Security risk | Non-empty provider token is present in application.properties source; do not disclose; rotate and externalize |

## 10. Existing tests and results

- `SettlementBankServiceTest`: successful verified save/masking/progression, confirmation mismatch, account/IFSC/type validation, repeated account overwrite, savings type, non-editable rejection.
- `SettlementBankPennyDropServiceTest`: verify-before-save ordering, failed POST no persistence, failed replacement preserves prior metadata, name/provider-status/unexpected-response failure handling, successful replacement, GET masking/no provider call, optimistic concurrency, editability and unknown-reference behavior.
- `CrimeScanBankVerificationProviderTest`: success mapping, name normalization/matching, local validation/no call, IFSC normalization, no-config behavior, HTTP 422, failure status/false account, missing verify ID/name, provider errors, malformed responses.
- `CrimeScanBankVerificationProviderTest` uses mocked HTTP client; no real calls/credits.
- `OnboardingReviewServiceTest`: review aggregation/masking and bank verification statuses in submission validation.
- `Step7ToStep9IntegrationTest`: Step 7 result and review/submission integration.

The targeted Step 7/provider selection passed (38 tests), and the full Maven suite passed (640 tests, 0 failures/errors). Provider tests use mocks only; no live CrimeScan verification was attempted.

## 11. Files inspected

- `src/main/java/com/rttmt/modules/onboarding/bank/SettlementBankController.java`
- `SettlementBankService.java`, `SettlementBankResponse.java`, `BankAccountValidator.java`, `BankAccountType.java`, `BankAccountMasking.java`
- `BankVerificationProvider.java`, `BankVerificationRequest.java`, `BankVerificationResult.java`, `SimulatedBankVerificationProvider.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/BankDetails.java`, `MerchantOnboardingDetails.java`
- `src/main/java/com/rttmt/modules/onboarding/controller/OnboardingReviewController.java`
- `src/main/java/com/rttmt/modules/onboarding/service/OnboardingReviewService.java`
- `src/main/java/com/rttmt/modules/onboarding/dto/response/ReviewResponse.java`
- `src/main/java/com/rttmt/modules/onboarding/OnboardingSteps.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipWebConfig.java`, `OnboardingOwnershipInterceptor.java`, `OnboardingOwnershipGuard.java`
- `src/main/java/com/rttmt/shared/security/SecurityConfig.java`, `src/main/java/com/rttmt/shared/response/ApiResponse.java`
- `src/main/java/com/rttmt/integration/crimescan/CrimeScanConfiguration.java`, `CrimeScanProperties.java`, `CrimeScanBankVerificationProvider.java`
- `src/main/resources/db/migration/V10__add_step7_settlement_bank.sql`, `V16__add_penny_drop_bank_verification.sql`
- `src/main/resources/application.properties` (credential value not reproduced)
- Tests listed in section 10.

## 12. Final status

Settlement bank account storage now uses plaintext without a Spring-profile restriction, as required. Provider verification must still succeed before any account is persisted. The full automated test suite passed, but no live CrimeScan request was made; confirming the actual provider response structure still requires a sanitized provider response or an authorized real verification call. The credential-like CrimeScan property in source is an additional security issue requiring credential rotation/externalization.
