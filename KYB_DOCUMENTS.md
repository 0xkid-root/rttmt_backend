# RTTMT Step 6 KYB Documents & UBO Backend Audit

**Audit type:** Read-only source review. The report documents source and existing tests; no tests or API calls were run. No result is runtime-verified.

## 1. Summary

- **12 distinct HTTP method/route mappings** are implemented: five document routes and seven UBO/declaration routes. Replacement uses the upload route; there is no separate replacement endpoint. **SOURCE-DEFINED**
- All five limited-company frontend document types are supported. Four are required; the GST certificate is required when a GSTIN is recorded. Other entity types have their own requirements. **SOURCE-DEFINED**
- Files are stored outside MySQL through the configured ImageKit or local provider. MySQL stores document metadata and a storage key. **SOURCE-DEFINED**
- UBO PAN is normalized, encrypted, and fingerprinted for duplicate detection. Responses contain a fixed mask, not PAN. **SOURCE-DEFINED**
- Step 6 completion requires applicable documents and, except for sole proprietorship, at least one UBO or an explicit consistent no-single-individual declaration. Completion advances to Step 7. Step 6 recomputation does not check Step 5 completion. **SOURCE-DEFINED**
- The ownership interceptor protects application-specific onboarding routes, including document and KYB routes. Some `DocumentService` comments describe an older ownership limitation; the current interceptor/guard applies the owner check. **SOURCE-DEFINED**

Evidence labels: **SOURCE-DEFINED** = confirmed in source/configuration/migration; **TEST-COVERED** = supported by an existing test; **INFERRED** = derived but not runtime-confirmed; **RUNTIME-VERIFIED** = exercised against a running backend. This audit has no runtime-verified findings.

## 2. Endpoint inventory

All application-specific routes require an `ONBOARDING_ACCESS` Bearer JWT. The ownership interceptor checks the onboarding reference against the authenticated merchant. Missing, unowned, or foreign references resolve as 404. **SOURCE-DEFINED**

For JSON requests:

```http
Authorization: Bearer {{accessToken}}
Accept: application/json
Content-Type: application/json
```

For multipart, send Authorization and Accept; let Postman set the multipart content type and boundary.

| Method and route | Controller method | Request | Success response |
|---|---|---|---|
| `POST /api/v1/onboarding/{onboardingReference}/documents` | `DocumentController.upload` | multipart `documentType`, optional `signatoryId`, `file` | 200 `ApiResponse<DocumentResponse>` |
| `GET /api/v1/onboarding/{onboardingReference}/documents` | `DocumentController.list` | none | 200 `ApiResponse<List<DocumentResponse>>` |
| `GET /api/v1/onboarding/{onboardingReference}/documents/{documentId}` | `DocumentController.getMetadata` | none | 200 `ApiResponse<DocumentResponse>` |
| `GET /api/v1/onboarding/{onboardingReference}/documents/{documentId}/content` | `DocumentController.download` | none | 200 binary `Resource`, inline disposition |
| `DELETE /api/v1/onboarding/{onboardingReference}/documents/{documentId}` | `DocumentController.delete` | none | 200 `ApiResponse<Void>` |
| `POST /api/v1/onboarding/{onboardingReference}/kyb/ubos` | `KybController.addUbo` | JSON `UboRequest` | 200 `ApiResponse<UboResponse>` |
| `GET /api/v1/onboarding/{onboardingReference}/kyb/ubos` | `KybController.listUbos` | none | 200 `ApiResponse<List<UboResponse>>` |
| `GET /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}` | `KybController.getUbo` | none | 200 `ApiResponse<UboResponse>` |
| `PUT /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}` | `KybController.updateUbo` | JSON `UboRequest` | 200 `ApiResponse<UboResponse>` |
| `DELETE /api/v1/onboarding/{onboardingReference}/kyb/ubos/{uboId}` | `KybController.deleteUbo` | none | 200 `ApiResponse<Void>` |
| `GET /api/v1/onboarding/{onboardingReference}/kyb/total-holding` | `KybController.totalHolding` | none | 200 `ApiResponse<BigDecimal>` |
| `PUT /api/v1/onboarding/{onboardingReference}/kyb/no-single-individual?value={true\|false}` | `KybController.noSingleIndividual` | required Boolean query parameter `value` | 200 `ApiResponse<Void>` |

