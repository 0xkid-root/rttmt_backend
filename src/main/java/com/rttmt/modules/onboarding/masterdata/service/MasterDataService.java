package com.rttmt.modules.onboarding.masterdata.service;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.masterdata.dto.response.MasterDataOption;
import com.rttmt.modules.onboarding.masterdata.dto.response.SubcategoryOption;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessCategoryMapping;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MasterDataService {

    public static final String INVALID_BUSINESS_CATEGORY = "INVALID_BUSINESS_CATEGORY";

    private final BusinessCategoryMapping categoryMapping;

    public MasterDataService(BusinessCategoryMapping categoryMapping) {
        this.categoryMapping = categoryMapping;
    }

    public List<MasterDataOption> businessCategories() {
        return BusinessCategory.all().stream()
                .map(category -> new MasterDataOption(category.getCode(), category.getDisplayLabel()))
                .toList();
    }

    public List<SubcategoryOption> subcategories(String categoryCode) {
        BusinessCategory category;
        try {
            category = BusinessCategory.valueOf(categoryCode.trim());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new BusinessException(
                    INVALID_BUSINESS_CATEGORY,
                    "Invalid business category code.",
                    HttpStatus.BAD_REQUEST);
        }

        return categoryMapping.subcategoriesFor(category).stream()
                .map(value -> new SubcategoryOption(value, value))
                .toList();
    }

    public List<MasterDataOption> monthlyTransactionVolumes() {
        return ExpectedMonthlyVolume.all().stream()
                .map(volume -> new MasterDataOption(volume.getCode(), volume.getDisplayLabel()))
                .toList();
    }
}
