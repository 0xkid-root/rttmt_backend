package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;

import java.math.BigDecimal;

/**
 * Step 2 Business Profile response. Uses <b>frontend field names</b>
 * (`brandName`, `subCategory`, ...); no entity exposure. GET populates saved
 * form. DB column names unchanged.
 */
public record BusinessProfileResponse(
        String onboardingReference,
        String brandName,
        BusinessCategory businessCategory,
        String subCategory,
        String websiteUrl,
        String mobileAppUrl,
        String businessDescription,
        ExpectedMonthlyVolume expectedMonthlyVolume,
        BigDecimal averageTransactionValue,
        boolean completed
) {
    public static BusinessProfileResponse from(String onboardingReference, MerchantOnboardingDetails d, boolean completed) {
        if (d == null) {
            return new BusinessProfileResponse(onboardingReference, null, null, null, null, null, null, null, null, completed);
        }
        return new BusinessProfileResponse(
                onboardingReference, d.getBusinessOperatingName(), d.getBusinessCategory(), d.getBusinessSubcategory(),
                d.getWebsiteUrl(), d.getMobileAppUrl(), d.getBusinessDescription(), d.getExpectedMonthlyVolume(),
                d.getAverageTransactionValue(), completed);
    }
}
