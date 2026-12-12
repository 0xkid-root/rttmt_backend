# RTTMT – Step 3 Company Details Backend Audit

Audit scope: the actual Spring Boot source in `C:\Users\techa\Desktop\RTTMT_PROJECT\rttmt-backend`.

Read-only audit date: 2026-12-12.

No Java, SQL, properties, entity, migration, security, or provider files were modified.

## 1. Implementation overview

Step 3 is implemented by:

- `com.rttmt.modules.onboarding.controller.CompanyDetailsController`
- `com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest`
- `com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse`
- `com.rttmt.modules.onboarding.dto.response.GstinVerificationResponse`
- `com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService`
- `com.rttmt.modules.onboarding.service.companydetails.GstinVerificationService`
- `com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails`
- `com.rttmt.modules.onboarding.entity.MerchantOnboardingDirector`
- `com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository`
- `com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository`

Step 3 uses the existing one-to-one `merchant_onboarding_details` row and the existing `merchant_onboarding_directors` table. It does not create a separate company-details table.

The common Step 3 response is `CompanyDetailsResponse`. It exposes masked PAN only and never exposes the encrypted PAN or plaintext PAN.

## 2. Complete Step 3 endpoint inventory

| Operation | Method | Exact URL | Authentication |
|---|---|---|---|
| Save/update Step 3 company details | `PUT` | `/api/v1/onboarding/{onboardingReference}/company-details` | Onboarding JWT required |
| Retrieve Step 3 company details | `GET` | `/api/v1/onboarding/{onboardingReference}/company-details` | Onboarding JWT required |
| Verify/re-verify CIN | `POST` | `/api/v1/onboarding/{onboardingReference}/company-details/verify-cin` | Onboarding JWT required |
| Verify GSTIN | `POST` | `/api/v1/onboarding/{onboardingReference}/company-details/verify-gstin` | Onboarding JWT required |

No separate Company PAN verification endpoint exists.

No separate CIN master-data endpoint, LLPIN verification endpoint, PAN verification endpoint, or GST address endpoint exists.

## 3. Authentication and ownership

Protected onboarding routes require the `ONBOARDING_ACCESS` authority and a valid onboarding Bearer JWT.

The JWT filter accepts only:

- `token_type=ONBOARDING_ACCESS`
- a valid issuer/signature/expiry
- an active merchant account
- a token version matching the merchant account

The application-reference ownership interceptor is registered for `/api/v1/onboarding/**`, while application creation is excluded. It performs an owner-scoped lookup and masks unknown, unowned, or other-owner references as `404`.

The `CompanyDetailsService` save/get/verify-CIN methods rely on the existing onboarding application lookup/editability rules and do not expose a separate ownership implementation.

`GstinVerificationService` performs an additional owner check in the service using the authenticated principal:

- authentication must exist
- principal may be an `OnboardingPrincipal`
- its verified email or mobile must match the onboarding record
- legacy authenticated principal names may match the onboarding email or mobile

This is a GST-specific owner check; it does not add or change the current security configuration.

## 4. Save or update Company Details

### 4.1 Endpoint

```http
PUT /api/v1/onboarding/{onboardingReference}/company-details
Authorization: Bearer {{accessToken}}
Content-Type: application/json
```

### 4.2 Request body

Actual `CompanyDetailsRequest` fields:

```json
{
  "entityType": "PRIVATE_LIMITED",
  "cinNumber": "U72900MH2021PTC358912",
  "legalEntityName": "RTTMT Technologies Private Limited",
  "incorporationDate": "2021-04-14",
  "companyPan": "<company-PAN-value>",
  "gstin": "27AAACA7823K1Z5"
}
```

Never place real PAN values or secrets in documentation or Postman collection exports.

### 4.3 Request field validation

| Field | Java type | Required | Validation |
|---|---|---|---|
| `entityType` | `BusinessEntityType` | Yes | `@NotNull`; exact enum code |
| `cinNumber` | `String` | Conditional | Optional for sole proprietorship, partnership, and trust/NGO; required and format-validated for private/public limited and LLP |
| `legalEntityName` | `String` | Yes | `@NotBlank`; max 255 characters |
| `incorporationDate` | `LocalDate` | Yes | `@NotNull`; `@Past`; ISO-8601 JSON date |
| `companyPan` | `String` | Yes | `@NotBlank`; format `AAAAA9999A`; max 11 characters; normalized uppercase |
| `gstin` | `String` | No | Format `^[0-9]{2}[A-Za-z]{5}[0-9]{4}[A-Za-z][1-9A-Za-z]Z[0-9A-Za-z]$`; max 15 characters |

### 4.4 Business constitution / entity type

Available exact enum values:

- `PRIVATE_LIMITED`
- `PUBLIC_LIMITED`
- `LLP`
- `SOLE_PROPRIETORSHIP`
- `PARTNERSHIP`
- `TRUST_NGO`

Entity rules:

| Entity type | CIN/LLPIN requirement | Identifier format |
|---|---|---|
| `PRIVATE_LIMITED` | CIN required | 21-character Corporate Identity Number |
| `PUBLIC_LIMITED` | CIN required | 21-character Corporate Identity Number |
| `LLP` | LLPIN required | `AAA-9999`, for example `AAJ-8491` |
| `SOLE_PROPRIETORSHIP` | Optional | max 21 characters if supplied |
| `PARTNERSHIP` | Optional | max 21 characters if supplied |
| `TRUST_NGO` | Optional | max 21 characters if supplied |

