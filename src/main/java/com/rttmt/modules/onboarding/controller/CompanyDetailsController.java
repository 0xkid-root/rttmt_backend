package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.CompanyDetailsRequest;
import com.rttmt.modules.onboarding.dto.response.CompanyDetailsResponse;
import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.service.companydetails.CompanyDetailsService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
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

    public CompanyDetailsController(CompanyDetailsService service) {
        this.service = service;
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
}

