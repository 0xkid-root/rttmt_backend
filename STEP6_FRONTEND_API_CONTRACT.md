# RTTMT Step 6 Frontend API Contract Audit

**Scope:** Source inspection only. No Java, schema, migration, or business logic was changed. No tests or HTTP requests were run. Examples are contract examples, not runtime observations.

## Evidence labels

- **SOURCE-CONFIRMED**: directly visible in source, configuration, or migration.
- **INFERRED**: expected from framework/serialization behavior but not exercised against a running service.
- **TEST-COVERED**: existing tests assert the behavior; tests were not run for this audit.
- **RUNTIME-VERIFIED**: actually exercised against a running backend. None in this audit.

## Authentication and common response

Application-specific `/api/v1/onboarding/{reference}/...` endpoints require `Authorization: Bearer <ONBOARDING_ACCESS JWT>`. `SecurityConfig` requires the `ONBOARDING_ACCESS` authority; the `OnboardingOwnershipInterceptor` applies to `/api/v1/onboarding/**` other than application creation. `OnboardingOwnershipGuard` obtains merchant identity from the authenticated principal and returns 404 for unknown, unowned, or another merchant's application. **SOURCE-CONFIRMED**

JSON endpoints use `ApiResponse<T>` with fields `success`, `message`, `data`, `error`, `timestamp`, `traceId`; null fields are omitted (`NON_NULL`). Successful controller methods below return HTTP 200. Error body/status is handled centrally; exact error JSON should be checked against `GlobalExceptionHandler` and runtime. **SOURCE-CONFIRMED / INFERRED**

## A. KYB Documents

Controller: `DocumentController`, base route `/api/v1/onboarding/{onboardingReference}/documents`. DTO: `DocumentResponse` (`Long id`, `Long onboardingId`, `Long signatoryId`, `String documentType`, `String documentCategory`, `String originalFilename`, `String contentType`, `Long fileSize`, `DocumentUploadStatus uploadStatus`, `DocumentVerificationStatus verificationStatus`, `Instant uploadedAt`). Storage key, file bytes, and URL are not in this DTO. **SOURCE-CONFIRMED**

A representative metadata object (sample values):

```json
{
  "id": 71,
  "onboardingId": 12,
  "signatoryId": null,
  "documentType": "COMPANY_CERTIFICATE_OF_INCORPORATION",
  "documentCategory": "KYB",
  "originalFilename": "sample.pdf",
  "contentType": "application/pdf",
  "fileSize": 12345,
  "uploadStatus": "UPLOADED",
  "verificationStatus": "UNAVAILABLE",
  "uploadedAt": "2026-12-14T10:00:00Z"
}
```

### 1. Upload — `POST /api/v1/onboarding/{onboardingReference}/documents`

Controller method: `DocumentController.upload`; service: `DocumentService.upload`; request is multipart form-data, not JSON:

- `documentType` (required text)
- `file` (required file)
- `signatoryId` (optional text; only relevant for signatory KYC types; KYB linkage is optional)

