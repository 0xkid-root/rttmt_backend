package com.rttmt.integration.providers.kyc;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class UnavailablePanVerificationProviderTest {

    @Test
    void returnsValidUnavailableResultWithoutThrowingOrFabricatingVerification() {
        UnavailablePanVerificationProvider provider = new UnavailablePanVerificationProvider();

        PanVerificationResult result = provider.verifyPan("AAACA7823K", "Aditya Vikram Rao");

        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
        assertThat(result.status()).isNotEqualTo(PanVerificationStatus.VERIFIED);
        assertThat(result.panVerifiedName()).isNull();
        assertThat(result.nameDiscrepancy()).isFalse();
        assertThat(result.message()).isNotBlank();
        assertThat(result.providerRequestId()).isNull();
        assertThat(result.providerResponseId()).isNull();
        assertThat(result.verifiedAt()).isNull();
        assertThat(result.panType()).isNull();
        assertThat(result.toString()).doesNotContain("AAACA7823K");
    }

    @Test
    void expectedConfigurationFailureDoesNotThrow() {
        UnavailablePanVerificationProvider provider = new UnavailablePanVerificationProvider();
        assertThatCode(() -> provider.verifyPan(null, null)).doesNotThrowAnyException();
        PanVerificationResult result = provider.verifyPan(null, null);
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(PanVerificationStatus.UNAVAILABLE);
    }
}
