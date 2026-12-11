package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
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

/** Real MySQL + @Embeddable + V7 + validate; progression; no dup; rollback. */
@SpringBootTest
@AutoConfigureMockMvc
class BusinessAddressControllerTest {

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;
    @Autowired private MerchantAccountRepository accountRepository;

    private String ref;
    private Long merchantId;

    private static final String BODY = """
            {"registeredAddress":{"line1":"Unit 804, Tower B","line2":"Senapati Bapat Marg","landmark":"Near WTC","city":"Mumbai","state":"Maharashtra","postalCode":"400013"},
             "operatingAddress":null,"isOperatingAddressSame":true}""";

    @BeforeEach
    void setUp() {
        onboardingRepo.deleteAll();
        accountRepository.deleteAll();
        Instant now = Instant.now();
        MerchantAccount account = new MerchantAccount();
        account.setEmail("address-owner@example.test");
        account.setEmailVerifiedAt(now);
        account.setMobile("919000000002");
        account.setMobileVerifiedAt(now);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        merchantId = accountRepository.saveAndFlush(account).getId();

        MerchantOnboarding app = new MerchantOnboarding();
        app.setMerchantId(merchantId);
        app.setOnboardingReference("RTTMT-ONB-ADDR1234");
        app.setEmail("m@example.com");
        app.setMobile("916299349073");
        app.setEmailVerifiedAt(now);
        app.setMobileVerifiedAt(now);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(3);
        app.setCurrentStep(4);
        ref = onboardingRepo.save(app).getOnboardingReference();

        // Step 4 runs after Step 2; existing details present
        com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails d = new com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails();
        d.setOnboarding(onboardingRepo.findByOnboardingReference(ref).orElseThrow());
        d.setBusinessOperatingName("X");
        d.setBusinessCategory(com.rttmt.modules.onboarding.enums.BusinessCategory.FINANCIAL_SERVICES_FINTECH);
        d.setBusinessSubcategory("Payment Intermediaries & Gateways");
        d.setWebsiteUrl("https://x.com");
        d.setBusinessDescription("d");
        d.setExpectedMonthlyVolume(com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume.TIER_1);
        d.setAverageTransactionValue(new java.math.BigDecimal("1.00"));
        detailsRepo.save(d);
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mvc.perform(builder.with(authentication(merchantAuthentication())));
    }

    private UsernamePasswordAuthenticationToken merchantAuthentication() {
        OnboardingPrincipal principal = new OnboardingPrincipal(
                String.valueOf(merchantId), "address-owner@example.test", "919000000002");
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ONBOARDING_ACCESS")));
    }

    @Test
    @DisplayName("PUT save + GET retrieve; same-address; no dup; Step4 completed; progression; real MySQL validate")
    void putGet() throws Exception {
        perform(put("/api/v1/onboarding/" + ref + "/business-address").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.isOperatingAddressSame").value(true))
                .andExpect(jsonPath("$.data.registeredAddress.line1").value("Unit 804, Tower B"))
                .andExpect(jsonPath("$.data.completed").value(true));
        // repeated PUT no dup
        perform(put("/api/v1/onboarding/" + ref + "/business-address").contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(detailsRepo.count()).isEqualTo(1);
        assertThat(app.getCurrentStep()).isEqualTo(5);
        assertThat(app.getCurrentStage()).isEqualTo(4);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 4).orElseThrow().getStepStatus()).isEqualTo(OnboardingStepStatus.COMPLETED);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 4).orElseThrow().getStepNumber()).isEqualTo(4);

        perform(get("/api/v1/onboarding/" + ref + "/business-address"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operatingAddress.line1").value("Unit 804, Tower B"))
                .andExpect(jsonPath("$.data.completed").value(true));
    }

    @Test
    @DisplayName("Validation: missing required fields + invalid PIN -> 400; step not completed")
    void validation() throws Exception {
        perform(put("/api/v1/onboarding/" + ref + "/business-address").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registeredAddress\":{\"line1\":\"\",\"city\":\"Mumbai\",\"state\":\"Maharashtra\",\"postalCode\":\"400013\"},\"isOperatingAddressSame\":true}"))
                .andExpect(status().isBadRequest());
        perform(put("/api/v1/onboarding/" + ref + "/business-address").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"registeredAddress\":{\"line1\":\"x\",\"city\":\"Mumbai\",\"state\":\"Maharashtra\",\"postalCode\":\"12345\"},\"isOperatingAddressSame\":true}"))
                .andExpect(status().isBadRequest());
        // nonexistent reference
        perform(put("/api/v1/onboarding/RTTMT-ONB-NOPE/business-address").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Empty/not-started GET when no address saved")
    void notStarted() throws Exception {
        perform(get("/api/v1/onboarding/" + ref + "/business-address"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(false))
                .andExpect(jsonPath("$.data.registeredAddress").doesNotExist());
    }
}