The business constitution is submitted directly in the Step 3 save request and is also used by the CIN verification request. It is not assigned only after CIN verification.

The provider-facing CIN verification is designed for a corporate 21-character CIN. LLPIN validation is real in save validation, but the CrimeScan CIN provider rejects LLPIN as invalid because it only accepts the 21-character CIN format.

### 4.5 CIN validation

Corporate CIN format:

```text
^[LU][0-9]{5}[A-Z]{2}[0-9]{4}[A-Z]{3}[0-9]{6}$
```

Example format:

```text
U72900MH2021PTC358912
```

LLPIN format:

```text
^[A-Z]{3}-[0-9]{4}$
```

For sole proprietorship, partnership, and trust/NGO, the identifier is optional. If supplied, the backend only enforces a 21-character maximum; it does not run a provider CIN verification from the save flow.

### 4.6 Company PAN handling

Step 3 Company PAN:

- is required in `CompanyDetailsRequest`
- is validated using the five-letter/four-digit/last-letter PAN format
- is normalized to uppercase
- is AES-256-GCM encrypted at rest
- is stored in `company_pan_encrypted`
- is never returned as a full value
- is returned as the literal masked marker `XXXXXXXXX` when encrypted bytes exist
- is not touched by CIN or GSTIN verification-staleness resets

The save endpoint does **not** call Bharat Information or any live PAN provider. It only validates and stores the PAN.

There is no live Company PAN verification status or request ID in Step 3.

### 4.7 GSTIN save handling

GSTIN is optional in the save request.

The save endpoint:

- validates format if supplied
- normalizes to uppercase
- stores it in `merchant_onboarding_details.gstin`
- does not itself call CrimeScan
- does not mark GSTIN as verified

GSTIN verification is a separate `POST /verify-gstin` operation.

### 4.8 Successful response

Actual `CompanyDetailsResponse` shape:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "onboardingReference": "RTTMT-ONB-XXXXXXXX",
    "entityType": "PRIVATE_LIMITED",
    "cinNumber": "U72900MH2021PTC358912",
    "legalEntityName": "RTTMT Technologies Private Limited",
    "incorporationDate": "2021-04-14",
    "companyPanMasked": "XXXXXXXXX",
    "gstin": "27AAACA7823K1Z5",
    "registryVerificationStatus": "NOT_STARTED",
    "companyStatus": null,
    "registryProvider": null,
    "registryVerifiedAt": null,
    "registryVerificationReference": null,
    "companyRegistrationNumber": null,
    "companyCategory": null,
    "classOfCompany": null,
    "companySubCategory": null,
    "companyEmail": null,
    "lastBalanceSheetDate": null,
    "lastAgmDate": null,
    "authorisedCapital": null,
    "paidUpCapital": null,
    "industry": null,
    "providerEntityType": null,
    "directors": [],
    "completed": false
  }
}
```

This is an illustrative response showing the actual DTO shape. The save endpoint has no direct `completed` assignment from the company response mapping, but the entity progress is set `COMPLETED` and `getCompanyDetails` reports the progress result.

### 4.9 Save behavior

- finds or creates the one-to-one details row
- validates entity type and identifiers
- trims legal entity name
- validates and encrypts Company PAN
- normalizes CIN/LLPIN/GSTIN
- preserves provider fields when identifiers do not change
- marks Step 3 `COMPLETED`
- advances `currentStep` to 4
- advances `currentStage` to 3
- persists atomically in one transaction

Repeated save requests update the same details row. The details row is one-to-one with the onboarding record.

### 4.10 CIN change behavior

Changing CIN:

- normalizes both old and new values
- marks `registryVerificationStatus=NOT_STARTED`
- clears `registryVerificationReference`
- clears `registryVerifiedAt`
- clears `registryProvider`
- clears provider operational status
- clears CIN provider registration/category/email/capital/industry/director-provider fields
- clears `providerRegisteredAddress`
- does not change GSTIN verification
- does not change Company PAN
- does not change merchant-entered Step 3 legal name, incorporation date, entity type, GSTIN or address

If CIN is unchanged, existing CIN verification result and provider metadata are preserved.

Changing CIN and saving does not automatically call CrimeScan. A separate `verify-cin` call is required.

### 4.11 GSTIN change behavior

Changing GSTIN:

- marks `gstinVerificationStatus=NOT_STARTED`
- clears GSTIN verify ID
- clears `gstinVerifiedAt`
- clears provider-returned verified GSTIN
- clears GST status, legal/trade name, registration/cancellation dates, jurisdictions, flags, activities and HSN/SAC metadata
- does not change CIN verification
- does not change CIN information
- does not change Company PAN
- does not change the address

If GSTIN is unchanged, existing GSTIN verification metadata is preserved.

Changing GSTIN and saving does not automatically call CrimeScan. A separate `verify-gstin` call is required.

### 4.12 Company PAN change behavior

The service does not reset CIN or GSTIN verification when only Company PAN changes. A `company_pan_encrypted` value is overwritten with the normalized new PAN, and the response remains masked.

No Company PAN provider verification result is stored or reset.

## 5. Retrieve Company Details

### 5.1 Endpoint

```http
GET /api/v1/onboarding/{onboardingReference}/company-details
Authorization: Bearer {{accessToken}}
Accept: application/json
```

No request body.

### 5.2 Behavior

- owner-scoped application lookup
- retrieves the one-to-one details row
- retrieves directors by onboarding ID
- sets `completed=true` only when Step 3 progress is `COMPLETED`
- when no details row exists, profile fields and provider fields are `null` and `directors=[]`

The response DTO never exposes plaintext or encrypted Company PAN.

## 6. CIN verification – CrimeScan

### 6.1 Endpoint

```http
POST /api/v1/onboarding/{onboardingReference}/company-details/verify-cin?entityType=PRIVATE_LIMITED&cinNumber=U72900MH2021PTC358912
Authorization: Bearer {{accessToken}}
```

There is no JSON request body.

Actual query parameters:

| Parameter | Java type | Required | Validation |
|---|---|---|---|
| `entityType` | `BusinessEntityType` | Yes | `@NotNull` |
| `cinNumber` | `String` | Yes | `@NotNull`, max 21; additionally validated by `CinValidator` |

For this endpoint:

- `PRIVATE_LIMITED` and `PUBLIC_LIMITED` require a valid 21-character CIN
- `LLP` requires an LLPIN, but the live CrimeScan provider currently rejects LLPIN because its provider implementation accepts only corporate 21-character CIN
- sole proprietorship, partnership, trust/NGO identifiers are not sent as corporate verification input by the live provider logic

### 6.2 Provider request

CrimeScan provider configuration:

- default base URL: `https://prod.crimescan.ai`
- default CIN path: `/v1/api/cin-verification`
- HTTP method: `POST`
- Authorization: raw server-side CrimeScan token in `Authorization`
- no `Bearer` prefix
- `Content-Type: application/json`
- `Accept: application/json`

