package com.rttmt.modules.onboarding.identity.repository;

import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MerchantAccountRepository extends JpaRepository<MerchantAccount, Long> {

    Optional<MerchantAccount> findByEmail(String email);

    Optional<MerchantAccount> findByMobile(String mobile);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MerchantAccount m WHERE m.id = :id")
    Optional<MerchantAccount> findByIdForUpdate(@Param("id") Long id);
}
