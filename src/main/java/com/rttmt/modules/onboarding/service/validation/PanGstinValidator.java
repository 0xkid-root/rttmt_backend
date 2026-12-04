package com.rttmt.modules.onboarding.service.validation;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/** PAN + GSTIN format validation (no sensitive value in messages). */
public final class PanGstinValidator {

    public static final String INVALID_PAN = "INVALID_PAN";
    public static final String INVALID_GSTIN = "INVALID_GSTIN";

    /** PAN: AAAAA9999A. */
    private static final Pattern PAN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    /** GSTIN: 2-digit state + PAN + entity + Z + checksum. */
    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");

    private PanGstinValidator() {
    }

    public static boolean isValidPan(String pan) {
        return pan != null && PAN.matcher(pan.trim().toUpperCase()).matches();
    }

    public static void validatePan(String pan) {
        if (!isValidPan(pan)) {
            throw new BusinessException(INVALID_PAN, "Company PAN is invalid.", HttpStatus.BAD_REQUEST);
        }
    }

    public static void validateGstin(String gstin) {
        if (gstin == null || gstin.isBlank()) {
            return; // optional
        }
        if (!GSTIN.matcher(gstin.trim().toUpperCase()).matches()) {
            throw new BusinessException(INVALID_GSTIN, "GSTIN is invalid.", HttpStatus.BAD_REQUEST);
        }
    }
}

