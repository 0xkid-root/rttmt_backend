# RTTMT — Complete Merchant Onboarding Database Architecture

**Project:** Real-Time Transaction Monitoring & Threat Intelligence Platform (RTTMT)  
**Module:** Merchant Onboarding  
**Database:** MySQL  
**Backend:** Java 21, Spring Boot, Spring Data JPA, Hibernate  
**Database Migration:** Flyway  
**Architecture:** Relational Database + JPA Entities + Embedded Value Objects + One-to-Many Relationships

**Document Type:** Database Architecture & Implementation Specification  
**Status:** Proposed architecture for implementation

---

# 1. Project Overview

RTTMT is a Real-Time Transaction Monitoring & Threat Intelligence Platform. Its merchant onboarding module collects and verifies merchant information before the merchant can be approved and activated on the platform.

The onboarding process collects:

- Account contact details and OTP verification.
- Business profile and operating information.
- Company registration and statutory identifiers.
- MCA-retrieved director information.
- Registered and operating business addresses.
- Authorized signatory details and individual KYC.
- Company KYB documents.
- Ultimate Beneficial Ownership (UBO) information.
- Settlement bank account details.
- Compliance and policy declarations.
- Final application review and submission.

The database must support progressive saving, application recovery, multiple directors, multiple authorized signatories, multiple beneficial owners, document replacement, verification tracking and application review.

## 1.1 Main objectives

1. Create a merchant onboarding application.
2. Verify email and mobile numbers using existing OTP modules.
3. Save information step by step.
4. Retrieve company/director information using CIN through an integrated data provider.
5. Display retrieved directors in subsequent onboarding steps.
6. Support multiple authorized signatories.
7. Support multiple beneficial owners.
8. Save individual KYC and company KYB documents.
9. Save settlement account details.
10. Save compliance declarations.
11. Allow applicants to save drafts and resume later.
12. Submit the completed application for review.
13. Maintain application status and step completion independently.
14. Keep submitted application information separate from the eventual approved merchant record.

**Important:** A merchant onboarding application is not the same as an approved merchant. The onboarding application should exist independently until the review and approval process is completed.

# 2. Actual RTTMT Onboarding Flow

The supplied UI has six stages and nine individual steps.

| Stage | Step | Section | Main information |
|---|---:|---|---|
| 1 | 1 | Account Verification | Email, mobile and OTP verification |
| 2 | 2 | Business Profile | Business name, category, website, description and transaction forecast |
| 3 | 3 | Company Details | Entity type, CIN, company name, incorporation date, PAN, GSTIN and directors |
| 3 | 4 | Business Address | Registered office and operating office addresses |
| 4 | 5 | KYC Verification | Authorized signatory, personal PAN, Aadhaar and individual documents |
| 4 | 6 | KYB Documents | Company documents and UBO declaration |
| 5 | 7 | Settlement Account | Settlement bank account |
| 6 | 8 | Compliance & Policies | Regulatory declarations and policy acknowledgements |
| 6 | 9 | Review & Submit | Review all information and submit application |

The frontend stage number and backend step number must be stored separately.

Example:

```text
current_stage = 4
current_step  = 5
```

This represents the applicant being in the KYC & KYB stage, on Step 5.

# 3. Final Database Architecture

The recommended initial architecture uses seven new onboarding tables, alongside the existing OTP tables.

## 3.1 Existing tables

| Existing table/module | Responsibility |
|---|---|
| Email OTP table | Email OTP generation and verification |
| Mobile OTP table | MSG91 mobile OTP generation and verification |

These modules already exist in RTTMT and should remain independent.

## 3.2 New onboarding tables

| No. | Table | Responsibility |
|---:|---|---|
| 1 | merchant_onboarding | Main application and lifecycle |
| 2 | merchant_onboarding_details | Business, company, address, bank and compliance details |
| 3 | merchant_onboarding_directors | Company directors retrieved through CIN |
| 4 | merchant_onboarding_signatories | Authorized signatories and KYC information |
| 5 | merchant_onboarding_ubo | Multiple beneficial owners |
| 6 | merchant_onboarding_documents | KYC and KYB document metadata |
| 7 | merchant_onboarding_step_progress | Completion status of all nine steps |

