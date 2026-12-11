package com.rttmt.modules.onboarding.mobileotp.service;

import com.rttmt.integration.msg91.Msg91WidgetException;
import com.rttmt.integration.msg91.Msg91WidgetProvider;
import com.rttmt.integration.msg91.Msg91WidgetResult;
import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import com.rttmt.modules.onboarding.emailotp.service.OtpRateLimiter;
import com.rttmt.modules.onboarding.mobileotp.MobileOtpErrorCodes;
import com.rttmt.modules.onboarding.mobileotp.dto.response.MobileOtpSentResponse;
import com.rttmt.modules.onboarding.mobileotp.dto.response.MobileOtpVerifiedResponse;
import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import com.rttmt.modules.onboarding.mobileotp.enums.MobileOtpStatus;
import com.rttmt.modules.onboarding.mobileotp.repository.MobileOtpRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ErrorCode;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Mobile OTP application logic for Merchant Onboarding, backed by MSG91 Widget.
 *
 * <p>Provider-independent flow orchestration; MSG91 HTTP isolated in
 * {@link Msg91WidgetProvider}. Email OTP is untouched. No merchant/onboarding
 * session invented: verification state is bound to the <b>normalized mobile</b>
 * + <b>server-side MSG91 reqId</b> (never accepted from the frontend). 
 *
 * <p><b>Security policy:</b> no plaintext OTP stored; no MSG91 JWT persisted;
 * no Authkey/TokenAuth/OTP/reqId logged or returned; <b>mobile verified only
 * after BOTH {@code verifyOtp} and {@code verifyAccessToken} succeed AND the
 * verified identifier matches the normalized mobile</b>; reqId cleared after
 * verification; expired/missing/unknown/invalidated rejected; concurrency-safe.
 */
@Service
public class MobileOtpService {

    /** OTP format/length per MSG91 provider constraints (4–8 digits). */
    private static final Pattern OTP_FORMAT = Pattern.compile("\\d{4,8}");
    private static final int MAX_CONCURRENCY_RETRIES = 5;

    private final MobileOtpRepository repository;
    private final Msg91WidgetProvider widgetProvider;
    private final OtpRateLimiter rateLimiter;
    private final EmailOtpProperties properties;
    private final OnboardingIdentityProperties identityProperties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public MobileOtpService(MobileOtpRepository repository,
                            Msg91WidgetProvider widgetProvider,
                            OtpRateLimiter rateLimiter,
                            EmailOtpProperties properties,
                            OnboardingIdentityProperties identityProperties,
                            Clock clock,
                            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.widgetProvider = widgetProvider;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.identityProperties = identityProperties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ---------------------------------------------------------------- send

    public MobileOtpSentResponse sendOtp(String rawMobile, String clientIp) {
        String mobile = MobileNumberNormalizer.normalize(rawMobile);
        // per-IP rate limit (existing OtpRateLimiter, inspected + reused)
        if (!rateLimiter.tryConsume("mobile:send:ip:" + safeKey(clientIp),
                properties.getIpLimitMaxPerWindow(), properties.getSendLimitWindow())) {
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_RATE_LIMITED,
                    MobileOtpErrorCodes.MSG_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
        }

        int attempt = 0;
        while (true) {
            try {
                return transactionTemplate.execute(status -> sendInTransaction(mobile));
            } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
                attempt++;
                if (attempt >= MAX_CONCURRENCY_RETRIES) {
                    throw new BusinessException(ErrorCode.CONFLICT.getCode(),
                            "Could not process the request due to concurrent activity. Please retry.", HttpStatus.CONFLICT);
                }
            }
        }
    }