Provider request body:

```json
{
  "cin_number": "U72900MH2021PTC358912"
}
```

The frontend is not given the provider token or provider request details.

### 6.3 Provider success requirements

The CrimeScan response is only mapped as verified if:

- top-level `_http_status_code` is numeric `200`
- `_response_data` is an object
- `_response_data.details` is an object
- `verify_id` is non-blank
- returned `cin` is non-blank and case-insensitively matches submitted CIN
- `company_name` is non-blank

Missing/malformed required fields produce a provider result with `verified=false`.

The provider does not require `company_status=Active` to mark the registry result verified.

### 6.4 Provider data

The CIN provider can return:

- CIN
- company name
- registration number
- company category
- class of company
- company sub-category
- company email
- registered address
- company status
- date of incorporation
- last balance-sheet date
- last AGM date
- authorised capital
- paid-up capital
- industry
- provider entity type
- directors
- provider `verify_id`

Director fields:

- director DIN
- director name
- designation
- appointment date
- provider disqualification 164(2) raw value
- provider DIN deactivated raw value

The provider does not supply a director status in the CIN API mapping, so director status is not invented.

DINs longer than 8 characters are treated as missing rather than persisted. Missing DIN remains `null`. Duplicate DINs are reconciled without blind deletion.

### 6.5 Database mapping

Successful CIN verification updates:

| Response/provider field | Entity/database field |
|---|---|
| merchant-selected entity type | `entityType` / `entity_type` |
| normalized submitted CIN | `cinNumber` / `cin_number` |
| provider company name | `legalEntityName` / `legal_entity_name` |
| provider incorporation date | `incorporationDate` / `incorporation_date` |
| `VERIFIED` or `SIMULATED` | `registryVerificationStatus` / `registry_verification_status` |
| provider operational status | `companyStatus` / `company_status` |
| provider name | `registryProvider` / `registry_provider` |
| successful verification time | `registryVerifiedAt` / `registry_verified_at` |
| provider verify ID | `registryVerificationReference` / `registry_verification_reference` |
| provider registration number | `companyRegistrationNumber` / `company_registration_number` |
| provider category | `companyCategory` / `company_category` |
| provider class | `classOfCompany` / `class_of_company` |
| provider sub-category | `companySubCategory` / `company_sub_category` |
| provider email | `companyEmail` / `company_email` |
| provider balance-sheet date | `lastBalanceSheetDate` / `last_balance_sheet_date` |
| provider AGM date | `lastAgmDate` / `last_agm_date` |
| authorised capital | `authorisedCapital` / `authorised_capital` |
| paid-up capital | `paidUpCapital` / `paid_up_capital` |
| industry | `industry` / `industry` |
| provider entity type | `providerEntityType` / `provider_entity_type` |
| provider registered address | `providerRegisteredAddress` / `provider_registered_address` |

Director data is stored in `merchant_onboarding_directors`:

- DIN
- full name
- designation
- appointment date
- director status
- source
- retrieved timestamp
- disqualification 164(2) raw value
- DIN-deactivated raw value

### 6.6 Registered address behavior

The provider-registered address is a single raw CrimeScan string.

The backend:

- stores it unchanged in `provider_registered_address`
- does not truncate it
- does not force-parse city/state/PIN
- does not update Step 4 address fields unless the existing merchant-entered registered address line is blank
- may prefill only `registeredAddress.addressLine` if it fits 255 characters
- preserves an existing merchant-entered registered address
- does not let GSTIN verification modify it

This CIN address behavior is provider-to-Step-4 additive data, but it is separate from the main CIN response fields.

### 6.7 Failure behavior

On provider failure or unavailability:

- `registryVerificationStatus` becomes `FAILED`, `UNAVAILABLE`, `PENDING`, or `SIMULATED` based on provider status mapping
- `registryVerificationReference` is cleared
- `registryVerifiedAt` is not advanced
- existing merchant-submitted legal name, incorporation date, CIN, PAN, GSTIN and address are not overwritten
- existing valid directors are not deleted
- no new directors are inserted

