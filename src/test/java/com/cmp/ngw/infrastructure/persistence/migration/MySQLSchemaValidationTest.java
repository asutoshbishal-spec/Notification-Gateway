package com.cmp.ngw.infrastructure.persistence.migration;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationAttemptEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import com.cmp.ngw.infrastructure.persistence.repository.EmailTemplateRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationAttemptRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRecipientRepository;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("ci-mysql")
class MySQLSchemaValidationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Flyway flyway;

    @Autowired
    private EmailTemplateRepository emailTemplateRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private NotificationRecipientRepository notificationRecipientRepository;

    @Autowired
    private NotificationAttemptRepository notificationAttemptRepository;

    private static final Set<String> EXPECTED_BUSINESS_TABLES = Set.of(
            "EMAIL_TEMPLATES",
            "NOTIFICATIONS",
            "NOTIFICATION_RECIPIENTS",
            "NOTIFICATION_ATTEMPTS"
    );

    private static final Set<String> EXPECTED_EMAIL_TEMPLATES_COLUMNS = Set.of(
            "TEMPLATE_ID", "TEMPLATE_CODE", "TEMPLATE_NAME", "TEMPLATE_VERSION",
            "SUBJECT_TEMPLATE", "BODY_HTML", "REQUIRED_VARIABLES", "ACTIVE_STATUS",
            "CREATED_AT", "UPDATED_AT"
    );

    private static final Set<String> EXPECTED_NOTIFICATIONS_COLUMNS = Set.of(
            "NOTIFICATION_ID", "NOTIFICATION_TYPE", "TEMPLATE_ID", "REFERENCE_ID",
            "CLIENT_ID", "IDEMPOTENCY_KEY", "TEMPLATE_DATA", "STATUS",
            "ATTEMPT_COUNT", "REQUEST_TIMESTAMP", "SENT_TIMESTAMP", "NEXT_ATTEMPT_AT",
            "FAILURE_REASON", "PROCESSING_STARTED_AT", "PROCESSING_TOKEN"
    );

    private static final Set<String> EXPECTED_RECIPIENTS_COLUMNS = Set.of(
            "RECIPIENT_ID", "NOTIFICATION_ID", "RECIPIENT_TYPE", "EMAIL_ADDRESS"
    );

    private static final Set<String> EXPECTED_ATTEMPTS_COLUMNS = Set.of(
            "ATTEMPT_ID", "NOTIFICATION_ID", "ATTEMPT_NUMBER", "ATTEMPT_STATUS",
            "ERROR_CODE", "ERROR_MESSAGE", "ATTEMPTED_AT"
    );

    @Test
    void flywayReachesVersion4Successfully() {
        MigrationInfo current = flyway.info().current();
        assertNotNull(current, "Flyway should have applied migrations");
        assertEquals("4", current.getVersion().toString(), "Flyway should be at version 4");
    }

    @Test
    void allFourUppercaseBusinessTablesExist() throws SQLException {
        Set<String> actualTables = getBusinessTables();
        assertEquals(EXPECTED_BUSINESS_TABLES, actualTables,
                "All four uppercase business tables should exist");
    }

    @Test
    void allBusinessTableColumnsHaveExpectedUppercaseNames() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();

            // Verify EMAIL_TEMPLATES columns
            Set<String> emailTemplateColumns = getTableColumns(metaData, "EMAIL_TEMPLATES");
            assertEquals(EXPECTED_EMAIL_TEMPLATES_COLUMNS, emailTemplateColumns,
                    "EMAIL_TEMPLATES should have all expected uppercase columns");

            // Verify NOTIFICATIONS columns
            Set<String> notificationsColumns = getTableColumns(metaData, "NOTIFICATIONS");
            assertEquals(EXPECTED_NOTIFICATIONS_COLUMNS, notificationsColumns,
                    "NOTIFICATIONS should have all expected uppercase columns");

            // Verify NOTIFICATION_RECIPIENTS columns
            Set<String> recipientsColumns = getTableColumns(metaData, "NOTIFICATION_RECIPIENTS");
            assertEquals(EXPECTED_RECIPIENTS_COLUMNS, recipientsColumns,
                    "NOTIFICATION_RECIPIENTS should have all expected uppercase columns");

            // Verify NOTIFICATION_ATTEMPTS columns
            Set<String> attemptsColumns = getTableColumns(metaData, "NOTIFICATION_ATTEMPTS");
            assertEquals(EXPECTED_ATTEMPTS_COLUMNS, attemptsColumns,
                    "NOTIFICATION_ATTEMPTS should have all expected uppercase columns");
        }
    }

    @Test
    void allForeignKeyRelationshipsExistWithCorrectReferences() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();

            // Verify fk_notifications_template: NOTIFICATIONS.TEMPLATE_ID -> EMAIL_TEMPLATES.TEMPLATE_ID
            assertForeignKeyExists(metaData, "NOTIFICATIONS", "fk_notifications_template",
                    "EMAIL_TEMPLATES", "TEMPLATE_ID");

            // Verify fk_recipients_notification: NOTIFICATION_RECIPIENTS.NOTIFICATION_ID -> NOTIFICATIONS.NOTIFICATION_ID
            assertForeignKeyExists(metaData, "NOTIFICATION_RECIPIENTS", "fk_recipients_notification",
                    "NOTIFICATIONS", "NOTIFICATION_ID");

            // Verify fk_attempts_notification: NOTIFICATION_ATTEMPTS.NOTIFICATION_ID -> NOTIFICATIONS.NOTIFICATION_ID
            assertForeignKeyExists(metaData, "NOTIFICATION_ATTEMPTS", "fk_attempts_notification",
                    "NOTIFICATIONS", "NOTIFICATION_ID");
        }
    }

    @Test
    void hibernateSchemaValidationSucceeds() {
        // This test passing means the application context loaded successfully,
        // which implies Hibernate schema validation passed (ddl-auto: validate)
        assertNotNull(dataSource, "DataSource should be initialized");
        assertNotNull(flyway, "Flyway should be initialized");
    }

    @Test
    @Transactional
    void basicCrudOperationsWorkAgainstMySQL() {
        // Test EmailTemplate CRUD
        EmailTemplateEntity template = new EmailTemplateEntity();
        template.setTemplateCode("TEST_TEMPLATE");
        template.setTemplateName("Test Template");
        template.setTemplateVersion(1);
        template.setSubjectTemplate("Test Subject");
        template.setBodyHtml("<html><body>Test</body></html>");
        template.setActiveStatus(true);

        EmailTemplateEntity savedTemplate = emailTemplateRepository.save(template);
        assertNotNull(savedTemplate.getTemplateId());
        assertEquals("TEST_TEMPLATE", savedTemplate.getTemplateCode());

        EmailTemplateEntity foundTemplate = emailTemplateRepository.findById(savedTemplate.getTemplateId()).orElse(null);
        assertNotNull(foundTemplate);
        assertEquals("TEST_TEMPLATE", foundTemplate.getTemplateCode());

        // Test Notification CRUD
        NotificationEntity notification = new NotificationEntity();
        notification.setNotificationType(NotificationType.PARTNER_ONBOARDING);
        notification.setTemplate(savedTemplate);
        notification.setClientId("test-client");
        notification.setIdempotencyKey(UUID.randomUUID().toString());
        notification.setStatus(NotificationStatus.PENDING);

        NotificationEntity savedNotification = notificationRepository.save(notification);
        assertNotNull(savedNotification.getNotificationId());
        assertEquals(NotificationStatus.PENDING, savedNotification.getStatus());

        // Test NotificationRecipient CRUD
        NotificationRecipientEntity recipient = new NotificationRecipientEntity();
        recipient.setNotification(savedNotification);
        recipient.setRecipientType(RecipientType.TO);
        recipient.setEmailAddress("test@example.com");

        NotificationRecipientEntity savedRecipient = notificationRecipientRepository.save(recipient);
        assertNotNull(savedRecipient.getRecipientId());
        assertEquals("test@example.com", savedRecipient.getEmailAddress());

        // Test NotificationAttempt CRUD
        NotificationAttemptEntity attempt = new NotificationAttemptEntity();
        attempt.setNotification(savedNotification);
        attempt.setAttemptNumber(1);
        attempt.setAttemptStatus(com.cmp.ngw.domain.enums.AttemptStatus.PERMANENT_FAILURE);
        attempt.setErrorCode("TEST_ERROR");
        attempt.setErrorMessage("Test error message");

        NotificationAttemptEntity savedAttempt = notificationAttemptRepository.save(attempt);
        assertNotNull(savedAttempt.getAttemptId());
        assertEquals(1, savedAttempt.getAttemptNumber());

        // Verify relationships
        List<NotificationRecipientEntity> recipients = notificationRecipientRepository.findAll();
        assertFalse(recipients.isEmpty());

        List<NotificationAttemptEntity> attempts = notificationAttemptRepository.findAll();
        assertFalse(attempts.isEmpty());
    }

    private Set<String> getBusinessTables() throws SQLException {
        Set<String> tables = new HashSet<>();
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();
            try (ResultSet rs = metaData.getTables(null, null, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String tableName = rs.getString("TABLE_NAME");
                    if (EXPECTED_BUSINESS_TABLES.contains(tableName)) {
                        tables.add(tableName);
                    }
                }
            }
        }
        return tables;
    }

    private Set<String> getTableColumns(DatabaseMetaData metaData, String tableName) throws SQLException {
        Set<String> columns = new HashSet<>();
        try (ResultSet rs = metaData.getColumns(null, null, tableName, null)) {
            while (rs.next()) {
                columns.add(rs.getString("COLUMN_NAME"));
            }
        }
        return columns;
    }

    private void assertForeignKeyExists(DatabaseMetaData metaData, String tableName,
                                         String expectedFkName, String expectedRefTable,
                                         String expectedRefColumn) throws SQLException {
        boolean found = false;
        try (ResultSet rs = metaData.getImportedKeys(null, null, tableName)) {
            while (rs.next()) {
                String fkName = rs.getString("FK_NAME");
                String refTable = rs.getString("PKTABLE_NAME");
                String refColumn = rs.getString("PKCOLUMN_NAME");

                if (expectedFkName.equals(fkName)) {
                    found = true;
                    assertEquals(expectedRefTable, refTable,
                            "Foreign key " + expectedFkName + " should reference " + expectedRefTable);
                    assertEquals(expectedRefColumn, refColumn,
                            "Foreign key " + expectedFkName + " should reference column " + expectedRefColumn);
                }
            }
        }
        assertTrue(found, "Foreign key " + expectedFkName + " should exist on table " + tableName);
    }
}
