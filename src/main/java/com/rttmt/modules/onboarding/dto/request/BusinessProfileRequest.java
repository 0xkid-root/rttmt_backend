package com.rttmt.modules.onboarding.dto.request;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

import java.math.BigDecimal;

/**
 * Step 2 Business Profile request. <b>Uses existing frontend field names</b>
 * (`Step2BusinessProfileData`) for a consistent contract; mapped explicitly to
 * entity fields (`businessOperatingName`, `businessSubcategory`, ...). No DB
 * column rename. Separate from entity. All server-validated.
 */
public record BusinessProfileRequest(

        @NotBlank(message = "Business / Brand / Operating Name is required")
        @Size(max = 255, message = "Business operating name must not exceed 255 characters")
        String brandName,

        @NotNull(message = "Business category is required")
        BusinessCategory businessCategory,

        @NotBlank(message = "Industry subcategory is required")
        @Size(max = 150, message = "Industry subcategory must not exceed 150 characters")
        String subCategory,

        @NotBlank(message = "Website URL is required")
        @URL(message = "Website URL must be a valid URL")
        @Size(max = 500, message = "Website URL must not exceed 500 characters")
        String websiteUrl,

        @URL(message = "Mobile app URL must be a valid URL")
        @Size(max = 500, message = "Mobile app URL must not exceed 500 characters")
        String mobileAppUrl,

        @NotBlank(message = "Business description is required")
        @Size(min = 1, max = 1000, message = "Business description must be between 1 and 1000 characters")
        String businessDescription,

        @NotNull(message = "Expected monthly volume is required")
        ExpectedMonthlyVolume expectedMonthlyVolume,

        @NotNull(message = "Average transaction value is required")
        @DecimalMin(value = "0.01", message = "Average transaction value must be positive")
        @Digits(integer = 17, fraction = 2, message = "Average transaction value must fit DECIMAL(19,2)")
        BigDecimal averageTransactionValue
) {
}