If provider credentials are not configured, the provider returns `UNAVAILABLE` and no HTTP call is made.

If verification fails in a provider layer, the API does not throw a provider transport exception; it returns a normal Step 3 response with verification status and safe provider result data. Local validation or locked state changes may still throw `400`/`409`.

### 6.8 Concurrent and duplicate verification

CIN verification runs in two phases:

1. short read/editability and format validation
2. provider call outside the transaction
3. re-lock/re-check editability and identifier state
4. persist provider success/failure

If entity type or CIN changed while the provider call was running, the old provider response is rejected with `409 VERIFICATION_STATE_CHANGED`.

Repeated successful verification:

- updates matching directors by DIN
- inserts a new director for a new DIN
- does not blindly delete existing directors
- does not create duplicate DIN rows
- reconciles null-DIN entries by name

The provider response for duplicate DIN entries in one payload is de-duplicated in processing.

## 7. Company PAN – Bharat Information / live PAN verification status

### 7.1 Implementation status

No Company PAN verification API exists in Step 3.

The Step 3 save API accepts and encrypts Company PAN but does not verify it with a provider.

There is no Company PAN response field or status enum for:

- provider-verified Company PAN
- provider request ID
- provider response ID
- holder name matching
- PAN change reset state

### 7.2 Existing Bharat Information integration

The existing Bharat Information `PAN Details v1` integration is wired for **authorized signatory PAN verification**, not Company PAN verification.

It is used by `SignatoryKycService` during Step 5.

Its provider details are:

- provider name: `BHARAT_INFORMATION`
- HTTP method: `POST`
- default URL: `https://api.bharatinformatics.com/prod/pan_details/v1/`
- request ID: fresh UUID for each provider call
- request body:

```json
{
  "request_id": "<fresh UUID>",
  "pan": "<authorized-signatory-PAN>"
}
```

It sends:

- `Content-Type: application/json`
- `Accept: application/json`
- `customer-id`
- `private-api-key`

No personal name is sent in the signatory PAN provider body. Holder name matching is performed against signatory data returned by the provider.

This integration must not be confused with Step 3 Company PAN storage.

### 7.3 Company PAN missing behavior

Missing live Company PAN verification:

- is a genuine missing implementation in the current backend
- should not be represented as a valid provider `VERIFIED` status
- should not be called from the frontend using the signatory PAN endpoint

The Step 3 response only masks `companyPanMasked`; it has no actual PAN verification field.

## 8. GSTIN verification – CrimeScan

### 8.1 Endpoint

```http
POST /api/v1/onboarding/{onboardingReference}/company-details/verify-gstin?gstinNumber=27AAACA7823K1Z5
Authorization: Bearer {{accessToken}}
Accept: application/json
```

There is no JSON request body.

Actual query parameter:

| Parameter | Java type | Required | Validation |
|---|---|---|---|
| `gstinNumber` | `String` | Yes | `@Pattern` + `@Size(max=15)` and service format validation |

The submitted GSTIN does not need to match a previously saved GSTIN. GSTIN verification may occur before the final Company Details `PUT`.

If a details row already exists, successful verification stores the supplied GSTIN and verification metadata against that onboarding reference. If no details row exists, the service reuses or creates at most one existing one-to-one details row as a pending verification holder. The final `PUT` reconciles the final GSTIN with this verification.

### 8.2 Pre-provider validation

Before the provider call, the service checks:

- onboarding reference exists
- authenticated principal matches
- onboarding is `DRAFT` or `NEEDS_CORRECTION`
- details row exists
- GSTIN is present
- GSTIN format is valid

Provider calls happen outside the transaction.

### 8.3 Provider request

CrimeScan GSTIN provider:

- default base URL: `https://prod.crimescan.ai`
- default path: `/v1/api/gstin-verification`
- HTTP method: `POST`
- raw server-side Authorization token
- `Content-Type: application/json`
- `Accept: application/json`

Provider body:

```json
{
  "gstin_number": "27AAACA7823K1Z5"
}
```

### 8.4 Provider success requirements

The response is verified only if:

- top-level `verify_id` is non-blank
- top-level `details` is an object
- `details.details` is an object
- nested `details.details.gstin` is non-blank
- returned GSTIN matches submitted GSTIN

HTTP status alone is not enough.

Verification is separate from GST registration status. `gst_status=Active` or `Cancelled` does not determine the verification outcome.

### 8.5 Provider GST data

Available provider fields:

- returned GSTIN
- legal name
- trade name
- GST status
- registration date
- cancellation date
- constitution of business
- nature of business constitution
- taxpayer type
- nature-of-business activities
- state jurisdiction
- central jurisdiction
- Aadhaar verification flag
- Aadhaar verification date
- eKYC verification flag
- field-visit-conducted flag
- e-invoice status
- composition registration
- HSN/SAC goods details
- HSN/SAC service details

### 8.6 GST address availability

The current CrimeScan GSTIN implementation does **not** map or store a separate GST registered address.

The provider response mapping reads registry/legal information and HSN/SAC data only. It does not expose a GST address field and does not change:

- `registeredAddress`
- `operatingAddress`
- provider CIN registered address
- Step 4 address fields

Therefore, whether CrimeScan has an address somewhere in an additional provider response cannot be established from this implementation; no address is available in the implemented GSTIN result contract.

### 8.7 GSTIN database mapping

On success, the existing details row stores:

