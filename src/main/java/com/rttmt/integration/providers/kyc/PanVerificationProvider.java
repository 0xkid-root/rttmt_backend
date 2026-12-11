package com.rttmt.integration.providers.kyc;

/**
 * Abstraction for personal PAN verification.
 *
 * <p><b>Provider contract:</b> implementations must never return {@code null}.
 * Every invocation returns a valid {@link PanVerificationResult}. Expected
 * configuration, transport/timeout, provider-rejection, provider-error,
 * malformed-response, PAN-mismatch, invalid-request, holder-mismatch, and
 * provider-success outcomes are translated <i>inside</i> integration
 * implementations. Implementations do not throw expected provider failures.
 *
 * <p><b>Status mapping:</b>
 * <ul>
 *   <li>{@link PanVerificationStatus#VERIFIED}: PAN and holder name match.</li>
 *   <li>{@link PanVerificationStatus#NAME_MISMATCH}: provider verified PAN but holder name differs.</li>
 *   <li>{@link PanVerificationStatus#FAILED}: invalid PAN, returned PAN mismatch, provider rejection,
 *       malformed response, or other failed check not classified as temporary unavailability.</li>
 *   <li>{@link PanVerificationStatus#UNAVAILABLE}: missing credentials, network timeout, HTTP 503,
 *       HTTP 429, temporary provider outage, or unavailable provider.</li>
 *   <li>{@link PanVerificationStatus#PENDING} / {@link PanVerificationStatus#SIMULATED}:
 *       retained provider-neutral states; never imply genuine verification.</li>
 * </ul>
 *
 * <p>No PAN, provider secret, raw provider response, or exception details are
 * logged. {@link UnavailablePanVerificationProvider} returns honest
 * {@code UNAVAILABLE}; simulated results never become genuinely
 * {@code VERIFIED}.
 */
public interface PanVerificationProvider {

    PanVerificationResult verifyPan(String pan, String name);
}
