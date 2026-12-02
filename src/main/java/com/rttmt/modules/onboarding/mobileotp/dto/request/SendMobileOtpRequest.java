package com.rttmt.modules.onboarding.mobileotp.dto.request;

import com.rttmt.modules.onboarding.mobileotp.MobileOtpErrorCodes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request to send a mobile OTP. Separate from persistence entities.
 * No MSG91 reqId is accepted from the frontend.
 */
public record SendMobileOtpRequest(
        @NotBlank(message = MobileOtpErrorCodes.MSG_MOBILE_REQUIRED)
        @Size(max = 20, message = MobileOtpErrorCodes.MSG_MOBILE_INVALID)
        String mobileNumber
) {
}
