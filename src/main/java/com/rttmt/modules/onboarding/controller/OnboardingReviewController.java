package com.rttmt.modules.onboarding.controller;

import com.rttmt.modules.onboarding.dto.request.SubmitRequest;
import com.rttmt.modules.onboarding.dto.response.ReviewResponse;
import com.rttmt.modules.onboarding.dto.response.SubmitResponse;
import com.rttmt.modules.onboarding.service.OnboardingReviewService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Step 9 Review & Submit. `GET /review` read-only consolidated; `POST /submit`
 * final transactional submission. `@Valid`; `ApiResponse`; no entity exposure;
 * no security change; no new auth; `onboardingReference` not authorization.
 * `@NotNull`+`@AssertTrue` on `SubmitRequest`. No unrelated APIs. No Step10.
 */
@RestController
@RequestMapping("/api/v1/onboarding/{onboardingReference}")
public class OnboardingReviewController {

    private final OnboardingReviewService service;

    public OnboardingReviewController(OnboardingReviewService service) { this.service = service; }

    @GetMapping("/review")
    public ResponseEntity<ApiResponse<ReviewResponse>> review(@PathVariable("onboardingReference") String onboardingReference) {
        return ResponseEntity.ok(ApiResponse.success(service.getReview(onboardingReference)));
    }

    @PostMapping("/submit")
    public ResponseEntity<ApiResponse<SubmitResponse>> submit(
            @PathVariable("onboardingReference") String onboardingReference, @Valid @RequestBody SubmitRequest request) {
        return ResponseEntity.ok(ApiResponse.success(service.submit(onboardingReference, request)));
    }
}
