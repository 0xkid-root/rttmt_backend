package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.entity.MerchantOnboardingUBO;
import com.rttmt.modules.onboarding.service.KybService;
import com.rttmt.modules.onboarding.service.validation.PanMasking;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * Step 6 KYB + UBO. KYB documents uploaded via existing reusable
 * `/api/v1/onboarding/{ref}/documents` with `COMPANY_*`/KYB `DocumentType`s
 * (no separate doc storage; `COMPANY_PAN` not signatory `SIGNATORY_PAN`).
 * UBOs: `/kyb/ubos`, `/kyb/total-holding`, `/kyb/no-single-individual`.
 * UBO PAN never returned full; `panMasked`. No entity exposure; no PAN logged.
 * `@Valid`. No ownership matching for Step6 UBO. No Step8.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}/kyb")
public class KybController {

    private final KybService service;

    public KybController(KybService service) { this.service = service; }

    @PostMapping("/ubos")
    public ResponseEntity<ApiResponse<UboResponse>> addUbo(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody UboRequest request) {
        return ResponseEntity.ok(ApiResponse.success(UboResponse.from(service.addUbo(onboardingReference, request.toService()))));
    }

    @PutMapping("/ubos/{uboId}")
    public ResponseEntity<ApiResponse<UboResponse>> updateUbo(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("uboId") Long uboId,
            @Valid @RequestBody UboRequest request) {
        return ResponseEntity.ok(ApiResponse.success(UboResponse.from(service.updateUbo(onboardingReference, uboId, request.toService()))));
    }

    @DeleteMapping("/ubos/{uboId}")
    public ResponseEntity<ApiResponse<Void>> deleteUbo(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("uboId") Long uboId) {
        service.deleteUbo(onboardingReference, uboId);
        return ResponseEntity.ok(ApiResponse.success("UBO removed", null));
    }

    @GetMapping("/ubos")
    public ResponseEntity<ApiResponse<List<UboResponse>>> listUbos(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.listUbos(onboardingReference).stream().map(UboResponse::from).toList()));
    }

    @GetMapping("/ubos/{uboId}")
    public ResponseEntity<ApiResponse<UboResponse>> getUbo(
            @PathVariable("onboardingReference") String onboardingReference, @PathVariable("uboId") Long uboId) {
        return ResponseEntity.ok(ApiResponse.success(UboResponse.from(service.getUbo(onboardingReference, uboId))));
    }

    /** Backend-calculated total holding; not trusted from frontend. */
    @GetMapping("/total-holding")
    public ResponseEntity<ApiResponse<BigDecimal>> totalHolding(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.totalHolding(onboardingReference)));
    }

    /** Explicit `no-single-individual-holds-threshold`; NOT auto-accepted; re-validated. */
    @PutMapping("/no-single-individual")
    public ResponseEntity<ApiResponse<Void>> noSingleIndividual(
            @PathVariable("onboardingReference") String onboardingReference, @RequestParam("value") boolean value) {
        service.setNoSingleIndividualDeclaration(onboardingReference, value);
        return ResponseEntity.ok(ApiResponse.success("Declaration saved", null));
    }

    public record UboRequest(
            Long directorId,
            @NotBlank(message = "Full legal name is required")
            @Size(max = 255, message = "Full legal name must not exceed 255 characters") String fullName,
            @NotBlank(message = "Personal PAN is required")
            @Pattern(regexp = "[A-Za-z]{5}[0-9]{4}[A-Za-z]", message = "PAN format is invalid") String personalPan,
            @NotNull(message = "Holding % is required")
            @DecimalMin(value = "0.00", message = "Holding % must be >= 0")
            @DecimalMax(value = "100.00", message = "Holding % must be <= 100") BigDecimal ownershipPercentage,
            boolean pep
    ) {
        KybService.UboRequest toService() {
            return new KybService.UboRequest(directorId, fullName, personalPan, ownershipPercentage, pep); // PEP separate declaration
        }
    }

    /** No entity exposure; full PAN never returned; `panMasked`. */
    public record UboResponse(Long id, Long directorId, String fullName, String panMasked, BigDecimal ownershipPercentage, boolean pep) {
        static UboResponse from(MerchantOnboardingUBO u) {
            return new UboResponse(u.getId(), u.getDirector() != null ? u.getDirector().getId() : null,
                    u.getFullName(), PanMasking.MASKED, u.getOwnershipPercentage(), u.isPep());
        }
    }
}