Successful response is HTTP 200, `ApiResponse<DocumentResponse>`:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "id": 71,
    "onboardingId": 12,
    "documentType": "COMPANY_CERTIFICATE_OF_INCORPORATION",
    "documentCategory": "KYB",
    "originalFilename": "sample.pdf",
    "contentType": "application/pdf",
    "fileSize": 12345,
    "uploadStatus": "UPLOADED",
    "verificationStatus": "UNAVAILABLE",
    "uploadedAt": "2026-12-14T10:00:00Z"
  },
  "timestamp": "2026-12-14T10:00:01Z",
  "traceId": "sample-trace"
}
```

`id` is the document ID (`Long`, JSON number); document type is `documentType`; filename is `originalFilename`; detected MIME is `contentType`. On Step 6 upload the verification status is set to `UNAVAILABLE` (no document verification provider). Upload requires an editable onboarding. Entity-inappropriate KYB types return a business 400 when entity type is known. File checks: non-empty, maximum 5 MiB, extension in PDF/PNG/JPG/JPEG/WEBP, no traversal-like filename, matching content signature, and declared MIME (when present) in PDF/PNG/JPEG/WEBP. **SOURCE-CONFIRMED**

Replacement has no separate route: POST the same onboarding and `documentType` again. The service uploads the new asset, replaces that type's database row transactionally, and deletes old asset(s) only after commit; rollback cleanup attempts to remove the new asset. **SOURCE-CONFIRMED**

### 2. List — `GET /api/v1/onboarding/{onboardingReference}/documents`

Controller: `DocumentController.list`; service: `DocumentService.list`; no request body. HTTP 200, `ApiResponse<List<DocumentResponse>>`:

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": [{
    "id": 71,
    "onboardingId": 12,
    "documentType": "COMPANY_CERTIFICATE_OF_INCORPORATION",
    "documentCategory": "KYB",
    "originalFilename": "sample.pdf",
    "contentType": "application/pdf",
    "fileSize": 12345,
    "uploadStatus": "UPLOADED",
    "verificationStatus": "UNAVAILABLE",
    "uploadedAt": "2026-12-14T10:00:00Z"
  }],
  "timestamp": "2026-12-14T10:00:01Z",
  "traceId": "sample-trace"
}
```

### 3. Metadata — `GET /api/v1/onboarding/{onboardingReference}/documents/{documentId}`

Controller: `DocumentController.getMetadata`; service: `DocumentService.getMetadata`; `{documentId}` binds to `Long`. HTTP 200 and the same `ApiResponse<DocumentResponse>` structure as upload. A document not belonging to that onboarding is not found. **SOURCE-CONFIRMED**

### 4. Content — `GET /api/v1/onboarding/{onboardingReference}/documents/{documentId}/content`

Controller: `DocumentController.download`; service: `DocumentService.download`; `{documentId}` binds to `Long`. HTTP 200 with a binary `Resource`, not `ApiResponse` JSON. Controller sets `Content-Type: application/octet-stream` and `Content-Disposition: inline; filename="<sanitized resource filename>"`. No attachment disposition or URL is returned. **SOURCE-CONFIRMED**

### 5. Delete — `DELETE /api/v1/onboarding/{onboardingReference}/documents/{documentId}`

Controller: `DocumentController.delete`; service: `DocumentService.delete`; `{documentId}` is `Long`; no body. HTTP 200 response uses message `Document deleted successfully`; because null fields are omitted, `data` may be absent:

```json
{
  "success": true,
  "message": "Document deleted successfully",
  "timestamp": "2026-12-14T10:00:01Z",
  "traceId": "sample-trace"
}
```

Application must be editable. Provider file is deleted before DB row. Storage deletion failure returns 503 and retains row; missing document returns 404. Deleting a KYB doc triggers Step 6 reevaluation. **SOURCE-CONFIRMED**

### Document enums and type behavior

Upload status enum: `PENDING`, `UPLOADED`, `FAILED`. Verification enum: `NOT_STARTED`, `PENDING`, `VERIFIED`, `FAILED`, `UNAVAILABLE`. Step 6 upload sets `UPLOADED` and `UNAVAILABLE`. Limited-company canonical types: `COMPANY_CERTIFICATE_OF_INCORPORATION`, `COMPANY_MOA_AOA`, `BOARD_RESOLUTION_AUTHORIZED_SIGNATORY`, `COMPANY_PAN`, `COMPANY_GST_REGISTRATION`. **SOURCE-CONFIRMED**

## B. UBO

Controller: `KybController`, base `/api/v1/onboarding/{onboardingReference}/kyb`. Request DTO: nested record `KybController.UboRequest`; response DTO: nested record `KybController.UboResponse`. Create/update body fields exactly:

```json
{
  "directorId": 44,
  "fullName": "Example Beneficial Owner",
  "personalPan": "ABCDE1234F",
  "ownershipPercentage": 25.50,
  "pep": false
}
```

