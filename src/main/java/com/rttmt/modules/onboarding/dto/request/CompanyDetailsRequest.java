package com.rttmt.modules.onboarding.dto.request;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Step 3 Company Details request. Separate from entity. Company PAN accepted
 * for processing but NEVER echoed; stored encrypted. `cinNumber` validated.
 */
public record CompanyDetailsRequest(

        @NotNull(message = "Business entity type is required")
        BusinessEntityType entityType,

        @Size(max = 21, message = "CIN / registration number must not exceed 21 characters")
        String cinNumber,

        @NotBlank(message = "Legal entity name is required")
        @Size(max = 255)
        String legalEntityName,

        @NotNull(message = "Date of incorporation / registration is required")
        @Past(message = "Date of incorporation must be in the past")
        LocalDate incorporationDate,

        @NotBlank(message = "Company PAN is required")
        @Pattern(regexp = "^[A-Za-z]{5}[0-9]{4}[A-Za-z]$", message = "Company PAN format is invalid")
        @Size(max = 11)
        String companyPan,

        @Pattern(regexp = "^[0-9]{2}[A-Za-z]{5}[0-9]{4}[A-Za-z][1-9A-Za-z]Z[0-9A-Za-z]$", message = "GSTIN format is invalid")
        @Size(max = 15)
        String gstin
) {
}
