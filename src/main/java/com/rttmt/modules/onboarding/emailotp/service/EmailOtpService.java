package com.rttmt.modules.onboarding.emailotp.service;

import com.rttmt.modules.onboarding.emailotp.EmailOtpErrorCodes;
import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpSentResponse;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpVerifiedResponse;
import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import com.rttmt.integration.providers.email.EmailDeliveryException;
import com.rttmt.integration.providers.email.EmailDeliveryRequest;
import com.rttmt.integration.providers.email.EmailDeliveryResult;
import com.rttmt.integration.providers.email.EmailProvider;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Application logic for email OTP issuance and verification.
 *
 * <p><b>Policy (clearly defined):</b>
 * <ul>
 *   <li>Email is normalized (trim + lower-case).</li>
 *   <li>OTP is a cryptographically secure random 6-digit code; only a secure
 *       hash is stored, never plaintext; OTP is never returned or logged.</li>
 *   <li>OTP expires {@code rttmt.otp.ttl} (default 5 minutes).</li>
 *   <li>Resend cooldown {@code rttmt.otp.resend-cooldown-seconds} (default 60s).</li>
 *   <li>Send rate limit {@code rttmt.otp.send-limit-max-per-window} per
 *       {@code rttmt.otp.send-limit-window} (default 5/hour) per email.</li>
 *   <li>Max verification attempts {@code rttmt.otp.max-attempts} (default 5);
 *       afterwards the OTP is invalidated.</li>
 *   <li><b>OTP replacement:</b> at most one active OTP per email; issuing a new
 *       OTP invalidates/replaces any previous active OTP (old OTP stops working).</li>
 *   <li>A verified OTP cannot be reused.</li>
 * </ul>
 *
 * <p><b>Concurrency:</b> each operation runs in a transaction; the email's row
 * is loaded with {@code PESSIMISTIC_WRITE} ({@code SELECT ... FOR UPDATE}),
 * a unique constraint protects first-time inserts, and transient
 * duplicate-key/lock-contention failures are retried a bounded number of times;
 * {@code @Version} optimistic locking is a backstop. Attempt counting and
 * verification are atomic.
 *
 * <p>Email delivery is delegated to {@link EmailProvider}; OTP logic is
 * independent of any vendor. OTP-containing email is built in memory only.
 */
@Service
@EnableConfigurationProperties(EmailOtpProperties.class)
public class EmailOtpService {

    private static final Logger log = LoggerFactory.getLogger(EmailOtpService.class);
    private static final String OTP_EMAIL_SUBJECT = "Your RTTMT verification code";
    private static final Pattern OTP_FORMAT = Pattern.compile("\\d{" + OtpGenerator.OTP_LENGTH + "}");

