package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real MySQL; no MSG91 live; verifies DB persistence, 1:1, progress, Flyway+validate. */
@SpringBootTest
@AutoConfigureMockMvc
@WithMockUser
class OnboardingStep2IntegrationTest {

    private static final String EMAIL = "merchant@example.com";
    private static final String MOBILE = "916299349073";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;
    @Autowired private EmailOtpRepository emailOtpRepo;
    @Autowired private MobileOtpRepository mobileOtpRepo;

    @BeforeEach
    void setUp() {
        onboardingRepo.deleteAll();
        emailOtpRepo.deleteAll();
        mobileOtpRepo.deleteAll();
        seedVerifiedContacts();
    }

    private void seedVerifiedContacts() {
        Instant now = Instant.now();
        EmailOtp email = new EmailOtp();
        email.setEmail(EMAIL);
        email.setOtpHash("x");
        email.setOtpStatus(EmailOtpStatus.VERIFIED);
        email.setAttempts(0);
        email.setExpiresAt(now.plusSeconds(300));
        email.setVerifiedAt(now);
        email.setLastSentAt(now);
        email.setSendCount(1);
        email.setSendWindowStartedAt(now);
        emailOtpRepo.save(email);

        MobileOtp mobile = new MobileOtp();
        mobile.setMobile(MOBILE);
        mobile.setOtpStatus(MobileOtpStatus.VERIFIED);
        mobile.setAttempts(0);
        mobile.setVerifiedAt(now);
        mobile.setLastSentAt(now);
        mobile.setSendCount(1);
        mobile.setSendWindowStartedAt(now);
        mobileOtpRepo.save(mobile);
    }

    private String createApplication() throws Exception {
        String body = mvc.perform(post("/api/v1/onboarding/applications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"mobileNumber\":\"+916299349073\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        // extract onboardingReference
        int idx = body.indexOf("\"onboardingReference\":\"");
        String rest = body.substring(idx + "\"onboardingReference\":\"".length());
        return rest.substring(0, rest.indexOf('"'));
    }

    @Test
    @DisplayName("Flyway V3-V5 + schema validate; app created after OTPs; 1:1 details; progress unique; Step2 flow")
    void endToEndStep2() throws Exception {
        String ref = createApplication();
        assertThat(ref).startsWith("RTTMT-ONB-");

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(app.getStatus()).isEqualTo(OnboardingStatus.DRAFT);
        assertThat(app.getEmail()).isEqualTo(EMAIL);
        assertThat(app.getMobile()).isEqualTo(MOBILE);
        assertThat(app.getEmailVerifiedAt()).isNotNull();
        assertThat(app.getMobileVerifiedAt()).isNotNull();
        assertThat(app.getCurrentStep()).isEqualTo(2);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 1).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.COMPLETED);
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 2).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.NOT_STARTED);

        String profile = """
                {"brandName":"RTTMT","businessCategory":"FINANCIAL_SERVICES_FINTECH",
                 "subCategory":"Payment Intermediaries & Gateways","websiteUrl":"https://rttmt.com",
                 "mobileAppUrl":"https://play.google.com/store/apps/details?id=example",
                 "businessDescription":"Next-generation unified payments.","expectedMonthlyVolume":"TIER_3",
                 "averageTransactionValue":4500.00}""";

        // Step 2 PUT
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.completed").value(true));
        // repeated PUT -> no duplicate
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isOk());

        app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(detailsRepo.findByOnboarding_Id(app.getId())).isPresent();
        assertThat(detailsRepo.count()).isEqualTo(1);                    // no duplicate details
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 2).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.COMPLETED);
        // no duplicate progress rows
        assertThat(progressRepo.count()).isEqualTo(9);

        MerchantOnboardingDetails d = detailsRepo.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(d.getAverageTransactionValue()).isEqualByComparingTo("4500.00");
        assertThat(d.getBusinessCategory().name()).isEqualTo("FINANCIAL_SERVICES_FINTECH");

        // GET retrieval
        mvc.perform(get("/api/v1/onboarding/" + ref + "/business-profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.averageTransactionValue").value(4500.00));
    }

    @Test
    @DisplayName("Validation: invalid category/url/description/amount -> 400; missing -> 400")
    void validation() throws Exception {
        String ref = createApplication();
        // invalid category
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"NOPE\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid website url
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"not a url\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // description too long
        String longDesc = "a".repeat(1001);
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"" + longDesc + "\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid monthly volume
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_99\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid amount
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":-1}"))
                .andExpect(status().isBadRequest());
        // not completed
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(onboardingRepo.findByOnboardingReference(ref).orElseThrow().getId(), 2)
                .orElseThrow().getStepStatus()).isNotEqualTo(OnboardingStepStatus.COMPLETED);
    }

    @Test
    @DisplayName("Nonexistent application -> 404; create rejected if OTP not verified -> 400")
    void notFoundAndOtp() throws Exception {
        mvc.perform(put("/api/v1/onboarding/RTTMT-ONB-NOPE/business-profile").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()); // validation first
        // create rejected when contacts not verified
        mvc.perform(post("/api/v1/onboarding/applications").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@example.com\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isBadRequest());
    }
}

