package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.businessprofile.BusinessCategoryMapping;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Step 2 contract: field-name mapping, category/subcategory, 5 volume tiers, no dup, no schema change. */
@SpringBootTest
@AutoConfigureMockMvc
class BusinessProfileContractTest {

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private BusinessCategoryMapping categoryMapping;

    private String ref;
    private Long merchantId;

    @BeforeEach
    void setUp() {
        onboardingRepo.deleteAll();
        accountRepository.deleteAll();
        Instant now = Instant.now();
        MerchantAccount account = new MerchantAccount();
        account.setEmail("contract-owner@example.test");
        account.setEmailVerifiedAt(now);
        account.setMobile("919000000001");
        account.setMobileVerifiedAt(now);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        merchantId = accountRepository.saveAndFlush(account).getId();

        MerchantOnboarding app = new MerchantOnboarding();
        app.setMerchantId(merchantId);
        app.setOnboardingReference("RTTMT-ONB-CONTRACT1");
        app.setEmail("m@example.com");
        app.setMobile("916299349073");
        app.setEmailVerifiedAt(now);
        app.setMobileVerifiedAt(now);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(2);
        app.setCurrentStep(2);
        MerchantOnboardingStepProgress p2 = new MerchantOnboardingStepProgress();
        p2.setOnboarding(app);
        p2.setStepNumber(2);
        p2.setStepStatus(OnboardingStepStatus.NOT_STARTED);
        app.getStepProgress().add(p2);
        ref = onboardingRepo.save(app).getOnboardingReference();
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mvc.perform(builder.with(authentication(merchantAuthentication())));
    }

    private UsernamePasswordAuthenticationToken merchantAuthentication() {
        OnboardingPrincipal principal = new OnboardingPrincipal(
                String.valueOf(merchantId), "contract-owner@example.test", "919000000001");
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ONBOARDING_ACCESS")));
    }

    @Test
    @DisplayName("brandName->businessOperatingName, subCategory->businessSubcategory; GET returns frontend names; all values preserved")
    void fieldMappingAndRoundTrip() throws Exception {
        String body = """
                {"brandName":"RTTMT","businessCategory":"FINANCIAL_SERVICES_FINTECH",
                 "subCategory":"Payment Intermediaries & Gateways","websiteUrl":"https://rttmt.com",
                 "mobileAppUrl":"https://play.google.com/store/apps/details?id=x","businessDescription":"Payments API.",
                 "expectedMonthlyVolume":"TIER_4","averageTransactionValue":4500.00}""";
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.subCategory").value("Payment Intermediaries & Gateways"))
                .andExpect(jsonPath("$.data.businessCategory").value("FINANCIAL_SERVICES_FINTECH"))
                .andExpect(jsonPath("$.data.expectedMonthlyVolume").value("TIER_4"));

        // entity field names unchanged in DB
        var d = detailsRepo.findByOnboarding_Id(onboardingRepo.findByOnboardingReference(ref).orElseThrow().getId()).orElseThrow();
        assertThat(d.getBusinessOperatingName()).isEqualTo("RTTMT");
        assertThat(d.getBusinessSubcategory()).isEqualTo("Payment Intermediaries & Gateways");

        // GET returns frontend field names; populates saved form
        perform(get("/api/v1/onboarding/" + ref + "/business-profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.subCategory").value("Payment Intermediaries & Gateways"))
                .andExpect(jsonPath("$.data.businessOperatingName").doesNotExist())
                .andExpect(jsonPath("$.data.businessSubcategory").doesNotExist());

        // repeated PUT no duplicate
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        assertThat(detailsRepo.count()).isEqualTo(1);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(onboardingRepo.findByOnboardingReference(ref).orElseThrow().getId(), 2)
                .orElseThrow().getStepStatus()).isEqualTo(OnboardingStepStatus.COMPLETED);
    }

    @Test
    @DisplayName("All seven valid category codes accepted with a valid subcategory; invalid category rejected")
    void sevenCategories() throws Exception {
        for (BusinessCategory cat : BusinessCategory.values()) {
            String sub = categoryMapping.subcategoriesFor(cat).iterator().next();
            String body = """
                    {"brandName":"X","businessCategory":"%s","subCategory":"%s","websiteUrl":"https://x.com",
                     "businessDescription":"d","expectedMonthlyVolume":"TIER_1","averageTransactionValue":1}"""
                    .formatted(cat.name(), sub);
            perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk());
        }
        // invalid category
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"brandName\":\"X\",\"businessCategory\":\"NOPE\",\"subCategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_1\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("All five volume tiers accepted; invalid rejected")
    void fiveTiers() throws Exception {
        for (String tier : new String[]{"TIER_1", "TIER_2", "TIER_3", "TIER_4", "TIER_5"}) {
            String body = """
                    {"brandName":"X","businessCategory":"FINANCIAL_SERVICES_FINTECH","subCategory":"Payment Intermediaries & Gateways",
                     "websiteUrl":"https://x.com","businessDescription":"d","expectedMonthlyVolume":"%s","averageTransactionValue":1}""".formatted(tier);
            perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk());
        }
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"brandName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"subCategory\":\"Payment Intermediaries & Gateways\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_99\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Category/subcategory combination enforced; cross-category + unknown + blank rejected (400)")
    void subcategoryCombination() throws Exception {
        String base = "\"brandName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_1\",\"averageTransactionValue\":1";
        // valid
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{" + base + ",\"subCategory\":\"Payment Intermediaries & Gateways\"}"))
                .andExpect(status().isOk());
        // subcategory from another category
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{" + base + ",\"subCategory\":\"K-12 Online Learning\"}"))
                .andExpect(status().isBadRequest());
        // unknown
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{" + base + ",\"subCategory\":\"NOPE\"}"))
                .andExpect(status().isBadRequest());
        // blank
        perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{" + base + ",\"subCategory\":\"\"}"))
                .andExpect(status().isBadRequest());
    }
}