The design intentionally does not create one database table for every screen.

## 3.3 Overall relationship

```text
                    merchant_onboarding
                            |
           +----------------+------------------+
           |                |                  |
           | 1:1            | 1:N              | 1:N
           |                |                  |
           v                v                  v
 merchant_onboarding   onboarding_       onboarding_ubo
      _details          directors
                            |
                            | 1:N
                            v
                       onboarding_
                       signatories

                    merchant_onboarding
                            |
                +-----------+-----------+
                |           |           |
                | 1:N       | 1:N       | 1:N
                v           v           v
             documents   step_progress  (future
                                         history)
```

A signatory may reference a director. A beneficial owner may also reference a director. However, being a director does not automatically mean that the person is an owner or authorized signatory.

# 4. Table 1 — merchant_onboarding

## Purpose

This is the master table of the onboarding system.

One record represents one merchant onboarding application.

It stores:

- Application reference.
- Primary contact information.
- Email and mobile verification timestamps.
- Application lifecycle status.
- Current onboarding stage and step.
- Submission timestamp.
- Creation and update timestamps.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_reference | VARCHAR(40) | Unique public application reference |
| email | VARCHAR(254) | Applicant email |
| mobile | VARCHAR(15) | Normalized mobile number |
| email_verified_at | DATETIME(6) NULL | Email verification timestamp |
| mobile_verified_at | DATETIME(6) NULL | Mobile verification timestamp |
| status | VARCHAR(30) | Application lifecycle status |
| current_stage | INT | Current stage, 1–6 |
| current_step | INT | Current step, 1–9 |
| submitted_at | DATETIME(6) NULL | Submission timestamp |
| created_at | DATETIME(6) | Creation timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

## Application reference

Do not expose the internal database ID as the public application identifier.

Example:

```text
Internal ID: 1
Public Reference: RTTMT-ONB-XXXXXXXX
```

Generate a unique reference using a secure random identifier and enforce a unique database constraint.

## Email and mobile verification

The existing OTP modules remain responsible for:

- OTP generation.
- OTP delivery.
- Expiry and cooldown.
- Attempt limits.
- OTP verification.
- Provider verification.

After successful verification, the onboarding service updates:

```text
email_verified_at
mobile_verified_at
```

Do not copy OTP values into the master application table.

The onboarding service should verify that the successful OTP belongs to the same contact information recorded against the application.

## Application status

Use an enum or controlled set of values:

```text
DRAFT
SUBMITTED
UNDER_REVIEW
NEEDS_CORRECTION
APPROVED
REJECTED
```

Do not use the current step as the application status.

# 5. Table 2 — merchant_onboarding_details

## Purpose

This table stores the principal information entered in the onboarding form.

It follows the useful design approach from the old Atmoon `BusinessProfile` entity.

The RTTMT entity will use:

- `@Entity` for the database table.
- `@Embedded` for reusable value objects.
- `@AttributeOverrides` for multiple address objects.
- Separate child entities for information that can have multiple records.

## 5.1 Step 2 — Business Profile fields

Based on the supplied Business Profile screenshot:

| Field | Suggested database column |
|---|---|
| Business / Brand / Operating Name | business_name |
| Business Category | business_category |
| Industry Subcategory | business_subcategory |
| Website URL | website_url |
| Mobile App URL | mobile_app_url |
| Detailed Business Description | business_description |
| Expected Monthly Volume | expected_monthly_volume |
| Average Transaction Value | average_transaction_value |

Recommended types:

```text
business_name               VARCHAR(255)
business_category           VARCHAR(150)
business_subcategory        VARCHAR(150)
website_url                 VARCHAR(500)
mobile_app_url              VARCHAR(500)
business_description        TEXT
expected_monthly_volume     VARCHAR(50)
average_transaction_value   DECIMAL(15,2)
```

