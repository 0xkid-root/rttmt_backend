package com.rttmt.modules.onboarding.auth.verification;

import com.rttmt.modules.onboarding.auth.verification.entity.VerificationSession;
import com.rttmt.modules.onboarding.auth.verification.repository.VerificationSessionRepository;
import com.rttmt.shared.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real MySQL persistence for the server-issued onboarding verification session.
 */
@SpringBootTest
class VerificationSessionServiceTest {

    @Autowired private VerificationSessionService service;
    @Autowired private VerificationSessionRepository repository;

    @BeforeEach
    void setUp() {
        repository.deleteAll();
    }

    @Test
    @DisplayName("Create returns an opaque token and stores only its SHA-256 hash")
    void createStoresOnlyHash() {
        VerificationSessionService.IssuedSession issued = service.create();

        assertThat(issued.token()).isNotBlank();
        assertThat(issued.expiresAt()).isAfter(Instant.now());
        assertThat(issued.expiresInSeconds()).isEqualTo(1800);

        assertThat(repository.count()).isEqualTo(1);
        VerificationSession stored = repository.findAll().get(0);
        assertThat(stored.getSessionHash()).hasSize(64);
        assertThat(stored.getSessionHash()).isEqualTo(VerificationGrantService.hash(issued.token()));
        assertThat(stored.getSessionHash()).isNotEqualTo(issued.token());
    }

    @Test
    @DisplayName("An active session can be resolved from its token")
    void requireActiveResolvesSession() {
        VerificationSessionService.IssuedSession issued = service.create();

        VerificationSession session = service.requireActive(issued.token());
        assertThat(session.getId()).isNotNull();
        // MySQL DATETIME(6) stores microsecond precision.
        assertThat(session.getExpiresAt())
                .isCloseTo(issued.expiresAt(), org.assertj.core.api.Assertions.within(1, java.time.temporal.ChronoUnit.MICROS));
    }

    @Test
    @DisplayName("Unknown or blank session tokens are rejected")
    void invalidSessionIsRejected() {
        assertThatThrownBy(() -> service.requireActive("not-a-session"))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_INVALID));

        assertThatThrownBy(() -> service.requireActive("  "))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_REQUIRED));
    }

    @Test
    @DisplayName("Expired sessions are rejected")
    void expiredSessionIsRejected() {
        VerificationSessionService.IssuedSession issued = service.create();
        VerificationSession session = repository.findAll().get(0);
        session.setExpiresAt(Instant.now().minusSeconds(1));
        repository.saveAndFlush(session);

        assertThatThrownBy(() -> service.requireActive(issued.token()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(VerificationSessionService.VERIFICATION_SESSION_EXPIRED));
    }

    @Test
    @DisplayName("Each call creates a distinct session token")
    void tokensAreUnique() {
        String first = service.create().token();
        String second = service.create().token();

        assertThat(first).isNotEqualTo(second);
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("Creating a session prunes expired sessions")
    void createPrunesExpiredSessions() {
        service.create();
        VerificationSession expired = repository.findAll().get(0);
        expired.setExpiresAt(Instant.now().minusSeconds(1));
        repository.saveAndFlush(expired);

        service.create();

        assertThat(repository.count()).isEqualTo(1);
    }
}
