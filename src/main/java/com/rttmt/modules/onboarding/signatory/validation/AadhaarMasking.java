package com.rttmt.modules.onboarding.signatory.validation;

import java.util.regex.Pattern;

/**
 * Aadhaar handling. Aadhaar is sensitive; NOT logged; NOT returned full;
 * full Aadhaar NOT persisted unnecessarily. Masked + format validation only;
 * NO fabricated UIDAI verification. 
 */
public final class AadhaarMasking {

    private static final Pattern AADHAAR = Pattern.compile("\\d{12}");

    private AadhaarMasking() {
    }

    public static boolean isValidFormat(String aadhaar) {
        return aadhaar != null && AADHAAR.matcher(aadhaar.replaceAll("[\\s-]", "")).matches();
    }

    /** `XXXX-XXXX-1234`. */
    public static String mask(String aadhaar) {
        if (aadhaar == null) return null;
        String digits = aadhaar.replaceAll("[\\s-]", "");
        if (digits.length() < 4) return "XXXX-XXXX-XXXX";
        return "XXXX-XXXX-" + digits.substring(digits.length() - 4);
    }
}