Fabricated example only. `directorId` is nullable `Long`; full name nonblank/max 255; PAN nonblank and pattern `[A-Za-z]{5}[0-9]{4}[A-Za-z]`; percentage required from 0 to 100 inclusive; `pep` primitive Boolean (default false if omitted by Jackson). Service also trims/validates name, normalizes PAN, validates ownership total, checks duplicates, and requires editable application for mutations. **SOURCE-CONFIRMED**

Response DTO properties: `Long id`, `Long directorId`, `String fullName`, `String panMasked`, `BigDecimal ownershipPercentage`, `boolean pep`. PAN itself is never returned; `panMasked` is the constant `XXXXXXXXX` (not the last PAN digits). **SOURCE-CONFIRMED**

Example response object:

```json
{
  "id": 21,
  "directorId": 44,
  "fullName": "Example Beneficial Owner",
  "panMasked": "XXXXXXXXX",
  "ownershipPercentage": 25.50,
  "pep": false
}
```

### 1. Create — `POST /api/v1/onboarding/{onboardingReference}/kyb/ubos`

Method `KybController.addUbo`, request `UboRequest`, response `ApiResponse<UboResponse>`, HTTP 200. Calls `KybService.addUbo`. Creates row, encrypts normalized PAN, fingerprints it, then reconciles ownership and Step 6 progress. Duplicate PAN in same onboarding yields HTTP 409 (`DUPLICATE_UBO_PAN`); invalid request/owner/director applicability and ownership produce 400; non-editable onboarding 409. **SOURCE-CONFIRMED**

### 2. List — `GET /api/v1/onboarding/{onboardingReference}/kyb/ubos`

Method `KybController.listUbos`; no body; HTTP 200 `ApiResponse<List<UboResponse>>`. Items have the response object above. **SOURCE-CONFIRMED**

### 3. Get — `GET /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}`

Method `KybController.getUbo`; `{uboId}` is `Long`; HTTP 200 `ApiResponse<UboResponse>`. UBO lookup is scoped by onboarding ID; missing/cross-application ID returns 404. **SOURCE-CONFIRMED**

### 4. Update — `PUT /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}`

Method `KybController.updateUbo`; `{uboId}` is `Long`; full `UboRequest` required; HTTP 200 `ApiResponse<UboResponse>`. Repeats validation and duplicate check excluding that UBO, then recalculates progress. **SOURCE-CONFIRMED**

### 5. Delete — `DELETE /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}`

Method `KybController.deleteUbo`; `{uboId}` is `Long`; no body; HTTP 200 with message `UBO removed`, null data omitted. Recalculates Step 6; if UBO was required and there is no valid declaration, step may become incomplete. **SOURCE-CONFIRMED**

### 6. Total — `GET /api/v1/onboarding/{onboardingReference}/kyb/total-holding`

Method `KybController.totalHolding`; service computes sum server-side (2 decimal scale); HTTP 200 `ApiResponse<BigDecimal>`. `data` is a JSON number, not an object:

```json
{"success":true,"message":"Operation completed successfully","data":25.50,"timestamp":"2026-12-14T10:00:01Z","traceId":"sample-trace"}
```

Empty total is zero. Totals below 100 are permitted; aggregate above 100 is rejected on ownership-changing operations. **SOURCE-CONFIRMED; TEST-COVERED**

### 7. No-single-individual declaration — `PUT /api/v1/onboarding/{onboardingReference}/kyb/no-single-individual?value={boolean}`

Method `KybController.noSingleIndividual`; required query parameter parses as primitive boolean; no JSON body; HTTP 200. Calls `setNoSingleIndividualDeclaration`, saves details flag and recomputes progress. Response message is `Declaration saved`, null `data` omitted. If true conflicts with any declared ownership at or above configured threshold, responds 400 (`DECLARATION_CONFLICT`). Sole proprietorship is UBO-not-applicable and the declaration operation rejects. **SOURCE-CONFIRMED; TEST-COVERED**

Per-owner 0–100 is inclusive; aggregate may not exceed 100, but need not equal 100. Duplicate PAN is detected with keyed HMAC fingerprint per onboarding; duplicate is conflict. Defaults for declaration threshold are 10% private/public limited and trust/NGO; 15% LLP/partnership, configurable in properties. These are application rules. **SOURCE-CONFIRMED**

