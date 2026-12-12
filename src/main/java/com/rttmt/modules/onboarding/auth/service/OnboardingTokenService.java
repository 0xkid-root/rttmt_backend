package com.rttmt.modules.onboarding.auth.service;

import com.rttmt.modules.onboarding.auth.dto.response.OnboardingTokenResponse;
import com.rttmt.modules.onboarding.auth.refresh.RefreshTokenService;
import com.rttmt.modules.onboarding.auth.verification.VerificationChannel;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService;
import com.rttmt.modules.onboarding.auth.verification.VerificationGrantService.ValidatedGrant;
import com.rttmt.modules.onboarding.auth.verification.VerificationSessionService;
import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import com.rttmt.modules.onboarding.emailotp.service.EmailOtpService;
import com.rttmt.modules.onboarding.identity.entity.MerchantAccount;
import com.rttmt.modules.onboarding.identity.enums.MerchantAccountStatus;
import com.rttmt.modules.onboarding.identity.service.MerchantIdentityService;
import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.modules.onboarding.mobileotp.service.MobileOtpService;
import com.rttmt.shared.exception.BusinessException;
import com.rttmt.shared.security.OnboardingAuthorities;
import com.rttmt.shared.security.OnboardingIdentityProperties;
import com.rttmt.shared.security.OnboardingJwtAuthenticationFilter;
import com.rttmt.shared.security.OnboardingJwtProperties;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Issues short-lived onboarding access tokens only after:
 * <ol>
 *   <li>the caller presents a valid, active server-issued verification session,</li>
 *   <li>the caller presents valid single-use verification grants for BOTH the email
 *       and the mobile, and both grants reference that same session (proving the
 *       same client completed both OTP verifications within one applicant flow), and</li>
 *   <li>the existing OTP modules still report both contacts as verified and
 *       fresh.</li>
 * </ol>
 *
 * <p>Grants from different verification sessions can never be combined: the session
 * ID is recorded server-side on each grant at verification time. The grants are
 * consumed atomically as part of issuance, and the identity is resolved or reused
 * by {@link MerchantIdentityService} so repeated token issuance never creates a
 * duplicate merchant identity.
 */
@Service
public class OnboardingTokenService {

    public static final String EMAIL_NOT_VERIFIED = "EMAIL_NOT_VERIFIED";
    public static final String MOBILE_NOT_VERIFIED = "MOBILE_NOT_VERIFIED";
    public static final String EMAIL_VERIFICATION_EXPIRED = "EMAIL_VERIFICATION_EXPIRED";
    public static final String MOBILE_VERIFICATION_EXPIRED = "MOBILE_VERIFICATION_EXPIRED";
    public static final String MERCHANT_ACCOUNT_DISABLED = "MERCHANT_ACCOUNT_DISABLED";

    private final EmailOtpService emailOtpService;
    private final MobileOtpService mobileOtpService;
    private final MerchantIdentityService merchantIdentityService;
    private final VerificationGrantService verificationGrantService;
    private final VerificationSessionService verificationSessionService;
    private final JwtEncoder jwtEncoder;
    private final OnboardingJwtProperties jwtProperties;
    private final OnboardingIdentityProperties identityProperties;
    private final Clock clock;
    private final RefreshTokenService refreshTokenService;

    public OnboardingTokenService(EmailOtpService emailOtpService,
                                  MobileOtpService mobileOtpService,
                                  MerchantIdentityService merchantIdentityService,
                                  VerificationGrantService verificationGrantService,
                                  VerificationSessionService verificationSessionService,
                                  JwtEncoder jwtEncoder,
                                  OnboardingJwtProperties jwtProperties,
                                  OnboardingIdentityProperties identityProperties,
                                  RefreshTokenService refreshTokenService,
                                  Clock clock) {
        this.emailOtpService = emailOtpService;
        this.mobileOtpService = mobileOtpService;
        this.merchantIdentityService = merchantIdentityService;
        this.verificationGrantService = verificationGrantService;
        this.verificationSessionService = verificationSessionService;
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
        this.identityProperties = identityProperties;
        this.refreshTokenService = refreshTokenService;
        this.clock = clock;
    }

