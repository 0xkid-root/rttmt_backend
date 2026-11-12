package com.rttmt.shared.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class AuditableEntityTest {

    static class SampleAuditable extends AuditableEntity {
    }

    @Test
    @DisplayName("AuditableEntity should hold audit metadata and default version")
    void shouldHoldAuditMetadata() {
        SampleAuditable entity = new SampleAuditable();
        Instant now = Instant.now();

        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setCreatedBy("ADMIN_USER");
        entity.setUpdatedBy("ADMIN_USER");

        assertThat(entity.getCreatedAt()).isEqualTo(now);
        assertThat(entity.getUpdatedAt()).isEqualTo(now);
        assertThat(entity.getCreatedBy()).isEqualTo("ADMIN_USER");
        assertThat(entity.getUpdatedBy()).isEqualTo("ADMIN_USER");
        assertThat(entity.getVersion()).isEqualTo(0L);
    }
}