Store the actual category and volume values consistently. If the UI uses values such as `TIER_3`, store that code rather than relying on the display label.

## 5.2 Step 3 — Company Details fields

Based on the Company Details screenshot:

| Field | Suggested database column |
|---|---|
| Business Constitution / Entity Type | entity_type |
| CIN | cin_number |
| Legal Entity Name | legal_entity_name |
| Date of Incorporation | incorporation_date |
| Company PAN | company_pan_encrypted |
| GSTIN | gstin |

Recommended types:

```text
entity_type             VARCHAR(50)
cin_number              VARCHAR(21)
legal_entity_name       VARCHAR(255)
incorporation_date      DATE
company_pan_encrypted   VARBINARY(512)
gstin                   VARCHAR(15)
```

The actual encrypted PAN column type and length must be selected according to the chosen encryption format and key-management strategy.

Do not store the company PAN as unprotected plain text.

### MCA company retrieval

When the applicant enters CIN:

1. Validate the CIN format.
2. Call the configured company-data provider.
3. Retrieve available company information.
4. Retrieve director information when the provider supports it.
5. Save the company information in the details record.
6. Save director records in `merchant_onboarding_directors`.
7. Display the returned directors in the frontend.

The supplied UI shows MCA retrieval as simulated. A real provider/API integration must be configured before describing the returned information as live MCA-verified data.

# 6. Table 3 — merchant_onboarding_directors

## Purpose

This table stores all directors retrieved using the company's CIN.

Your screenshot shows two directors:

| Director | DIN | Designation |
|---|---|---|
| Aditya Vikram Rao | 08472910 | Managing Director & CEO |
| Priya S. Sharma | 09124855 | Director & CFO |

The screen also displays appointment dates and company status.

The database must support any number of directors returned by the provider.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_id | BIGINT | FK to merchant_onboarding |
| din_number | VARCHAR(8) | Director Identification Number |
| full_name | VARCHAR(255) | Director name |
| designation | VARCHAR(150) | Director designation |
| appointment_date | DATE NULL | Appointment date |
| director_status | VARCHAR(50) | Retrieved status |
| source | VARCHAR(50) | Source/provider |
| retrieved_at | DATETIME(6) | Retrieval timestamp |
| created_at | DATETIME(6) | Creation timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

Recommended constraint:

```sql
UNIQUE (onboarding_id, din_number)
```

## Example

```text
Application: RTTMT-ONB-001

Director 1:
DIN: 08472910
Name: Aditya Vikram Rao
Designation: Managing Director & CEO

Director 2:
DIN: 09124855
Name: Priya S. Sharma
Designation: Director & CFO
```

The frontend can retrieve these records again in Step 5 and Step 6.

## Important

Do not create columns such as:

```text
director1_name
director2_name
director3_name
```

One-to-many records are the correct relational design.

# 7. Table 4 — merchant_onboarding_signatories

## Purpose

This table stores the authorized signatories selected by the applicant.

Your Step 5 screenshot shows:

- Select a signatory from MCA-retrieved directors.
- Full legal name.
- Designation.
- Official corporate email.
- Signatory mobile.
- Personal PAN.
- Aadhaar information.
- PAN verification.
- Aadhaar verification.
- KYC document uploads.

A company can have multiple authorized signatories. The database must support this.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_id | BIGINT | FK to onboarding |
| director_id | BIGINT NULL | Optional FK to retrieved director |
| full_name | VARCHAR(255) | Signatory legal name |
| designation | VARCHAR(150) | Company designation |
| email | VARCHAR(254) | Official email |
| mobile_number | VARCHAR(15) | Signatory mobile |
| pan_number_encrypted | VARBINARY(512) | Encrypted PAN |
| aadhaar_reference | VARCHAR(255) NULL | Secure provider reference or approved masked value |
| pan_verification_status | VARCHAR(30) | PAN verification state |
| aadhaar_verification_status | VARCHAR(30) | Aadhaar verification state |
| kyc_status | VARCHAR(30) | Overall KYC state |
| verified_at | DATETIME(6) NULL | Verification timestamp |
| created_at | DATETIME(6) | Creation timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

