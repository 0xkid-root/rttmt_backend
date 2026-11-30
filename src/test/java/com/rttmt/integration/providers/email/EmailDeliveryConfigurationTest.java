package com.rttmt.integration.providers.email;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class EmailDeliveryConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(EmailDeliveryConfiguration.class))
            .withBean(org.springframework.web.client.RestClient.Builder.class, org.springframework.web.client.RestClient::builder)
            .withBean(tools.jackson.databind.ObjectMapper.class, () -> new tools.jackson.databind.ObjectMapper());

    @Test
    @DisplayName("Development provider is enabled only in the 'local' profile + provider=development")
    void developmentProviderInLocalProfile() {
        runner.withPropertyValues("spring.profiles.active=local", "rttmt.mail.provider=development")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(EmailProvider.class)).isInstanceOf(DevelopmentEmailProvider.class);
                });
    }

    @Test
    @DisplayName("PRODUCTION FAIL-SAFE: development provider selected outside 'local' -> startup fails")
    void developmentProviderOutsideLocalFailsSafely() {
        runner.withPropertyValues("spring.profiles.active=production", "rttmt.mail.provider=development")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("development");
                });
    }

    @Test
    @DisplayName("PRODUCTION FAIL-SAFE: development provider selected with no active profile -> startup fails")
    void developmentProviderWithNoProfileFailsSafely() {
        runner.withPropertyValues("rttmt.mail.provider=development")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    @DisplayName("Unknown provider name -> startup fails safely")
    void unknownProviderFailsSafely() {
        runner.withPropertyValues("spring.profiles.active=local", "rttmt.mail.provider=smtp-unknown")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause().isInstanceOf(IllegalStateException.class);
                });
    }

    @Test
    @DisplayName("No provider configured in non-local profile -> non-sending UnconfiguredEmailProvider, no OTP exposure")
    void noProviderInProductionIsFailSafe() {
        runner.withPropertyValues("spring.profiles.active=production")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    EmailProvider provider = context.getBean(EmailProvider.class);
                    assertThat(provider).isInstanceOf(UnconfiguredEmailProvider.class);
                    assertThat(provider).isNotInstanceOf(DevelopmentEmailProvider.class);
                });
    }

    @Test
    @DisplayName("Explicit 'none' provider -> non-sending UnconfiguredEmailProvider")
    void noneProvider() {
        runner.withPropertyValues("spring.profiles.active=local", "rttmt.mail.provider=none")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(EmailProvider.class)).isInstanceOf(UnconfiguredEmailProvider.class);
                });
    }

    @Test
    @DisplayName("UnconfiguredEmailProvider never silently drops email; send fails safely")
    void unconfiguredProviderThrowsOnSend() {
        UnconfiguredEmailProvider provider = new UnconfiguredEmailProvider();
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> provider.send(new EmailDeliveryRequest("a@b.com", null, "s", "otp 123456", java.util.Map.of())))
                .isInstanceOf(EmailDeliveryException.class);
    }
}

