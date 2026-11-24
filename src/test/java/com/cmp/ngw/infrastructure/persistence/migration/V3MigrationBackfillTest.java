
package com.cmp.ngw.infrastructure.persistence.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class V3MigrationBackfillTest {

    private static final String TEMPLATE_ID =
            "11111111-1111-1111-1111-111111111101";

    @Test
    void backfillsProcessingStartedAtForLegacyProcessingRecords()
            throws Exception {

        String databaseName =
                "ngw_migration_" + UUID.randomUUID().toString().replace("-", "");

        String jdbcUrl =
                "jdbc:h2:mem:" + databaseName + ";DB_CLOSE_DELAY=-1";

        // Phase 1: Apply the original schema and template seed data.
        Flyway.configure()
                .dataSource(jdbcUrl, "sa", "")
                .locations("classpath:db/migration")
                .target("2")
                .load()
                .migrate();

        UUID notificationId = UUID.randomUUID();

        Timestamp originalRequestTimestamp =
                Timestamp.valueOf("2026-11-18 10:15:30");

        // Phase 2: Insert a legacy PROCESSING notification.
        try (Connection connection =
                     DriverManager.getConnection(jdbcUrl, "sa", "");
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO notifications (
                         notification_id,
                         notification_type,
                         template_id,
                         reference_id,
                         client_id,
                         idempotency_key,
                         template_data,
                         status,
                         attempt_count,
                         request_timestamp
                     )
                     VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                     """)) {

            statement.setObject(1, notificationId);
            statement.setString(2, "PARTNER_ONBOARDING");
            statement.setObject(3, UUID.fromString(TEMPLATE_ID));
            statement.setString(4, "PARTNER001");
            statement.setString(5, "migration-test-client");
            statement.setString(6, "migration-test-key");
            statement.setString(7, "{}");
            statement.setString(8, "PROCESSING");
            statement.setInt(9, 0);
            statement.setTimestamp(10, originalRequestTimestamp);

            assertEquals(1, statement.executeUpdate());
        }

        // Phase 3: Apply V3 to the existing database.
        Flyway.configure()
                .dataSource(jdbcUrl, "sa", "")
                .locations("classpath:db/migration")
                .target("3")
                .load()
                .migrate();

        // Phase 4: Verify the V3 backfill.
        try (Connection connection =
                     DriverManager.getConnection(jdbcUrl, "sa", "");
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT status,
                            attempt_count,
                            reference_id,
                            request_timestamp,
                            processing_started_at,
                            processing_token
                     FROM notifications
                     WHERE notification_id = ?
                     """)) {

            statement.setObject(1, notificationId);

            try (ResultSet resultSet = statement.executeQuery()) {

                assertEquals(true, resultSet.next());

                assertEquals(
                        "PROCESSING",
                        resultSet.getString("status")
                );

                assertEquals(
                        0,
                        resultSet.getInt("attempt_count")
                );

                assertEquals(
                        "PARTNER001",
                        resultSet.getString("reference_id")
                );

                assertEquals(
                        originalRequestTimestamp,
                        resultSet.getTimestamp("request_timestamp")
                );

                Timestamp processingStartedAt =
                        resultSet.getTimestamp("processing_started_at");

                assertNotNull(processingStartedAt);

                assertEquals(
                        originalRequestTimestamp,
                        processingStartedAt
                );

                assertNull(
                        resultSet.getObject("processing_token")
                );

                assertEquals(false, resultSet.next());
            }
        }
    }
}