The actual field length for encrypted data must match your encryption implementation.

## Relationship

```text
merchant_onboarding
        |
        | 1:N
        v
merchant_onboarding_directors
        |
        | optional reference
        v
merchant_onboarding_signatories
```

A signatory may be selected from the retrieved director list.

However, do not assume that every authorized signatory must be a director. If your business rules permit a non-director signatory, `director_id` should remain nullable.

## Verification status

Use independent status fields, for example:

```text
PENDING
IN_PROGRESS
VERIFIED
FAILED
```

Do not mark KYC verified simply because the applicant entered PAN or Aadhaar information.

# 8. Table 5 — merchant_onboarding_ubo

## Purpose

This table stores multiple Ultimate Beneficial Owners.

Your Step 6 screenshot shows:

- Add Beneficial Owner.
- Add from MCA Registry Verified Directors.
- No Single Individual Holds 10% declaration.
- Declared Owners.
- Full Legal Name.
- Personal PAN.
- Holding percentage.
- PEP status.

The screenshot shows two declared owners:

| Owner | Holding |
|---|---:|
| Aditya Vikram Rao | 62.5% |
| Pooja Singhania | 25% |
| Total | 87.5% |

The database must support multiple owners independently.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_id | BIGINT | FK to onboarding |
| director_id | BIGINT NULL | Optional director reference |
| full_name | VARCHAR(255) | Owner legal name |
| pan_number_encrypted | VARBINARY(512) | Encrypted personal PAN |
| ownership_percentage | DECIMAL(5,2) | Percentage holding |
| is_pep | BOOLEAN | PEP declaration |
| created_at | DATETIME(6) | Creation timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

## UBO declaration

Store the no-single-individual ownership declaration separately in `merchant_onboarding_details`:

```text
no_single_individual_holds_threshold BOOLEAN
```

This represents the checkbox shown in the UI.

## Important distinctions

The following concepts must remain separate:

**Director:** A person returned by company/director records through CIN.

**Authorized Signatory:** A person authorized to act on behalf of the company and selected for KYC.

**Beneficial Owner:** A natural person whose ownership or control is declared for UBO compliance.

One person may be both a director and beneficial owner. That does not mean the database should merge the two records.

Apply the actual applicable regulatory threshold and verification rules through compliance configuration. Do not hardcode the screenshot's 10% threshold as a universal legal rule without confirming the current regulatory requirements for the merchant type.

# 9. Table 6 — merchant_onboarding_documents

## Purpose

This table stores metadata for uploaded KYC and KYB documents.

Do not store file binaries directly in MySQL.

Use private object storage or another secure file-storage service and save the storage reference in MySQL.

## Step 5 — Individual KYC documents

Your KYC screenshot includes:

- Aadhaar Card Front.
- Aadhaar Card Back.
- Signatory PAN Card.
- Address Proof.

## Step 6 — Company KYB documents

Your KYB screenshot includes:

- Certificate of Incorporation (COI).
- MOA.
- AOA.
- Board Resolution for Authorized Signatory.
- Company PAN.
- GST Registration Certificate (REG-06).
- UBO Declaration.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_id | BIGINT | FK to onboarding |
| signatory_id | BIGINT NULL | Related KYC signatory |
| ubo_id | BIGINT NULL | Related beneficial owner |
| document_type | VARCHAR(100) | Document identifier |
| document_category | VARCHAR(50) | KYC, KYB, ownership |
| file_name | VARCHAR(255) | Original file name |
| storage_key | VARCHAR(500) | Private storage reference |
| mime_type | VARCHAR(100) | File MIME type |
| file_size | BIGINT | File size |
| verification_status | VARCHAR(30) | Verification status |
| uploaded_at | DATETIME(6) | Upload timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

