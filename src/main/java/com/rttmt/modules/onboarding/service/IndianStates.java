package com.rttmt.modules.onboarding.service;

import com.rttmt.shared.exception.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Set;

/**
 * Indian states / UTs source of truth — EXACT list from frontend `INDIAN_STATES`.
 */
public final class IndianStates {

    public static final String INVALID_STATE = "INVALID_STATE";

    public static final List<String> STATES = List.of(
            "Andhra Pradesh", "Arunachal Pradesh", "Assam", "Bihar", "Chhattisgarh", "Goa", "Gujarat",
            "Haryana", "Himachal Pradesh", "Jharkhand", "Karnataka", "Kerala", "Madhya Pradesh", "Maharashtra",
            "Manipur", "Meghalaya", "Mizoram", "Nagaland", "Odisha", "Punjab", "Rajasthan", "Sikkim", "Tamil Nadu",
            "Telangana", "Tripura", "Uttar Pradesh", "Uttarakhand", "West Bengal", "Andaman and Nicobar Islands",
            "Chandigarh", "Dadra and Nagar Haveli and Daman and Diu", "Delhi (NCT)", "Jammu and Kashmir", "Ladakh",
            "Lakshadweep", "Puducherry");

    private static final Set<String> SET = Set.copyOf(STATES);

    private IndianStates() {
    }

    public static boolean isValidState(String state) {
        return state != null && SET.contains(state.trim());
    }

    public static void validateState(String state) {
        if (!isValidState(state)) {
            throw new BusinessException(INVALID_STATE, "State / Union Territory is invalid.", HttpStatus.BAD_REQUEST);
        }
    }
}