There is no separate document replacement mapping and no signed-URL endpoint. ImageKit signed URL generation is internal; content is returned through the backend. **SOURCE-DEFINED**

Known business error statuses include 400 for invalid input/entity-document mismatches, 404 for missing resources, 409 for non-editable onboarding or duplicate UBO PAN, and 503 for storage failures. Exact error JSON comes from the shared exception handling and should be confirmed during runtime testing. **SOURCE-DEFINED**

## 3. Document types, requirements, and validation

The shared validator accepts files up to 5 MiB; rejects empty files, unsupported extensions, traversal-like filenames, signature mismatches, and unsupported declared MIME types. Accepted extensions: `pdf`, `png`, `jpg`, `jpeg`, `webp`. Accepted MIME types: `application/pdf`, `image/png`, `image/jpeg`, `image/webp`. MIME is detected from content for stored metadata. **SOURCE-DEFINED**

| Entity | Required document identifiers | Optional/conditional |
|---|---|---|
| Private/public limited | `COMPANY_CERTIFICATE_OF_INCORPORATION`, `COMPANY_MOA_AOA`, `BOARD_RESOLUTION_AUTHORIZED_SIGNATORY`, `COMPANY_PAN` | `COMPANY_GST_REGISTRATION` is required if a Step 3 GSTIN is present |
| LLP | `LLP_CERTIFICATE_OF_INCORPORATION`, `LLP_AGREEMENT`, `LLP_AUTHORIZATION`, `LLP_PAN` | `COMPANY_GST_REGISTRATION` required if GSTIN is present |
| Partnership | `PARTNERSHIP_REGISTRATION_CERTIFICATE`, `PARTNERSHIP_DEED`, `PARTNERSHIP_AUTHORIZATION`, `PARTNERSHIP_PAN` | `COMPANY_GST_REGISTRATION` required if GSTIN is present |
| Sole proprietorship | `PROPRIETORSHIP_REGISTRATION`, `PROPRIETORSHIP_DECLARATION` | `COMPANY_GST_REGISTRATION` required if GSTIN is present |
| Trust/NGO | `TRUST_DEED`, `TRUST_BYLAWS`, `TRUSTEE_RESOLUTION`, `TRUST_PAN` | `TRUST_TAX_PROOF` |

The five limited-company frontend types are supported. Product aliases `COI`, `MOA_AOA`, `BOARD_RESOLUTION`, and `GST_CERTIFICATE` map to canonical stored enum names. Other aliases in `DocumentType.from`: `LLP_COI`, `ROF_CERTIFICATE`, `FIRM_PAN`, `PROPRIETORSHIP_REG_DOC`, `PROPRIETOR_DECLARATION`, and `TRUST_DEED_OR_REG`. **SOURCE-DEFINED**

Replacement is by another POST for the same onboarding and document type. Multiple distinct types are supported; one current record per type is intended. Uploaded KYB documents are marked `verification_status=UNAVAILABLE`; no document-verification provider is implemented. **SOURCE-DEFINED**

Step 6 completion uses saved GSTIN presence, not GST verification status, and counts only documents with `upload_status=UPLOADED`. **SOURCE-DEFINED**

## 4. Storage and access controls

New upload provider is configured by `rttmt.storage.provider` (default `imagekit`). Reads/deletes use the provider recorded on each document; null historical provider values are treated as local. **SOURCE-DEFINED**

- Local storage root is configured by `rttmt.document.storage.root`, default `storage/private`. Keys use sanitized onboarding/type segments and a UUID filename. Resolved paths are constrained beneath the configured root.
- ImageKit uploads are marked private and use server-side credentials. Content retrieval builds a short-lived signed URL internally and streams bytes through the backend; the URL is not returned to the caller.
- MySQL stores metadata and generated storage key, not file bytes. Original filename is sanitized metadata and is not used as a path.
- Replacement stores the new asset before old deletion. Old assets are deleted after DB commit; rollback cleanup attempts to delete the new asset.
- Delete removes the provider asset before deleting the row; provider failure leaves the row and returns a service error.
- The inspected code does not establish encryption at rest. Do not assume local or provider encryption settings from this source audit.

