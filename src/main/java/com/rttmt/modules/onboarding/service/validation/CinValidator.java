package com.rttmt.modules.onboarding.service.validation;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/**
 * Separate <b>CIN</b> vs <b>LLPIN</b> format validation. <b>Not</b> external
 * provider verification (see `CompanyVerificationProvider`). LLPIN is NOT a CIN.
 *
 * <ul>
 *   <li>Corporate CIN (`PRIVATE_LIMITED`, `PUBLIC_LIMITED`):
 *       `^[LU]\d{5}[A-Z]{2}\d{4}[A-Z]{3}\d{6}$`, 21 chars.</li>
 *   <li>`LLP` LLPIN: `^[A-Z]{3}-\d{4}$` (e.g. `AAJ-8491`); NOT a 21-char CIN.</li>
 *   <li>`PRIVATE_LIMITED`/`PUBLIC_LIMITED`/`LLP` require registration; others optional.</li>
 * </ul>
 */
public final class CinValidator {

    public static final String INVALID_CIN = "INVALID_CIN";
    public static final String INVALID_LLPIN = "INVALID_LLPIN";
    public static final String CIN_REQUIRED = "CIN_REQUIRED";
    public static final String LLPIN_REQUIRED = "LLPIN_REQUIRED";
    public static final String REGISTRATION_TOO_LONG = "REGISTRATION_TOO_LONG";

    /** 21-char CIN e.g. U72900MH2021PTC358912. */
    private static final Pattern CIN = Pattern.compile("^[LU]\\d{5}[A-Z]{2}\\d{4}[A-Z]{3}\\d{6}$");
    /** LLPIN e.g. AAJ-8491. */
    private static final Pattern LLPIN = Pattern.compile("^[A-Z]{3}-\\d{4}$");

    private CinValidator() {
    }

    public static boolean isValidCinFormat(String cin) {
        return cin != null && CIN.matcher(cin.trim().toUpperCase()).matches();
    }

    public static boolean isValidLlpinFormat(String llpin) {
        return llpin != null && LLPIN.matcher(llpin.trim().toUpperCase()).matches();
    }

    public static String normalizeRegistration(String value) {
        return value == null ? null : value.trim().toUpperCase();
    }

    /** Back-compat alias. */
    public static String normalizeCin(String cin) {
        return normalizeRegistration(cin);
    }

    /**
     * Enforce requirement + FORMAT (separate from provider verification).
     * Corporate strict CIN; `LLP` strict LLPIN; others optional with length bound.
     */
    public static void validate(BusinessEntityType entityType, String registrationNumber) {
        if (entityType == null) {
            throw new BusinessException("INVALID_ENTITY_TYPE", "Business entity type is required.", HttpStatus.BAD_REQUEST);
        }
        boolean blank = registrationNumber == null || registrationNumber.isBlank();

        if (entityType.isCorporate()) {
            // Private/Public Limited
            if (blank) throw new BusinessException(CIN_REQUIRED, "CIN is required.", HttpStatus.BAD_REQUEST);
            if (!isValidCinFormat(registrationNumber))
                throw new BusinessException(INVALID_CIN, "CIN must be a valid 21-character Corporate Identity Number.", HttpStatus.BAD_REQUEST);
            return;
        }
        if (entityType == BusinessEntityType.LLP) {
            // LLPIN, NOT a CIN
            if (blank) throw new BusinessException(LLPIN_REQUIRED, "LLPIN is required.", HttpStatus.BAD_REQUEST);
            if (!isValidLlpinFormat(registrationNumber))
                throw new BusinessException(INVALID_LLPIN, "LLPIN must be a valid LLP Identification Number (e.g. AAJ-8491).", HttpStatus.BAD_REQUEST);
            return;
        }
        // SOLE_PROPRIETORSHIP / PARTNERSHIP / TRUST_NGO: optional registration
        if (blank) return;
        if (registrationNumber.trim().length() > 21)
            throw new BusinessException(REGISTRATION_TOO_LONG, "Registration identifier is too long.", HttpStatus.BAD_REQUEST);
    }
}