    private MobileOtpSentResponse sendInTransaction(String mobile) {
        Instant now = clock.instant();
        MobileOtp record = repository.findByMobileForUpdate(mobile).orElse(null);

        // Already verified? A fresh verification is still protected from being reset,
        // but once the verification proof is stale the contact may be re-verified.
        // The old proof is cleared when the new challenge is issued, so it can never
        // become valid again. Cooldown / attempt / rate limits below are unchanged.
        if (record != null && record.getOtpStatus() == MobileOtpStatus.VERIFIED) {
            boolean stillFresh = record.getVerifiedAt() != null
                    && record.getVerifiedAt().plus(identityProperties.getVerificationTtl()).isAfter(now);
            if (stillFresh) {
                throw new BusinessException(MobileOtpErrorCodes.MOBILE_ALREADY_VERIFIED,
                        MobileOtpErrorCodes.MSG_ALREADY_VERIFIED, HttpStatus.CONFLICT);
            }
        }

        // resend cooldown
        if (record != null && record.getLastSentAt() != null
                && now.isBefore(record.getLastSentAt().plusSeconds(properties.getResendCooldownSeconds()))) {
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_RESEND_COOLDOWN,
                    MobileOtpErrorCodes.MSG_RESEND_COOLDOWN, HttpStatus.TOO_MANY_REQUESTS);
        }

        // per-mobile send rate limit (persisted)
        RateWindow rateWindow = applySendRateLimit(record, now);

        // MSG91 Widget Send OTP. Provider failure rolls back; not marked verified. No retry on send.
        Msg91WidgetResult sendResult = widgetProvider.sendOtp(mobile);
        if (!sendResult.success()) {
            throw providerRejected(sendResult);
        }
        String reqId = sendResult.message();
        if (reqId == null || reqId.isBlank()) {
            throw new Msg91WidgetException();
        }

        if (record == null) {
            record = new MobileOtp();
            record.setMobile(mobile);
        }
        // replacement policy: new request invalidates previous active; store reqId server-side
        record.setReqId(reqId);
        record.setOtpStatus(MobileOtpStatus.PENDING);
        record.setAttempts(0);
        record.setExpiresAt(now.plus(properties.getTtl()));
        record.setVerifiedAt(null);
        record.setLastSentAt(now);
        record.setSendCount(rateWindow.sendCount());
        record.setSendWindowStartedAt(rateWindow.windowStartedAt());

        repository.saveAndFlush(record);

