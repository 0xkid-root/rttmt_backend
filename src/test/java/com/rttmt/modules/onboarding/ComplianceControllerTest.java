package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.BusinessCategory;
import com.rttmt.modules.onboarding.enums.ExpectedMonthlyVolume;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.service.security.PanEncryptionService;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Step 8 HTTP integration through the real controller + service + Flyway/MySQL
 * schema. Verifies bean validation/error responses, persistence, encryption,
 * masking, conditional clearing, backend policy version, PEP pending inquiry,
 * progression guard and Step 9 review metadata.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ComplianceControllerTest {

    private static final String POLICY_VERSION = "2026.1";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepo;
    @Autowired private MerchantOnboardingDetailsRepository detailsRepo;
    @Autowired private MerchantOnboardingStepProgressRepository progressRepo;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private PanEncryptionService panEncryption;

    private String ref;
    private Long merchantId;

    @BeforeEach
    void setUp() {
        onboardingRepo.deleteAll();
        accountRepository.deleteAll();
        Instant now = Instant.now();
        MerchantAccount account = new MerchantAccount();
        account.setEmail("compliance-owner@example.test");
        account.setEmailVerifiedAt(now);
        account.setMobile("919000000003");
        account.setMobileVerifiedAt(now);
        account.setStatus(MerchantAccountStatus.ACTIVE);
        account.setTokenVersion(0L);
        merchantId = accountRepository.saveAndFlush(account).getId();
        ref = createApplication(true);
    }

    private ResultActions perform(MockHttpServletRequestBuilder builder) throws Exception {
        return mvc.perform(builder.with(authentication(merchantAuthentication())));
    }

    private UsernamePasswordAuthenticationToken merchantAuthentication() {
        OnboardingPrincipal principal = new OnboardingPrincipal(
                String.valueOf(merchantId), "compliance-owner@example.test", "919000000003");
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ONBOARDING_ACCESS")));
    }

    // ---------------------------------------------------------------- tests

    @Test
    @DisplayName("POST/PUT/GET persist Step 8, use backend policy version, complete Step 8 without SUBMITTING")
    void postPutGetAndBackendPolicyVersion() throws Exception {
        perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundPolicyUrl").value("https://brand.com/refunds"))
                .andExpect(jsonPath("$.data.complianceVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.restrictedBusinessPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.fatcaPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.transactionMonitoringPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.step8Status").value("COMPLETED"));

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(app.getStatus()).isEqualTo(OnboardingStatus.DRAFT);              // not SUBMITTED
        assertThat(app.getCurrentStep()).isEqualTo(OnboardingSteps.REVIEW_STEP);     // 9 only because 1-7 complete
        assertThat(app.getCurrentStage()).isEqualTo(OnboardingSteps.stageForStep(9));
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 8).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.COMPLETED);

        MerchantOnboardingDetails d = detailsRepo.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(d.getComplianceVersion()).isEqualTo(POLICY_VERSION);             // client value ignored
        assertThat(d.getRestrictedBusinessPolicyVersion()).isEqualTo(POLICY_VERSION);
        assertThat(d.getFatcaPolicyVersion()).isEqualTo(POLICY_VERSION);
        assertThat(d.getTransactionMonitoringPolicyVersion()).isEqualTo(POLICY_VERSION);

        String updated = baseBody().replace("brand.com/refunds", "brand.com/refunds-v2");
        perform(put(path()).contentType(MediaType.APPLICATION_JSON).content(updated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundPolicyUrl").value("https://brand.com/refunds-v2"));

        perform(get(path()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refundPolicyUrl").value("https://brand.com/refunds-v2"))
                .andExpect(jsonPath("$.data.complianceVersion").value(POLICY_VERSION));
    }

    @Test
    @DisplayName("Bean validation and HTTP errors return 400/404/409, never a database 500")
    void validationAndHttpErrors() throws Exception {
        // missing mandatory URL
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body(null, "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_ERROR"));

        // non-HTTPS URL
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("http://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        // overlong URL -> bean @Size, clean 400
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://" + "a".repeat(493), "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        // overlong email
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "a".repeat(250) + "@example.com", "9876543210", true, "NO", null,
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        // overlong phone
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "1".repeat(21), true, "NO", null,
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        // overlong tax residency country
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "OTHER", "x".repeat(101), "TIN-1", "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        // overlong sensitive foreign tax id -> 400 and value never echoed
        String longTaxId = "T".repeat(101);
        String taxResponse = perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "OTHER", "United States", longTaxId, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(taxResponse).doesNotContain(longTaxId);

        // overlong sensitive GIIN/TIN -> 400 and value never echoed
        String longGiin = "G".repeat(101);
        String giinResponse = perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "INDIA_ONLY", null, null, "REPORTABLE_US", longGiin, true, true, "client")))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(giinResponse).doesNotContain(longGiin);

        // unknown reference -> 404
        perform(post("/api/v1/onboarding/RTTMT-ONB-NOPE/compliance").contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isNotFound());

        // not editable -> 409
        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        app.setStatus(OnboardingStatus.SUBMITTED);
        onboardingRepo.save(app);
        perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value(OnboardingSteps.ONBOARDING_NOT_EDITABLE));
    }

    @Test
    @DisplayName("Sensitive tax id and GIIN/TIN are encrypted at rest and only masked in responses")
    void encryptionAndMaskingThroughPersistence() throws Exception {
        String taxId = "12-3456789";
        String giin = "GIIN123456789";
        String response = perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "NO", null,
                                "OTHER", "United States", taxId, "REPORTABLE_US", giin, true, true, "client")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hasForeignTaxId").value(true))
                .andExpect(jsonPath("$.data.foreignTaxIdNumberMasked").value("****"))
                .andExpect(jsonPath("$.data.hasFatcaCrsGiinOrTin").value(true))
                .andExpect(jsonPath("$.data.fatcaCrsGiinOrTinMasked").value("****"))
                .andReturn().getResponse().getContentAsString();

        assertThat(response).doesNotContain(taxId);
        assertThat(response).doesNotContain(giin);

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        MerchantOnboardingDetails d = detailsRepo.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(d.getForeignTaxIdNumberEncrypted()).isNotNull();
        assertThat(d.getFatcaCrsGiinOrTinEncrypted()).isNotNull();
        assertThat(new String(d.getForeignTaxIdNumberEncrypted(), StandardCharsets.UTF_8)).doesNotContain(taxId);
        assertThat(new String(d.getFatcaCrsGiinOrTinEncrypted(), StandardCharsets.UTF_8)).doesNotContain(giin);
        assertThat(panEncryption.decrypt(d.getForeignTaxIdNumberEncrypted())).isEqualTo(taxId);
        assertThat(panEncryption.decrypt(d.getFatcaCrsGiinOrTinEncrypted())).isEqualTo(giin);

        // GET must also stay masked
        String getResponse = perform(get(path())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.foreignTaxIdNumberMasked").value("****"))
                .andReturn().getResponse().getContentAsString();
        assertThat(getResponse).doesNotContain(taxId).doesNotContain(giin);
    }

    @Test
    @DisplayName("Changing PEP/tax/FATCA selections clears obsolete conditional values")
    void conditionalFieldsClearedOnChange() throws Exception {
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "YES", "Name and office",
                                "OTHER", "United States", "12-3456789", "REPORTABLE_US", "GIIN123", true, true, "client")))
                .andExpect(status().isOk());

        perform(put(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pepDetails").doesNotExist())
                .andExpect(jsonPath("$.data.hasForeignTaxId").value(false))
                .andExpect(jsonPath("$.data.foreignTaxIdNumberMasked").doesNotExist())
                .andExpect(jsonPath("$.data.hasFatcaCrsGiinOrTin").value(false))
                .andExpect(jsonPath("$.data.fatcaCrsGiinOrTinMasked").doesNotExist());

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        MerchantOnboardingDetails d = detailsRepo.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(d.getPepDetails()).isNull();
        assertThat(d.getTaxResidencyCountry()).isNull();
        assertThat(d.getForeignTaxIdNumberEncrypted()).isNull();
        assertThat(d.getFatcaCrsGiinOrTinEncrypted()).isNull();
    }

    @Test
    @DisplayName("PEP UNKNOWN requires details, persists pending status, flags enhanced review, still completes Step 8")
    void pendingInquiryPepBehaviour() throws Exception {
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "UNKNOWN", "Awaiting compliance confirmation",
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pepStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.pepDetails").value("Awaiting compliance confirmation"))
                .andExpect(jsonPath("$.data.pepEnhancedReviewRequired").value(true))
                .andExpect(jsonPath("$.data.externallyVerified").value(false))
                .andExpect(jsonPath("$.data.step8Status").value("COMPLETED"));

        // missing details -> 400, and the already-saved Step 8 state is untouched
        perform(put(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "UNKNOWN", "  ",
                                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client")))
                .andExpect(status().isBadRequest());

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        MerchantOnboardingDetails d = detailsRepo.findByOnboarding_Id(app.getId()).orElseThrow();
        assertThat(d.getPepStatus().name()).isEqualTo("UNKNOWN");
        assertThat(d.getPepDetails()).isEqualTo("Awaiting compliance confirmation");
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 8).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.COMPLETED);
    }

    @Test
    @DisplayName("Step 8 completion cannot advance currentStep to 9 when Steps 1-7 are incomplete")
    void outOfOrderCompletionDoesNotAdvance() throws Exception {
        setPriorSteps(false);

        perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.step8Status").value("COMPLETED"));

        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(app.getCurrentStep()).isEqualTo(OnboardingSteps.COMPLIANCE_STEP); // remained 8
        assertThat(app.getCurrentStage()).isEqualTo(OnboardingSteps.stageForStep(8));
        assertThat(progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), 8).orElseThrow().getStepStatus())
                .isEqualTo(OnboardingStepStatus.COMPLETED);

        // Step 9 review stays blocked; submission is rejected by existing validation.
        perform(get("/api/v1/onboarding/" + ref + "/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completion.canSubmit").value(false))
                .andExpect(jsonPath("$.data.completion.missingItems").isNotEmpty());
        perform(post("/api/v1/onboarding/" + ref + "/submit").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"declarationAccepted\":true,\"authorizedSignatoryConfirmation\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("SUBMISSION_INCOMPLETE"));
    }

    @Test
    @DisplayName("Re-saving Step 8 after Steps 1-7 become incomplete rolls currentStep back from 9 to 8")
    void incompleteEarlierStepsRollsBackFromStep9() throws Exception {
        // Steps 1-7 complete -> Step 8 completion legitimately advances to Step 9.
        perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isOk());
        MerchantOnboarding advanced = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(advanced.getCurrentStep()).isEqualTo(OnboardingSteps.REVIEW_STEP);
        assertThat(advanced.getCurrentStage()).isEqualTo(OnboardingSteps.stageForStep(OnboardingSteps.REVIEW_STEP));

        // Earlier steps regress; a subsequent Step 8 save must not leave currentStep stale at 9.
        setPriorSteps(false);
        perform(put(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.step8Status").value("COMPLETED"));

        MerchantOnboarding rolledBack = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        assertThat(rolledBack.getCurrentStep()).isEqualTo(OnboardingSteps.COMPLIANCE_STEP);   // 8, not 9
        assertThat(rolledBack.getCurrentStage()).isEqualTo(OnboardingSteps.stageForStep(8));
        assertThat(rolledBack.getStatus()).isEqualTo(OnboardingStatus.DRAFT);                 // never SUBMITTED
    }

    @Test
    @DisplayName("Step 9 review exposes persisted compliance details and masks sensitive identifiers")
    void reviewIncludesComplianceDetails() throws Exception {
        String taxId = "12-3456789";
        String giin = "GIIN123456789";
        perform(post(path()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                                "grievance@brand.com", "9876543210", true, "UNKNOWN", "Pending review",
                                "OTHER", "United States", taxId, "REPORTABLE_US", giin, true, true, "client")))
                .andExpect(status().isOk());

        String review = perform(get("/api/v1/onboarding/" + ref + "/review"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sections.compliancePolicies.pepStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.pepDetails").value("Pending review"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.pepEnhancedReviewRequired").value(true))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.pepDeclarationAt").exists())
                .andExpect(jsonPath("$.data.sections.compliancePolicies.taxResidency").value("OTHER"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.taxResidencyCountry").value("United States"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.hasForeignTaxId").value(true))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.foreignTaxIdNumberMasked").value("****"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.fatcaCrsClassification").value("REPORTABLE_US"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.hasFatcaCrsGiinOrTin").value(true))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.fatcaCrsGiinOrTinMasked").value("****"))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.fatcaSelfCertificationConfirmed").value(true))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.fatcaCertificationAt").exists())
                .andExpect(jsonPath("$.data.sections.compliancePolicies.fatcaPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.restrictedBusinessDeclarationAt").exists())
                .andExpect(jsonPath("$.data.sections.compliancePolicies.restrictedBusinessPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.transactionMonitoringConsentAt").exists())
                .andExpect(jsonPath("$.data.sections.compliancePolicies.transactionMonitoringPolicyVersion").value(POLICY_VERSION))
                .andExpect(jsonPath("$.data.sections.compliancePolicies.externallyVerified").value(false))
                .andReturn().getResponse().getContentAsString();

        assertThat(review).doesNotContain(taxId).doesNotContain(giin);
    }

    @Test
    @DisplayName("GET/POST return 404 when the details row is absent")
    void missingDetailsRow() throws Exception {
        detailsRepo.deleteAll();
        perform(get(path())).andExpect(status().isNotFound());
        perform(post(path()).contentType(MediaType.APPLICATION_JSON).content(baseBody())).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    private String path() {
        return "/api/v1/onboarding/" + ref + "/compliance";
    }

    private String createApplication(boolean priorStepsComplete) {
        Instant now = Instant.now();
        MerchantOnboarding app = new MerchantOnboarding();
        app.setMerchantId(merchantId);
        app.setOnboardingReference("RTTMT-ONB-CMPL" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        app.setEmail("merchant@example.com");
        app.setMobile("919876543210");
        app.setEmailVerifiedAt(now);
        app.setMobileVerifiedAt(now);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStep(OnboardingSteps.COMPLIANCE_STEP);
        app.setCurrentStage(OnboardingSteps.stageForStep(OnboardingSteps.COMPLIANCE_STEP));
        for (int step = 1; step <= OnboardingSteps.TOTAL_STEPS; step++) {
            MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
            p.setOnboarding(app);
            p.setStepNumber(step);
            boolean complete = priorStepsComplete && step < OnboardingSteps.COMPLIANCE_STEP;
            p.setStepStatus(complete ? OnboardingStepStatus.COMPLETED : OnboardingStepStatus.NOT_STARTED);
            p.setCompletedAt(complete ? now : null);
            app.getStepProgress().add(p);
        }
        MerchantOnboarding saved = onboardingRepo.save(app);

        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(saved);
        // Existing non-null Step 2 columns must be populated for a valid details row.
        d.setBusinessOperatingName("Brand");
        d.setBusinessCategory(BusinessCategory.ECOMMERCE_DIGITAL_RETAIL);
        d.setBusinessSubcategory("Retail");
        d.setWebsiteUrl("https://brand.com");
        d.setBusinessDescription("desc");
        d.setExpectedMonthlyVolume(ExpectedMonthlyVolume.TIER_1);
        d.setAverageTransactionValue(new java.math.BigDecimal("100.00"));
        detailsRepo.save(d);
        return saved.getOnboardingReference();
    }

    private void setPriorSteps(boolean complete) {
        MerchantOnboarding app = onboardingRepo.findByOnboardingReference(ref).orElseThrow();
        Instant now = Instant.now();
        for (int step = 1; step < OnboardingSteps.COMPLIANCE_STEP; step++) {
            MerchantOnboardingStepProgress p = progressRepo.findByOnboarding_IdAndStepNumber(app.getId(), step).orElseThrow();
            p.setStepStatus(complete ? OnboardingStepStatus.COMPLETED : OnboardingStepStatus.NOT_STARTED);
            p.setCompletedAt(complete ? now : null);
            progressRepo.save(p);
        }
    }

    private String baseBody() {
        return body("https://brand.com/refunds", "https://brand.com/terms", "https://brand.com/privacy",
                "grievance@brand.com", "9876543210", true, "NO", null,
                "INDIA_ONLY", null, null, "NON_REPORTABLE", null, true, true, "client-supplied-version");
    }

    private static String body(String refund, String terms, String privacy, String email, String phone,
                               boolean restricted, String pepStatus, String pepDetails,
                               String taxResidency, String country, String foreignTaxId,
                               String fatca, String giin, boolean cert, boolean monitoring, String clientVersion) {
        return """
                {
                  "refundPolicyUrl": %s,
                  "termsOfServiceUrl": %s,
                  "privacyPolicyUrl": %s,
                  "grievanceEmail": %s,
                  "grievancePhone": %s,
                  "restrictedBusinessDeclaration": %s,
                  "pepStatus": %s,
                  "pepDetails": %s,
                  "taxResidency": %s,
                  "taxResidencyCountry": %s,
                  "foreignTaxIdNumber": %s,
                  "fatcaCrsClassification": %s,
                  "fatcaCrsGiinOrTin": %s,
                  "fatcaSelfCertificationConfirmed": %s,
                  "transactionMonitoringConsent": %s,
                  "complianceVersion": %s
                }
                """.formatted(q(refund), q(terms), q(privacy), q(email), q(phone), restricted, q(pepStatus), q(pepDetails),
                q(taxResidency), q(country), q(foreignTaxId), q(fatca), q(giin), cert, monitoring, q(clientVersion));
    }

    private static String q(String value) {
        if (value == null) return "null";
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
