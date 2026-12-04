package com.rttmt.modules.onboarding.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Step 4 Business Address request. Separate from entity. 
 * `registeredAddress` always required; `operatingAddress` required unless
 * `isOperatingAddressSame` is true (then operating == registered).
 */
public record BusinessAddressRequest(

        @NotNull(message = "Registered office address is required")
        @Valid
        AddressRequest registeredAddress,

        @Valid
        AddressRequest operatingAddress,

        /** frontend `isOperatingAddressSame`. */
        boolean isOperatingAddressSame
) {
}
