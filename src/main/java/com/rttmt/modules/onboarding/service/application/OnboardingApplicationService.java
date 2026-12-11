package com.rttmt.modules.onboarding.service.application;

import com.rttmt.modules.onboarding.dto.request.CreateOnboardingRequest;
import com.rttmt.modules.onboarding.dto.response.OnboardingApplicationResponse;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.service.MerchantIdentityService;
import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.auth.service.OnboardingTokenService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ErrorCode;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;

/**
 * Parent application creation. Application created only after BOTH email and
 * mobile OTP verification (backend-checked against existing OTP modules; no
 * MSG91 re-call; no trusted frontend verified flags).
 *
 * <p><b>Identity + ownership:</b> the authenticated merchant ID comes from the
 * verified JWT principal. The request body cannot establish or override identity
 * or ownership: its email/mobile must exactly match the authenticated merchant's
 * verified contacts and the new application is owned by that merchant. A shared
 * idempotency key never returns (or leaks the existence of) another merchant's
 * application.
 */
@Service
public class OnboardingApplicationService {

    public static final String ONBOARDING_NOT_FOUND = "ONBOARDING_NOT_FOUND";
    public static final String EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED";
    public static final String MOBILE_NOT_VERIFIED = "MOBILE_NOT_VERIFIED";
    public static final String MERCHANT_CONTACT_MISMATCH = "MERCHANT_CONTACT_MISMATCH";
    public static final String MERCHANT_ACCOUNT_NOT_FOUND = "MERCHANT_ACCOUNT_NOT_FOUND";
    public static final String MERCHANT_ACCOUNT_INACTIVE = "MERCHANT_ACCOUNT_INACTIVE";
    public static final String IDEMPOTENCY_KEY_CONFLICT = "IDEMPOTENCY_KEY_CONFLICT";
    public static final String UNAUTHORIZED = ErrorCode.UNAUTHORIZED.getCode();
    public static final String ONBOARDING_NOT_EDITABLE = OnboardingSteps.ONBOARDING_NOT_EDITABLE;

    public static final int TOTAL_STEPS = OnboardingSteps.TOTAL_STEPS;
    public static final int BUSINESS_PROFILE_STEP = OnboardingSteps.BUSINESS_PROFILE_STEP;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private final MerchantOnboardingRepository repository;
    private final EmailOtpService emailOtpService;
    private final MobileOtpService mobileOtpService;
    private final MerchantIdentityService merchantIdentityService;
    private final OnboardingIdentityProperties identityProperties;
    private final Clock clock;

    public OnboardingApplicationService(MerchantOnboardingRepository repository,
                                        EmailOtpService emailOtpService,
                                        MobileOtpService mobileOtpService,
                                        MerchantIdentityService merchantIdentityService,
                                        OnboardingIdentityProperties identityProperties,
                                        Clock clock) {
        this.repository = repository;
        this.emailOtpService = emailOtpService;
        this.mobileOtpService = mobileOtpService;
        this.merchantIdentityService = merchantIdentityService;
        this.identityProperties = identityProperties;
        this.clock = clock;
    }

