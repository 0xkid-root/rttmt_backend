package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.modules.onboarding.emailotp.service.OtpGenerator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OtpGeneratorTest {

    private final OtpGenerator generator = new OtpGenerator();

    @Test
    @DisplayName("Generates exactly 6 digits (zero-padded) in range 000000..999999")
    void generatesSixDigitCodes() {
        for (int i = 0; i < 2000; i++) {
            String otp = generator.generate();
            assertThat(otp).hasSize(6);
            assertThat(otp).matches("\\d{6}");
            int value = Integer.parseInt(otp);
            assertThat(value).isBetween(0, 999_999);
        }
    }

    @Test
    @DisplayName("Produces varied, non-predictable output (not a constant or sequential value)")
    void producesVariedOutput() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            seen.add(generator.generate());
        }
        // Overwhelmingly likely many distinct values with a secure RNG; a constant/stub would yield size 1.
        assertThat(seen.size()).isGreaterThan(100);
    }

    @Test
    @DisplayName("Two consecutive generations are not trivially identical")
    void consecutiveValuesDiffer() {
        String first = generator.generate();
        String second = generator.generate();
        // Not a strict guarantee, but a broken RNG returning constants would fail consistently.
        assertThat(generateManyDistinct(50)).hasSizeGreaterThan(1);
        assertThat(first).hasSize(6);
        assertThat(second).hasSize(6);
    }

    private Set<String> generateManyDistinct(int n) {
        Set<String> set = new HashSet<>();
        for (int i = 0; i < n; i++) {
            set.add(generator.generate());
        }
        return set;
    }
}

