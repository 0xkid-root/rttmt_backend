package com.rttmt.modules.onboarding.service.businessprofile;

import com.rttmt.modules.onboarding.dto.request.BusinessProfileRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessProfileResponse;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Step 2 Business Profile. Transactional; no duplicate details; repeated PUT
 * updates same record; progress completed only after successful persistence in
 * same transaction; no advance on failure; editable-state check; no entity
 * exposure. (No ownership check — no applicant auth exists; see report.)
 */
@Service
public class BusinessProfileService {

    public static final int BUSINESS_PROFILE_STEP = OnboardingSteps.BUSINESS_PROFILE_STEP;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;
    private final BusinessCategoryMapping categoryMapping;

    public BusinessProfileService(MerchantOnboardingRepository onboardingRepository,
                                  MerchantOnboardingDetailsRepository detailsRepository,
                                  MerchantOnboardingStepProgressRepository progressRepository,
                                  BusinessCategoryMapping categoryMapping) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
        this.categoryMapping = categoryMapping;
    }

    @Transactional
    public BusinessProfileResponse saveBusinessProfile(String onboardingReference, BusinessProfileRequest request) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));

        // verify editable
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }

        // find existing or create (never duplicate)
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseGet(() -> {
                    MerchantOnboardingDetails d = new MerchantOnboardingDetails();
                    d.setOnboarding(app);
                    app.setDetails(d);
                    return d;
                });

        // validated by @Valid + service; nothing trusted blindly; no silent URL mutation
        categoryMapping.validateCombination(request.businessCategory(), request.subCategory());

        details.setBusinessOperatingName(request.brandName().trim());
        details.setBusinessCategory(request.businessCategory());
        details.setBusinessSubcategory(request.subCategory().trim());
        details.setWebsiteUrl(request.websiteUrl());
        details.setMobileAppUrl(request.mobileAppUrl() == null || request.mobileAppUrl().isBlank()
                ? null : request.mobileAppUrl());
        details.setBusinessDescription(request.businessDescription().trim());
        details.setExpectedMonthlyVolume(request.expectedMonthlyVolume());
        details.setAverageTransactionValue(request.averageTransactionValue());

        // link; persist via parent cascade (no duplicate)
        app.setDetails(details);

        // Step 2 progress COMPLETED only after profile persisted, same transaction
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == BUSINESS_PROFILE_STEP)
                .findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(BUSINESS_PROFILE_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        progress.setStepStatus(OnboardingStepStatus.COMPLETED);
        progress.setCompletedAt(Instant.now());

        // advance current stage/step only after successful persistence (stage2 -> stage3/step3)
        if (app.getCurrentStep() <= BUSINESS_PROFILE_STEP) {
            app.setCurrentStep(3);
            app.setCurrentStage(OnboardingSteps.stageForStep(3));
        }
        onboardingRepository.save(app);   // cascade persists details + progress; atomic

        return BusinessProfileResponse.from(app.getOnboardingReference(), details, true);
    }

    @Transactional(readOnly = true)
    public BusinessProfileResponse getBusinessProfile(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        boolean completed = progressRepository.findByOnboarding_IdAndStepNumber(app.getId(), BUSINESS_PROFILE_STEP)
                .map(p -> p.getStepStatus() == OnboardingStepStatus.COMPLETED).orElse(false);
        // empty/not-started response if no profile saved
        return BusinessProfileResponse.from(app.getOnboardingReference(), details, completed);
    }
}





