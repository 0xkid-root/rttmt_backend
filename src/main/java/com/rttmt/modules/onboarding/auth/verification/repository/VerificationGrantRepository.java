package com.rttmt.modules.onboarding.auth.verification.repository;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.entity.VerificationGrant;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface VerificationGrantRepository extends JpaRepository<VerificationGrant, Long> {

    Optional<VerificationGrant> findByGrantHash(String grantHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM VerificationGrant g WHERE g.id = :id")
    Optional<VerificationGrant> findByIdForUpdate(@Param("id") Long id);

    /**
     * Invalidate any still-usable grants for a contact. Called when a new OTP is
     * sent or a new verification completes, so an older proof cannot be replayed.
     */
    @Modifying
    @Query("DELETE FROM VerificationGrant g "
            + "WHERE g.channel = :channel AND g.contact = :contact AND g.consumedAt IS NULL")
    int deleteUnconsumedByContact(@Param("channel") VerificationChannel channel,
                                  @Param("contact") String contact);
}