Company-level documents can have null `signatory_id` and `ubo_id`.

Individual documents should be associated with the correct signatory or owner.

## Document replacement

When a user replaces a document:

1. Save the new file in private storage.
2. Update or version the document metadata.
3. Preserve the previous document's audit information.
4. Ensure the current document is clearly identifiable.

For regulated review workflows, retaining document history is preferable to silently overwriting the previous record.

# 10. Step 4 — Address Design

Your UI collects:

1. Principal / Registered Office Address.
2. Operating / Physical Office Location.

Follow the Atmoon approach using an embeddable value object.

## Address.java

```java
package com.rttmt.modules.onboarding.entity;

import jakarta.persistence.Embeddable;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Embeddable
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Address {

    private String houseBuildingFloor;

    private String addressLine;

    private String pinCode;

    private String city;

    private String state;

    private String country;
}
```

## Registered address

```java
@Embedded
@AttributeOverrides({
    @AttributeOverride(
        name = "houseBuildingFloor",
        column = @Column(name = "reg_house_floor")
    ),
    @AttributeOverride(
        name = "addressLine",
        column = @Column(name = "reg_address_line")
    ),
    @AttributeOverride(
        name = "pinCode",
        column = @Column(name = "reg_pin_code")
    ),
    @AttributeOverride(
        name = "city",
        column = @Column(name = "reg_city")
    ),
    @AttributeOverride(
        name = "state",
        column = @Column(name = "reg_state")
    ),
    @AttributeOverride(
        name = "country",
        column = @Column(name = "reg_country")
    )
})
private Address registeredAddress;
```

## Operating address

Use the same `Address` class with `opr_` column prefixes.

Both address objects are saved in the same `merchant_onboarding_details` table.

Example:

| reg_city | reg_pin_code | opr_city | opr_pin_code |
|---|---|---|---|
| Lucknow | 226010 | Lucknow | 226001 |

There is no need for separate address tables for the current UI.

# 11. Step 7 — Settlement Bank Details

Your current onboarding flow collects a settlement bank account.

Initially, use an embedded object, following the old Atmoon `BankDetails` design.

## BankDetails.java

```java
package com.rttmt.modules.onboarding.entity;

import jakarta.persistence.Embeddable;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

@Embeddable
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BankDetails {

    private String bankFullName;

    private String bankAccountNumber;

    private String bankIfsc;
}
```

Inside `MerchantOnboardingDetails`:

```java
@Embedded
private BankDetails bankDetails;
```

The bank account number must be encrypted at rest and masked in API responses.

If multiple settlement accounts are introduced later, move the accounts to a separate child entity/table.

# 12. Step 8 — Compliance & Policies

Your sidebar confirms that Compliance & Policies is a separate onboarding step.

Store submitted declarations and acknowledgements as structured information.

Initial fields can include:

- AML declaration.
- Regulatory acknowledgement.
- Terms and conditions acceptance.
- Policy acceptance.
- Accepted policy version.
- Acceptance timestamp.

These can initially be fields in `merchant_onboarding_details`.

If you later need a complete record of each declaration and policy version, introduce a dedicated compliance declaration table.

# 13. Table 7 — merchant_onboarding_step_progress

## Purpose

This table tracks the completion status of all nine onboarding steps.

The application master table stores the current position. This table stores the status of each individual step.

## Recommended columns

| Column | MySQL type | Description |
|---|---|---|
| id | BIGINT | Primary key |
| onboarding_id | BIGINT | FK to onboarding |
| step_number | INT | Step number 1–9 |
| step_status | VARCHAR(30) | Completion status |
| completed_at | DATETIME(6) NULL | Completion timestamp |
| updated_at | DATETIME(6) | Last update timestamp |

Recommended unique constraint:

```sql
UNIQUE (onboarding_id, step_number)
```

Possible step statuses:

```text
NOT_STARTED
IN_PROGRESS
COMPLETED
```

