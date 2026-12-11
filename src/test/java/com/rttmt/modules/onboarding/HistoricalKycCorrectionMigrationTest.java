package com.rttmt.modules.onboarding;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Executes the actual V27 SQL in a uniquely named disposable schema. */
@SpringBootTest
class HistoricalKycCorrectionMigrationTest {

    private static final Instant STALE_TIME = Instant.parse("2024-01-02T03:04:05Z");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void migrationCorrectsOnlyRecordsFailingCurrentKycRequirements() {
        jdbcTemplate.execute((Connection connection) -> {
            String originalCatalog = connection.getCatalog();
            String schema = "rttmt_kyc_migration_test_" + UUID.randomUUID().toString().replace("-", "");
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4");
                statement.execute("USE `" + schema + "`");
                statement.execute("CREATE TABLE merchant_onboarding_signatories ("
                        + "id BIGINT PRIMARY KEY, onboarding_id BIGINT NOT NULL, full_name VARCHAR(255), "
                        + "designation VARCHAR(150), email VARCHAR(254), mobile_number VARCHAR(15), "
                        + "pan_number_encrypted VARBINARY(512), pan_verification_status VARCHAR(30), "
                        + "kyc_status VARCHAR(30), verified_at DATETIME(6))");
                statement.execute("CREATE TABLE merchant_onboarding_documents ("
                        + "onboarding_id BIGINT NOT NULL, signatory_id BIGINT NOT NULL, "
                        + "document_type VARCHAR(100), upload_status VARCHAR(30))");

                insertSignatories(connection);
                insertDocuments(connection);
                ScriptUtils.executeSqlScript(connection,
                        new ClassPathResource("db/migration/V27__correct_historical_signatory_kyc_status.sql"));
                // A second execution must have no additional effect.
                ScriptUtils.executeSqlScript(connection,
                        new ClassPathResource("db/migration/V27__correct_historical_signatory_kyc_status.sql"));

                Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
                try (ResultSet rs = statement.executeQuery("SELECT id, pan_verification_status, kyc_status, verified_at "
                        + "FROM merchant_onboarding_signatories ORDER BY id")) {
                    while (rs.next()) {
                        rows.put(rs.getLong("id"), Map.of(
                                "pan", rs.getString("pan_verification_status") == null ? "<null>" : rs.getString("pan_verification_status"),
                                "kyc", rs.getString("kyc_status"),
                                "verifiedAt", rs.getTimestamp("verified_at") == null ? "<null>" : rs.getTimestamp("verified_at")));
                    }
                }

                for (long id = 1; id <= 5; id++) {
                    assertThat(rows.get(id).get("kyc")).as("historical KYC for id %s", id).isEqualTo("PENDING");
                    assertThat(rows.get(id).get("verifiedAt")).as("stale timestamp for id %s", id).isEqualTo("<null>");
                }
                assertThat(rows.get(6L).get("pan")).isEqualTo("VERIFIED");
                assertThat(rows.get(6L).get("kyc")).isEqualTo("VERIFIED");
                assertThat(rows.get(6L).get("verifiedAt")).isEqualTo(Timestamp.from(STALE_TIME));
                assertThat(rows.get(7L).get("kyc")).isEqualTo("PENDING"); // PAN valid, required address proof absent
                assertThat(rows.get(7L).get("verifiedAt")).isEqualTo("<null>");
                assertThat(rows.get(8L).get("kyc")).isEqualTo("PENDING"); // timestamp cleaned even if status already pending
                assertThat(rows.get(8L).get("verifiedAt")).isEqualTo("<null>");
            } finally {
                try (Statement cleanup = connection.createStatement()) {
                    cleanup.execute("USE `" + originalCatalog + "`");
                    cleanup.execute("DROP DATABASE `" + schema + "`");
                }
            }
            return null;
        });
    }

    private static void insertSignatories(Connection connection) throws SQLException {
        String sql = "INSERT INTO merchant_onboarding_signatories "
                + "(id,onboarding_id,full_name,designation,email,mobile_number,pan_number_encrypted,"
                + "pan_verification_status,kyc_status,verified_at) VALUES (?,?,?,?,?,?,?,?,?,?)";
        String[] panStatuses = {"UNAVAILABLE", "PENDING", "NAME_MISMATCH", "FAILED", null, "VERIFIED", "VERIFIED", "UNAVAILABLE"};
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            for (int i = 1; i <= panStatuses.length; i++) {
                ps.setLong(1, i);
                ps.setLong(2, i);
                ps.setString(3, "Merchant Name");
                ps.setString(4, "Director");
                ps.setString(5, "merchant@example.test");
                ps.setString(6, "919876543210");
                ps.setBytes(7, new byte[]{1, 2, 3});
                ps.setString(8, panStatuses[i - 1]);
                ps.setString(9, i == 8 ? "PENDING" : "VERIFIED");
                ps.setTimestamp(10, Timestamp.from(STALE_TIME));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void insertDocuments(Connection connection) throws SQLException {
        String[] types = {"SIGNATORY_AADHAAR_FRONT", "SIGNATORY_AADHAAR_BACK", "SIGNATORY_PAN", "SIGNATORY_ADDRESS_PROOF"};
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO merchant_onboarding_documents (onboarding_id,signatory_id,document_type,upload_status) VALUES (?,?,?,?)")) {
            for (int id = 1; id <= 6; id++) {
                for (String type : types) {
                    ps.setLong(1, id);
                    ps.setLong(2, id);
                    ps.setString(3, type);
                    ps.setString(4, "UPLOADED");
                    ps.addBatch();
                }
            }
            for (int i = 0; i < 3; i++) { // signatory 7 lacks ADDRESS_PROOF
                ps.setLong(1, 7);
                ps.setLong(2, 7);
                ps.setString(3, types[i]);
                ps.setString(4, "UPLOADED");
                ps.addBatch();
            }
            for (String type : types) { // signatory 8 has documents but an unsuccessful PAN state
                ps.setLong(1, 8);
                ps.setLong(2, 8);
                ps.setString(3, type);
                ps.setString(4, "UPLOADED");
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }
}
