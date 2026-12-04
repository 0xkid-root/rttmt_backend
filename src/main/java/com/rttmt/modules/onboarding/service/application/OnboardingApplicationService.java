package com.rttmt.modules.onboarding.service.application;

import com.rttmt.modules.onboarding.dto.request.CreateOnboardingRequest;
import com.rttmt.modules.onboarding.dto.response.OnboardingApplicationResponse;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStatus;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;

/**
 * Parent application creation. Application created only after BOTH email and
 * mobile OTP verification (backend-checked against existing OTP modules; no
 * MSG91 re-call; no trusted frontend verified flags). No ownership/auth
 * mechanism exists yet (see report). No OTP/MSG91 data stored.
 */
@Service
public class OnboardingApplicationService {

    public static final String ONBOARDING_NOT_FOUND = "ONBOARDING_NOT_FOUND";
    public static final String EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED";
    public static final String MOBILE_NOT_VERIFIED = "MOBILE_NOT_VERIFIED";
    public static final String ONBOARDING_NOT_EDITABLE = OnboardingSteps.ONBOARDING_NOT_EDITABLE;

    public static final int TOTAL_STEPS = OnboardingSteps.TOTAL_STEPS;
    public static final int BUSINESS_PROFILE_STEP = OnboardingSteps.BUSINESS_PROFILE_STEP;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private final MerchantOnboardingRepository repository;
    private final EmailOtpService emailOtpService;
    private final MobileOtpService mobileOtpService;

    public OnboardingApplicationService(MerchantOnboardingRepository repository,
                                        EmailOtpService emailOtpService,
                                        MobileOtpService mobileOtpService) {
        this.repository = repository;
        this.emailOtpService = emailOtpService;
        this.mobileOtpService = mobileOtpService;
    }

    @Transactional
    public OnboardingApplicationResponse createApplication(CreateOnboardingRequest request, String idempotencyKey) {
        // duplicate-request protection via optional Idempotency-Key
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existing = repository.findByIdempotencyKey(idempotencyKey.trim());
            if (existing.isPresent()) {
                return OnboardingApplicationResponse.from(existing.get());
            }
        }

        String email = EmailOtpService.normalizeEmail(request.email());
        String mobile = MobileNumberNormalizer.normalize(request.mobileNumber());

        // 1-4: verify email + mobile using existing OTP state (no MSG91 re-call, no duplicate logic)
        if (!emailOtpService.isEmailVerified(email)) {
            throw new BusinessException(EMAIL_NOT_VERIFIED, "Email has not been verified.", HttpStatus.BAD_REQUEST);
        }
        if (!mobileOtpService.isMobileVerified(mobile)) {
            throw new BusinessException(MOBILE_NOT_VERIFIED, "Mobile number has not been verified.", HttpStatus.BAD_REQUEST);
        }

        Instant emailVerifiedAt = emailOtpService.emailVerifiedAt(email);
        Instant mobileVerifiedAt = mobileOtpService.mobileVerifiedAt(mobile);
        Instant now = Instant.now();
        if (emailVerifiedAt == null) { emailVerifiedAt = now; }
        if (mobileVerifiedAt == null) { mobileVerifiedAt = now; }

        // 5-10: create DRAFT + unique reference + verification timestamps + init step + progress
        MerchantOnboarding app = new MerchantOnboarding();
        app.setOnboardingReference(generateUniqueReference());
        app.setEmail(email);
        app.setMobile(mobile);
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