`OnboardingOwnershipWebConfig` registers an interceptor for `/api/v1/onboarding/**` except application creation. It obtains merchant identity from the validated principal and performs an owner-scoped lookup before the controller is invoked. **SOURCE-DEFINED**

## 5. UBO rules and PAN handling

The request DTO is:

```json
{
  "directorId": null,
  "fullName": "Example Beneficial Owner",
  "personalPan": "ABCDE1234F",
  "ownershipPercentage": 25.5,
  "pep": false
}
```

This PAN is fabricated documentation data only. Fields: optional `directorId`; required nonblank `fullName` up to 255 chars; required `personalPan` matching `[A-Za-z]{5}[0-9]{4}[A-Za-z]`; required percentage from 0 through 100 inclusive; Boolean `pep`. **SOURCE-DEFINED**

`merchant_onboarding_ubo` stores onboarding ID, optional director ID, full name, AES-encrypted PAN bytes, keyed HMAC-SHA-256 PAN fingerprint, ownership percentage, and PEP declaration. PAN is normalized before encryption/fingerprinting; it is never returned. Response field `panMasked` is a fixed mask. The unique index on `(onboarding_id, pan_fingerprint)` supports duplicate rejection within an application. **SOURCE-DEFINED**

Totals may be below 100%; there is no equality-to-100 rule. Each owner must be 0–100 and aggregate ownership must not exceed 100. Duplicate PAN is rejected; update excludes the current row. **SOURCE-DEFINED; TEST-COVERED**

A director link is optional. When provided, the director must belong to the same onboarding. Manual UBO entry is supported without a director. The service does not require a verified director. **SOURCE-DEFINED**

No-single-individual thresholds default to 10% for private/public limited and trust/NGO, 15% for LLP/partnership. A holder exactly at the threshold conflicts with the declaration. These are application policy values, not a universal legal interpretation. Sole proprietorship has no separate UBO requirement; UBO operations are rejected as not applicable. **SOURCE-DEFINED; TEST-COVERED**

## 6. Completion and progression

Step 6 becomes complete when all documents required for the saved entity/GSTIN state are uploaded and the UBO condition is satisfied. Sole proprietorship has UBO marked N/A; other entities require at least one UBO or a valid explicit no-single-individual declaration. Completing Step 6 sets its status/timestamp and advances to Step 7 when current step is at or before Step 6. If data later becomes incomplete while current step is beyond Step 6, it rolls back to Step 6. **SOURCE-DEFINED**

The Step 6 recomputation method does not test Step 5 completion or CIN verification. This establishes that Step 6’s own progress logic has no such dependency; it does not establish that final submission or every later step accepts incomplete Step 5. **SOURCE-DEFINED / INFERRED**

## 7. Privacy-safe database verification SQL

Use placeholders. Do not select or print PAN ciphertext or PAN values.

```sql
SELECT d.id, d.document_type, d.document_category, d.original_filename,
       d.mime_type, d.file_size, d.upload_status, d.verification_status,
       d.uploaded_at, d.storage_provider
FROM merchant_onboarding_documents d
JOIN merchant_onboarding o ON o.id = d.onboarding_id
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>'
ORDER BY d.document_type;
```

```sql
SELECT u.id, u.director_id, u.full_name, u.ownership_percentage, u.is_pep,
       (u.pan_number_encrypted IS NOT NULL) AS pan_ciphertext_present,
       (u.pan_fingerprint IS NOT NULL) AS pan_fingerprint_present
FROM merchant_onboarding_ubo u
JOIN merchant_onboarding o ON o.id = u.onboarding_id
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>'
ORDER BY u.id;
```

```sql
SELECT COALESCE(SUM(u.ownership_percentage), 0.00) AS total_ownership_percentage
FROM merchant_onboarding_ubo u
JOIN merchant_onboarding o ON o.id = u.onboarding_id
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>';
```

```sql
SELECT o.current_step, o.current_stage, p.step_number, p.step_status, p.completed_at
FROM merchant_onboarding o
LEFT JOIN merchant_onboarding_step_progress p
  ON p.onboarding_id = o.id AND p.step_number = 6
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>';
```