## C. MCA/CIN directors

There is no standalone directors endpoint. Directors are included in Step 3 Company Details response from:

- `GET /api/v1/onboarding/{onboardingReference}/company-details` (`CompanyDetailsController.getCompanyDetails`)
- `POST /api/v1/onboarding/{onboardingReference}/company-details/verify-cin?entityType=...&cinNumber=...` (`CompanyDetailsController.verifyCin`)

Both return `ApiResponse<CompanyDetailsResponse>`, whose `directors` property is a list of `CompanyDetailsResponse.DirectorResponse`. Director response fields are `dinNumber`, `fullName`, `designation`, `appointmentDate`, `directorStatus`, `source`, `retrievedAt`, `disqualified1642`, `dinDeactivated`. **SOURCE-CONFIRMED**

Important ID distinction: this response DTO does **not** expose the persistence row's numeric director `id`. It exposes `dinNumber` (String). `KybController.UboRequest.directorId` expects a nullable **Long database entity ID**, not DIN. Thus the current GET company-details response alone does not give the numeric value required for UBO linkage. No dedicated director retrieval route was found. **SOURCE-CONFIRMED**

On successful CIN provider verification, `CompanyDetailsService.persistVerification` persists provider directors via `persistDirectors`; `MerchantOnboardingDirector` rows have numeric generated `id`, onboarding relation, DIN, name, and source metadata. Failed verification does not overwrite/delete prior valid directors. UBO association resolves `directorId` through director repository and rejects a director belonging to another onboarding. **SOURCE-CONFIRMED**

## D. Step 6 completion, progress, and review

`KybService.recomputeStep6Progress` sets step number 6 status `COMPLETED` and `completedAt` when all entity-specific required docs are `UPLOADED` and the UBO condition holds. Otherwise status is `IN_PROGRESS`. Completion advances `currentStep` to 7 and `currentStage` to 5 if current step is at or before 6. If later data becomes incomplete, it rolls current step/stage back to step 6/stage 4. Step constants: 6 maps stage 4; 7 maps stage 5. **SOURCE-CONFIRMED; TEST-COVERED**

The Step 6 service does not validate or require Step 5 completion for its own advancement. However final submission has independent guards and requires all steps 1–8 complete, including Step 5. **SOURCE-CONFIRMED**

No standalone Step Progress endpoint was found in inspected controllers. The frontend can read progress from:

`GET /api/v1/onboarding/{onboardingReference}/review`

Controller `OnboardingReviewController.review`, service `OnboardingReviewService.getReview`, response `ApiResponse<ReviewResponse>` (read-only). `ReviewResponse.stepProgress` is a list of `{stepNumber, stepStatus, completedAt}`; authoritative Step 6 completion check is the entry with `stepNumber: 6` and `stepStatus: "COMPLETED"`. Also returned `currentStep` and `currentStage` are navigation position; do not infer completion solely from those values. **SOURCE-CONFIRMED**

Step 6 section is `sections.kybDocuments`, with fields: `corporateKybStatus`, company-specific booleans (`certificateOfIncorporation`, `moaAoa`, `boardResolution`, `companyPan`, `gstRegistrationCertificate`), `kybDocuments`, `beneficialOwnerSummary`, `numberOfDeclaredUbos`, `totalUboHolding`, `noSingleIndividualHoldsThreshold`, `ubos`, `entityType`, `companySpecificDocumentFlagsApplicable`, `documentRequirements`. Each requirement item has `documentType`, `label`, `required`, `uploaded`. For non-company entity types, use `documentRequirements`; company booleans are marked not applicable. **SOURCE-CONFIRMED**

Illustrative review excerpt (other review fields omitted here; actual response also contains them):

