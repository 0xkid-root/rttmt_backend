package com.rttmt.modules.onboarding;

import com.rttmt.integration.providers.company.CompanyVerificationProvider;
import com.rttmt.integration.providers.kyc.GstinVerificationProvider;
import com.rttmt.integration.providers.kyc.PanVerificationProvider;
import com.rttmt.integration.providers.kyc.digilocker.DigiLockerVerificationProvider;
import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import com.rttmt.modules.document.enums.DocumentUploadStatus;
import com.rttmt.modules.document.enums.DocumentVerificationStatus;
import com.rttmt.modules.document.repository.MerchantOnboardingDocumentRepository;
import com.rttmt.modules.document.storage.ImageKitFileStorageService;
import com.rttmt.modules.onboarding.bank.BankVerificationProvider;
import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.repository.MerchantAccountRepository;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDirectorRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingSignatoryRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingUBORepository;
import com.rttmt.shared.security.OnboardingJwtAuthenticationFilter;
import com.rttmt.shared.security.OnboardingJwtProperties;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 2 merchant-ownership contract at the HTTP boundary.
 *
 * <p>Two distinct, real {@code merchant_account} identities are used. Every
 * application-specific route must be scoped to the owner carried by the
 * validated principal. Unknown references, legacy unowned rows and foreign
 * owners are indistinguishable: all return {@code 404}. Provider and storage
 * mocks assert that unauthorized requests never reach external integrations.
 */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingOwnershipIntegrationTest {

    private static final String OWNER_EMAIL = "ownership-owner@example.test";
    private static final String OWNER_MOBILE = "917000000101";
    private static final String OTHER_EMAIL = "ownership-other@example.test";
    private static final String OTHER_MOBILE = "917000000102";

    private static final String OWNER_REF = "RTTMT-ONB-OWNER0001";
    private static final String OTHER_REF = "RTTMT-ONB-OTHER0001";
    private static final String LEGACY_REF = "RTTMT-ONB-LEGACY001";
    private static final String UNKNOWN_REF = "RTTMT-ONB-DOESNOT01";

    private static final String PROFILE_BODY = """
            {"brandName":"Owner Brand","businessCategory":"FINANCIAL_SERVICES_FINTECH",
             "subCategory":"Payment Intermediaries & Gateways","websiteUrl":"https://owner.example.test",
             "businessDescription":"Owner application.","expectedMonthlyVolume":"TIER_2",
             "averageTransactionValue":2500.00}""";

    @Autowired private MockMvc mvc;
    @Autowired private MerchantOnboardingRepository onboardingRepository;
    @Autowired private MerchantAccountRepository accountRepository;
    @Autowired private MerchantOnboardingDocumentRepository documentRepository;
    @Autowired private MerchantOnboardingSignatoryRepository signatoryRepository;
    @Autowired private MerchantOnboardingUBORepository uboRepository;
    @Autowired private MerchantOnboardingDirectorRepository directorRepository;
    @Autowired private EmailOtpRepository emailOtpRepository;
    @Autowired private MobileOtpRepository mobileOtpRepository;
    @Autowired private JwtEncoder jwtEncoder;
    @Autowired private OnboardingJwtProperties jwtProperties;

    @MockitoBean private CompanyVerificationProvider companyVerificationProvider;
    @MockitoBean private GstinVerificationProvider gstinVerificationProvider;
    @MockitoBean private PanVerificationProvider panVerificationProvider;
    @MockitoBean private DigiLockerVerificationProvider digiLockerVerificationProvider;
    @MockitoBean private BankVerificationProvider bankVerificationProvider;
    @MockitoSpyBean private ImageKitFileStorageService imageKitStorage;

    private MerchantAccount owner;
    private MerchantAccount other;
    private MerchantOnboarding ownerApp;
    private MerchantOnboarding otherApp;
    private MerchantOnboarding legacyApp;
    private MerchantOnboardingDocument otherDocument;
    private MerchantOnboardingDocument ownerDocument;

    @BeforeEach
    void setUp() {
        // Respect FK order: documents -> signatory -> UBO -> director -> onboarding -> accounts.
        documentRepository.deleteAll();
        signatoryRepository.deleteAll();
        uboRepository.deleteAll();
        directorRepository.deleteAll();
        onboardingRepository.deleteAll();
        emailOtpRepository.deleteAll();
        mobileOtpRepository.deleteAll();
        accountRepository.deleteAll();

        clearInvocations(companyVerificationProvider, gstinVerificationProvider, panVerificationProvider,
                digiLockerVerificationProvider, bankVerificationProvider, imageKitStorage);

        Instant now = Instant.now();
        owner = accountRepository.saveAndFlush(account(OWNER_EMAIL, OWNER_MOBILE, MerchantAccountStatus.ACTIVE, now));
        other = accountRepository.saveAndFlush(account(OTHER_EMAIL, OTHER_MOBILE, MerchantAccountStatus.ACTIVE, now));

        ownerApp = onboardingRepository.saveAndFlush(application(OWNER_REF, owner.getId(), OWNER_EMAIL, OWNER_MOBILE, now));
        otherApp = onboardingRepository.saveAndFlush(application(OTHER_REF, other.getId(), OTHER_EMAIL, OTHER_MOBILE, now));
        legacyApp = onboardingRepository.saveAndFlush(application(LEGACY_REF, null, "legacy@example.test", "917000000103", now));

        MerchantOnboardingDocument doc = new MerchantOnboardingDocument();
        doc.setOnboarding(otherApp);
        doc.setDocumentType("COMPANY_PAN");
        doc.setDocumentCategory("KYB");
        doc.setOriginalFilename("other-pan.pdf");
        doc.setStorageKey("private/other/pan.pdf");
        doc.setStorageProvider("imagekit");
        doc.setMimeType("application/pdf");
        doc.setFileSize(16L);
        doc.setUploadStatus(DocumentUploadStatus.UPLOADED);
        doc.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE);
        doc.setUploadedAt(now);
        otherDocument = documentRepository.saveAndFlush(doc);
        ownerDocument = new MerchantOnboardingDocument();
        ownerDocument.setOnboarding(ownerApp);
        ownerDocument.setDocumentType("COMPANY_PAN");
        ownerDocument.setDocumentCategory("KYB");
        ownerDocument.setOriginalFilename("owner-pan.pdf");
        ownerDocument.setStorageKey("private/owner/pan.pdf");
        ownerDocument.setStorageProvider("imagekit");
        ownerDocument.setMimeType("application/pdf");
        ownerDocument.setFileSize(16L);
        ownerDocument.setUploadStatus(DocumentUploadStatus.UPLOADED);
        ownerDocument.setVerificationStatus(DocumentVerificationStatus.UNAVAILABLE);
        ownerDocument.setUploadedAt(now);
        ownerDocument = documentRepository.saveAndFlush(ownerDocument);
    }

    // ------------------------------------------------------------- A. owner success

    @Test
    @DisplayName("A. Owner can read and update its own application")
    void ownerCanReadAndUpdateOwnApplication() throws Exception {
        mvc.perform(put("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .with(ownerAuthentication()).contentType(MediaType.APPLICATION_JSON).content(PROFILE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("Owner Brand"));

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile").with(ownerAuthentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.brandName").value("Owner Brand"));
    }

    @Test
    @DisplayName("A. Owner can read its review and document list")
    void ownerCanReadReviewAndDocuments() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/review").with(ownerAuthentication()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onboardingReference").value(OWNER_REF));

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents").with(ownerAuthentication()))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------- B. cross-owner reads/updates

    @Test
    @DisplayName("B. Cross-owner read returns 404 without disclosing existence")
    void crossOwnerReadIs404() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/business-profile").with(ownerAuthentication()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @DisplayName("B. Cross-owner update returns 404 and does not mutate the foreign application")
    void crossOwnerUpdateIs404AndDoesNotMutate() throws Exception {
        mvc.perform(put("/api/v1/onboarding/" + OTHER_REF + "/business-profile")
                        .with(ownerAuthentication()).contentType(MediaType.APPLICATION_JSON).content(PROFILE_BODY))
                .andExpect(status().isNotFound());

        MerchantOnboarding reloaded = onboardingRepository.findByOnboardingReference(OTHER_REF).orElseThrow();
        assertThat(reloaded.getDetails()).isNull();
        assertThat(reloaded.getCurrentStep()).isEqualTo(1);
    }

    // ------------------------------------------------------------- C. documents

    @Test
    @DisplayName("B. Cross-owner document list/upload/download/delete all return 404 and never touch storage")
    void crossOwnerDocumentOperationsAre404() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/documents").with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        MockMultipartFile file = new MockMultipartFile("file", "pan.pdf", "application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/v1/onboarding/" + OTHER_REF + "/documents")
                        .file(file).param("documentType", "COMPANY_PAN").with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/documents/" + otherDocument.getId())
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/documents/" + otherDocument.getId() + "/content")
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/v1/onboarding/" + OTHER_REF + "/documents/" + otherDocument.getId())
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        assertThat(documentRepository.findById(otherDocument.getId())).isPresent();
        verify(imageKitStorage, never()).store(any(), any());
        verify(imageKitStorage, never()).load(any());
        verify(imageKitStorage, never()).delete(any());
    }

    @Test
    @DisplayName("B. A foreign document id under the owner's own reference is 404 (direct IDOR)")
    void foreignDocumentIdUnderOwnApplicationIs404() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents/" + otherDocument.getId())
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents/" + otherDocument.getId() + "/content")
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(delete("/api/v1/onboarding/" + OWNER_REF + "/documents/" + otherDocument.getId())
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        assertThat(documentRepository.findById(otherDocument.getId())).isPresent();
        verify(imageKitStorage, never()).load(any());
        verify(imageKitStorage, never()).delete(any());
    }

    // ------------------------------------------------------------- D. review + submit

    @Test
    @DisplayName("B. Cross-owner review/submit return 404 and cause no state change")
    void crossOwnerReviewAndSubmitAre404WithoutStateChange() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/review").with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/onboarding/" + OTHER_REF + "/submit")
                        .with(ownerAuthentication()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"declarationAccepted\":true,\"authorizedSignatoryConfirmation\":true}"))
                .andExpect(status().isNotFound());

        MerchantOnboarding reloaded = onboardingRepository.findByOnboardingReference(OTHER_REF).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(OnboardingStatus.DRAFT);
        assertThat(reloaded.getSubmittedAt()).isNull();
        assertThat(reloaded.isDeclarationAccepted()).isFalse();
    }

    // ------------------------------------------------------------- E. providers

    @Test
    @DisplayName("B. Cross-owner provider operations return 404 and never call any provider")
    void crossOwnerProviderOperationsAre404AndNeverCallProviders() throws Exception {
        mvc.perform(post("/api/v1/onboarding/" + OTHER_REF + "/company-details/verify-cin")
                        .param("entityType", "PRIVATE_LIMITED").param("cinNumber", "U74995RJ2018PTC061055")
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/onboarding/" + OTHER_REF + "/company-details/verify-gstin")
                        .param("gstinNumber", "27AAPFU0939F1ZV").with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(put("/api/v1/onboarding/" + OTHER_REF + "/signatory")
                        .with(ownerAuthentication()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Foreign Signatory\",\"designation\":\"DIRECTOR\","
                                + "\"email\":\"foreign@example.test\",\"mobileNumber\":\"917000000199\","
                                + "\"personalPan\":\"ABCDE1234F\"}"))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/onboarding/" + OTHER_REF + "/signatory/aadhaar/digilocker/start")
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/onboarding/" + OTHER_REF + "/settlement-bank")
                        .with(ownerAuthentication()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountHolderName\":\"Foreign Co\",\"accountNumber\":\"123456789012\","
                                + "\"confirmAccountNumber\":\"123456789012\",\"ifsc\":\"HDFC0001234\","
                                + "\"bankName\":\"HDFC Bank\",\"accountType\":\"CURRENT\"}"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(companyVerificationProvider, gstinVerificationProvider, panVerificationProvider,
                digiLockerVerificationProvider, bankVerificationProvider);
        verify(imageKitStorage, never()).store(any(), any());
        verify(imageKitStorage, never()).load(any());
        verify(imageKitStorage, never()).delete(any());

        MerchantOnboarding reloaded = onboardingRepository.findByOnboardingReference(OTHER_REF).orElseThrow();
        assertThat(reloaded.getDetails()).isNull();
    }

    // ------------------------------------------------------------- F. unauthenticated

    @Test
    @DisplayName("C. Unauthenticated requests to every protected application route return 401")
    void unauthenticatedRequestsReturn401() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));

        mvc.perform(put("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .contentType(MediaType.APPLICATION_JSON).content(PROFILE_BODY))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents"))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/review"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/onboarding/" + OWNER_REF + "/submit")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/onboarding/" + OWNER_REF + "/company-details/verify-cin")
                        .param("entityType", "PRIVATE_LIMITED").param("cinNumber", "U74995RJ2018PTC061055"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- D. disabled / revoked

    @Test
    @DisplayName("D. A disabled merchant's valid JWT is rejected with 401")
    void disabledMerchantTokenReturns401() throws Exception {
        String token = tokenFor(owner.getId(), owner.getTokenVersion());
        owner.setStatus(MerchantAccountStatus.DISABLED);
        accountRepository.saveAndFlush(owner);

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("D. A revoked (token-version mismatch) JWT is rejected with 401")
    void revokedMerchantTokenReturns401() throws Exception {
        String token = tokenFor(owner.getId(), owner.getTokenVersion());
        owner.setTokenVersion(owner.getTokenVersion() + 1);
        accountRepository.saveAndFlush(owner);

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- E. forged identifiers

    @Test
    @DisplayName("E. Forged merchant ids in headers/query params are ignored")
    void forgedMerchantIdentifiersAreIgnored() throws Exception {
        // Forging the foreign id does not grant access to the foreign application.
        mvc.perform(get("/api/v1/onboarding/" + OTHER_REF + "/business-profile")
                        .header("X-Merchant-Id", String.valueOf(other.getId()))
                        .param("merchantId", String.valueOf(other.getId()))
                        .with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        // The same forged values do not corrupt access to the owner's own application.
        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .header("X-Merchant-Id", String.valueOf(other.getId()))
                        .param("merchantId", String.valueOf(other.getId()))
                        .with(ownerAuthentication()))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------- F/G. unknown + legacy

    @Test
    @DisplayName("F. Unknown onboarding reference returns 404")
    void unknownReferenceReturns404() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + UNKNOWN_REF + "/business-profile").with(ownerAuthentication()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @DisplayName("G. A legacy application without a proven owner is inaccessible to every merchant")
    void unownedLegacyApplicationIsInaccessible() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + LEGACY_REF + "/business-profile").with(ownerAuthentication()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/onboarding/" + LEGACY_REF + "/business-profile").with(otherAuthentication()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/onboarding/" + LEGACY_REF + "/review").with(ownerAuthentication()))
                .andExpect(status().isNotFound());

        MerchantOnboarding reloaded = onboardingRepository.findByOnboardingReference(LEGACY_REF).orElseThrow();
        assertThat(reloaded.getMerchantId()).isNull();
    }

    // ------------------------------------------------------------- H. creation ownership

    @Test
    @DisplayName("H. Creation assigns the owner from the validated principal, ignoring forged ids")
    void creationAssignsOwnerFromPrincipal() throws Exception {
        seedVerifiedOtps(OWNER_EMAIL, OWNER_MOBILE);

        String body = mvc.perform(post("/api/v1/onboarding/applications")
                        .with(ownerAuthentication())
                        .header("X-Merchant-Id", String.valueOf(other.getId()))
                        .param("merchantId", String.valueOf(other.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + OWNER_EMAIL + "\",\"mobileNumber\":\"+" + OWNER_MOBILE + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();

        String reference = extractReference(body);
        MerchantOnboarding created = onboardingRepository.findByOnboardingReference(reference).orElseThrow();
        assertThat(created.getMerchantId()).isEqualTo(owner.getId());
        assertThat(created.getMerchantId()).isNotEqualTo(other.getId());
    }

    @Test
    @DisplayName("H. An idempotency key never returns another merchant's application")
    void idempotencyKeyNeverLeaksForeignApplication() throws Exception {
        seedVerifiedOtps(OWNER_EMAIL, OWNER_MOBILE);

        String body = mvc.perform(post("/api/v1/onboarding/applications")
                        .with(ownerAuthentication())
                        .header("Idempotency-Key", "shared-ownership-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + OWNER_EMAIL + "\",\"mobileNumber\":\"+" + OWNER_MOBILE + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String ownerReference = extractReference(body);

        mvc.perform(post("/api/v1/onboarding/applications")
                        .with(otherAuthentication())
                        .header("Idempotency-Key", "shared-ownership-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + OTHER_EMAIL + "\",\"mobileNumber\":\"+" + OTHER_MOBILE + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_CONFLICT"))
                .andExpect(content().string(not(containsString(ownerReference))));

        long otherApplications = onboardingRepository.findAll().stream()
                .filter(a -> other.getId().equals(a.getMerchantId()))
                .count();
        assertThat(otherApplications).isEqualTo(1);
    }

// ------------------------------------------------------------- real JWT + ownership integration

    @Test
    @DisplayName("A. Owner's signed JWT can access its own application through the filter and interceptor")
    void signedJwtOwnerCanAccessOwnApplication() throws Exception {
        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(owner.getId(), owner.getTokenVersion())))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("B. Another merchant's signed JWT cannot access the application, documents, or provider operation")
    void signedJwtCrossMerchantRequestsAreBlockedBeforeExternalCalls() throws Exception {
        String otherToken = "Bearer " + tokenFor(other.getId(), other.getTokenVersion());

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/business-profile")
                        .header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/onboarding/" + OWNER_REF + "/documents/" + ownerDocument.getId() + "/content")
                        .header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/onboarding/" + OWNER_REF + "/company-details/verify-cin")
                        .param("entityType", "PRIVATE_LIMITED")
                        .param("cinNumber", "U74995RJ2018PTC061055")
                        .header(HttpHeaders.AUTHORIZATION, otherToken))
                .andExpect(status().isNotFound());

        assertThat(documentRepository.findById(ownerDocument.getId())).isPresent();
        verifyNoInteractions(companyVerificationProvider, gstinVerificationProvider, panVerificationProvider,
                digiLockerVerificationProvider, bankVerificationProvider);
        verify(imageKitStorage, never()).store(any(), any());
        verify(imageKitStorage, never()).load(any());
        verify(imageKitStorage, never()).delete(any());
    }

    @Test
    @DisplayName("H. A forged merchantId body cannot change JWT ownership or leak an idempotent application")
    void forgedMerchantIdBodyCannotChangeOwnershipOrLeakApplication() throws Exception {
        seedVerifiedOtps(OWNER_EMAIL, OWNER_MOBILE);
        String idempotencyKey = "forged-merchant-body-key";
        String ownerBody = "{\"email\":\"" + OWNER_EMAIL + "\",\"mobileNumber\":\"+" + OWNER_MOBILE
                + "\",\"merchantId\":" + other.getId() + "}";

        String response = mvc.perform(post("/api/v1/onboarding/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(owner.getId(), owner.getTokenVersion()))
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ownerBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        String ownerReference = extractReference(response);
        MerchantOnboarding created = onboardingRepository.findByOnboardingReference(ownerReference).orElseThrow();
        assertThat(created.getMerchantId()).isEqualTo(owner.getId());
        assertThat(created.getMerchantId()).isNotEqualTo(other.getId());

        String foreignBody = "{\"email\":\"" + OTHER_EMAIL + "\",\"mobileNumber\":\"+" + OTHER_MOBILE
                + "\",\"merchantId\":" + owner.getId() + "}";
        mvc.perform(post("/api/v1/onboarding/applications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenFor(other.getId(), other.getTokenVersion()))
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(foreignBody))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_CONFLICT"))
                .andExpect(content().string(not(containsString(ownerReference))));

        MerchantOnboarding idempotentApplication = onboardingRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();
        assertThat(idempotentApplication.getMerchantId()).isEqualTo(owner.getId());
    }
    // ------------------------------------------------------------- helpers

    private RequestPostProcessor ownerAuthentication() {
        return authentication(principalAuthentication(owner, OWNER_EMAIL, OWNER_MOBILE));
    }

    private RequestPostProcessor otherAuthentication() {
        return authentication(principalAuthentication(other, OTHER_EMAIL, OTHER_MOBILE));
    }

    private static UsernamePasswordAuthenticationToken principalAuthentication(
            MerchantAccount account, String email, String mobile) {
        OnboardingPrincipal principal = new OnboardingPrincipal(String.valueOf(account.getId()), email, mobile);
        return UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority("ONBOARDING_ACCESS")));
    }

    private static MerchantAccount account(String email, String mobile,
                                           MerchantAccountStatus status, Instant now) {
        MerchantAccount account = new MerchantAccount();
        account.setEmail(email);
        account.setEmailVerifiedAt(now);
        account.setMobile(mobile);
        account.setMobileVerifiedAt(now);
        account.setStatus(status);
        account.setTokenVersion(0L);
        return account;
    }

    private static MerchantOnboarding application(String reference, Long merchantId,
                                                  String email, String mobile, Instant now) {
        MerchantOnboarding app = new MerchantOnboarding();
        app.setMerchantId(merchantId);
        app.setOnboardingReference(reference);
        app.setEmail(email);
        app.setMobile(mobile);
        app.setEmailVerifiedAt(now);
        app.setMobileVerifiedAt(now);
        app.setStatus(OnboardingStatus.DRAFT);
        app.setCurrentStage(1);
        app.setCurrentStep(1);
        return app;
    }

    private void seedVerifiedOtps(String email, String mobile) {
        Instant now = Instant.now();
        EmailOtp emailOtp = new EmailOtp();
        emailOtp.setEmail(email);
        emailOtp.setOtpHash("x");
        emailOtp.setOtpStatus(EmailOtpStatus.VERIFIED);
        emailOtp.setAttempts(0);
        emailOtp.setExpiresAt(now.plusSeconds(300));
        emailOtp.setVerifiedAt(now);
        emailOtp.setLastSentAt(now);
        emailOtp.setSendCount(1);
        emailOtp.setSendWindowStartedAt(now);
        emailOtpRepository.save(emailOtp);

        MobileOtp mobileOtp = new MobileOtp();
        mobileOtp.setMobile(mobile);
        mobileOtp.setOtpStatus(MobileOtpStatus.VERIFIED);
        mobileOtp.setAttempts(0);
        mobileOtp.setVerifiedAt(now);
        mobileOtp.setLastSentAt(now);
        mobileOtp.setSendCount(1);
        mobileOtp.setSendWindowStartedAt(now);
        mobileOtpRepository.save(mobileOtp);
    }

    private static String extractReference(String body) {
        int idx = body.indexOf("\"onboardingReference\":\"");
        String rest = body.substring(idx + "\"onboardingReference\":\"".length());
        return rest.substring(0, rest.indexOf('"'));
    }

    private String tokenFor(Long merchantId, long tokenVersion) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.getIssuer())
                .subject(String.valueOf(merchantId))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(15)))
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_TYPE_CLAIM,
                        OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_VERSION_CLAIM, tokenVersion)
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