```sql
SELECT d.no_single_individual_holds_threshold
FROM merchant_onboarding_details d
JOIN merchant_onboarding o ON o.id = d.onboarding_id
WHERE o.onboarding_reference = '<ONBOARDING_REFERENCE>';
```

## 8. Postman guide

Examples below are documentation only; none were executed. Use a test merchant and fabricated personal data. Never put real PANs, JWTs, refresh tokens, credentials, or merchant personal data into shared collections.

Environment variables: `baseUrl`, `onboardingReference`, `accessToken`, `documentId`, `uboId`.

### Upload

```http
POST {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/documents
Authorization: Bearer {{accessToken}}
Accept: application/json
```

Set Body to form-data:

| Key | Type | Example |
|---|---|---|
| `documentType` | Text | `COMPANY_CERTIFICATE_OF_INCORPORATION` |
| `file` | File | a permitted file no larger than 5 MiB |

For a limited company repeat with `COMPANY_MOA_AOA`, `BOARD_RESOLUTION_AUTHORIZED_SIGNATORY`, `COMPANY_PAN`, and, if GSTIN is recorded, `COMPANY_GST_REGISTRATION`.

A successful response has the following shape (values illustrative):

```json
{
  "success": true,
  "message": "Operation completed successfully",
  "data": {
    "id": 123,
    "onboardingId": 456,
    "signatoryId": null,
    "documentType": "COMPANY_CERTIFICATE_OF_INCORPORATION",
    "documentCategory": "KYB",
    "originalFilename": "example.pdf",
    "contentType": "application/pdf",
    "fileSize": 12345,
    "uploadStatus": "UPLOADED",
    "verificationStatus": "UNAVAILABLE",
    "uploadedAt": "2026-12-13T00:00:00Z"
  },
  "timestamp": "2026-12-13T00:00:00Z",
  "traceId": "example"
}
```

The response does not expose a storage key or URL. Null-valued properties may be omitted.

### Replace, list, inspect, download, delete

