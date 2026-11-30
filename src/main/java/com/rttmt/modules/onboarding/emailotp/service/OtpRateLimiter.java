package com.rttmt.modules.onboarding.emailotp.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple in-memory, thread-safe sliding-window rate limiter.
 *
 * <p>Used for <b>per-IP</b> rate limiting (in addition to per-email limits
 * persisted in the database). Note: in-memory limits are per application
 * instance; a distributed deployment should back this with a shared store.
 */
@Component
public class OtpRateLimiter {

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;

    public OtpRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** @return true if this call is within limits (and consumes one slot). */
    public boolean tryConsume(String key, int maxPerWindow, Duration window) {
        long now = clock.millis();
        long windowMillis = Math.max(1, window.toMillis());
        boolean[] allowed = new boolean[1];
        windows.compute(key, (k, prev) -> {
            if (prev == null || now - prev.windowStartMillis() >= windowMillis) {
                allowed[0] = true;
                return new Window(now, 1);
            }
            if (prev.count() >= maxPerWindow) {
                allowed[0] = false;
                return prev;
            }
            allowed[0] = true;
            return new Window(prev.windowStartMillis(), prev.count() + 1);
        });
        return allowed[0];
    }

    private record Window(long windowStartMillis, int count) {
    }
}
