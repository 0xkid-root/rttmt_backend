package com.rttmt.modules.onboarding.emailotp.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables scheduled jobs for email OTP (e.g. expiry cleanup).
 */
@Configuration
@EnableScheduling
public class EmailOtpSchedulingConfig {
}
