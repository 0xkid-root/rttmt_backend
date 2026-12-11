package com.rttmt.modules.onboarding.emailotp.controller;

import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
import com.rttmt.modules.onboarding.emailotp.EmailOtpErrorCodes;
import com.rttmt.modules.onboarding.emailotp.config.EmailOtpProperties;
import com.rttmt.modules.onboarding.emailotp.dto.request.SendEmailOtpRequest;
import com.rttmt.modules.onboarding.emailotp.dto.request.VerifyEmailOtpRequest;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpSentResponse;
import com.rttmt.modules.onboarding.emailotp.dto.response.EmailOtpVerifiedResponse;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.emailotp.service.OtpRateLimiter;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Email OTP API for Merchant Onboarding account verification.
 *
 * <p>Mounted under the existing publicly-routable {@code /api/v1/auth/**}
 * security area because onboarding verification happens before authentication;
 * no global security rules are changed and no OTP/secret is ever returned.
 *
 * <ul>
 *   <li>{@code POST /api/v1/auth/onboarding/email-otp/send}</li>
 *   <li>{@code POST /api/v1/auth/onboarding/email-otp/verify}</li>
 * </ul>
 *
 * <p><b>Rate limiting:</b> per-email (persisted, in {@code EmailOtpService}) +
 * per-IP ({@link OtpRateLimiter}). No OTP/secret in responses.
 */
@RestController
@RequestMapping("/api/v1/auth/onboarding/email-otp")
public class EmailOtpController {

    private static final String IP_SEND_PREFIX = "otp:send:ip:";
    private static final String IP_VERIFY_PREFIX = "otp:verify:ip:";

    private final EmailOtpService emailOtpService;
    private final OtpRateLimiter rateLimiter;
    private final EmailOtpProperties properties;
    private final VerificationGrantService verificationGrantService;

    public EmailOtpController(EmailOtpService emailOtpService,
                              OtpRateLimiter rateLimiter,
                              EmailOtpProperties properties,
                              VerificationGrantService verificationGrantService) {
        this.emailOtpService = emailOtpService;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.verificationGrantService = verificationGrantService;
    }

    @PostMapping("/send")
    public ResponseEntity<ApiResponse<EmailOtpSentResponse>> sendOtp(
            @Valid @RequestBody SendEmailOtpRequest request,
            HttpServletRequest httpRequest) {
        enforceIpRateLimit(IP_SEND_PREFIX + clientIp(httpRequest));
        EmailOtpSentResponse response = emailOtpService.sendOtp(request.email());
        // A new challenge resets the verification; any older unused proof is void.
        verificationGrantService.invalidate(
                VerificationChannel.EMAIL, EmailOtpService.normalizeEmail(request.email()));
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @PostMapping("/verify")
    public ResponseEntity<ApiResponse<EmailOtpVerifiedResponse>> verifyOtp(
            @Valid @RequestBody VerifyEmailOtpRequest request,
            HttpServletRequest httpRequest) {
        enforceIpRateLimit(IP_VERIFY_PREFIX + clientIp(httpRequest));
        // Validate the session BEFORE the OTP is consumed, so an invalid session
        // never burns the challenge or its attempts.
        verificationGrantService.requireActiveSession(request.verificationSession());
        EmailOtpVerifiedResponse response = emailOtpService.verifyOtp(request.email(), request.otp());
        String email = EmailOtpService.normalizeEmail(request.email());
        String grant = verificationGrantService.issue(
                VerificationChannel.EMAIL, email, emailOtpService.emailVerifiedAt(email),
                request.verificationSession());
        return ResponseEntity.ok(ApiResponse.success(
                new EmailOtpVerifiedResponse(response.verified(), response.message(), grant)));
    }

    private void enforceIpRateLimit(String key) {
        boolean allowed = rateLimiter.tryConsume(key, properties.getIpLimitMaxPerWindow(), properties.getSendLimitWindow());
        if (!allowed) {
            throw new BusinessException(
                    EmailOtpErrorCodes.OTP_SEND_RATE_LIMIT_EXCEEDED,
                    EmailOtpErrorCodes.MSG_SEND_RATE_LIMIT,
                    HttpStatus.TOO_MANY_REQUESTS);
        }
    }

    private static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        return (remote == null || remote.isBlank()) ? "unknown" : remote;
    }
}