        return new MobileOtpSentResponse(
                "A verification code has been sent to your mobile number.",
                properties.getTtl().getSeconds(),
                properties.getResendCooldownSeconds());
    }

    // ------------------------------------------------------------- verify

    public MobileOtpVerifiedResponse verifyOtp(String rawMobile, String otp, String clientIp) {
        String mobile = MobileNumberNormalizer.normalize(rawMobile);
        if (otp == null || !OTP_FORMAT.matcher(otp).matches()) {
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_INVALID,
                    MobileOtpErrorCodes.MSG_OTP_INVALID, HttpStatus.BAD_REQUEST);
        }
        // per-IP verify rate limit
        if (!rateLimiter.tryConsume("mobile:verify:ip:" + safeKey(clientIp),
                properties.getIpLimitMaxPerWindow(), properties.getSendLimitWindow())) {
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_RATE_LIMITED,
                    MobileOtpErrorCodes.MSG_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
        }

        VerificationOutcome outcome = transactionTemplate.execute(status -> verifyInTransaction(mobile, otp));
        return toVerifiedResponse(outcome);
    }

    private VerificationOutcome verifyInTransaction(String mobile, String otp) {
        Instant now = clock.instant();
        MobileOtp record = repository.findByMobileForUpdate(mobile).orElse(null);

        if (record == null) {
            return VerificationOutcome.notFound();             // no server verification state
        }
        MobileOtpStatus status = record.getOtpStatus();
        if (status == MobileOtpStatus.VERIFIED) {
            return VerificationOutcome.alreadyVerified();      // repeated verification
        }
        if (status == MobileOtpStatus.EXPIRED
                || (record.getExpiresAt() != null && !record.getExpiresAt().isAfter(now))) {
            if (status == MobileOtpStatus.PENDING) {
                record.setOtpStatus(MobileOtpStatus.EXPIRED);
                repository.saveAndFlush(record);
            }
            return VerificationOutcome.expired();
        }
        if (status != MobileOtpStatus.PENDING) {
            return VerificationOutcome.invalid();              // invalidated
        }
        if (record.getReqId() == null || record.getReqId().isBlank()) {
            return VerificationOutcome.notFound();             // missing reqId
        }
        if (record.getAttempts() >= properties.getMaxAttempts()) {
            record.setOtpStatus(MobileOtpStatus.INVALIDATED);
            repository.saveAndFlush(record);
            return VerificationOutcome.maxAttemptsExceeded();
        }

        // Step 4: MSG91 Verify OTP. reqId is server-side; never client-supplied.
        Msg91WidgetResult verifyResult = widgetProvider.verifyOtp(record.getReqId(), otp); // throws -> rollback, not verified
        if (!verifyResult.success()) {
            // Step 5 not reached; incorrect OTP. Count attempt; persist (not rolled back).
            int attempts = record.getAttempts() + 1;
            record.setAttempts(attempts);
            if (attempts >= properties.getMaxAttempts()) {
                record.setOtpStatus(MobileOtpStatus.INVALIDATED);
                record.setReqId(null);
                repository.saveAndFlush(record);
                return VerificationOutcome.maxAttemptsExceeded();
            }
            repository.saveAndFlush(record);
            return VerificationOutcome.invalidOtp();
        }

        // Step 5-6: extract JWT; immediately Verify Access Token. JWT never stored/returned/logged.
        String accessToken = verifyResult.message();
        if (accessToken == null || accessToken.isBlank()) {
            throw new Msg91WidgetException();                  // no JWT -> not verified
        }
        Msg91WidgetResult tokenResult = widgetProvider.verifyAccessToken(accessToken); // throws -> rollback
        if (!tokenResult.success()) {
            throw new Msg91WidgetException();                  // invalid token -> not verified
        }

        // Step 7-9: normalize verified identifier; compare with stored mobile.
        String verifiedIdentifier = tokenResult.message();
        String normalizedVerified = normalizeVerifiedIdentifier(verifiedIdentifier);
        if (!mobile.equals(normalizedVerified)) {
            // mobile mismatch -> not verified (rolled back); don't reuse reqId
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_IDENTIFIER_MISMATCH,
                    MobileOtpErrorCodes.MSG_IDENTIFIER_MISMATCH, HttpStatus.BAD_REQUEST);
        }

        // Step 10: only now mark verified.
        record.setOtpStatus(MobileOtpStatus.VERIFIED);
        record.setVerifiedAt(now);
        record.setReqId(null);                                 // don't retain reqId
        repository.saveAndFlush(record);
        return VerificationOutcome.success();
    }

    private MobileOtpVerifiedResponse toVerifiedResponse(VerificationOutcome outcome) {
        return switch (outcome.type()) {
            case SUCCESS -> new MobileOtpVerifiedResponse(true, "Mobile verified successfully.");
            case NOT_FOUND -> throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_NOT_FOUND,
                    MobileOtpErrorCodes.MSG_OTP_NOT_FOUND, HttpStatus.BAD_REQUEST);
            case EXPIRED -> throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_EXPIRED,
                    MobileOtpErrorCodes.MSG_OTP_EXPIRED, HttpStatus.BAD_REQUEST);
            case MAX_ATTEMPTS_EXCEEDED -> throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_MAX_ATTEMPTS_EXCEEDED,
                    MobileOtpErrorCodes.MSG_MAX_ATTEMPTS_EXCEEDED, HttpStatus.TOO_MANY_REQUESTS);
            case ALREADY_VERIFIED -> throw new BusinessException(MobileOtpErrorCodes.MOBILE_ALREADY_VERIFIED,
                    MobileOtpErrorCodes.MSG_ALREADY_VERIFIED, HttpStatus.CONFLICT);
            case INVALID_OTP, INVALID -> throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_INVALID,
                    MobileOtpErrorCodes.MSG_OTP_INVALID, HttpStatus.BAD_REQUEST);
        };
    }

    // -------------------------------------------------------------- helpers

    private BusinessException providerRejected(Msg91WidgetResult result) {
        String type = result.type() == null ? "" : result.type().toLowerCase();
        if (type.contains("captcha")) {
            return new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_CAPTCHA_REJECTED,
                    MobileOtpErrorCodes.MSG_CAPTCHA_REJECTED, HttpStatus.UNPROCESSABLE_ENTITY);
        }
        return new BusinessException(MobileOtpErrorCodes.MSG91_PROVIDER_ERROR,
                MobileOtpErrorCodes.MSG_PROVIDER_ERROR, HttpStatus.SERVICE_UNAVAILABLE);
    }

    private String normalizeVerifiedIdentifier(String identifier) {
        if (identifier == null) {
            return null;
        }
        try {
            return MobileNumberNormalizer.normalize(identifier);
        } catch (BusinessException ex) {
            return identifier.trim();
        }
    }

    private RateWindow applySendRateLimit(MobileOtp record, Instant now) {
        Instant windowStartedAt = (record == null || record.getSendWindowStartedAt() == null)
                ? now : record.getSendWindowStartedAt();
        int sendCount = record == null ? 0 : record.getSendCount();
        if (!now.isBefore(windowStartedAt.plus(properties.getSendLimitWindow()))) {
            windowStartedAt = now;
            sendCount = 0;
        }
        if (sendCount >= properties.getSendLimitMaxPerWindow()) {
            throw new BusinessException(MobileOtpErrorCodes.MOBILE_OTP_RATE_LIMITED,
                    MobileOtpErrorCodes.MSG_RATE_LIMITED, HttpStatus.TOO_MANY_REQUESTS);
        }
        return new RateWindow(windowStartedAt, sendCount + 1);
    }

    /**
     * Read-only check (no MSG91 call, no state change): is this mobile currently verified?
     * Reuses existing Mobile OTP verification state; does not alter OTP behavior.
     */
    public boolean isMobileVerified(String rawMobile) {
        try {
            String mobile = MobileNumberNormalizer.normalize(rawMobile);
            return repository.findByMobile(mobile)
                    .map(m -> m.getOtpStatus() == MobileOtpStatus.VERIFIED)
                    .orElse(false);
        } catch (BusinessException ex) {
            return false;
        }
    }

    /** Read-only: verification timestamp if verified. */
    public java.time.Instant mobileVerifiedAt(String rawMobile) {
        try {
            String mobile = MobileNumberNormalizer.normalize(rawMobile);
            return repository.findByMobile(mobile)
                    .filter(m -> m.getOtpStatus() == MobileOtpStatus.VERIFIED)
                    .map(com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp::getVerifiedAt)
                    .orElse(null);
        } catch (BusinessException ex) {
            return null;
        }
    }

    private static String safeKey(String ip) {
        return (ip == null || ip.isBlank()) ? "unknown" : ip;
    }

    private record RateWindow(Instant windowStartedAt, int sendCount) {
    }

    private record VerificationOutcome(Type type) {

        enum Type { SUCCESS, NOT_FOUND, EXPIRED, MAX_ATTEMPTS_EXCEEDED, ALREADY_VERIFIED, INVALID_OTP, INVALID }

        static VerificationOutcome success() { return new VerificationOutcome(Type.SUCCESS); }
        static VerificationOutcome notFound() { return new VerificationOutcome(Type.NOT_FOUND); }
        static VerificationOutcome expired() { return new VerificationOutcome(Type.EXPIRED); }
        static VerificationOutcome maxAttemptsExceeded() { return new VerificationOutcome(Type.MAX_ATTEMPTS_EXCEEDED); }
        static VerificationOutcome alreadyVerified() { return new VerificationOutcome(Type.ALREADY_VERIFIED); }
        static VerificationOutcome invalidOtp() { return new VerificationOutcome(Type.INVALID_OTP); }
        static VerificationOutcome invalid() { return new VerificationOutcome(Type.INVALID); }
    }
}
