package com.rttmt.modules.onboarding.mobileotp.controller;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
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
 */
@RestController
@RequestMapping("/api/v1/auth/onboarding/mobile-otp")
public class MobileOtpController {

    private final MobileOtpService mobileOtpService;
    private final VerificationGrantService verificationGrantService;

    public MobileOtpController(MobileOtpService mobileOtpService,
                               VerificationGrantService verificationGrantService) {
        this.mobileOtpService = mobileOtpService;
        this.verificationGrantService = verificationGrantService;
    }

    @PostMapping("/send")
    public ResponseEntity<ApiResponse<MobileOtpSentResponse>> sendOtp(
            @Valid @RequestBody SendMobileOtpRequest request,
            HttpServletRequest httpRequest) {
        MobileOtpSentResponse response = mobileOtpService.sendOtp(request.mobileNumber(), clientIp(httpRequest));
        // A new challenge resets the verification; any older unused proof is void.
        verificationGrantService.invalidate(
                VerificationChannel.MOBILE, MobileNumberNormalizer.normalize(request.mobileNumber()));
        return ResponseEntity.ok(ApiResponse.success(response));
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

    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return (remote == null || remote.isBlank()) ? "unknown" : remote;
    }
}
