package com.rttmt.modules.onboarding.mobileotp.repository;

import com.rttmt.modules.onboarding.mobileotp.entity.MobileOtp;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MobileOtpRepository extends JpaRepository<MobileOtp, Long> {

    /** Read without a lock. */
    Optional<MobileOtp> findByMobile(String mobile);

    /** {@code SELECT ... FOR UPDATE} pessimistic write lock for concurrency-safe send/verify. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MobileOtp m WHERE m.mobile = :mobile")
    Optional<MobileOtp> findByMobileForUpdate(@Param("mobile") String mobile);
}