| GST response field | Entity/database field |
|---|---|
| verification result | `gstinVerificationStatus` / `gstin_verification_status` |
| returned GSTIN | `gstinVerifiedGstin` / `gstin_verified_gstin` |
| `verify_id` | `gstinVerificationReference` / `gstin_verification_reference` |
| successful verification time | `gstinVerifiedAt` / `gstin_verified_at` |
| GST status | `gstinStatus` / `gstin_status` |
| legal name | `gstinLegalName` / `gstin_legal_name` |
| trade name | `gstinTradeName` / `gstin_trade_name` |
| registration date | `gstinRegistrationDate` / `gstin_registration_date` |
| constitution | `gstinConstitutionOfBusiness` / `gstin_constitution_of_business` |
| nature constitution | `gstinNatureOfBusinessConstitution` / `gstin_nature_of_business_constitution` |
| taxpayer type | `gstinTaxpayerType` / `gstin_taxpayer_type` |
| cancellation date | `gstinCancellationDate` / `gstin_cancellation_date` |
| activities | `gstinBusinessActivities` / comma-separated text |
| state jurisdiction | `gstinStateJurisdiction` / `gstin_state_jurisdiction` |
| central jurisdiction | `gstinCentralJurisdiction` / `gstin_central_jurisdiction` |
| Aadhaar flag | `gstinAadhaarVerificationFlag` / `gstin_aadhaar_verification_flag` |
| Aadhaar date | `gstinAadhaarVerificationDate` / `gstin_aadhaar_verification_date` |
| eKYC flag | `gstinEkycVerificationFlag` / `gstin_ekyc_verification_flag` |
| field visit | `gstinFieldVisitConducted` / `gstin_field_visit_conducted` |
| e-invoice status | `gstinEInvoiceStatus` / `gstin_e_invoice_status` |
| composition registration | `gstinCompositionRegistration` / `gstin_composition_registration` |
| goods/service HSN/SAC | `gstinHsnSacDetails` / JSON text |

The service stores HSN/SAC in one JSON text column:

```json
{
  "goods_details": [],
  "service_details": []
}
```

### 8.8 GSTIN change behavior

The save endpoint clears stale GST verification only if the normalized GSTIN is changed.

On verification:

- saved `gstin` is never overwritten
- provider verified GSTIN is stored separately
- CIN data is not overwritten
- Company PAN is not touched
- Step 4 and provider CIN addresses are not touched
- legal/trade provider names do not overwrite the CIN-verified/legal entity name

Submitting a new GSTIN is allowed before final save. On success, its normalized value is retained with its provider verification metadata.

### 8.9 GSTIN failure behavior

On failure, the service:

- persists `gstinVerificationStatus=FAILED`, `PENDING`, `SIMULATED`, or `UNAVAILABLE` based on provider status
- clears stale `gstinVerificationReference`
- does not advance `gstinVerifiedAt`
- does not persist provider GST data
- does not change merchant `gstin`
- does not change CIN/PAN/address

Duplicate verification can update the existing GST verification metadata. It does not create another details row.

## 9. Database structure

### 9.1 `merchant_onboarding`

Entity: `MerchantOnboarding`

Relevant columns:

| Column | Type | Nullable | Purpose |
|---|---|---|---|
| `id` | `BIGINT` | No | Primary key |
| `merchant_id` | `BIGINT` | Yes | Stable merchant owner reference |
| `onboarding_reference` | `VARCHAR(40)` | No | Unique public reference |
| `email` | `VARCHAR(254)` | No | Verified merchant email |
| `mobile` | `VARCHAR(15)` | No | Verified normalized mobile |
| `status` | `VARCHAR(30)` | No | DRAFT/NEEDS_CORRECTION/editability lifecycle |
| `current_step` | `INT` | No | 1–9 |
| `current_stage` | `INT` | No | 1–6 |
| audit/optimistic fields | | No | Created/updated/by, version |

Unique constraints:

- unique `onboarding_reference`

Relevant relationship:

- one parent application to one details row
- one parent application to many directors
- one parent application to many step-progress rows

### 9.2 `merchant_onboarding_details`

Entity: `MerchantOnboardingDetails`

This is the main Step 3 table.

Step 3 CIN, PAN and GST columns:

