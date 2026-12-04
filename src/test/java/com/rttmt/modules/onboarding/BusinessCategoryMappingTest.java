package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessCategoryMapping;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BusinessCategoryMappingTest {

    private final BusinessCategoryMapping mapping = new BusinessCategoryMapping();

    @Test
    @DisplayName("All seven valid category codes present + display labels match frontend; code=name")
    void sevenCategories() {
        assertThat(BusinessCategory.values()).hasSize(7);
        assertThat(BusinessCategory.SOFTWARE_TECHNOLOGY_SAAS.getCode()).isEqualTo("SOFTWARE_TECHNOLOGY_SAAS");
        assertThat(BusinessCategory.SOFTWARE_TECHNOLOGY_SAAS.getDisplayLabel()).isEqualTo("Software & Technology (SaaS)");
        assertThat(BusinessCategory.FINANCIAL_SERVICES_FINTECH.getDisplayLabel()).isEqualTo("Financial Services & FinTech");
        assertThat(BusinessCategory.LOGISTICS_SUPPLY_CHAIN_TRANSPORT.getDisplayLabel()).isEqualTo("Logistics, Supply Chain & Transport");
        // legacy display label still resolvable
        assertThat(BusinessCategory.fromLabelOrCode("E-Commerce & Digital Retail")).isEqualTo(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL);
        assertThat(BusinessCategory.fromLabelOrCode("FINANCIAL_SERVICES_FINTECH")).isEqualTo(BusinessCategory.FINANCIAL_SERVICES_FINTECH);
        assertThat(BusinessCategory.fromLabelOrCode("NOPE")).isNull();
    }

    @Test
    @DisplayName("Category-to-subcategory mapping copied EXACTLY from frontend (5/5/5/4/4/4/4)")
    void exactMapping() {
        assertThat(mapping.subcategoriesFor(BusinessCategory.SOFTWARE_TECHNOLOGY_SAAS)).containsExactlyInAnyOrder(
                "Enterprise SaaS Solutions", "Cloud Infrastructure & Hosting", "Developer Tools & APIs",
                "Consumer Web & Mobile Apps", "IT Consulting & Managed Services");
        assertThat(mapping.subcategoriesFor(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL)).containsExactlyInAnyOrder(
                "Apparel & Fashion Retail", "Electronics & Appliances", "Consumer Packaged Goods (FMCG)",
                "Books, Media & Stationery", "D2C Specialist Brands");
        assertThat(mapping.subcategoriesFor(BusinessCategory.FINANCIAL_SERVICES_FINTECH)).containsExactlyInAnyOrder(
                "Payment Intermediaries & Gateways", "Lending & Credit Platforms", "InsurTech Solutions",
                "WealthTech & Investment Advisors", "Financial Analytics & Accounting");
        assertThat(mapping.subcategoriesFor(BusinessCategory.EDUCATION_EDTECH)).containsExactlyInAnyOrder(
                "K-12 Online Learning", "Higher Education & Professional Upskilling", "Test Preparation & Coaching",
                "Vocational Training & Skill Certification");
        assertThat(mapping.subcategoriesFor(BusinessCategory.HEALTHCARE_PHARMACEUTICALS)).containsExactlyInAnyOrder(
                "Telemedicine & Digital Consultations", "Pharmacy & Medical Supplies", "Diagnostics & Lab Test Booking",
                "Health & Wellness Platforms");
        assertThat(mapping.subcategoriesFor(BusinessCategory.LOGISTICS_SUPPLY_CHAIN_TRANSPORT)).containsExactlyInAnyOrder(
                "On-demand Courier & Last-Mile Delivery", "Freight Forwarding & Trucking", "Fleet Management Platforms",
                "Warehousing & Fulfillment");
        assertThat(mapping.subcategoriesFor(BusinessCategory.HOSPITALITY_TRAVEL_EVENTS)).containsExactlyInAnyOrder(
                "Hotel & Accommodation Booking", "Travel Agency & Tour Operations", "Ticketing & Event Management",
                "Food & Dining Reservations");
    }

    @Test
    @DisplayName("Valid combination accepted; subcategory-from-another-category rejected; unknown rejected; blank rejected")
    void validateCombination() {
        mapping.validateCombination(BusinessCategory.FINANCIAL_SERVICES_FINTECH, "Payment Intermediaries & Gateways"); // ok
        assertThatThrownBy(() -> mapping.validateCombination(BusinessCategory.FINANCIAL_SERVICES_FINTECH, "K-12 Online Learning"))
                .isInstanceOf(BusinessException.class); // from another category
        assertThatThrownBy(() -> mapping.validateCombination(BusinessCategory.FINANCIAL_SERVICES_FINTECH, "NOPE"))
                .isInstanceOf(BusinessException.class); // unknown
        assertThatThrownBy(() -> mapping.validateCombination(BusinessCategory.FINANCIAL_SERVICES_FINTECH, " "))
                .isInstanceOf(BusinessException.class); // blank
        assertThatThrownBy(() -> mapping.validateCombination(BusinessCategory.FINANCIAL_SERVICES_FINTECH, null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Five monthly volume tiers TIER_1..TIER_5; no others")
    void fiveTiers() {
        assertThat(ExpectedMonthlyVolume.values()).containsExactly(
                ExpectedMonthlyVolume.TIER_1, ExpectedMonthlyVolume.TIER_2, ExpectedMonthlyVolume.TIER_3,
                ExpectedMonthlyVolume.TIER_4, ExpectedMonthlyVolume.TIER_5);
        assertThat(ExpectedMonthlyVolume.valueOf("TIER_1")).isEqualTo(ExpectedMonthlyVolume.TIER_1);
        assertThatThrownBy(() -> ExpectedMonthlyVolume.valueOf("TIER_99")).isInstanceOf(IllegalArgumentException.class);
    }
}

