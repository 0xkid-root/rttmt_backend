package com.rttmt.modules.onboarding;

import com.rttmt.modules.onboarding.enums.BusinessEntityType;
import com.rttmt.modules.onboarding.service.validation.CinValidator;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CinValidatorTest {

    @Test
    @DisplayName("Corporate CIN format separate from LLPIN; 21-char CIN for PRIVATE/PUBLIC LIMITED")
    void cinFormat() {
        assertThat(CinValidator.isValidCinFormat("U72900MH2021PTC358912")).isTrue();
        assertThat(CinValidator.isValidCinFormat("L72900MH2018PLC312456")).isTrue();
        assertThat(CinValidator.isValidCinFormat("AAJ-8491")).isFalse();      // LLPIN is not CIN
        assertThat(CinValidator.isValidCinFormat("U72900MH2021PTC35891")).isFalse(); // 20 chars
        assertThatNoException().isThrownBy(() -> CinValidator.validate(BusinessEntityType.PRIVATE_LIMITED, "U72900MH2021PTC358912"));
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.PRIVATE_LIMITED, "AAJ-8491")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.PUBLIC_LIMITED, "BADCIN")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("LLPIN format separate; NOT treated as 21-char CIN; LLP requires LLPIN")
    void llpinFormat() {
        assertThat(CinValidator.isValidLlpinFormat("AAJ-8491")).isTrue();
        assertThat(CinValidator.isValidLlpinFormat("aaj-8491")).isTrue();   // normalized uppercase
        assertThat(CinValidator.isValidLlpinFormat("U72900MH2021PTC358912")).isFalse(); // not a 21-char CIN
        assertThat(CinValidator.isValidLlpinFormat("AAJ8491")).isFalse();
        assertThatNoException().isThrownBy(() -> CinValidator.validate(BusinessEntityType.LLP, "AAJ-8491"));
        // a CIN must NOT satisfy LLP LLPIN
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.LLP, "U72900MH2021PTC358912")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.LLP, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.LLP, " ")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("CIN required corporate/LLP; optional others; provider verification separate")
    void requirementAndOptional() {
        assertThatThrownBy(() -> CinValidator.validate(BusinessEntityType.PRIVATE_LIMITED, null)).isInstanceOf(BusinessException.class);
        assertThatNoException().isThrownBy(() -> CinValidator.validate(BusinessEntityType.SOLE_PROPRIETORSHIP, null));
        assertThatNoException().isThrownBy(() -> CinValidator.validate(BusinessEntityType.PARTNERSHIP, " "));
        assertThatNoException().isThrownBy(() -> CinValidator.validate(BusinessEntityType.TRUST_NGO, "E-12345/MUMBAI"));
    }
}
