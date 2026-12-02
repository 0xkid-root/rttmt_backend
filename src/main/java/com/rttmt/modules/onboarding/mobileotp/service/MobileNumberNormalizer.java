package com.rttmt.modules.onboarding.mobileotp.service;

import com.rttmt.modules.onboarding.mobileotp.MobileOtpErrorCodes;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/**
 * Normalizes and validates Indian mobile numbers into MSG91's expected
 * {@code 91XXXXXXXXXX} (E.164 without '+') format.
 *
 * <p>Accepts {@code 9876543210}, {@code 919876543210}, {@code +919876543210}
 * (and reasonable spacing/dashes). Prevents duplicate country-code addition.
 * Never trusts arbitrary formats; invalid numbers are rejected before MSG91.
 */
public final class MobileNumberNormalizer {

    /** E.164 without '+': 91 + 10-digit Indian mobile starting 6-9. */
    private static final Pattern INDIAN_MOBILE = Pattern.compile("91[6-9]\\d{9}");
    private static final Pattern TEN_DIGIT_MOBILE = Pattern.compile("[6-9]\\d{9}");

    public static final String COUNTRY_CODE = "91";

    private MobileNumberNormalizer() {
    }

    /**
     * @return normalized {@code 91XXXXXXXXXX}
     * @throws BusinessException {@code MOBILE_INVALID} if not a valid Indian mobile
     */
    public static String normalize(String rawMobile) {
        if (rawMobile == null) {
            throw invalid();
        }
        String value = rawMobile.trim().replaceAll("[\\s\\-()]", "");
        if (value.isEmpty()) {
            throw invalid();
        }
        if (value.startsWith("+")) {
            value = value.substring(1);
        }
        // Strip a single leading '00' international prefix if present.
        if (value.startsWith("00")) {
            value = value.substring(2);
        }
        if (value.isEmpty()) {
            throw invalid();
        }

        String candidate;
        if (TEN_DIGIT_MOBILE.matcher(value).matches()) {
            candidate = COUNTRY_CODE + value;                 // 9876543210 -> 919876543210
        } else if (INDIAN_MOBILE.matcher(value).matches()) {
            candidate = value;                                // already 919876543210 / +91... (handled '+')
        } else {
            throw invalid();
        }

        // Final guard: exactly 91 + 10 digits, correctly formed; no double country code.
        if (!INDIAN_MOBILE.matcher(candidate).matches()) {
            throw invalid();
        }
        return candidate;
    }

    /** Whether the value is already in normalized 91XXXXXXXXXX form. */
    public static boolean isNormalized(String mobile) {
        return mobile != null && INDIAN_MOBILE.matcher(mobile).matches();
    }

    private static BusinessException invalid() {
        return new BusinessException(
                MobileOtpErrorCodes.MOBILE_INVALID, MobileOtpErrorCodes.MSG_MOBILE_INVALID, HttpStatus.BAD_REQUEST);
    }
}
