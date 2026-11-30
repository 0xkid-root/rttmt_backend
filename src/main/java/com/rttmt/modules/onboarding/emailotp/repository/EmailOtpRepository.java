package com.rttmt.modules.onboarding.emailotp.repository;

import com.rttmt.modules.onboarding.emailotp.entity.EmailOtp;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface EmailOtpRepository extends JpaRepository<EmailOtp, Long> {

    /** Read without a lock (not for use inside concurrency-sensitive updates). */
    Optional<EmailOtp> findByEmail(String email);

    /**
     * Load the record for an email with a {@code SELECT ... FOR UPDATE}
     * pessimistic write lock, serializing concurrent sends/verifications for
     * the same email within the current transaction.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM EmailOtp e WHERE e.email = :email")
    Optional<EmailOtp> findByEmailForUpdate(@Param("email") String email);

    /** Cleanup/invalidation: mark pending OTPs past expiry as EXPIRED. Returns count. */
    @Modifying
    @Query("UPDATE EmailOtp e SET e.otpStatus = com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus.EXPIRED "
            + "WHERE e.otpStatus = com.rttmt.modules.onboarding.emailotp.enums.EmailOtpStatus.PENDING AND e.expiresAt < :now")
    int markExpiredPending(@Param("now") Instant now);
}
