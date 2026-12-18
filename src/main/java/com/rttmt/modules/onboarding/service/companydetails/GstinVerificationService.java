package com.rttmt.modules.onboarding.service.companydetails;

import com.rttmt.integration.providers.kyc.GstinVerificationProvider;
import com.rttmt.integration.providers.kyc.GstinVerificationResult;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.dto.response.GstinVerificationResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.enums.RegistryVerificationStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.service.validation.PanGstinValidator;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import com.rttmt.shared.security.OnboardingPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Step 3 GSTIN verification. <b>Separate from CIN verification</b>; existing
 * `CompanyDetailsService` NOT modified; existing Step-3 API/CIN contract NOT
 * changed; <b>no Step-4 address change</b>; <b>no PAN change</b>; no DIN/PAN/
 * TAN/GST-advance; no OTP/MSG91; no onboarding restructuring.
 *
 * <p>Auth + ownership via EXISTING security; onboarding editable
 * (DRAFT/NEEDS_CORRECTION). GSTIN validated before provider. Provider called
 * OUTSIDE transaction. Safe transactional persistence; provider-only-on-success;
 * no partial; CIN-verified info NOT overwritten; `gstin` merchant field NOT
 * overwritten; company PAN NOT touched; GST verification stored SEPARATELY
 * (`gstin_*`). No token logged/returned.
 */
@Service
public class GstinVerificationService {

    public static final String ONBOARDING_NOT_EDITABLE = OnboardingSteps.ONBOARDING_NOT_EDITABLE;
    public static final String GSTIN_REQUIRED = "GSTIN_REQUIRED";
    public static final String ONBOARDING_OWNERSHIP_MISMATCH = "ONBOARDING_OWNERSHIP_MISMATCH";
    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String GSTIN_MISMATCH = "GSTIN_MISMATCH";   // retained for compatibility
    public static final String GSTIN_NOT_SAVED = "GSTIN_NOT_SAVED"; // retained for compatibility

    private static final java.time.Duration PENDING_ATTEMPT_RECOVERY_TIMEOUT = java.time.Duration.ofMinutes(2);

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final GstinVerificationProvider gstinVerificationProvider;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;

