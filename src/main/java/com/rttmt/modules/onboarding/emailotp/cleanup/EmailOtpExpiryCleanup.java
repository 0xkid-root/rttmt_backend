package com.rttmt.modules.onboarding.emailotp.cleanup;

import com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus;
import com.rttmt.modules.onboarding.emailotp.repository.EmailOtpRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Periodically marks stale pending OTPs as {@link EmailOtpStatus#EXPIRED}
 * (proper cleanup/invalidation). Verification already rejects expired OTPs;
 * this keeps data hygienic and indexes small. Does not delete records, so
 * resend cooldown / send rate-limit tracking is preserved.
 */
@Component
@ConditionalOnProperty(prefix = "rttmt.otp", name = "cleanup-enabled", havingValue = "true", matchIfMissing = true)
public class EmailOtpExpiryCleanup {

    private final EmailOtpRepository repository;
    private final Clock clock;

    public EmailOtpExpiryCleanup(EmailOtpRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${rttmt.otp.cleanup-interval:PT5M}",
            initialDelayString = "${rttmt.otp.cleanup-initial-delay:PT1M}"
    )
    @Transactional
    public void expireStalePendingOtps() {
        repository.markExpiredPending(clock.instant());
    }
}