    @Transactional
    public TokenIssuance issueToken(String rawEmail,
                                              String rawMobile,
                                              String emailGrant,
                                              String mobileGrant,
                                              String verificationSession) {
        String email = EmailOtpService.normalizeEmail(rawEmail);
        String mobile = MobileNumberNormalizer.normalize(rawMobile);

        // 1. Resolve the server-side session the caller claims to have verified within.
        VerificationSession session = verificationSessionService.requireActive(verificationSession);

        // 2. Prove the same client completed both contact verifications. Grants are
        //    bound to channel + contact, so they cannot be swapped between contacts.
        ValidatedGrant emailProof = verificationGrantService.validate(
                emailGrant, VerificationChannel.EMAIL, email);
        ValidatedGrant mobileProof = verificationGrantService.validate(
                mobileGrant, VerificationChannel.MOBILE, mobile);

        // 3. Both grants must belong to the same, caller-presented session. Grants
        //    generated in different verification sessions are rejected here and can
        //    never be combined into one merchant token.
        if (!emailProof.belongsTo(session.getId()) || !mobileProof.belongsTo(session.getId())) {
            throw new BusinessException(
                    VerificationSessionService.VERIFICATION_SESSION_MISMATCH,
                    "The email and mobile verifications do not belong to the same verification session.",
                    HttpStatus.BAD_REQUEST);
        }

        // 4. Re-read the existing OTP state (no MSG91 re-call, no duplicated logic).
        Instant emailVerifiedAt = emailOtpService.emailVerifiedAt(email);
        if (emailVerifiedAt == null) {
            throw new BusinessException(EMAIL_NOT_VERIFIED, "Email has not been verified.", HttpStatus.BAD_REQUEST);
        }
        Instant mobileVerifiedAt = mobileOtpService.mobileVerifiedAt(mobile);
        if (mobileVerifiedAt == null) {
            throw new BusinessException(MOBILE_NOT_VERIFIED, "Mobile number has not been verified.", HttpStatus.BAD_REQUEST);
        }

        Instant now = clock.instant();
        Duration verificationTtl = identityProperties.getVerificationTtl();
        if (!emailVerifiedAt.plus(verificationTtl).isAfter(now)) {
            throw new BusinessException(EMAIL_VERIFICATION_EXPIRED,
                    "Email verification has expired. Please verify the email again.", HttpStatus.BAD_REQUEST);
        }
        if (!mobileVerifiedAt.plus(verificationTtl).isAfter(now)) {
            throw new BusinessException(MOBILE_VERIFICATION_EXPIRED,
                    "Mobile verification has expired. Please verify the mobile number again.", HttpStatus.BAD_REQUEST);
        }

        // 5. Consume both grants atomically (re-validates session membership under
        //    lock). A replayed/concurrent request is rejected and cannot create an identity.
        verificationGrantService.consume(emailProof, mobileProof, session.getId());

        // 6. Resolve the stable identity from server-verified contacts only.
        MerchantAccount account = merchantIdentityService.resolveOrCreate(
                email, mobile, emailVerifiedAt, mobileVerifiedAt);
        if (account.getStatus() != MerchantAccountStatus.ACTIVE) {
            throw new BusinessException(MERCHANT_ACCOUNT_DISABLED,
                    "Merchant authentication is disabled.", HttpStatus.FORBIDDEN);
        }

        OnboardingTokenResponse response = issueAccessToken(account, now);
        RefreshTokenService.IssuedRefresh refresh = refreshTokenService.createSession(account, now);
        return new TokenIssuance(response, refresh.rawToken(), refresh.expiresAt());
    }

    public OnboardingTokenResponse issueAccessToken(MerchantAccount account, Instant now) {
        Instant expiresAt = now.plus(jwtProperties.getAccessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.getIssuer())
                .subject(String.valueOf(account.getId()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_TYPE_CLAIM,
                        OnboardingJwtAuthenticationFilter.ONBOARDING_ACCESS_TOKEN_TYPE)
                .claim(OnboardingJwtAuthenticationFilter.TOKEN_VERSION_CLAIM, account.getTokenVersion())
                .build();

        String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();

        return new OnboardingTokenResponse(
                account.getId(),
                accessToken,
                "Bearer",
                expiresAt,
                Duration.between(now, expiresAt).toSeconds(),
                OnboardingAuthorities.ONBOARDING_ACCESS);
    }

    public record TokenIssuance(OnboardingTokenResponse response, String refreshToken, Instant refreshExpiresAt) { }
}