Replace by repeating the upload POST with the same `documentType` and a new file.

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/documents
Authorization: Bearer {{accessToken}}
Accept: application/json
```

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/documents/{{documentId}}
Authorization: Bearer {{accessToken}}
Accept: application/json
```

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/documents/{{documentId}}/content
Authorization: Bearer {{accessToken}}
```

The content route returns bytes rather than the JSON envelope.

```http
DELETE {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/documents/{{documentId}}
Authorization: Bearer {{accessToken}}
Accept: application/json
```

### UBO operations

```http
POST {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/ubos
Authorization: Bearer {{accessToken}}
Accept: application/json
Content-Type: application/json
```

```json
{
  "directorId": null,
  "fullName": "Example Beneficial Owner",
  "personalPan": "ABCDE1234F",
  "ownershipPercentage": 25.5,
  "pep": false
}
```

The PAN is fabricated and for documentation only.

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/ubos
Authorization: Bearer {{accessToken}}
Accept: application/json
```

```http
PUT {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/ubos/{{uboId}}
Authorization: Bearer {{accessToken}}
Accept: application/json
Content-Type: application/json
```

Use the same JSON fields for update; PAN must be submitted again and is not returned.

```http
GET {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/total-holding
Authorization: Bearer {{accessToken}}
Accept: application/json
```

```http
PUT {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/no-single-individual?value=true
Authorization: Bearer {{accessToken}}
Accept: application/json
```

```http
DELETE {{baseUrl}}/api/v1/onboarding/{{onboardingReference}}/kyb/ubos/{{uboId}}
Authorization: Bearer {{accessToken}}
Accept: application/json
```

### Suggested negative and progression checks

These are proposed tests only, not executed: wrong-entity document type, unsupported extension, mismatched signature, traversal filename, empty file, over-5-MiB upload, invalid PAN, percentage below 0/above 100, duplicate PAN, foreign director ID, aggregate above 100, threshold-conflicting declaration, and missing/expired/cross-merchant access token. Complete required documents and UBO/declaration, inspect progression; then delete required data and confirm reevaluation/rollback.

## 9. Existing tests and evidence

Tests were inspected but not run:

- `KybDocumentRequirementsTest`: entity requirement matrix, conditional GST certificate, optional trust proof, wrong-entity document rejection. **TEST-COVERED**
- `KybServiceTest`: PAN encryption/normalization, invalid PAN/ownership, partial and excessive totals, declaration conflicts/boundaries, completion/progression/rollback, sole-proprietorship behavior, entity-specific docs, duplicate PAN, and director linking. **TEST-COVERED**
- Related existing test files: `DocumentTypeTest`, `DocumentValidatorTest`, `DocumentReplacementTransactionTest`, `DocumentServiceSignatoryAndDeleteTest`, `DocumentMultipartConfigTest`, `OnboardingOwnershipIntegrationTest`. Their existence is confirmed; not every assertion was reviewed. **SOURCE-DEFINED**

## 10. Implementation status

| Feature | Existing implementation | Missing functionality | Status |
|---|---|---|---|
| Limited-company document types | All five product types supported | None identified in this matrix | Implemented |
| Entity-specific requirements | Company, LLP, partnership, sole prop, trust/NGO | None identified in Step 6 matrix | Implemented |
| Upload/replacement | One POST; replacement by same type | No separate replacement route | Implemented |
| Metadata and content | List, metadata, protected backend download | No public/signed-URL API | Implemented |
| Document verification | Honest `UNAVAILABLE` status | Automated verification provider | Not implemented |
| Storage | ImageKit and local providers | Runtime config/provider availability unverified | Provider dependency |
| UBO CRUD | Create/list/get/update/delete | None identified | Implemented |
| PAN protection | AES encryption, keyed fingerprint, masked response | Runtime key configuration/rotation unverified | Implemented |
| Director association | Optional same-onboarding link | No requirement for director link | Implemented |
| Declaration | Explicit route and consistency validation | No external verification shown | Implemented |
| Step 6 progression | Recomputed based on docs + UBO | Step 5 not checked by Step 6 recomputation | Implemented |
| Runtime behavior | Not exercised | Requires API/provider testing | Requires runtime testing |

## 11. Files inspected

- `src/main/java/com/rttmt/modules/document/controller/DocumentController.java`
- `src/main/java/com/rttmt/modules/document/service/DocumentService.java`
- `src/main/java/com/rttmt/modules/document/validation/DocumentValidator.java`
- `src/main/java/com/rttmt/modules/document/enums/DocumentType.java`
- `src/main/java/com/rttmt/modules/document/dto/DocumentResponse.java`
- `src/main/java/com/rttmt/modules/document/entity/MerchantOnboardingDocument.java`
- `src/main/java/com/rttmt/modules/document/repository/MerchantOnboardingDocumentRepository.java`
- `src/main/java/com/rttmt/modules/document/storage/FileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/LocalFileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/ImageKitFileStorageService.java`
- `src/main/java/com/rttmt/modules/document/storage/ImageKitProperties.java`
- `src/main/java/com/rttmt/modules/onboarding/controller/KybController.java`
- `src/main/java/com/rttmt/modules/onboarding/service/KybService.java`
- `src/main/java/com/rttmt/modules/onboarding/service/kyb/KybDocumentRequirements.java`
- `src/main/java/com/rttmt/modules/onboarding/service/kyb/KybOwnershipPolicy.java`
- `src/main/java/com/rttmt/modules/onboarding/entity/MerchantOnboardingUBO.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipWebConfig.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipInterceptor.java`
- `src/main/java/com/rttmt/modules/onboarding/security/OnboardingOwnershipGuard.java`
- `src/main/java/com/rttmt/shared/security/SecurityConfig.java`
- Migrations: `V8__create_step5_signatory_and_documents.sql`, `V9__add_step6_ubo.sql`, `V17__add_document_storage_provider.sql`, `V22__add_ubo_pan_fingerprint.sql`, `V26__add_onboarding_merchant_ownership.sql`.
- Tests listed in section 9.

## 12. Postman readiness and runtime limitation

Use an editable onboarding reference owned by the token’s merchant, ensure the selected type matches the persisted entity, and account for GSTIN-dependent certificate requirements. Verify configured storage provider and credentials in the intended environment. No requests or tests were run, and provider behavior is not runtime-verified.
