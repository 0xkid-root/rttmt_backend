package com.rttmt.modules.onboarding.service.validation;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/**
 * Grievance/support phone validation per existing Indian contact conventions
 * (reuses `MobileNumberNormalizer` conventions; 10-digit; strips `+91`/`91`/`0`,
 * spaces/dashes). NOT a secret; not logged. Customer helpline may be mobile or
 * landline; rejects non-numeric/invalid. Persist normalized digits.
 */
public final class GrievancePhoneValidator {

    public static final String INVALID_GRIEVANCE_PHONE = "INVALID_GRIEVANCE_PHONE";
    private static final Pattern TEN_DIGIT = Pattern.compile("\\d{10}");

    private GrievancePhoneValidator() {
    }

    /** normalized 10-digit; null if invalid. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String digits = raw.trim().replaceAll("[\\s\\-()]", "").replaceFirst("^\\+", "");
        if (digits.startsWith("00")) digits = digits.substring(2);
        if (digits.length() == 12 && digits.startsWith("91")) digits = digits.substring(2);
        if (digits.length() == 11 && digits.startsWith("0")) digits = digits.substring(1);
        if (digits.length() == 11 && digits.startsWith("91")) digits = digits.substring(1);
        return TEN_DIGIT.matcher(digits).matches() ? digits : null;
    }

    public static boolean isValid(String raw) { return normalize(raw) != null; }

    public static String require(String raw) {
        String n = normalize(raw);
        if (n == null) throw new BusinessException(INVALID_GRIEVANCE_PHONE, "Invalid phone number.", HttpStatus.BAD_REQUEST);
        return n;
    }
}
