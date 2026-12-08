package com.rttmt.modules.onboarding.service;

import com.rttmt.modules.onboarding.OnboardingSteps;
import com.rttmt.modules.onboarding.dto.request.AddressRequest;
import com.rttmt.modules.onboarding.dto.request.BusinessAddressRequest;
import com.rttmt.modules.onboarding.dto.response.BusinessAddressResponse;
import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.entity.MerchantOnboarding;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingStepProgress;
import com.rttmt.modules.onboarding.enums.OnboardingStepStatus;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingDetailsRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingRepository;
import com.rttmt.modules.onboarding.repository.MerchantOnboardingStepProgressRepository;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.exception.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Step 4 Business Address. Reuses existing `merchant_onboarding_details`
 * (`@Embedded` registered/operating; no duplicate table); `@Transactional`;
 * `PESSIMISTIC_WRITE`; `@Version`; `isEditable`; `OnboardingSteps`. No Step5+.
 */
@Service
public class BusinessAddressService {

    public static final int BUSINESS_ADDRESS_STEP = OnboardingSteps.BUSINESS_ADDRESS_STEP;

    private final MerchantOnboardingRepository onboardingRepository;
    private final MerchantOnboardingDetailsRepository detailsRepository;
    private final MerchantOnboardingStepProgressRepository progressRepository;

    public BusinessAddressService(MerchantOnboardingRepository onboardingRepository,
                                  MerchantOnboardingDetailsRepository detailsRepository,
                                  MerchantOnboardingStepProgressRepository progressRepository) {
        this.onboardingRepository = onboardingRepository;
        this.detailsRepository = detailsRepository;
        this.progressRepository = progressRepository;
    }

    @Transactional
    public BusinessAddressResponse saveBusinessAddress(String onboardingReference, BusinessAddressRequest request) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReferenceForUpdate(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        if (!app.isEditable()) {
            throw new BusinessException(OnboardingSteps.ONBOARDING_NOT_EDITABLE,
                    "Application is not editable in its current status.", HttpStatus.CONFLICT);
        }

        boolean operatingAddressSame = request.isOperatingAddressSame();
        Address registered = toAddress(request.registeredAddress());

        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId())
                .orElseGet(() -> newDetails(app));

        // capture BEFORE updating flag; preserve previously saved separate operating when checking "same"
        boolean wasOperatingSame = details.isOperatingAddressSame();
        Address previousOperating = details.getOperatingAddress();

        Address operating;
        if (operatingAddressSame) {
            if (!wasOperatingSame && previousOperating != null) {
                operating = copy(previousOperating);   // preserve hidden separate operating; don't destroy saved data
            } else {
                operating = copy(registered);         // identical when same; no contradictory values
            }
            // RESPONSE output for `isOperatingAddressSame` returns operating==registered; DB keeps preserved hidden separate
        } else {
            if (request.operatingAddress() == null) {
                throw new BusinessException("OPERATING_ADDRESS_REQUIRED",
                        "Operating address is required when not the same as registered office.", HttpStatus.BAD_REQUEST);
            }
            operating = toAddress(request.operatingAddress());
        }

        details.setRegisteredAddress(registered);
        details.setOperatingAddress(operating);
        details.setOperatingAddressSame(operatingAddressSame);
        detailsRepository.save(details);
        app.setDetails(details);

        // Step 4 progress COMPLETED only after validation + persistence; same transaction
        MerchantOnboardingStepProgress progress = app.getStepProgress().stream()
                .filter(p -> p.getStepNumber() == BUSINESS_ADDRESS_STEP).findFirst()
                .orElseGet(() -> {
                    MerchantOnboardingStepProgress p = new MerchantOnboardingStepProgress();
                    p.setOnboarding(app);
                    p.setStepNumber(BUSINESS_ADDRESS_STEP);
                    app.getStepProgress().add(p);
                    return p;
                });
        progress.setStepStatus(OnboardingStepStatus.COMPLETED);
        progress.setCompletedAt(Instant.now());

        // progression: Step4 (stage3) -> Step5 (stage4); not modify Step5+; only after successful persistence
        if (app.getCurrentStep() <= BUSINESS_ADDRESS_STEP) {
            app.setCurrentStep(5);
            app.setCurrentStage(OnboardingSteps.stageForStep(5));   // = 4
        }
        onboardingRepository.save(app);   // cascade persists details + progress; atomic

        return BusinessAddressResponse.from(app.getOnboardingReference(), details, true);
    }

    @Transactional(readOnly = true)
    public BusinessAddressResponse getBusinessAddress(String onboardingReference) {
        MerchantOnboarding app = onboardingRepository.findByOnboardingReference(onboardingReference)
                .orElseThrow(() -> new ResourceNotFoundException("Onboarding application", onboardingReference));
        MerchantOnboardingDetails details = detailsRepository.findByOnboarding_Id(app.getId()).orElse(null);
        boolean completed = app.getStepProgress().stream()
                .anyMatch(p -> p.getStepNumber() == BUSINESS_ADDRESS_STEP && p.getStepStatus() == OnboardingStepStatus.COMPLETED);
        return BusinessAddressResponse.from(app.getOnboardingReference(), details, completed);
    }

    private MerchantOnboardingDetails newDetails(MerchantOnboarding app) {
        MerchantOnboardingDetails d = new MerchantOnboardingDetails();
        d.setOnboarding(app);
        app.setDetails(d);
        return d;
    }

    /** Validate + trim + canonicalize PIN; Indian state validated against `INDIAN_STATES`. */
    private Address toAddress(AddressRequest req) {
        Address a = new Address();
        a.setAddressLine(req.line1().trim());
        a.setAddressLine2(blankToNull(req.line2()));
        a.setLandmark(blankToNull(req.landmark()));
        a.setCity(req.city().trim());
        a.setState(req.state().trim());
        a.setPinCode(req.postalCode().trim());
        // backend validation independent of frontend; not silently accepting invalid
        if (a.getAddressLine().isEmpty() || a.getCity().isEmpty() || a.getState().isEmpty()
                || !a.getPinCode().matches("\\d{6}")) {
            throw new BusinessException("ADDRESS_INVALID", "Address fields are invalid.", HttpStatus.BAD_REQUEST);
        }
        IndianStates.validateState(a.getState());
        return a;
    }

    private static Address copy(Address a) {
        return new Address(a.getAddressLine(), a.getAddressLine2(), a.getLandmark(), a.getCity(), a.getState(), a.getPinCode());
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}

