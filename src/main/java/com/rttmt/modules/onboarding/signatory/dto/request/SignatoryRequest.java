package com.rttmt.modules.onboarding.signatory.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Step 5 signatory request. No reqId/verified flags trusted. Aadhaar optional
 * input; NOT persisted full; PAN stored encrypted. No client director cross-check
 * trust (backend validates same-app).
 */
public record SignatoryRequest(

        /** optional existing director (same onboarding); when selected, stored director supplies legal name + DIN. */
        Long directorId,

        /** required for non-director signatories; when directorId is selected, stored director name takes precedence. */
        @Size(max = 255)
        String fullName,

        @NotBlank(message = "Designation is required")
        @Size(max = 150)
        String designation,

        @NotBlank(message = "Official corporate email is required")
        @Email(message = "Invalid email format")
        @Size(max = 254)
        String email,

        @NotBlank(message = "Aadhaar-linked mobile number is required")
        @Size(max = 20)
        String mobileNumber,

        @NotBlank(message = "Personal PAN is required")
        @Pattern(regexp = "[A-Za-z]{5}[0-9]{4}[A-Za-z]", message = "PAN format is invalid")
        @Size(max = 11)
        String personalPan,

        /** optional; format-validated; NOT persisted full; NO fabricated UIDAI verification. */
        @Pattern(regexp = "[0-9]{12}", message = "Aadhaar must be 12 digits")
        String aadhaarNumber
) {
}