    @Transactional
    public OnboardingApplicationResponse createApplication(CreateOnboardingRequest request,
                                                           String idempotencyKey,
                                                           String authenticatedMerchantId) {
        MerchantAccount account = resolveAuthenticatedMerchant(authenticatedMerchantId);

        String email = EmailOtpService.normalizeEmail(request.email());
        String mobile = MobileNumberNormalizer.normalize(request.mobileNumber());

        // The request body can never override the authenticated merchant identity.
        if (!account.getEmail().equals(email) || !account.getMobile().equals(mobile)) {
            throw new BusinessException(
                    MERCHANT_CONTACT_MISMATCH,
                    "The application email and mobile number must match the authenticated merchant.",
                    HttpStatus.FORBIDDEN);
        }

        // duplicate-request protection via optional Idempotency-Key
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = repository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                MerchantOnboarding app = existing.get();
                // Never return another merchant's application: ownership is authoritative.
                if (!account.getId().equals(app.getMerchantId())) {
                    throw new BusinessException(
                            IDEMPOTENCY_KEY_CONFLICT,
                            "The idempotency key is not available.",
                            HttpStatus.CONFLICT);
                }
                // Defence in depth: the stored contacts must still match the authenticated merchant.
                if (!email.equals(app.getEmail()) || !mobile.equals(app.getMobile())) {
                    throw new BusinessException(
                            MERCHANT_CONTACT_MISMATCH,
                            "The idempotency key is already associated with a different merchant.",
                            HttpStatus.CONFLICT);
                }
                return OnboardingApplicationResponse.from(app);
            }
        }

        // 1-4: verify email + mobile using existing OTP state (no MSG91 re-call, no duplicate logic)
        if (!emailOtpService.isEmailVerified(email)) {
            throw new BusinessException(EMAIL_NOT_VERIFIED, "Email has not been verified.", HttpStatus.BAD_REQUEST);
        }
        if (!mobileOtpService.isMobileVerified(mobile)) {
            throw new BusinessException(MOBILE_NOT_VERIFIED, "Mobile number has not been verified.", HttpStatus.BAD_REQUEST);
        }

        Instant emailVerifiedAt = emailOtpService.emailVerifiedAt(email);
        Instant mobileVerifiedAt = mobileOtpService.mobileVerifiedAt(mobile);
        if (emailVerifiedAt == null) {
            throw new BusinessException(EMAIL_NOT_VERIFIED, "Email has not been verified.", HttpStatus.BAD_REQUEST);
        }
        if (mobileVerifiedAt == null) {
            throw new BusinessException(MOBILE_NOT_VERIFIED, "Mobile number has not been verified.", HttpStatus.BAD_REQUEST);
        }

        Instant now = clock.instant();
        java.time.Duration verificationTtl = identityProperties.getVerificationTtl();
        if (!emailVerifiedAt.plus(verificationTtl).isAfter(now)) {
            throw new BusinessException(
                    OnboardingTokenService.EMAIL_VERIFICATION_EXPIRED,
                    "Email verification has expired. Please verify the email again.",
                    HttpStatus.BAD_REQUEST);
        }
        if (!mobileVerifiedAt.plus(verificationTtl).isAfter(now)) {
            throw new BusinessException(
                    OnboardingTokenService.MOBILE_VERIFICATION_EXPIRED,
                    "Mobile verification has expired. Please verify the mobile number again.",
                    HttpStatus.BAD_REQUEST);
        }

        // 5-10: create DRAFT + unique reference + verification timestamps + init step + progress
        MerchantOnboarding app = new MerchantOnboarding();
        app.setMerchantId(account.getId());   // owner from validated principal only
        app.setOnboardingReference(generateUniqueReference());
        app.setEmail(account.getEmail());
        app.setMobile(account.getMobile());
        app.setEmailVerifiedAt(emailVerifiedAt);
        app.setMobileVerifiedAt(mobileVerifiedAt);
        app.setStatus(OnboardingStatus.DRAFT);
        // Step 1 verified; ready for Step 2 Business Profile.
        app.setCurrentStage(2);
        app.setCurrentStep(2);
        app.setSubmittedAt(null);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            app.setIdempotencyKey(idempotencyKey.trim());
        }

        for (int step = 1; step <= TOTAL_STEPS; step++) {
            MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
            p.setOnboarding(app);
            p.setStepNumber(step);
            if (step == 1) {
                p.setStepStatus(OnboardingStepStatus.COMPLETED); // OTP-verified contacts
                p.setCompletedAt(now);
            } else {
                p.setStepStatus(OnboardingStepStatus.NOT_STARTED);
            }
            app.getStepProgress().add(p);
        }

        MerchantOnboarding saved = repository.save(app);
        return OnboardingApplicationResponse.from(saved);
    }

    private MerchantAccount resolveAuthenticatedMerchant(String merchantId) {
        if (merchantId == null || merchantId.isBlank()) {
            throw new BusinessException(
                    UNAUTHORIZED, "Authentication is required to create an onboarding application.",
                    HttpStatus.UNAUTHORIZED);
        }
        Long id;
        try {
            id = Long.valueOf(merchantId);
        } catch (NumberFormatException ex) {
            throw new BusinessException(
                    UNAUTHORIZED, "Authentication is required to create an onboarding application.",
                    HttpStatus.UNAUTHORIZED);
        }
        MerchantAccount account = merchantIdentityService.findById(id)
                .orElseThrow(() -> new BusinessException(
                        MERCHANT_ACCOUNT_NOT_FOUND,
                        "The authenticated merchant identity was not found.",
                        HttpStatus.UNAUTHORIZED));
        if (account.getStatus() != MerchantAccountStatus.ACTIVE) {
            throw new BusinessException(
                    MERCHANT_ACCOUNT_INACTIVE,
                    "The authenticated merchant is not active.",
                    HttpStatus.UNAUTHORIZED);
        }
        return account;
    }

    /** Unique non-sequential public reference. */
    private String generateUniqueReference() {
        String ref;
        int guard = 0;
        do {
            ref = "RTTMT-ONB-" + randomHex(8);
            if (++guard > 50) {
                throw new BusinessException("ONBOARDING_REFERENCE_GENERATION_FAILED",
                        "Could not generate a unique reference.", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } while (repository.findByOnboardingReference(ref).isPresent());
        return ref;
    }

    private static String randomHex(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(HEX[RANDOM.nextInt(HEX.length)]);
        }
        return sb.toString();
    }
}
