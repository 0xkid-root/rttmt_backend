package com.rttmt.modules.onboarding.service.businessprofile;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Centralized Business Category → Industry Subcategory mapping, copied EXACTLY
 * from frontend `BUSINESS_CATEGORIES` (`rttmt_onboarding_flow/.../mocks/options.ts`).
 * No invented/renamed subcategories. Validates category + subcategory combination.
 */
@Component
public class BusinessCategoryMapping {

    public static final String INVALID_COMBINATION = "INVALID_CATEGORY_SUBCATEGORY";

    private static final Map<BusinessCategory, Set<String>> SUBCATEGORIES = new EnumMap<>(BusinessCategory.class);

    static {
        SUBCATEGORIES.put(BusinessCategory.SOFTWARE_TECHNOLOGY_SAAS, set(
                "Enterprise SaaS Solutions",
                "Cloud Infrastructure & Hosting",
                "Developer Tools & APIs",
                "Consumer Web & Mobile Apps",
                "IT Consulting & Managed Services"));
        SUBCATEGORIES.put(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL, set(
                "Apparel & Fashion Retail",
                "Electronics & Appliances",
                "Consumer Packaged Goods (FMCG)",
                "Books, Media & Stationery",
                "D2C Specialist Brands"));
        SUBCATEGORIES.put(BusinessCategory.FINANCIAL_SERVICES_FINTECH, set(
                "Payment Intermediaries & Gateways",
                "Lending & Credit Platforms",
                "InsurTech Solutions",
                "WealthTech & Investment Advisors",
                "Financial Analytics & Accounting"));
        SUBCATEGORIES.put(BusinessCategory.EDUCATION_EDTECH, set(
                "K-12 Online Learning",
                "Higher Education & Professional Upskilling",
                "Test Preparation & Coaching",
                "Vocational Training & Skill Certification"));
        SUBCATEGORIES.put(BusinessCategory.HEALTHCARE_PHARMACEUTICALS, set(
                "Telemedicine & Digital Consultations",
                "Pharmacy & Medical Supplies",
                "Diagnostics & Lab Test Booking",
                "Health & Wellness Platforms"));
        SUBCATEGORIES.put(BusinessCategory.LOGISTICS_SUPPLY_CHAIN_TRANSPORT, set(
                "On-demand Courier & Last-Mile Delivery",
                "Freight Forwarding & Trucking",
                "Fleet Management Platforms",
                "Warehousing & Fulfillment"));
        SUBCATEGORIES.put(BusinessCategory.HOSPITALITY_TRAVEL_EVENTS, set(
                "Hotel & Accommodation Booking",
                "Travel Agency & Tour Operations",
                "Ticketing & Event Management",
                "Food & Dining Reservations"));
    }

    /** Subcategories for a category (immutable). */
    public Set<String> subcategoriesFor(BusinessCategory category) {
        return SUBCATEGORIES.getOrDefault(category, Set.of());
    }

    public List<BusinessCategory> categories() {
        return BusinessCategory.all();
    }

    /** Validate combination; HTTP 400 clear message on invalid. */
    public void validateCombination(BusinessCategory category, String subcategory) {
        if (category == null) {
            throw new BusinessException("INVALID_BUSINESS_CATEGORY", "Business category is required.", HttpStatus.BAD_REQUEST);
        }
        if (subcategory == null || subcategory.isBlank()) {
            throw new BusinessException("INVALID_BUSINESS_SUBCATEGORY", "Industry subcategory is required.", HttpStatus.BAD_REQUEST);
        }
        if (!subcategoriesFor(category).contains(subcategory.trim())) {
            throw new BusinessException(INVALID_COMBINATION,
                    "Industry subcategory '" + subcategory.trim() + "' is not valid for business category '"
                            + category.getDisplayLabel() + "'.", HttpStatus.BAD_REQUEST);
        }
    }

    private static Set<String> set(String... values) {
        return new LinkedHashSet<>(List.of(values));
    }
}

