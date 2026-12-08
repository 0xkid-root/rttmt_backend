package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse;
import com.rttmt.modules.onboarding.dto.response.GstinVerificationResponse;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService;
import com.rttmt.modules.onboarding.service.companydetails.GstinVerificationService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 3 Company Details. `/api/v1/onboarding/{ref}/company-details`. `@Valid`,
 * `ApiResponse`, existing exception handling, authenticated (existing security;
 * no ownership added). No JPA entities; PAN never returned. No Step4+.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/company-details")
public class CompanyDetailsController {

    private final CompanyDetailsService service;
    private final GstinVerificationService gstinVerificationService;

    public CompanyDetailsController(CompanyDetailsService service, GstinVerificationService gstinVerificationService) {
        this.service = service;
        this.gstinVerificationService = gstinVerificationService;
    }

    /** Save/update Step 3. */
    @PutMapping
    public ResponseEntity<ApiResponse<CompanyDetailsResponse>> saveCompanyDetails(
            @PathVariable("onboardingReference") String onboardingReference,
            @Valid @RequestBody CompanyDetailsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.saveCompanyDetails(onboardingReference, request)));
    }

    /** Retrieve saved Step 3 + directors. */
    @GetMapping
    public ResponseEntity<ApiResponse<CompanyDetailsResponse>> getCompanyDetails(
            @PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getCompanyDetails(onboardingReference)));
    }

    /** Verify / re-verify CIN + retrieve company/director info. */
    @PostMapping("/verify-cin")
    public ResponseEntity<ApiResponse<CompanyDetailsResponse>> verifyCin(
            @PathVariable("onboardingReference") String onboardingReference,
            @RequestParam @NotNull BusinessEntityType entityType,
            @RequestParam @NotNull @Size(max = 21) String cinNumber) {
        return ResponseEntity.ok(ApiResponse.success(service.verifyCin(onboardingReference, entityType, cinNumber)));
    }

    /**
     * Step 3 GSTIN verification (CrimeScan). Separate from CIN; existing
     * security + ownership + editable; existing `ApiResponse`. No request body.
     */
    @PostMapping("/verify-gstin")
    public ResponseEntity<ApiResponse<GstinVerificationResponse>> verifyGstin(
            @PathVariable("onboardingReference") String onboardingReference,
            @RequestParam @NotNull
                    @Pattern(regexp = "^[0-9]{2}[A-Za-z]{5}[0-9]{4}[A-Za-z][1-9A-Za-z]Z[0-9A-Za-z]$", message = "GSTIN format is invalid")
                    @Size(max = 15) String gstinNumber,
            Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success(
                gstinVerificationService.verifyGstin(onboardingReference, gstinNumber, authentication)));
    }
}