| Column | Type | Nullable | Purpose |
|---|---|---|---|
| `id` | `BIGINT` | No | Primary key |
| `onboarding_id` | `BIGINT` | No | Unique foreign key to parent |
| `entity_type` | `VARCHAR(50)` | Yes | Merchant-selected constitution |
| `cin_number` | `VARCHAR(21)` | Yes | Merchant CIN/LLPIN/optional registration |
| `legal_entity_name` | `VARCHAR(255)` | Yes | Merchant or provider-updated legal name |
| `incorporation_date` | `DATE` | Yes | Merchant or provider date |
| `company_pan_encrypted` | `VARBINARY(512)` | Yes | AES-256-GCM encrypted company PAN |
| `gstin` | `VARCHAR(15)` | Yes | Merchant-saved GSTIN |
| `registry_verification_status` | `VARCHAR(30)` | Yes | CIN verification outcome |
| `company_status` | `VARCHAR(50)` | Yes | Provider operational status |
| `registry_provider` | `VARCHAR(100)` | Yes | CIN provider name |
| `registry_verified_at` | `DATETIME(6)` | Yes | Last successful CIN verification |
| `registry_verification_reference` | `VARCHAR(100)` | Yes | CrimeScan CIN verify ID |
| `company_registration_number` | `VARCHAR(50)` | Yes | Provider registration number |
| `company_category` | `VARCHAR(100)` | Yes | Provider category |
| `class_of_company` | `VARCHAR(50)` | Yes | Provider class |
| `company_sub_category` | `VARCHAR(100)` | Yes | Provider sub-category |
| `company_email` | `VARCHAR(254)` | Yes | Provider company email |
| `last_balance_sheet_date` | `DATE` | Yes | Provider date |
| `last_agm_date` | `DATE` | Yes | Provider date |
| `authorised_capital` | `VARCHAR(50)` | Yes | Raw provider string |
| `paid_up_capital` | `VARCHAR(50)` | Yes | Raw provider string |
| `industry` | `VARCHAR(255)` | Yes | Provider industry |
| `provider_entity_type` | `VARCHAR(50)` | Yes | Provider entity type |
| `provider_registered_address` | `TEXT` | Yes | Full provider CIN registered address |
| `gstin_verification_status` | `VARCHAR(30)` | Yes | GST verification outcome |
| `gstin_verified_gstin` | `VARCHAR(15)` | Yes | Provider-returned matching GSTIN |
| `gstin_verification_reference` | `VARCHAR(100)` | Yes | CrimeScan GSTIN verify ID |
| `gstin_verified_at` | `DATETIME(6)` | Yes | Last successful GSTIN verification |
| `gstin_status` | `VARCHAR(50)` | Yes | Raw GST registration status |
| `gstin_legal_name` | `VARCHAR(255)` | Yes | Provider GST legal name |
| `gstin_trade_name` | `VARCHAR(255)` | Yes | Provider GST trade name |
| `gstin_registration_date` | `DATE` | Yes | Provider registration date |
| `gstin_constitution_of_business` | `VARCHAR(150)` | Yes | Provider constitution |
| `gstin_nature_of_business_constitution` | `VARCHAR(50)` | Yes | Provider nature |
| `gstin_taxpayer_type` | `VARCHAR(50)` | Yes | Provider taxpayer type |
| `gstin_cancellation_date` | `DATE` | Yes | Provider cancellation date |
| `gstin_business_activities` | `TEXT` | Yes | Comma-separated activities |
| `gstin_state_jurisdiction` | `VARCHAR(255)` | Yes | Provider jurisdiction |
| `gstin_central_jurisdiction` | `VARCHAR(255)` | Yes | Provider jurisdiction |
| `gstin_aadhaar_verification_flag` | `VARCHAR(50)` | Yes | Raw provider flag |
| `gstin_aadhaar_verification_date` | `DATE` | Yes | Provider date |
| `gstin_ekyc_verification_flag` | `VARCHAR(50)` | Yes | Raw provider flag |
| `gstin_field_visit_conducted` | `VARCHAR(50)` | Yes | Raw provider flag |
| `gstin_e_invoice_status` | `VARCHAR(50)` | Yes | Raw provider flag |
| `gstin_composition_registration` | `VARCHAR(50)` | Yes | Raw provider flag |
| `gstin_hsn_sac_details` | `TEXT` | Yes | JSON goods/service details |

Constraints:

- primary key `id`
- unique `onboarding_id`
- foreign key `onboarding_id -> merchant_onboarding.id ON DELETE CASCADE`

Registered address embedded in this table is also used by Step 4:

- `reg_address_line`
- `reg_address_line2`
- `reg_landmark`
- `reg_city`
- `reg_state`
- `reg_pin_code`

The same details table may also contain the Step 4 operating address and later-step fields.

### 9.3 `merchant_onboarding_directors`

Entity: `MerchantOnboardingDirector`

| Column | Type | Nullable | Purpose |
|---|---|---|---|
| `id` | `BIGINT` | No | Primary key |
| `onboarding_id` | `BIGINT` | No | Foreign key |
| `din_number` | `VARCHAR(8)` | Yes | Provider director DIN |
| `full_name` | `VARCHAR(255)` | No | Director name |
| `designation` | `VARCHAR(150)` | Yes | Director designation |
| `appointment_date` | `DATE` | Yes | Appointment date |
| `director_status` | `VARCHAR(50)` | Yes | If provider supplies it |
| `source` | `VARCHAR(50)` | Yes | Provider/source |
| `retrieved_at` | `DATETIME(6)` | Yes | Retrieval timestamp |
| `disqualified_164_2` | `VARCHAR(50)` | Yes | Raw provider value |
| `din_deactivated` | `VARCHAR(50)` | Yes | Raw provider value |

Constraints:

- primary key `id`
- unique `(onboarding_id, din_number)`
- foreign key `onboarding_id -> merchant_onboarding.id ON DELETE CASCADE`
- `full_name` is not nullable

The repository reconciles rather than blindly deletes directors on successful re-verification.

### 9.4 `merchant_onboarding_step_progress`

Entity: `MerchantOnboardingStepProgress`

Step 3 completion writes:

- `step_number=3`
- `step_status=COMPLETED`
- `completed_at`

Unique `(onboarding_id, step_number)` and foreign key to `merchant_onboarding`.

On successful save:

- `currentStep=4`
- `currentStage=3`

CIN verification itself does not complete Step 3 progress. Saving Company Details completes Step 3.

### 9.5 Flyway migrations

Relevant migrations:

- `V6__create_step3_company_details.sql`
- `V7__add_step4_business_address.sql`
- `V13__add_crimescan_cin_verification.sql`
- `V14__add_gstin_verification.sql`
- `V15__add_cin_provider_registered_address.sql`

