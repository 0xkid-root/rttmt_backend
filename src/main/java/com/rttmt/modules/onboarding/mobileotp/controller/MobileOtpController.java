package com.rttmt.modules.onboarding.mobileotp.controller;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService.IssuedSession;
import com.rttmt.modules.onboarding.mobileotp.dto.request.SendMobileOtpRequest;
import com.rttmt.modules.onboarding.mobileotp.dto.request.VerifyMobileOtpRequest;
import com.rttmt.modules.onboarding.mobileotp.dto.response.MobileOtpSentResponse;
import com.rttmt.modules.onboarding.mobileotp.dto.response.MobileOtpVerifiedResponse;
import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.shared.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile OTP API (MSG91 Widget) for Merchant Onboarding, logical counterpart to
 * Email OTP. Same `/api/v1/auth/onboarding/**` area, `@Valid`, `ApiResponse`,
 * `BusinessException` conventions. No MSG91 credentials/JWT/reqId ever returned.
 *
 * <ul>
 *   <li>{@code POST /api/v1/auth/onboarding/mobile-otp/send}</li>
 *   <li>{@code POST /api/v1/auth/onboarding/mobile-otp/verify}</li>
 * </ul>
 *
 * <p><b>Session flow:</b> if the optional {@code verificationSession} is absent
 * and mobile is the first contact the merchant verifies, a session is created
 * automatically and returned in the send response (mobile-first is supported).
 * When email was verified first, the client supplies the session it already
 * holds and the existing session is reused. A separate empty-session call is
 * therefore not required.
 */
@RestController
@RequestMapping("/api/v1/auth/onboarding/mobile-otp")
public class MobileOtpController {

    private final MobileOtpService mobileOtpService;
    private final VerificationGrantService verificationGrantService;
    private final VerificationSessionService verificationSessionService;

    public MobileOtpController(MobileOtpService mobileOtpService,
                               VerificationGrantService verificationGrantService,
                               VerificationSessionService verificationSessionService) {
        this.mobileOtpService = mobileOtpService;
        this.verificationGrantService = verificationGrantService;
        this.verificationSessionService = verificationSessionService;
    }

    @PostMapping("/send")
    public ResponseEntity<ApiResponse<MobileOtpSentResponse>> sendOtp(
            @Valid @RequestBody SendMobileOtpRequest request,
            HttpServletRequest httpRequest) {
        // Validate a caller-supplied session BEFORE delivering an OTP. When no
        // session is supplied this is the first send: create it only after the
        // send succeeds so rate-limited/rejected sends do not leave orphan sessions.
        IssuedSession existingSession = resolveExistingSession(request.verificationSession());

        MobileOtpSentResponse response = mobileOtpService.sendOtp(request.mobileNumber(), clientIp(httpRequest));
        // A new challenge resets the verification; any older unused proof is void.
        verificationGrantService.invalidate(
                VerificationChannel.MOBILE, MobileNumberNormalizer.normalize(request.mobileNumber()));

        IssuedSession session = (existingSession != null)
                ? existingSession
                : verificationSessionService.create();

        return ResponseEntity.ok(ApiResponse.success(new MobileOtpSentResponse(
                response.message(),
                response.expiresInSeconds(),
                response.resendCooldownSeconds(),
                session.token(),
                session.expiresAt(),
                session.expiresInSeconds())));
    }

    @PostMapping("/verify")
    public ResponseEntity<ApiResponse<MobileOtpVerifiedResponse>> verifyOtp(
            @Valid @RequestBody VerifyMobileOtpRequest request,
            HttpServletRequest httpRequest) {
        // Validate the session BEFORE the OTP is consumed, so an invalid session
        // never burns the challenge or its attempts.
        verificationGrantService.requireActiveSession(request.verificationSession());
        MobileOtpVerifiedResponse response =
                mobileOtpService.verifyOtp(request.mobileNumber(), request.otp(), clientIp(httpRequest));
        String mobile = MobileNumberNormalizer.normalize(request.mobileNumber());
        String grant = verificationGrantService.issue(
                VerificationChannel.MOBILE, mobile, mobileOtpService.mobileVerifiedAt(mobile),
                request.verificationSession());
        return ResponseEntity.ok(ApiResponse.success(
                new MobileOtpVerifiedResponse(response.verified(), response.message(), grant)));
    }

    private IssuedSession resolveExistingSession(String rawSessionToken) {
        return (rawSessionToken == null || rawSessionToken.isBlank())
                ? null
                : verificationSessionService.requireActiveIssued(rawSessionToken);
    }

    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return (remote == null || remote.isBlank()) ? "unknown" : remote;
    }
}