    private final EmailOtpRepository repository;
    private final EmailProvider emailProvider;
    private final OtpGenerator otpGenerator;
    private final OtpHasher otpHasher;
    private final EmailOtpProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public EmailOtpService(EmailOtpRepository repository,
                           EmailProvider emailProvider,
                           OtpGenerator otpGenerator,
                           OtpHasher otpHasher,
                           EmailOtpProperties properties,
                           Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.emailProvider = emailProvider;
        this.otpGenerator = otpGenerator;
        this.otpHasher = otpHasher;
        this.properties = properties;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ---------------------------------------------------------------- send

    /** Bounded retry on transient concurrency failures; safe under concurrent sends. */
    private static final int MAX_CONCURRENCY_RETRIES = 5;

    public EmailOtpSentResponse sendOtp(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        int attempt = 0;
        while (true) {
            try {
                return transactionTemplate.execute(status -> sendInTransaction(email));
            } catch (DataIntegrityViolationException | ConcurrencyFailureException ex) {
                // Concurrent send raced on insert / lock / version. Retry under the row lock.
                attempt++;
                if (attempt >= MAX_CONCURRENCY_RETRIES) {
                    throw new BusinessException(
                            ErrorCode.CONFLICT.getCode(),
                            "Could not process the request due to concurrent activity. Please retry.",
                            HttpStatus.CONFLICT);
                }
                sleepQuietly(attempt * 50L);
            }
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private EmailOtpSentResponse sendInTransaction(String email) {
        Instant now = clock.instant();
        EmailOtp record = repository.findByEmailForUpdate(email).orElse(null);

        enforceResendCooldown(record, now);
        RateWindow rateWindow = applySendRateLimit(record, now);

        // Cryptographically secure random 6-digit OTP; only its hash is persisted.
        String rawOtp = otpGenerator.generate();
        String otpHash = otpHasher.hash(rawOtp);
        Instant expiresAt = now.plus(properties.getTtl());

        if (record == null) {
            record = new EmailOtp();
            record.setEmail(email);
        } else {
            // OTP replacement policy: invalidate any previous active OTP.
            // (Old hash is overwritten; prior OTP value can no longer verify.)
            log.debug("Replacing previous active email OTP for an email address");
        }

        record.setOtpHash(otpHash);
        record.setOtpStatus(EmailOtpStatus.PENDING);
        record.setAttempts(0);
        record.setExpiresAt(expiresAt);
        record.setVerifiedAt(null);
        record.setLastSentAt(now);
        record.setSendCount(rateWindow.sendCount());
        record.setSendWindowStartedAt(rateWindow.windowStartedAt());

        // Persist + flush inside the transaction so unique-key races surface here.
        repository.saveAndFlush(record);

        // Email delivery is separate (provider abstraction); raw OTP exists only in memory here.
        // The generated OTP is passed to the provider (e.g. MSG91 template variable); MSG91 never generates OTP.
        // Provider failure rolls back OTP persistence and surfaces EmailDeliveryException.
        try {
            EmailDeliveryRequest deliveryRequest = new EmailDeliveryRequest(
                    email,
                    null,
                    OTP_EMAIL_SUBJECT,
                    buildOtpEmailBody(rawOtp, properties.getTtl()),
                    Map.of(EmailDeliveryRequest.TEMPLATE_VAR_OTP, rawOtp));
            EmailDeliveryResult result = emailProvider.send(deliveryRequest);
            if (result == null || !result.success()) {
                throw new EmailDeliveryException();
            }
        } catch (EmailDeliveryException ex) {
            throw ex; // do not log message/content; transaction rolls back
        } catch (RuntimeException ex) {
            // Never leak provider internals; do not log OTP.
            throw new EmailDeliveryException(ex);
        }

        return new EmailOtpSentResponse(
                "If the email address is valid, a verification code has been sent.",
                properties.getTtl().getSeconds(),
                properties.getResendCooldownSeconds()
        );
    }

    private void enforceResendCooldown(EmailOtp record, Instant now) {
        if (record == null || record.getLastSentAt() == null) {
            return;
        }
        Instant nextAllowed = record.getLastSentAt().plusSeconds(properties.getResendCooldownSeconds());
        if (now.isBefore(nextAllowed)) {
            throw new BusinessException(
                    EmailOtpErrorCodes.OTP_RESEND_COOLDOWN,
                    EmailOtpErrorCodes.MSG_RESEND_COOLDOWN,
                    HttpStatus.TOO_MANY_REQUESTS);
        }
    }

    private RateWindow applySendRateLimit(EmailOtp record, Instant now) {
        Instant windowStartedAt = (record == null || record.getSendWindowStartedAt() == null)
                ? now : record.getSendWindowStartedAt();
        int sendCount = (record == null) ? 0 : record.getSendCount();

        if (!now.isBefore(windowStartedAt.plus(properties.getSendLimitWindow()))) {
            windowStartedAt = now;
            sendCount = 0;
        }

        if (sendCount >= properties.getSendLimitMaxPerWindow()) {
            throw new BusinessException(
                    EmailOtpErrorCodes.OTP_SEND_RATE_LIMIT_EXCEEDED,
                    EmailOtpErrorCodes.MSG_SEND_RATE_LIMIT,
                    HttpStatus.TOO_MANY_REQUESTS);
        }
        return new RateWindow(windowStartedAt, sendCount + 1);
    }

    // ------------------------------------------------------------- verify

    public EmailOtpVerifiedResponse verifyOtp(String rawEmail, String otp) {
        String email = normalizeEmail(rawEmail);
        // Format check BEFORE attempt counting; never echo the submitted value.
        if (otp == null || !OTP_FORMAT.matcher(otp).matches()) {
            throw new BusinessException(EmailOtpErrorCodes.OTP_INVALID, EmailOtpErrorCodes.MSG_OTP_INVALID, HttpStatus.BAD_REQUEST);
        }
        VerificationOutcome outcome = transactionTemplate.execute(status -> verifyInTransaction(email, otp));
        return toVerifiedResponse(outcome);
    }

    private VerificationOutcome verifyInTransaction(String email, String otp) {
        Instant now = clock.instant();
        EmailOtp record = repository.findByEmailForUpdate(email).orElse(null);

        if (record == null) {
            // No active OTP; generic to avoid revealing account/email existence.
            return VerificationOutcome.invalid();
        }

        EmailOtpStatus status = record.getOtpStatus();

        // Expiry checked independently (also covers scheduled cleanup marking EXPIRED).
        if (status == EmailOtpStatus.EXPIRED
                || (status == EmailOtpStatus.PENDING && !record.getExpiresAt().isAfter(now))) {
            if (status == EmailOtpStatus.PENDING) {
                record.setOtpStatus(EmailOtpStatus.EXPIRED);
                repository.saveAndFlush(record);
            }
            return VerificationOutcome.expired();
        }
        // Already verified; prevents OTP reuse / repeated verification.
        if (status == EmailOtpStatus.VERIFIED) {
            return VerificationOutcome.alreadyVerified();
        }
        if (status != EmailOtpStatus.PENDING) {
            // Invalidated (e.g. replaced or max attempts); cannot verify.
            return VerificationOutcome.invalid();
        }

        boolean matches = otpHasher.matches(otp, record.getOtpHash());
        if (matches) {
            record.setOtpStatus(EmailOtpStatus.VERIFIED);
            record.setVerifiedAt(now);
            repository.saveAndFlush(record);
            return VerificationOutcome.success();
        }

        int attempts = record.getAttempts() + 1;
        record.setAttempts(attempts);
        if (attempts >= properties.getMaxAttempts()) {
            // Max attempts reached; invalidate OTP; persist count (not rolled back).
            record.setOtpStatus(EmailOtpStatus.INVALIDATED);
            repository.saveAndFlush(record);
            return VerificationOutcome.maxAttemptsExceeded();
        }
        repository.saveAndFlush(record);
        return VerificationOutcome.incorrect();
    }

    private EmailOtpVerifiedResponse toVerifiedResponse(VerificationOutcome outcome) {
        // Runs AFTER the transaction has committed, so attempt counts persist.
        return switch (outcome.type()) {
            case SUCCESS -> new EmailOtpVerifiedResponse(true, "Email verified successfully.");
            case EXPIRED -> throw new BusinessException(
                    EmailOtpErrorCodes.OTP_EXPIRED, EmailOtpErrorCodes.MSG_OTP_EXPIRED, HttpStatus.BAD_REQUEST);
            case MAX_ATTEMPTS_EXCEEDED -> throw new BusinessException(
                    EmailOtpErrorCodes.OTP_MAX_ATTEMPTS_EXCEEDED, EmailOtpErrorCodes.MSG_OTP_MAX_ATTEMPTS_EXCEEDED,
                    HttpStatus.TOO_MANY_REQUESTS);
            case ALREADY_VERIFIED -> throw new BusinessException(
                    EmailOtpErrorCodes.OTP_ALREADY_VERIFIED, EmailOtpErrorCodes.MSG_OTP_ALREADY_VERIFIED,
                    HttpStatus.CONFLICT);
            case INCORRECT, INVALID -> throw new BusinessException(
                    EmailOtpErrorCodes.OTP_INVALID, EmailOtpErrorCodes.MSG_OTP_INVALID, HttpStatus.BAD_REQUEST);
        };
    }

    // -------------------------------------------------------------- helpers

    /**
     * Read-only check (no OTP call, no state change): is this email currently verified?
     * Reuses existing Email OTP verification state; does not alter OTP behavior.
     */
    public boolean isEmailVerified(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return false;
        }
        String email = normalizeEmail(rawEmail);
        return repository.findByEmail(email)
                .map(o -> o.getOtpStatus() == EmailOtpStatus.VERIFIED)
                .orElse(false);
    }

    /** Read-only: verification timestamp if verified. */
    public java.time.Instant emailVerifiedAt(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            return null;
        }
        return repository.findByEmail(normalizeEmail(rawEmail))
                .filter(o -> o.getOtpStatus() == EmailOtpStatus.VERIFIED)
                .map(com.rttmt.modules.onboarding.emailotp.entity.EmailOtp::getVerifiedAt)
                .orElse(null);
    }

    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String buildOtpEmailBody(String rawOtp, Duration ttl) {
        long minutes = Math.max(1, ttl.toMinutes());
        return """
                Your RTTMT verification code is: %s

                This code expires in %d minute(s). Do not share it with anyone.
                If you did not request this, you can ignore this email.""".formatted(rawOtp, minutes);
    }

    private record RateWindow(Instant windowStartedAt, int sendCount) {
    }

    private record VerificationOutcome(Type type) {

        enum Type { SUCCESS, INCORRECT, INVALID, EXPIRED, MAX_ATTEMPTS_EXCEEDED, ALREADY_VERIFIED }

        static VerificationOutcome success() {
            return new VerificationOutcome(Type.SUCCESS);
        }

        static VerificationOutcome incorrect() {
            return new VerificationOutcome(Type.INCORRECT);
        }

        static VerificationOutcome invalid() {
            return new VerificationOutcome(Type.INVALID);
        }

        static VerificationOutcome expired() {
            return new VerificationOutcome(Type.EXPIRED);
        }

        static VerificationOutcome maxAttemptsExceeded() {
            return new VerificationOutcome(Type.MAX_ATTEMPTS_EXCEEDED);
        }

        static VerificationOutcome alreadyVerified() {
            return new VerificationOutcome(Type.ALREADY_VERIFIED);
        }
    }
}


