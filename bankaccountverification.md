# RTTMT -- Settlement Bank Account Verification

## 1. Core rule

**Verify first, persist only after successful verification.**

The backend must call CrimeScan Penny Drop before creating or replacing
the merchant's active settlement bank account. A failed verification
must not leave an unverified/failed account saved as the active
settlement account.

## 2. Provider integration

-   Provider: CrimeScan.
-   Use the existing configured provider base URL, authentication, and
    `rttmt.crimescan.bank-verification-path` property.
-   Existing provider request fields are `account_number` and `ifsc`.
-   Do not invent or change the provider route, headers, request fields,
    or response schema.
-   Inspect the actual sanitized provider HTTP status and response body.
    HTTP 200 alone does not prove business success.

## 3. API endpoints

Base path: `/api/v1/onboarding/{onboardingReference}/settlement-bank`

### GET -- Retrieve saved account

`GET /api/v1/onboarding/{onboardingReference}/settlement-bank`

-   Return the currently saved settlement bank account.
-   Must not call CrimeScan or initiate Penny Drop.
-   Return a masked account number only, never the raw number.
-   Return 404 (or the existing documented no-record response) when no
    account exists.
-   A successful GET means retrieval succeeded; it does not mean
    verification succeeded.

### POST -- Create account

`POST /api/v1/onboarding/{onboardingReference}/settlement-bank`

## penny drop api verifcation api post api 

Request shape currently used by the project:

``` json
{
  "accountHolderName": "AT MOON VENTURES PRIVATE LIMITED",
  "accountNumber": "ENTER_TEST_ACCOUNT_NUMBER",
  "confirmAccountNumber": "ENTER_SAME_ACCOUNT_NUMBER",
  "ifsc": "UTIB0000082",
  "bankName": "AXIS BANK LTD",
  "branchName": "Adyar, Chennai",
  "accountType": "CURRENT"
}
```

Use the existing DTO and validation contract. `confirmAccountNumber`
must match `accountNumber` but must not be persisted or sent to
CrimeScan. Keep `branchName` optional if present in the current
contract; do not make it required. Keep existing supported account type
values (`CURRENT`, `SAVINGS`).

Required flow: 1. Validate request and onboarding ownership/editability.
2. Call CrimeScan using the existing provider integration. 3. Validate
provider HTTP status and provider business status. 4. Confirm account
exists using the actual provider response contract. 5. Confirm a usable
beneficiary/full name is returned. 6. Compare beneficiary name with
submitted account holder name using existing normalization/matching
rules. 7. Only after all required checks pass, persist the settlement
account and verification metadata as `VERIFIED`. 8. Return success only
after persistence succeeds.

On any provider/business/name-match failure: - Return an appropriate
failure response. - Do not create an active settlement bank account. -
Do not persist `verificationStatus = FAILED` as the merchant's active
settlement account. - Do not expose credentials, raw account numbers, or
sensitive provider payloads.

### PUT -- Replace account

`PUT /api/v1/onboarding/{onboardingReference}/settlement-bank`

-   Validate the complete request.
-   Verify the replacement account with CrimeScan before changing
    persisted settlement account data.
-   Replace the existing account only after all required verification
    checks pass.
-   If verification fails, preserve the previous verified account and
    all its verification metadata unchanged.
-   Do not partially update the existing account.
-   Do not automatically retry provider calls.
-   Preserve existing API paths and DTO contracts unless an actual
    defect requires a minimal correction.

## 4. Persistence and transaction rules

-   Do not save an unverified account before the provider call.
-   POST failure: no active settlement account is created.
-   PUT failure: the previously saved account remains unchanged.
-   Save the verified account and verification metadata atomically after
    verification passes.
-   Avoid holding a database transaction open across a slow external
    HTTP call unless the existing architecture explicitly requires it.
    Prefer provider verification first, followed by a short
    transactional/locked persistence operation with concurrency
    protection.
-   Preserve existing onboarding ownership/editability checks,
    pessimistic locking/versioning, auditing, and exception handling.
-   If failed-attempt auditing is needed, store it separately from the
    active settlement account. Do not represent a failed attempt as the
    active account.

## 5. Security

-   Never log raw account numbers, confirmation numbers, provider
    tokens/API keys, or full sensitive provider payloads.
-   Mask account numbers in API responses and logs.
-   Keep any local-development plaintext-storage exception limited to
    the intended local profile.
-   Keep production storage protections/guards enabled. Do not disable
    the guard globally.
-   Do not weaken authentication, authorization, or validation.

## 6. Postman test plan

Use an editable onboarding reference belonging to the authenticated
merchant.

### Test A -- GET with no saved account

1.  Send GET.
2.  Expect 404 (or the documented no-record response).
3.  Confirm GET did not call CrimeScan.

### Test B -- POST with successful provider verification

1.  Send POST with provider-approved test details.
2.  Expect success only after verification passes.
3.  Confirm response says `verificationStatus = VERIFIED`.
4.  Confirm account number is masked.
5.  Send GET and confirm the verified account is persisted.

### Test C -- POST with failed verification

1.  Use provider-approved test details that genuinely produce a failed
    verification. Avoid repeated paid live calls just to force failures.
2.  Expect a failure response.
3.  Send GET.
4.  If there was no account before POST, confirm no settlement account
    now exists.
5.  Confirm no active `FAILED` account was created.

### Test D -- PUT with successful verification

1.  Start with an existing verified account.
2.  PUT a different account that passes provider verification.
3.  Expect success.
4.  GET and confirm the new account is saved as `VERIFIED`.

### Test E -- PUT with failed verification

1.  Start with an existing verified account.
2.  PUT replacement details that genuinely fail verification.
3.  Expect failure.
4.  GET and confirm the original verified account and its metadata
    remain unchanged.

### Test F -- Validation failures

Test missing account holder name, invalid account number, confirmation
mismatch, invalid IFSC, missing bank name, and unsupported account type.
Expect validation errors and no provider call or persistence.

## 7. Acceptance checklist

-   [ ] POST calls CrimeScan before persistence.
-   [ ] POST failure leaves no active settlement account.
-   [ ] PUT verifies before replacing persisted data.
-   [ ] PUT failure preserves the previous verified account unchanged.
-   [ ] Provider HTTP status and business status are both checked.
-   [ ] Account existence and beneficiary-name checks are enforced.
-   [ ] GET never calls CrimeScan.
-   [ ] GET returns only a masked account number.
-   [ ] No sensitive account/provider data is logged.
-   [ ] Local-only storage exception is isolated; production guard
    remains enabled.
-   [ ] Existing routes and DTO contracts are preserved.
-   [ ] Relevant tests and Postman scenarios pass.

## 8. Current issue to fix

Observed behavior: POST returned `BANK_VERIFICATION_FAILED` with
`PROVIDER_UNEXPECTED_RESPONSE`, but subsequent GET returned the
submitted account with `verificationStatus = FAILED`.

This shows the current implementation persisted a failed account record.
Correct the persistence flow as specified above.

Separately diagnose `PROVIDER_UNEXPECTED_RESPONSE` by inspecting the
sanitized CrimeScan HTTP status/body and comparing it with the existing
response mapping. Do not treat an unknown provider response as success,
and do not hide the provider error.