## Example

| Step | Status |
|---:|---|
| 1 | COMPLETED |
| 2 | COMPLETED |
| 3 | COMPLETED |
| 4 | COMPLETED |
| 5 | IN_PROGRESS |
| 6 | NOT_STARTED |
| 7 | NOT_STARTED |
| 8 | NOT_STARTED |
| 9 | NOT_STARTED |

The backend must calculate completion from persisted and validated information. Do not trust the frontend to declare a step complete without server-side validation.

# 14. Application Lifecycle

Application status and onboarding progress are independent.

## Application statuses

| Status | Meaning |
|---|---|
| DRAFT | Application is being completed |
| SUBMITTED | Applicant has submitted the application |
| UNDER_REVIEW | Application is under review |
| NEEDS_CORRECTION | Applicant must correct information |
| APPROVED | Application approved |
| REJECTED | Application rejected |

Example:

```text
status        = DRAFT
current_stage = 4
current_step  = 5
```

The application is still a draft, and the applicant is on Step 5.

A readiness condition can be calculated before submission. It does not need to be an additional application status.

# 15. Step-by-Step Data Persistence Strategy

Save data progressively instead of waiting until the final Submit button.

| Step | Destination | Backend responsibility |
|---:|---|---|
| 1 | merchant_onboarding + OTP modules | Save contacts and update verification timestamps |
| 2 | merchant_onboarding_details | Save business profile |
| 3 | merchant_onboarding_details + directors | Save company data and retrieved directors |
| 4 | merchant_onboarding_details | Save registered and operating addresses |
| 5 | signatories + documents | Save selected signatories, KYC information and files |
| 6 | UBO + documents | Save beneficial owners, declarations and KYB documents |
| 7 | merchant_onboarding_details | Save settlement account |
| 8 | merchant_onboarding_details | Save compliance declarations |
| 9 | All related records | Retrieve, validate and submit application |

## Saving rules

1. Save each section after successful backend validation.
2. Allow an applicant to leave and resume.
3. Do not create duplicate details records for the same application.
4. Update the relevant child records when directors, signatories or owners are added or removed.
5. Revalidate dependent information when CIN, entity type or another important value changes.
6. Do not allow ordinary editing after submission.
7. Implement a correction workflow for applications that require changes.
8. Update step progress only after successful persistence.
9. Use database transactions when saving related information that must succeed or fail together.

# 16. Review & Submit API Behaviour

The Review & Submit screen should retrieve all saved information.

Conceptually:

```text
merchant_onboarding
    |
    +-- merchant_onboarding_details
    |
    +-- merchant_onboarding_directors
    |
    +-- merchant_onboarding_signatories
    |
    +-- merchant_onboarding_ubo
    |
    +-- merchant_onboarding_documents
    |
    +-- merchant_onboarding_step_progress
```

Before submission, validate:

- Email and mobile verification.
- Business profile information.
- Company registration details.
- Required addresses.
- Signatory KYC information.
- Required KYB documents.
- UBO declarations and ownership information.
- Settlement account.
- Compliance declarations.
- All required onboarding steps.

On successful submission:

```text
status       = SUBMITTED
submitted_at = current timestamp
```

Do not duplicate all onboarding data into another review table just for displaying the review page.

# 17. Java Package Structure

Follow the existing RTTMT package conventions.

```text
com.rttmt.modules.onboarding
│
├── controller
│
├── dto
│   ├── request
│   └── response
│
├── entity
│   ├── MerchantOnboarding.java
│   ├── MerchantOnboardingDetails.java
│   ├── Address.java
│   ├── BankDetails.java
│   ├── MerchantOnboardingDirector.java
│   ├── MerchantOnboardingSignatory.java
│   ├── MerchantOnboardingUbo.java
│   ├── MerchantOnboardingDocument.java
│   └── MerchantOnboardingStepProgress.java
│
├── repository
│
├── service
│
├── exception
│
└── util
```

Keep the existing modules unchanged:

