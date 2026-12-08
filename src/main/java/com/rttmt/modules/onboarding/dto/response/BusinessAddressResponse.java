package com.rttmt.modules.onboarding.dto.response;

import com.rttmt.modules.onboarding.entity.Address;
import com.rttmt.modules.onboarding.entity.MerchantOnboardingDetails;

/**
 * Step 4 response. No entity exposure. `isOperatingAddressSame`; completed;
 * registered + operating (identical when same). `postalCode` output = `pinCode`.
 */
public record BusinessAddressResponse(
        String onboardingReference,
        AddressResponse registeredAddress,
        AddressResponse operatingAddress,
        boolean isOperatingAddressSame,
        boolean completed
) {
    public static BusinessAddressResponse from(String onboardingReference, MerchantOnboardingDetails d, boolean completed) {
        if (d == null) {
            return new BusinessAddressResponse(onboardingReference, null, null, false, completed);
        }
        AddressResponse registered = AddressResponse.from(d.getRegisteredAddress());
        // `isOperatingAddressSame` checked -> operating treated as registered; return operating==registered (consistent)
        AddressResponse operating = d.isOperatingAddressSame() ? registered : AddressResponse.from(d.getOperatingAddress());
        return new BusinessAddressResponse(onboardingReference, registered, operating, d.isOperatingAddressSame(), completed);
    }

    public record AddressResponse(
            String line1, String line2, String landmark, String city, String state, String postalCode
    ) {
        static AddressResponse from(Address a) {
            if (a == null) return null;
            return new AddressResponse(a.getAddressLine(), a.getAddressLine2(), a.getLandmark(), a.getCity(), a.getState(), a.getPinCode());
        }
    }
}