```json
{
  "success": true,
  "data": {
    "onboardingReference": "RTTMT-ONB-EXAMPLE",
    "currentStep": 7,
    "currentStage": 5,
    "completion": {"completedSteps": 6, "totalSteps": 9, "canSubmit": false, "missingItems": []},
    "sections": {
      "kybDocuments": {
        "corporateKybStatus": "UNAVAILABLE",
        "certificateOfIncorporation": true,
        "moaAoa": true,
        "boardResolution": true,
        "companyPan": true,
        "gstRegistrationCertificate": true,
        "kybDocuments": [],
        "beneficialOwnerSummary": {"numberOfDeclaredUbos": 1, "totalHolding": 100.00, "noSingleIndividualHoldsThreshold": false},
        "numberOfDeclaredUbos": 1,
        "totalUboHolding": 100.00,
        "noSingleIndividualHoldsThreshold": false,
        "ubos": [{"id": 21, "fullName": "Example Beneficial Owner", "panMasked": "XXXXXXXXX", "ownershipPercentage": 100.00, "pep": false, "directorId": null}],
        "entityType": "PRIVATE_LIMITED",
        "companySpecificDocumentFlagsApplicable": true,
        "documentRequirements": []
      }
    },
    "stepProgress": [{"stepNumber": 6, "stepStatus": "COMPLETED", "completedAt": "2026-12-14T10:00:00Z"}]
  }
}
```

Example is illustrative only; dates/IDs/values are fake. In the actual review DTO, null-valued fields are omitted due `@JsonInclude(NON_NULL)`. Arrays and fields should be interpreted from the record definitions. **SOURCE-CONFIRMED / INFERRED**

`GET /review` computes `completion.canSubmit` from editable lifecycle and missing Steps 1–8, not just `currentStep`. `POST /api/v1/onboarding/{reference}/submit` request DTO `SubmitRequest` requires both `declarationAccepted: true` and `authorizedSignatoryConfirmation: true`. Submit rechecks lifecycle, all missing items and progress 1–8, signatory consistency, then atomically marks submitted. Failure can be 400 (`SUBMISSION_INCOMPLETE` / declarations) or 409 (lifecycle). Response DTO is `SubmitResponse`; submission response is not the Step 6 completion signal. **SOURCE-CONFIRMED**

## E. Relevant classes and files inspected

- `modules/document/controller/DocumentController.java`
- `modules/document/dto/DocumentResponse.java`
- `modules/document/service/DocumentService.java`
- `modules/document/validation/DocumentValidator.java`
- `modules/document/enums/DocumentType.java`, `DocumentUploadStatus.java`, `DocumentVerificationStatus.java`
- `modules/onboarding/controller/KybController.java`
- `modules/onboarding/controller/CompanyDetailsController.java`
- `modules/onboarding/dto/response/CompanyDetailsResponse.java`
- `modules/onboarding/entity/MerchantOnboardingDirector.java`
- `modules/onboarding/service/companydetails/CompanyDetailsService.java`
- `modules/onboarding/service/KybService.java`
- `modules/onboarding/service/kyb/KybDocumentRequirements.java`, `KybOwnershipPolicy.java`
- `modules/onboarding/controller/OnboardingReviewController.java`
- `modules/onboarding/service/OnboardingReviewService.java`
- `modules/onboarding/dto/response/ReviewResponse.java`, `SubmitResponse.java`
- `modules/onboarding/dto/request/SubmitRequest.java`
- `modules/onboarding/OnboardingSteps.java`
- `shared/response/ApiResponse.java`
- `shared/security/SecurityConfig.java`
- `modules/onboarding/security/OnboardingOwnershipWebConfig.java`, `OnboardingOwnershipInterceptor.java`, `OnboardingOwnershipGuard.java`
- Related tests: `KybServiceTest`, `KybDocumentRequirementsTest`, `DocumentValidatorTest`, `DocumentReplacementTransactionTest`, `OnboardingOwnershipIntegrationTest` (inspected in prior Step 6 audit; not run now).

## Unresolved frontend integration point

The UBO request requires numeric `directorId`, but the available company-details directors response only exposes `dinNumber`, not the persisted numeric ID. Therefore the current source does not provide a direct response contract for converting a CIN director choice to the UBO `directorId`. Confirm how the frontend obtains that database ID before relying on director association. No route or property has been invented here.