```text
com.rttmt.modules.onboarding.emailotp
com.rttmt.modules.onboarding.mobileotp
com.rttmt.integration.msg91
```

Use separate request and response DTOs. Do not expose JPA entities directly through public APIs.

# 18. Database Relationships and Constraints

## merchant_onboarding

- Primary key on `id`.
- Unique constraint on `onboarding_reference`.
- Index on `status`.
- Index on `email`.
- Index on `mobile`.
- Index on `created_at`.

Do not automatically make email and mobile globally unique without confirming whether one applicant can create multiple business applications.

## merchant_onboarding_details

- Primary key on `id`.
- Unique constraint on `onboarding_id`.
- Foreign key to `merchant_onboarding.id`.

## merchant_onboarding_directors

- Foreign key to `merchant_onboarding.id`.
- Unique constraint on `(onboarding_id, din_number)`.

## merchant_onboarding_signatories

- Foreign key to `merchant_onboarding.id`.
- Optional foreign key to `merchant_onboarding_directors.id`.

## merchant_onboarding_ubo

- Foreign key to `merchant_onboarding.id`.
- Optional foreign key to `merchant_onboarding_directors.id`.

## merchant_onboarding_documents

- Foreign key to `merchant_onboarding.id`.
- Optional foreign keys to signatory and UBO records.

## merchant_onboarding_step_progress

- Foreign key to `merchant_onboarding.id`.
- Unique constraint on `(onboarding_id, step_number)`.

Use InnoDB and `utf8mb4`.

# 19. Security Requirements

RTTMT handles sensitive company, identity and banking information.

The implementation must follow these requirements:

1. Encrypt personal PAN and company PAN at rest.
2. Encrypt bank account numbers at rest.
3. Follow applicable Aadhaar storage and processing requirements; prefer provider references and approved masked information.
4. Never log OTPs or MSG91 authentication tokens.
5. Never expose full PAN or bank account numbers in ordinary API responses.
6. Store uploaded files in private storage.
7. Validate MIME type, file size and actual file content.
8. Restrict each applicant to their own application.
9. Restrict sensitive document access to authorized users.
10. Prevent normal editing after submission.
11. Record sensitive changes and verification decisions in an audit trail.
12. Keep encryption keys outside the source code and database.

# 20. Flyway Migration Strategy

The existing OTP migrations must remain unchanged.

Assuming V1 and V2 are the currently applied migrations, the proposed sequence is:

```text
src/main/resources/db/migration/

V1__initial_schema.sql
V2__create_mobile_otp_table.sql

V3__create_merchant_onboarding_table.sql
V4__create_merchant_onboarding_details_table.sql
V5__create_merchant_onboarding_directors_table.sql
V6__create_merchant_onboarding_signatories_table.sql
V7__create_merchant_onboarding_ubo_table.sql
V8__create_merchant_onboarding_documents_table.sql
V9__create_merchant_onboarding_step_progress_table.sql
```

Confirm the actual Flyway schema history before choosing migration numbers.

Use:

```properties
spring.jpa.hibernate.ddl-auto=validate
```

Flyway owns schema changes. Hibernate validates the entity mappings.

Do not use `ddl-auto=update` as the production migration strategy.

# 21. Implementation Sequence

Implement the module in this order:

| Phase | Implementation |
|---:|---|
| 1 | Finalize all Step 1–9 form fields |
| 2 | Create MerchantOnboarding entity |
| 3 | Create MerchantOnboardingDetails and embedded classes |
| 4 | Create Flyway migrations for the core tables |
| 5 | Implement application creation and retrieval |
| 6 | Integrate existing email and mobile OTP verification |
| 7 | Implement company/CIN retrieval and director persistence |
| 8 | Implement authorized signatory persistence |
| 9 | Implement UBO persistence |
| 10 | Implement document metadata and private storage |
| 11 | Implement settlement bank persistence |
| 12 | Implement step progress and progressive saving |
| 13 | Implement resume application |
| 14 | Implement Review & Submit |
| 15 | Implement application review and correction workflows |

