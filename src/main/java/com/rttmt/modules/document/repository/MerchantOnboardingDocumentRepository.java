package com.rttmt.modules.document.repository;

import com.rttmt.modules.document.entity.MerchantOnboardingDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MerchantOnboardingDocumentRepository extends JpaRepository<MerchantOnboardingDocument, Long> {

    List<MerchantOnboardingDocument> findByOnboarding_Id(Long onboardingId);

    List<MerchantOnboardingDocument> findByOnboarding_IdAndDocumentType(Long onboardingId, String documentType);

    Optional<MerchantOnboardingDocument> findByIdAndOnboarding_Id(Long id, Long onboardingId);
}
