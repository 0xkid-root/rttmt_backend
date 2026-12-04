package com.rttmt.modules.onboarding.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Address fields matching frontend `AddressDetails`. Validated; trimmed in service.
 * `line1`→addressLine, `line2`→addressLine2, `postalCode`→pinCode (mapped to `@Embeddable Address`).
 */
public record AddressRequest(

        @NotBlank(message = "Address Line 1 is required")
        @Size(max = 255, message = "Address Line 1 must not exceed 255 characters")
        String line1,

        @Size(max = 255, message = "Address Line 2 must not exceed 255 characters")
        String line2,

        @Size(max = 255, message = "Landmark must not exceed 255 characters")
        String landmark,

        @NotBlank(message = "City is required")
        @Size(max = 150, message = "City must not exceed 150 characters")
        String city,

        @NotBlank(message = "State / Union Territory is required")
        @Size(max = 100, message = "State must not exceed 100 characters")
        String state,

        @NotBlank(message = "PIN Code is required")
        @Pattern(regexp = "[0-9]{6}", message = "PIN Code must be exactly 6 digits")
        String postalCode
) {
}
