package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real MySQL; no MSG91 live; verifies DB persistence, 1:1, progress, identity consistency, Flyway+validate. */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingStep2IntegrationTest {

    private static final String EMAIL = "merchant@example.com";
    private static final String MOBILE = "916299349073";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;
    @Autowired private EmailOtpRepository emailOtpRepo;
    @Autowired private MobileOtpRepository mobileOtpRepo;
    @Autowired private MerchantAccountRepository accountRepo;

    private Long merchantId;

    @BeforeEach
    void setUp() {
        onboardingRepo.deleteAll();
        emailOtpRepo.deleteAll();
        mobileOtpRepo.deleteAll();
        accountRepo.deleteAll();
        seedVerifiedContacts();
        merchantId = seedMerchantAccount();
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

    private Long seedMerchantAccount() {
        Instant now = Instant.now();
        MerchantAccount account = new MerchantAccount();
        account.setEmail(EMAIL);
        account.setEmailVerifiedAt(now);
        account.setMobile(MOBILE);
        account.setMobileVerifiedAt(now);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        return accountRepo.saveAndFlush(account).getId();
    }

    private RequestPostProcessor authenticatedMerchant() {
        OnboardingPrincipal principal = new OnboardingPrincipal(
                String.valueOf(merchantId), EMAIL, MOBILE);
        var auth = UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ONBOARDING_ACCESS")));
        return authentication(auth);
    }

    private String createApplication() throws Exception {
        String body = mvc.perform(post("/api/v1/onboarding/applications")
                        .with(authenticatedMerchant())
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
    @DisplayName("Flyway + schema validate; app created after OTPs; 1:1 details; progress unique; Step2 flow")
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
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant())
                        .contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.completed").value(true));
        // repeated PUT -> no duplicate
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant())
                        .contentType(MediaType.APPLICATION_JSON).content(profile))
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
        mvc.perform(get("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("RTTMT"))
                .andExpect(jsonPath("$.data.averageTransactionValue").value(4500.00));
    }

    @Test
    @DisplayName("Validation: invalid category/url/description/amount -> 400; missing -> 400")
    void validation() throws Exception {
        String ref = createApplication();
        // invalid category
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"NOPE\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid website url
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"not a url\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // description too long
        String longDesc = "a".repeat(1001);
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"" + longDesc + "\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid monthly volume
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_99\",\"averageTransactionValue\":1}"))
                .andExpect(status().isBadRequest());
        // invalid amount
        mvc.perform(put("/api/v1/onboarding/" + ref + "/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessOperatingName\":\"X\",\"businessCategory\":\"FINANCIAL_SERVICES_FINTECH\",\"businessSubcategory\":\"s\",\"websiteUrl\":\"https://x.com\",\"businessDescription\":\"d\",\"expectedMonthlyVolume\":\"TIER_3\",\"averageTransactionValue\":-1}"))
                .andExpect(status().isBadRequest());
        // not completed
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(onboardingRepo.findByOnboardingReference(ref).orElseThrow().getId(), 2)
                .orElseThrow().getStepStatus()).isNotEqualTo(OnboardingStepStatus.COMPLETED);
    }

    @Test
    @DisplayName("Nonexistent application -> 400/404; create rejected if OTP not verified -> 400")
    void notFoundAndOtp() throws Exception {
        mvc.perform(put("/api/v1/onboarding/RTTMT-ONB-NOPE/business-profile")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound()); // ownership guard: unknown reference is not disclosed
        // create rejected when contacts are no longer verified
        emailOtpRepo.deleteAll();
        mvc.perform(post("/api/v1/onboarding/applications")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("EMAIL_NOT_VERIFIED"));
    }

    @Test
    @DisplayName("Application creation rejects contacts that do not match the authenticated merchant")
    void createRejectsMismatchedContacts() throws Exception {
        mvc.perform(post("/api/v1/onboarding/applications")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@example.com\",\"mobileNumber\":\"916299349073\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_CONTACT_MISMATCH"));

        mvc.perform(post("/api/v1/onboarding/applications")
                        .with(authenticatedMerchant()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"mobileNumber\":\"919999999999\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MERCHANT_CONTACT_MISMATCH"));
    }
}
