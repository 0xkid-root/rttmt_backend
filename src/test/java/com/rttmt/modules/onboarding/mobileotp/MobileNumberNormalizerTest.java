package com.rttmt.modules.onboarding.mobileotp;

import com.rttmt.modules.onboarding.mobileotp.service.MobileNumberNormalizer;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MobileNumberNormalizerTest {

    @Test
    @DisplayName("Valid 10-digit Indian mobile -> 91XXXXXXXXXX")
    void tenDigit() {
        assertThat(MobileNumberNormalizer.normalize("6299349073")).isEqualTo("916299349073");
    }

    @Test
    @DisplayName("91 prefix (already international, no +) -> unchanged, no double country code")
    void ninetyOnePrefix() {
        assertThat(MobileNumberNormalizer.normalize("916299349073")).isEqualTo("916299349073");
    }

    @Test
    @DisplayName("+91 prefix -> unchanged, no double country code")
    void plusNinetyOne() {
        assertThat(MobileNumberNormalizer.normalize("+916299349073")).isEqualTo("916299349073");
    }

    @Test
    @DisplayName("Spacing/dashes tolerated")
    void spacing() {
        assertThat(MobileNumberNormalizer.normalize(" +91 62993 49073 ")).isEqualTo("916299349073");
        assertThat(MobileNumberNormalizer.normalize("62993-49073")).isEqualTo("916299349073");
    }

    @Test
    @DisplayName("No double country code: 91916299349073 rejected; 0091... handled")
    void noDoubleCountryCode() {
        assertThatThrownBy(() -> MobileNumberNormalizer.normalize("91916299349073")).isInstanceOf(BusinessException.class);
        assertThat(MobileNumberNormalizer.normalize("00916299349073")).isEqualTo("916299349073");
    }

    @Test
    @DisplayName("Invalid numbers rejected (length, leading digit, non-numeric, empty, null)")
    void invalid() {
        for (String bad : new String[]{"", " ", "abc", "12345", "123456789012345", "5299349073", "91629934907",
                "9162993490734", "+", "91", "919876543210987"}) {
            assertThatThrownBy(() -> MobileNumberNormalizer.normalize(bad)).isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> MobileNumberNormalizer.normalize(null)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("Indian mobile must start 6-9")
    void startingDigit() {
        assertThatThrownBy(() -> MobileNumberNormalizer.normalize("4299349073")).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("isNormalized")
    void isNormalized() {
        assertThat(MobileNumberNormalizer.isNormalized("916299349073")).isTrue();
        assertThat(MobileNumberNormalizer.isNormalized("6299349073")).isFalse();
        assertThat(MobileNumberNormalizer.isNormalized("+916299349073")).isFalse();
    }
}