Do not modify working OTP modules unnecessarily.

# 22. Final Architecture Decisions

| Requirement | Final approach |
|---|---|
| Main application | merchant_onboarding |
| Main form information | merchant_onboarding_details |
| Email OTP | Existing separate module |
| Mobile OTP | Existing separate module |
| CIN company information | merchant_onboarding_details |
| Retrieved directors | Separate directors table |
| Authorized signatories | Separate signatories table |
| Multiple beneficial owners | Separate UBO table |
| Registered address | Embedded Address |
| Operating address | Embedded Address |
| Settlement bank account | Embedded BankDetails initially |
| KYC documents | Document metadata table |
| KYB documents | Document metadata table |
| Compliance | Details table initially |
| Step progress | Separate progress table |
| Review | Retrieve existing records |
| Submission | Update master application lifecycle |
| Schema management | Flyway |
| ORM | Spring Data JPA / Hibernate |
| Database | MySQL |

# 23. Important Decisions Before Production

The architecture is suitable as the initial database design, but the following business and integration rules must be confirmed before production implementation:

1. Which CIN/company-data provider will supply actual director information?
2. Can a company select multiple authorized signatories?
3. What exact signatory types are allowed, including non-director signatories?
4. What ownership threshold and UBO verification rules apply to each merchant category?
5. Can a merchant submit multiple settlement accounts, or only one?
6. Which compliance declarations are mandatory?
7. What is the document replacement and retention policy?
8. Which provider will perform PAN, Aadhaar, bank and company verification?

Do not invent provider responses or mark simulated verification as real verification.

# 24. Final Conclusion

The RTTMT merchant onboarding database should use a relational architecture with a master application table, one primary details table, and separate child tables for information that can contain multiple records.

The final initial table design is:

1. `merchant_onboarding`
2. `merchant_onboarding_details`
3. `merchant_onboarding_directors`
4. `merchant_onboarding_signatories`
5. `merchant_onboarding_ubo`
6. `merchant_onboarding_documents`
7. `merchant_onboarding_step_progress`

The existing Email OTP and Mobile OTP modules remain separate and unchanged.

Use the Atmoon backend's useful JPA patterns, particularly:

- `@Entity`
- `@Embeddable`
- `@Embedded`
- `@AttributeOverrides`
- `@OneToMany`
- `@ManyToOne`

However, do not copy the old `BusinessProfile` structure blindly. RTTMT requires proper relationships for MCA directors, authorized signatories, beneficial owners and documents because the actual UI supports multiple records.

**Final architectural principle:**

Keep the main application and primary business information centralized, but keep independently repeatable records such as directors, signatories, beneficial owners and documents in their own relational tables.

This makes RTTMT easier to maintain, validate, extend and integrate with external verification providers.

**This document is the reference architecture for the initial RTTMT Merchant Onboarding database implementation.**

Hi Rohan,

As discussed, PFB the sandbox credentials, API details, documentation access, and commercials for the requested verification APIs.

Sandbox Credentials
GSTIN: 27AAVCA3496N1ZO
Auth Token: as6JQsYjlGzo0AqjT1b7CnYUH7agvp

API Details
1. CIN Verification
API: https://prod.crimescan.ai/v1/api/cin-verification
Development API – no cost at our end

2. GSTIN Verification
API: https://prod.crimescan.ai/v1/api/gstin-verification

3. Bank Account Verification – Penny Drop

API: https://prod.crimescan.ai/v1/api/bank_verification_penny_drop

The API documentation has also been shared with sachin@atmoonventures.com via system-generated email.

Documentation Portal
Portal: https://prod.crimescan.ai/docs/crimescan/login

Login:
Email: sachin@atmoonventures.com
Password: Atmoon@2026



mobile to porting api 
mobile to custumer details 
mobile prefil 
mobile to address 
email to online accotu check 
pan adhar linkage 
pan to din
