package com.rttmt.modules.onboarding.bank;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.regex.Pattern;

/** Bank account + IFSC format validation; no sensitive value in messages. */
public final class BankAccountValidator {

    /** account number numeric 9-18 digits (temporary test accounts; no real bank check). */
    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("^\\d{9,18}$");
    /** IFSC: 4 letters + '0' + 6 alnum. */
    private static final Pattern IFSC = Pattern.compile("^[A-Z]{4}0[A-Z0-9]{6}$");

    public static final String INVALID_ACCOUNT_NUMBER = "INVALID_ACCOUNT_NUMBER";
    public static final String INVALID_IFSC = "INVALID_IFSC";
    public static final String ACCOUNT_CONFIRMATION_MISMATCH = "ACCOUNT_CONFIRMATION_MISMATCH";
    public static final String INVALID_ACCOUNT_TYPE = "INVALID_ACCOUNT_TYPE";

    private BankAccountValidator() {
    }

    public static void validateAccountNumber(String accountNumber) {
        if (accountNumber == null || !ACCOUNT_NUMBER.matcher(accountNumber.trim()).matches()) {
            throw new BusinessException(INVALID_ACCOUNT_NUMBER, "Bank account number is invalid.", HttpStatus.BAD_REQUEST);
        }
    }

    public static void validateIfsc(String ifsc) {
        if (ifsc == null || !IFSC.matcher(ifsc.trim().toUpperCase()).matches()) {
            throw new BusinessException(INVALID_IFSC, "IFSC code is invalid.", HttpStatus.BAD_REQUEST);
        }
    }

    public static void validateAccountType(String accountType) {
        if (BankAccountType.from(accountType) == null) {
            throw new BusinessException(INVALID_ACCOUNT_TYPE, "Account type must be CURRENT or SAVINGS.", HttpStatus.BAD_REQUEST);
        }
    }

    /** Server-side confirmation; NOT persisted. */
    public static void validateConfirmation(String accountNumber, String confirmAccountNumber) {
        if (accountNumber == null || !accountNumber.trim().equals(confirmAccountNumber == null ? null : confirmAccountNumber.trim())) {
            throw new BusinessException(ACCOUNT_CONFIRMATION_MISMATCH, "Account number confirmation does not match.", HttpStatus.BAD_REQUEST);
        }
    }
}
