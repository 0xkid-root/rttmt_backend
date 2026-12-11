package com.rttmt.modules.onboarding.mobileotp.dto.request;

import com.rttmt.modules.onboarding.mobileotp.MobileOtpErrorCodes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request to send a mobile OTP. Separate from persistence entities.
 * No MSG91 reqId is accepted from the frontend.
 *
 * <p>{@code verificationSession} is <b>optional</b>. It is omitted when the
 * mobile OTP is the first contact verification of the flow (mobile-first); the
 * backend then creates a verification session automatically and returns it in
 * the send response. When email was verified first, the client supplies the
 * session it already holds so the same session is reused.
 */
public record SendMobileOtpRequest(
        @NotBlank(message = MobileOtpErrorCodes.MSG_MOBILE_REQUIRED)
        @Size(max = 20, message = MobileOtpErrorCodes.MSG_MOBILE_INVALID)
        String mobileNumber,

        String verificationSession
) {
    public SendMobileOtpRequest(String mobileNumber) {
        this(mobileNumber, null);
    }
}