No new Company PAN verification table or migration exists.

## 10. Response structure

### 10.1 `CompanyDetailsResponse`

Fields:

- `onboardingReference`
- `entityType`
- `cinNumber`
- `legalEntityName`
- `incorporationDate`
- `companyPanMasked`
- `gstin`
- `registryVerificationStatus`
- `companyStatus`
- `registryProvider`
- `registryVerifiedAt`
- `registryVerificationReference`
- `companyRegistrationNumber`
- `companyCategory`
- `classOfCompany`
- `companySubCategory`
- `companyEmail`
- `lastBalanceSheetDate`
- `lastAgmDate`
- `authorisedCapital`
- `paidUpCapital`
- `industry`
- `providerEntityType`
- `directors`
- `completed`

Nested director fields:

- `dinNumber`
- `fullName`
- `designation`
- `appointmentDate`
- `directorStatus`
- `source`
- `retrievedAt`
- `disqualified1642`
- `dinDeactivated`

### 10.2 `GstinVerificationResponse`

Fields:

- `onboardingReference`
- `gstin`
- `gstinVerificationStatus`
- `gstinVerifiedGstin`
- `gstinVerificationReference`
- `gstinVerifiedAt`
- `gstinStatus`
- `gstinLegalName`
- `gstinTradeName`
- `gstinRegistrationDate`
- `gstinConstitutionOfBusiness`
- `gstinNatureOfBusinessConstitution`
- `gstinTaxpayerType`
- `gstinCancellationDate`
- `gstinBusinessActivities`
- `gstinStateJurisdiction`
- `gstinCentralJurisdiction`
- `gstinAadhaarVerificationFlag`
- `gstinAadhaarVerificationDate`
- `gstinEkycVerificationFlag`
- `gstinFieldVisitConducted`
- `gstinEInvoiceStatus`
- `gstinCompositionRegistration`
- `gstinServiceDetails`
- `gstinGoodsDetails`

Each HSN/SAC detail contains:

- `serviceCode`
- `description`

## 11. Validation and error responses

Common HTTP statuses:

| Status | Meaning |
|---|---|
| `400` | Bean validation, invalid CIN/LLPIN/PAN/GSTIN, malformed JSON |
| `401` | Missing or invalid onboarding JWT |
| `403` | Ownership mismatch or access denied |
| `404` | Unknown/unowned onboarding reference |
| `409` | Non-editable status or stale verification state |
| `500` | Unhandled platform error |

Step 3-related business error codes include:

- `INVALID_ENTITY_TYPE`
- `CIN_REQUIRED`
- `INVALID_CIN`
- `LLPIN_REQUIRED`
- `INVALID_LLPIN`
- `REGISTRATION_TOO_LONG`
- `INVALID_PAN`
- `INVALID_GSTIN`
- `VERIFICATION_STATE_CHANGED`
- `ONBOARDING_NOT_EDITABLE`
- `GSTIN_REQUIRED`
- `GSTIN_NOT_SAVED`
- `GSTIN_MISMATCH`
- `UNAUTHENTICATED`
- `ONBOARDING_OWNERSHIP_MISMATCH`

Malformed JSON is handled by the shared exception handler as `MALFORMED_JSON`.

Unknown or unowned references are masked as `404 RESOURCE_NOT_FOUND`.

## 12. Existing Workflow

The actual backend workflow is:

1. Create/onboard application through Step 1.
2. Create or save Step 2 Business Profile.
3. Submit `PUT /company-details` with:
   - entity type
   - CIN/LLPIN/optional identifier
   - legal entity name
   - incorporation date
   - Company PAN
   - optional GSTIN
4. The save operation validates and encrypts, then marks Step 3 complete and advances to Step 4.
5. Optionally call `POST /verify-cin` before or after saving:
   - query includes entity type and identifier
   - backend validates
   - backend calls CrimeScan for private/public limited with valid CIN
   - success persists company/provider data and directors
   - failure persists truthful not-verified status
6. Before GSTIN verification, save Company Details with a valid GSTIN.
7. Call `POST /verify-gstin` with the GSTIN entered in the form. It does not require a prior Company Details `PUT`.
8. The backend calls CrimeScan, stores separate GST verification/provider data, and leaves CIN/PAN/address data separate.
9. Retrieve with `GET /company-details`.

The backend sequence does not require CIN verification before the Step 3 save request. It also does not require GSTIN verification before the save request.

CIN verification can occur after saving, and a re-verification can overwrite provider fields after save. GSTIN verification also requires the details row to exist but does not affect Step 3 progress.

## 13. Important behaviour and edge cases

### 13.1 Duplicate save

Repeated `PUT`:

- updates one details row
- does not create duplicate details
- updates Step 3 progress rather than creating duplicate progress

### 13.2 Duplicate CIN verification

Repeated CIN verification:

- reconciles directors
- updates existing values
- does not blindly delete directors
- does not duplicate DIN records

### 13.3 CIN modification

Changing CIN in the save API resets only CIN-related verification/provider metadata.

The old verification ID and timestamp are cleared. GSTIN and PAN are preserved. A re-verification is required to restore CIN verification.

### 13.4 PAN modification

Changing Company PAN in save:

- overwrites only the encrypted Company PAN
- does not perform a live provider verification
- does not reset CIN or GSTIN verification

### 13.5 GSTIN modification

Changing GSTIN in save:

- clears GST verification metadata
- does not reset CIN verification
- requires a separate GSTIN verification call

### 13.6 Provider failure

Provider failure:

- never marks verification `VERIFIED`
- never persists provider success data
- never deletes existing directors
- never advances `registryVerifiedAt` or `gstinVerifiedAt`

### 13.7 Missing provider fields

Missing/null provider fields remain `null` or empty lists. The implementation does not invent:

- director DIN
- director status
- disqualification status
- false/No values
- capital or dates
- GST address

### 13.8 Concurrent verification

CIN verification rechecks state after the provider call and rejects stale state with `409`.

GSTIN verification rechecks ownership and editability after the provider call under a transaction. Successful metadata is associated with the requested onboarding reference and never transferred to another reference.

### 13.9 Draft editing

Save and verification operations require `DRAFT` or `NEEDS_CORRECTION`.

`SUBMITTED`, `UNDER_REVIEW`, `APPROVED`, and `REJECTED` are not editable.

## 14. Final findings

### A. Existing functionality

Implemented and documented:

- Step 3 save/update
- Step 3 retrieval
- entity type and PAN/GSTIN format validation
- CIN/LLPIN save validation
- CrimeScan CIN verification
- CIN provider data persistence
- CIN director reconciliation
- Company PAN AES-256-GCM encryption
- CrimeScan GSTIN verification
- GSTIN provider metadata persistence
- GSTIN HSN/SAC persistence
- Step 3 progress completion
- progression to current Step 4/Stage 3
- identifier-change reset behavior
- DRAFT/NEEDS_CORRECTION edit restrictions

### B. Existing API contracts

- `PUT /api/v1/onboarding/{onboardingReference}/company-details`
- `GET /api/v1/onboarding/{onboardingReference}/company-details`
- `POST /api/v1/onboarding/{onboardingReference}/company-details/verify-cin`
- `POST /api/v1/onboarding/{onboardingReference}/company-details/verify-gstin`

No Company PAN verification endpoint exists.

### C. Database persistence

Persisted:

- merchant entity type
- CIN/LLPIN/optional registration
- legal entity name
- incorporation date
- encrypted Company PAN
- merchant GSTIN
- CIN verification outcome/provider metadata
- CIN provider company metadata
- CIN provider registered address
- GSTIN verification outcome/provider metadata
- GST HSN/SAC metadata
- director records

Full PAN is not persisted in plaintext.

### D. Provider integration status

**CrimeScan CIN**

- implemented
- live provider configuration supported
- missing credentials yield `UNAVAILABLE`
- no live calls are performed by this audit

**CrimeScan GSTIN**

- implemented
- separate from CIN
- live provider configuration supported
- missing credentials yield `UNAVAILABLE`
- no GST address mapping exists

**Bharat Information Company PAN**

- not implemented for company PAN
- only the authorized signatory PAN integration exists in Step 5

### E. Missing functionality

Genuinely missing or not implemented:

- live Company PAN verification endpoint
- Company PAN provider verification status
- Company PAN provider request/response IDs
- GSTIN address retrieval/storage in the implemented GSTIN contract
- public/master-data endpoint for entity types
- live CIN provider support for LLPIN verification
- separate live CIN/LLPIN verification for other entity types

The Step 3 frontend must therefore treat CIN, GSTIN and PAN verification capabilities separately.

### F. Frontend integration guidance

Recommended existing flow:

1. Load the six backend entity-type enum values in the frontend.
2. For private/public limited, require and submit a 21-character CIN.
3. For LLP, submit a valid LLPIN.
4. For sole proprietorship, partnership and trust/NGO, make registration optional.
5. Submit Step 3 using `PUT /company-details`.
6. Optionally call `verify-cin` for private/public limited entities.
7. Map provider CIN data into the form:
   - legal entity name
   - incorporation date
   - provider status
   - registration/company category/class/subcategory
   - capital and dates
   - company email
   - directors
8. If user changes CIN:
   - repeat save
   - repeat `verify-cin`
9. Submit optional GSTIN in the save payload.
10. Call `verify-gstin` directly after entering GSTIN, then call `PUT /company-details` with the final form values.
11. Map GSTIN response fields separately from CIN fields.
12. Do not map GSTIN provider legal/trade name onto the CIN company legal name unless the frontend intentionally presents it separately.
13. Display Company PAN as masked only. Do not expect a full PAN or live company-PAN verification result.
14. Use `GET /company-details` to retrieve saved values and progress.

Example Step 3 save request:

```json
{
  "entityType": "PRIVATE_LIMITED",
  "cinNumber": "U72900MH2021PTC358912",
  "legalEntityName": "RTTMT Technologies Private Limited",
  "incorporationDate": "2021-04-14",
  "companyPan": "<valid-company-PAN>",
  "gstin": "27AAACA7823K1Z5"
}
```

The frontend should submit exact enum codes and exact CIN/LLPIN/GST/PAN formats.

### G. Questions requiring clarification

1. Is live Company PAN verification intended to be added to Step 3, or should Company PAN remain format-validated until a later KYC step?
2. Should LLP use CrimeScan CIN verification when a provider supports LLPIN, or must LLP remain a manual/save-only identifier with the current provider?
3. Does CrimeScan expose a GST registered address in fields outside the implementation's current GSTIN contract?
4. Should `companyStatus` be displayed as provider operational status and not verification status?
5. Should the provider-returned CIN legal name and incorporation date remain authoritative after successful verification, or should merchant-entered values remain editable?
