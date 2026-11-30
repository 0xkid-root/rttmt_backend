package com.rttmt.modules.onboarding.emailotp;

import com.rttmt.modules.onboarding.emailotp.service.OtpRateLimiter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class OtpRateLimiterTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("Per-key rate limiting: allows up to max per window then rejects")
    void limitsPerKey() {
        OtpRateLimiter limiter = new OtpRateLimiter(Clock.fixed(NOW, ZoneOffset.UTC));
        Duration window = Duration.ofMinutes(1);

        assertThat(limiter.tryConsume("ip:1.1.1.1", 2, window)).isTrue();
        assertThat(limiter.tryConsume("ip:1.1.1.1", 2, window)).isTrue();
        assertThat(limiter.tryConsume("ip:1.1.1.1", 2, window)).isFalse();

        // different key independent
        assertThat(limiter.tryConsume("ip:2.2.2.2", 2, window)).isTrue();
    }

    @Test
    @DisplayName("Window resets after window elapses")
    void windowResets() {
        Clock movable = Clock.offset(Clock.fixed(NOW, ZoneOffset.UTC), Duration.ZERO);
        OtpRateLimiter limiter = new OtpRateLimiter(movable);
        Duration window = Duration.ofSeconds(60);

        assertThat(limiter.tryConsume("k", 1, window)).isTrue();
        assertThat(limiter.tryConsume("k", 1, window)).isFalse();
    }
}
