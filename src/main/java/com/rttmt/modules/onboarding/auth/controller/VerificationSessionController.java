package com.rttmt.modules.onboarding.auth.controller;

import com.rttmt.modules.onboarding.auth.dto.response.VerificationSessionResponse;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService.IssuedSession;
import com.rttmt.shared.response.ApiResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, pre-authentication endpoint that starts an onboarding verification
 * session. The email and mobile OTP verifications for one applicant must be
 * performed within the same session; onboarding token issuance rejects grants
 * from different sessions.
 *
 * <p>{@code POST /api/v1/auth/onboarding/verification-session}
 *
 * <p><b>Optional / legacy:</b> the Account Verification frontend no longer needs
 * to call this endpoint. The first email or mobile OTP send creates the session
 * automatically and returns its opaque token. This endpoint is kept for backward
 * compatibility only.
 *
 * <p>Mounted under the existing {@code /api/v1/auth/onboarding/**} public area.
 * The raw session token is returned exactly once.
 */
@RestController
@RequestMapping("/api/v1/auth/onboarding/verification-session")
public class VerificationSessionController {

    private final VerificationSessionService sessionService;

    public VerificationSessionController(VerificationSessionService sessionService) {
        this.sessionService = sessionService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<VerificationSessionResponse>> create() {
        IssuedSession issued = sessionService.create();
        return ResponseEntity.ok(ApiResponse.success(new VerificationSessionResponse(
                issued.token(), issued.expiresAt(), issued.expiresInSeconds())));
    }
}