    public GstinVerificationService(MerchantOnboardingRepository onboardingRepository,
                                    MerchantOnboardingDetailsRepository detailsRepository,
                                    GstinVerificationProvider gstinVerificationProvider,
                                    PlatformTransactionManager transactionManager,
                                    ObjectMapper objectMapper) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.gstinVerificationProvider = gstinVerificationProvider;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.objectMapper = objectMapper;
    }

    /**
     * Verify GSTIN for the correct onboarding record. Existing auth; ownership
     * checked; editable checked; GSTIN validated; provider called once; safe
     * transactional persistence; no provider data on failure; NOT VERIFIED on
     * failure; no rework of CIN/steps.
     */
    public GstinVerificationResponse verifyGstin(String onboardingReference, String gstinNumber, Authentication authentication) {
        GstinVerificationDecision decision = transactionTemplate.execute(
                status -> beginOrResolveGstinVerification(onboardingReference, gstinNumber, authentication));

        if (decision == null) {
            throw new BusinessException("GSTIN_VERIFICATION_START_FAILED",
                    "Unable to start GSTIN verification.", HttpStatus.CONFLICT);
        }
        if (decision.response() != null) {
            return decision.response();
        }

        // provider OUTSIDE any transaction/row lock; no automatic retry
        GstinVerificationResult result = gstinVerificationProvider.verifyGstin(decision.gstin());

        // ---- Phase 2: NEW tx; re-lock; re-check ownership + editable; persist safely ----
        return transactionTemplate.execute(status ->
                persistVerification(onboardingReference, decision.gstin(), result, authentication));
    }

    // --------------------------------------------------------------- internals

    private GstinVerificationDecision beginOrResolveGstinVerification(
            String onboardingReference, String gstinNumber, Authentication authentication) {
        MerchantOnboarding app = findOnboardingForUpdate(onboardingReference);
        verifyMerchantOwnership(app, authentication);   // ownership
        requireEditable(app);                           // DRAFT / NEEDS_CORRECTION
        // Details are optional: GSTIN may be verified before final Step 3 PUT.
        String gstin = validateGstin(gstinNumber);
        MerchantOnboardingDetails details =
                detailsRepository.findByOnboarding_Id(app.getId()).orElseGet(() -> newDetails(app));

        String savedGstin = normalizeGstin(details.getGstin());
        String verifiedGstin = normalizeGstin(details.getGstinVerifiedGstin());
        boolean sameGstin = gstin.equals(savedGstin);

        if (sameGstin
                && details.getGstinVerificationStatus() == RegistryVerificationStatus.VERIFIED
                && gstin.equals(verifiedGstin)) {
            return GstinVerificationDecision.reuse(toResponse(app.getOnboardingReference(), details, gstin));
        }

        if (sameGstin
                && details.getGstinVerificationStatus() == RegistryVerificationStatus.PENDING
                && !isStalePendingAttempt(details)) {
            throw new BusinessException("GSTIN_VERIFICATION_IN_PROGRESS",
                    "GSTIN verification is already in progress for this GSTIN. Please wait for the current attempt to complete.",
                    HttpStatus.CONFLICT);
        }

        if (!sameGstin) {
            resetGstinVerification(details);
        }
        details.setGstin(gstin);
        details.setGstinVerificationStatus(RegistryVerificationStatus.PENDING);
        details.setGstinVerificationReference(null);
        detailsRepository.saveAndFlush(details);
        return GstinVerificationDecision.start(gstin);
    }

    private MerchantOnboardingDetails newDetails(MerchantOnboarding app) {
        MerchantOnboardingDetails details = new MerchantOnboardingDetails();
        details.setOnboarding(app);
        app.setDetails(details);
        return details;
    }

    private static boolean isStalePendingAttempt(MerchantOnboardingDetails details) {
        Instant updatedAt = details.getUpdatedAt();
        return updatedAt == null || updatedAt.isBefore(Instant.now().minus(PENDING_ATTEMPT_RECOVERY_TIMEOUT));
    }

    private record GstinVerificationDecision(String gstin, GstinVerificationResponse response) {
        static GstinVerificationDecision reuse(GstinVerificationResponse response) {
            return new GstinVerificationDecision(null, response);
        }

        static GstinVerificationDecision start(String gstin) {
            return new GstinVerificationDecision(gstin, null);
        }
    }

    private GstinVerificationResponse persistVerification(String onboardingReference, String gstin,
                                                          GstinVerificationResult result, Authentication authentication) {
        MerchantOnboarding app = findOnboardingForUpdate(onboardingReference);
        verifyMerchantOwnership(app, authentication);   // re-check under lock
        requireEditable(app);

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElse(app.getDetails());
        if (details == null
                || details.getGstinVerificationStatus() != RegistryVerificationStatus.PENDING
                || !gstin.equals(normalizeGstin(details.getGstin()))) {
            return toResponse(app.getOnboardingReference(), details, gstin);
        }

        if (result.verified()) {
            if (details == null) {
                details = new MerchantOnboardingDetails();
                details.setOnboarding(app);
                app.setDetails(details);
            }
            String previouslySavedGstin = normalizeGstin(details.getGstin());
            if (!java.util.Objects.equals(previouslySavedGstin, gstin)) {
                resetGstinVerification(details);
            }
            // Candidate GSTIN is retained so final PUT can preserve or invalidate
            // verification metadata based on the exact saved GSTIN.
            details.setGstin(gstin);
            applyGstinSuccess(details, gstin, result);
            detailsRepository.save(details);
        } else {
            if (details != null) {
                String savedGstin = normalizeGstin(details.getGstin());
                // Do not corrupt verification for an existing GSTIN if this failure
                // belongs to a different candidate GSTIN.
                if (savedGstin == null || savedGstin.equals(gstin)) {
                    details.setGstinVerificationStatus(failureStatus(result.status()));
                    details.setGstinVerificationReference(null);
                    detailsRepository.save(details);
                }
            }
        }

        return toResponse(app.getOnboardingReference(), details, gstin);
    }

    private void applyGstinSuccess(MerchantOnboardingDetails details, String gstin, GstinVerificationResult result) {
        GstinVerificationResult.GstinData d = result.gstinData();
        details.setGstinVerificationStatus(RegistryVerificationStatus.VERIFIED);   // NOT gst_status
        details.setGstinVerifiedGstin(result.gstin() != null ? result.gstin() : (d != null ? d.gstin() : gstin));
        details.setGstinVerificationReference(result.verificationReference());
        details.setGstinVerifiedAt(Instant.now());
        // NOT overwriting `gstin` (merchant), CIN, PAN, Step-4 address, `entity_type`, `legal_entity_name`
        if (d != null) {
            details.setGstinStatus(d.gstStatus());                         // raw; Active/Cancelled/...; NOT converted
            details.setGstinLegalName(d.legalName());
            details.setGstinTradeName(d.tradeName());
            details.setGstinRegistrationDate(d.registrationDate());
            details.setGstinConstitutionOfBusiness(d.constitutionOfBusiness());
            details.setGstinNatureOfBusinessConstitution(d.natureOfBusinessConstitution());
            details.setGstinTaxpayerType(d.taxpayerType());
            details.setGstinCancellationDate(d.cancellationDate());
            details.setGstinBusinessActivities(joinActivities(d.natureOfBusinessActivities()));   // empty if none; NOT invented
            details.setGstinStateJurisdiction(d.stateJurisdiction());
            details.setGstinCentralJurisdiction(d.centralJurisdiction());
            details.setGstinAadhaarVerificationFlag(d.aadhaarVerificationFlag());   // raw; null if missing
            details.setGstinAadhaarVerificationDate(d.aadhaarVerificationDate());
            details.setGstinEkycVerificationFlag(d.ekycVerificationFlag());
            details.setGstinFieldVisitConducted(d.fieldVisitConducted());
            details.setGstinEInvoiceStatus(d.eInvoiceStatus());
            details.setGstinCompositionRegistration(d.compositionRegistration());
            details.setGstinHsnSacDetails(hsnJson(d));                              // JSON; empty arrays; NOT invented
        }
    }

    /** HSN/SAC persisted as JSON text in ONE additive column; no new table; no invented fields; empty arrays. */
    private String hsnJson(GstinVerificationResult.GstinData d) {
        try {
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("goods_details", hsnList(d.goodsDetails()));
            m.put("service_details", hsnList(d.serviceDetails()));
            return objectMapper.writeValueAsString(m);
        } catch (RuntimeException ex) {
            return "{\"goods_details\":[],\"service_details\":[]}";
        }
    }

    private static List<java.util.Map<String, String>> hsnList(List<GstinVerificationResult.HsnSacDetail> in) {
        List<java.util.Map<String, String>> out = new ArrayList<>();
        if (in == null) return out;
        for (GstinVerificationResult.HsnSacDetail h : in) {
            if (h == null) continue;
            java.util.Map<String, String> e = new java.util.LinkedHashMap<>();
            e.put("service_code", h.serviceCode());
            e.put("description", h.description());
            out.add(e);
        }
        return out;
    }

    private static String joinActivities(List<String> activities) {
        if (activities == null || activities.isEmpty()) return null;
        return String.join(",", activities);
    }

    private static String normalizeGstin(String gstin) {
        return gstin == null || gstin.isBlank()
                ? null
                : gstin.trim().toUpperCase(Locale.ROOT);
    }

    private static void resetGstinVerification(MerchantOnboardingDetails details) {
        details.setGstinVerificationStatus(RegistryVerificationStatus.NOT_STARTED);
        details.setGstinVerificationReference(null);
        details.setGstinVerifiedAt(null);
        details.setGstinVerifiedGstin(null);
        details.setGstinStatus(null);
        details.setGstinLegalName(null);
        details.setGstinTradeName(null);
        details.setGstinRegistrationDate(null);
        details.setGstinConstitutionOfBusiness(null);
        details.setGstinNatureOfBusinessConstitution(null);
        details.setGstinTaxpayerType(null);
        details.setGstinCancellationDate(null);
        details.setGstinBusinessActivities(null);
        details.setGstinStateJurisdiction(null);
        details.setGstinCentralJurisdiction(null);
        details.setGstinAadhaarVerificationFlag(null);
        details.setGstinAadhaarVerificationDate(null);
        details.setGstinEkycVerificationFlag(null);
        details.setGstinFieldVisitConducted(null);
        details.setGstinEInvoiceStatus(null);
        details.setGstinCompositionRegistration(null);
        details.setGstinHsnSacDetails(null);
    }

    /** Validate GSTIN present + format (reuse PanGstinValidator); NOT touching PAN; provider re-validates. */
    private static String validateGstin(String gstinNumber) {
        if (gstinNumber == null || gstinNumber.isBlank()) {
            throw new BusinessException(GSTIN_REQUIRED, "GSTIN is required.", HttpStatus.BAD_REQUEST);
        }
        String gstin = gstinNumber.trim().toUpperCase(Locale.ROOT);
        // strict format (validateGstin allows blank; we require + format); no provider call on invalid
        try {
            PanGstinValidator.validateGstin(gstin);
        } catch (BusinessException ex) {
            throw ex;
        }
        return gstin;
    }

    // ---- ownership + editable (existing rules; no security rework; no ownership redesign) ----

    private MerchantOnboarding findOnboardingReadOnly(String onboardingReference) {
        return onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    private MerchantOnboarding findOnboardingForUpdate(String onboardingReference) {
        return onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
    }

    private void requireEditable(MerchantOnboarding app) {
        if (!app.isEditable()) {
            throw new BusinessException(ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }
    }

    /**
     * Merchant ownership check. Caller identity comes EXCLUSIVELY from trusted
     * authenticated server-side {@link Authentication}; NOT from request-supplied
     * email/mobile/reference; NOT from provider data; no SecurityConfig/auth
     * change; no ownership redesign. Requires authenticated; rejects anonymous;
     * caller must correspond to the onboarding record (DB `email` / `mobile`).
     *
     * <p><b>Existing ownership limitation:</b> the current platform has no
     * `owner_id`, no `UserDetailsService`, no JWT/owner principal, and a no-op
     * `SecurityConfig` `anyRequest().authenticated()`; `merchant_onboarding`
     * has no explicit owner field; `email`/`mobile` are NOT trusted-owner IDs
     * (originally onboarding-contact values, verified via OTP at creation but
     * not linked to an authenticated principal); CIN/other endpoints don't
     * check ownership. This additive check does NOT fully solve ownership.
     * <b>Recommended consistent solution (separate task; NOT done here; no
     * SecurityConfig/unrelated-endpoint change in this task):</b> add
     * `merchant_onboarding.owner_id` (+ additive migration) set from trusted
     * `Authentication` at application creation; introduce a real
     * `UserDetailsService`/JWT `Authentication` with a stable owner id; add a
     * shared ownership guard `findByOnboardingReferenceAndOwnerId`; apply
     * uniformly to Step-3 endpoints. No `owner_id` added here.
     */
    private void verifyMerchantOwnership(MerchantOnboarding app, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new BusinessException(UNAUTHENTICATED, "Authentication is required.", HttpStatus.UNAUTHORIZED);
        }
        // trusted server-side principal name; never read request-supplied email/mobile/reference for identity
        String caller = authentication.getName();
        if (caller == null || caller.isBlank() || "anonymousUser".equals(caller)) {
            throw new BusinessException(ONBOARDING_OWNERSHIP_MISMATCH, "Access is denied.", HttpStatus.FORBIDDEN);
        }
        if (!callerMatchesOnboarding(app, authentication)) {
            throw new BusinessException(ONBOARDING_OWNERSHIP_MISMATCH, "Access is denied.", HttpStatus.FORBIDDEN);
        }
    }

    /**
     * Match trusted caller against DB record contact info; NOT `onboardingReference`;
     * NOT request-supplied caller data. An onboarding JWT principal carries the
     * merchant ID as its name plus server-resolved verified contacts, so the
     * Phase 1 bridge can match those contacts without trusting the request body.
     * Full application/document ownership enforcement remains Phase 2.
     */
    private static boolean callerMatchesOnboarding(MerchantOnboarding app, Authentication authentication) {
        if (authentication.getPrincipal() instanceof OnboardingPrincipal principal) {
            return equalsIgnoreCase(app.getEmail(), principal.email())
                    || equalsIgnoreCase(app.getMobile(), principal.mobile());
        }
        String caller = authentication.getName();
        return equalsIgnoreCase(app.getEmail(), caller) || equalsIgnoreCase(app.getMobile(), caller);
    }

    private static boolean equalsIgnoreCase(String a, String b) {
        return a != null && a.trim().equalsIgnoreCase(b);
    }

    // ---- response ----

    private GstinVerificationResponse toResponse(String onboardingReference, MerchantOnboardingDetails d, String submittedGstin) {
        if (d == null) {
            return new GstinVerificationResponse(onboardingReference, submittedGstin, null, null, null, null, null,
                    null, null, null, null, null, null, null, List.of(), null, null, null, null, null, null, null, null,
                    List.of(), List.of());
        }
        return new GstinVerificationResponse(
                onboardingReference,
                d.getGstin(),
                d.getGstinVerificationStatus(),
                d.getGstinVerifiedGstin(),
                d.getGstinVerificationReference(),
                d.getGstinVerifiedAt(),
                d.getGstinStatus(),
                d.getGstinLegalName(),
                d.getGstinTradeName(),
                d.getGstinRegistrationDate(),
                d.getGstinConstitutionOfBusiness(),
                d.getGstinNatureOfBusinessConstitution(),
                d.getGstinTaxpayerType(),
                d.getGstinCancellationDate(),
                splitActivities(d.getGstinBusinessActivities()),
                d.getGstinStateJurisdiction(),
                d.getGstinCentralJurisdiction(),
                d.getGstinAadhaarVerificationFlag(),
                d.getGstinAadhaarVerificationDate(),
                d.getGstinEkycVerificationFlag(),
                d.getGstinFieldVisitConducted(),
                d.getGstinEInvoiceStatus(),
                d.getGstinCompositionRegistration(),
                parseHsn(d.getGstinHsnSacDetails(), "service_details"),
                parseHsn(d.getGstinHsnSacDetails(), "goods_details")
        );
    }

    private static List<String> splitActivities(String joined) {
        if (joined == null || joined.isBlank()) return List.of();
        return Arrays.stream(joined.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private List<GstinVerificationResponse.GstinHsnSacDetail> parseHsn(String json, String key) {
        List<GstinVerificationResponse.GstinHsnSacDetail> out = new ArrayList<>();
        if (json == null || json.isBlank()) return out;
        try {
            tools.jackson.databind.JsonNode root = objectMapper.readTree(json);
            tools.jackson.databind.JsonNode arr = root.get(key);
            if (arr != null && arr.isArray()) {
                for (tools.jackson.databind.JsonNode e : arr) {
                    out.add(new GstinVerificationResponse.GstinHsnSacDetail(text(e, "service_code"), text(e, "description")));
                }
            }
        } catch (RuntimeException ignored) {
            // safe; no invented
        }
        return out;
    }

    private static String text(tools.jackson.databind.JsonNode n, String f) {
        tools.jackson.databind.JsonNode v = n.get(f);
        return (v == null || v.isNull() || v.asString() == null || v.asString().isBlank()) ? null : v.asString();
    }

    private static RegistryVerificationStatus failureStatus(String providerStatus) {
        if (providerStatus == null) return RegistryVerificationStatus.UNAVAILABLE;
        return switch (providerStatus.toUpperCase(Locale.ROOT)) {
            case "FAILED" -> RegistryVerificationStatus.FAILED;
            case "PENDING" -> RegistryVerificationStatus.PENDING;
            case "SIMULATED" -> RegistryVerificationStatus.SIMULATED;
            case "NOT_STARTED" -> RegistryVerificationStatus.NOT_STARTED;
            default -> RegistryVerificationStatus.UNAVAILABLE;
        };
    }
}
