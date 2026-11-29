package com.cmp.ngw.api;

import com.cmp.ngw.domain.enums.NotificationStatus;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end API tests against the local H2 + Flyway schema.
 * No real SMTP server is required - the delivery worker is disabled in
 * the local profile and notifications remain PENDING.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NotificationApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository notificationRepository;

    private static final String VALID_BODY = """
            {
              "notificationType": "PARTNER_ONBOARDING",
              "recipients": {
                "to": ["admin@example.com", "partner@example.com"],
                "cc": ["support@example.com"],
                "bcc": []
              },
              "templateData": {
                "partnerName": "ABC Telecom",
                "contactName": "John",
                "partnerId": "PARTNER001"
              },
              "referenceId": "PARTNER001"
            }
            """;

    @Test
    void acceptsValidNotificationAndPersistsPending() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("PARTNER_ONBOARDING"))
                .andExpect(jsonPath("$.referenceId").value("PARTNER001"))
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attemptCount").value(0))
                .andExpect(jsonPath("$.recipients.length()").value(3));
    }

    @Test
    void duplicateIdempotencyKeyReturnsSameNotification() throws Exception {
        MvcResult first = mockMvc.perform(post("/api/v1/notifications/email")
                        .header("Idempotency-Key", "dup-key-1")
                        .header("X-Client-Id", "test-client")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andReturn();
        String firstId = JsonPath.read(first.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(post("/api/v1/notifications/email")
                        .header("Idempotency-Key", "dup-key-1")
                        .header("X-Client-Id", "test-client")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.notificationId").value(firstId));
    }

    @Test
    void rejectsInvalidEmailAddress() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": { "to": ["not-an-email"] },
                  "templateData": {"userName": "Jane", "userId": "U1"}
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    void rejectsWhenNoRecipients() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": { "to": [], "cc": [], "bcc": [] },
                  "templateData": {"userName": "Jane", "userId": "U1"}
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsUnsupportedNotificationType() throws Exception {
        String body = """
                {
                  "notificationType": "SMS_ALERT",
                  "recipients": { "to": ["a@b.com"] },
                  "templateData": {}
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void returns422WhenMandatoryVariablesMissing() throws Exception {
        String body = """
                {
                  "notificationType": "PARTNER_ONBOARDING",
                  "recipients": { "to": ["admin@example.com"] },
                  "templateData": {"partnerName": "ABC Telecom"},
                  "referenceId": "PARTNER009"
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.details[0]").value("contactName"));
    }

    @Test
    void returns404ForUnknownNotificationId() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/{id}",
                        "00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returns400ForInvalidNotificationUuid() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/{id}", "not-a-valid-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Invalid notification ID. A valid UUID is required."))
                .andExpect(jsonPath("$.path").value("/api/v1/notifications/not-a-valid-uuid"))
                .andExpect(jsonPath("$.details.length()").value(0));
    }

    @Test
    void listsNotificationsByReferenceId() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/api/v1/notifications")
                        .param("referenceId", "PARTNER001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].referenceId").value("PARTNER001"));
    }

    @Test
    void healthEndpointResponds() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    void acceptsUserCreatedNotification() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": {
                    "to": ["admin@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "userName": "Jane Doe",
                    "userId": "U12345"
                  },
                  "referenceId": "USER001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("USER_CREATED"))
                .andExpect(jsonPath("$.referenceId").value("USER001"))
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("USER_CREATED"));
    }

    @Test
    void acceptsSimActivationNotification() throws Exception {
        String body = """
                {
                  "notificationType": "SIM_ACTIVATION",
                  "recipients": {
                    "to": ["customer@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "customerName": "John Smith",
                    "msisdn": "+1234567890",
                    "activationDate": "2026-11-28"
                  },
                  "referenceId": "SIM001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("SIM_ACTIVATION"))
                .andExpect(jsonPath("$.referenceId").value("SIM001"))
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("SIM_ACTIVATION"));
    }

    @Test
    void acceptsOrderCompletedNotification() throws Exception {
        String body = """
                {
                  "notificationType": "ORDER_COMPLETED",
                  "recipients": {
                    "to": ["customer@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "customerName": "Alice Johnson",
                    "orderId": "ORD-12345",
                    "orderTotal": "99.99"
                  },
                  "referenceId": "ORDER001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("ORDER_COMPLETED"))
                .andExpect(jsonPath("$.referenceId").value("ORDER001"))
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("ORDER_COMPLETED"));
    }

    @Test
    void acceptsPasswordResetNotification() throws Exception {
        String body = """
                {
                  "notificationType": "PASSWORD_RESET",
                  "recipients": {
                    "to": ["user@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "userName": "Bob Wilson",
                    "resetToken": "abc123xyz",
                    "expiryTime": "2026-11-29T12:00:00Z"
                  },
                  "referenceId": "RESET001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("PASSWORD_RESET"))
                .andExpect(jsonPath("$.referenceId").value("RESET001"))
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.notificationType").value("PASSWORD_RESET"));
    }

    @Test
    void bccAddressesMaskedInStatusResponse() throws Exception {
        String body = """
                {
                  "notificationType": "PARTNER_ONBOARDING",
                  "recipients": {
                    "to": ["admin@example.com"],
                    "cc": ["support@example.com"],
                    "bcc": ["hidden@example.com", "secret@example.com"]
                  },
                  "templateData": {
                    "partnerName": "ABC Telecom",
                    "contactName": "John",
                    "partnerId": "PARTNER002"
                  },
                  "referenceId": "PARTNER002"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.notificationId").exists())
                .andReturn();

        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipients.length()").value(4))
                .andExpect(jsonPath("$.recipients[?(@.type == 'TO')].emailAddress").value("admin@example.com"))
                .andExpect(jsonPath("$.recipients[?(@.type == 'CC')].emailAddress").value("support@example.com"))
                .andExpect(jsonPath("$.recipients[?(@.type == 'BCC')].emailAddress").value(containsInAnyOrder("***", "***")));
    }

    @Test
    void rejectsCcOnlyRequest() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": {
                    "to": [],
                    "cc": ["admin@example.com"],
                    "bcc": []
                  },
                  "templateData": {"userName": "Jane", "userId": "U1"}
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("At least one TO recipient is required"));
    }

    @Test
    void rejectsBccOnlyRequest() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": {
                    "to": [],
                    "cc": [],
                    "bcc": ["admin@example.com"]
                  },
                  "templateData": {"userName": "Jane", "userId": "U1"}
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("At least one TO recipient is required"));
    }

    @Test
    void returns400ForMalformedJson() throws Exception {
        String malformedJson = "{ invalid json }";
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(malformedJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Malformed JSON request body"));
    }

    @Test
    @Transactional
    void pendingFailureReturnsGenericMessage() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.PENDING);
        entity.setAttemptCount(1);
        entity.setFailureReason("SMTP error: 550 5.7.1 Unable to relay");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("A delivery attempt failed. Another attempt is scheduled."))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @Transactional
    void processingFailureReturnsGenericMessage() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": {
                    "to": ["admin@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "userName": "Jane",
                    "userId": "U1"
                  },
                  "referenceId": "PROC001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.PROCESSING);
        entity.setAttemptCount(2);
        entity.setFailureReason("Connection timeout: smtp.example.com:587");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("A previous delivery attempt failed. Another attempt is in progress."))
                .andExpect(jsonPath("$.status").value("PROCESSING"));
    }

    @Test
    @Transactional
    void failedStatusReturnsGenericMessage() throws Exception {
        String body = """
                {
                  "notificationType": "ORDER_COMPLETED",
                  "recipients": {
                    "to": ["customer@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "customerName": "Alice",
                    "orderId": "ORD-123",
                    "orderTotal": "99.99"
                  },
                  "referenceId": "FAIL001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.FAILED);
        entity.setAttemptCount(3);
        entity.setFailureReason("javax.mail.AuthenticationFailedException: Invalid credentials");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("Notification delivery failed. Please contact support and provide the notification ID."))
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    @Transactional
    void sentStatusReturnsNullFailureReason() throws Exception {
        String body = """
                {
                  "notificationType": "SIM_ACTIVATION",
                  "recipients": {
                    "to": ["customer@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "customerName": "John",
                    "msisdn": "+1234567890",
                    "activationDate": "2026-11-28"
                  },
                  "referenceId": "SENT001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.SENT);
        entity.setAttemptCount(1);
        entity.setSentTimestamp(java.time.Instant.now());
        entity.setFailureReason("Unexpected internal failure detail");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value(nullValue()))
                .andExpect(jsonPath("$.status").value("SENT"));
    }

    @Test
    @Transactional
    void notificationWithoutFailureReasonReturnsNull() throws Exception {
        String body = """
                {
                  "notificationType": "PASSWORD_RESET",
                  "recipients": {
                    "to": ["user@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "userName": "Bob",
                    "resetToken": "abc123",
                    "expiryTime": "2026-11-29T12:00:00Z"
                  },
                  "referenceId": "NULL001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.PENDING);
        entity.setAttemptCount(0);
        entity.setFailureReason(null);
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value(nullValue()))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    @Transactional
    void internalSmtpDetailsNotExposed() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.FAILED);
        entity.setAttemptCount(3);
        entity.setFailureReason("SMTP server response: 550 5.7.1 <user@domain.com>: Recipient address rejected: Access denied. Database error: Connection refused. Password: secret123");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("Notification delivery failed. Please contact support and provide the notification ID."));
    }

    @Test
    @Transactional
    void exceptionStackTraceNotExposed() throws Exception {
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": {
                    "to": ["admin@example.com"],
                    "cc": [],
                    "bcc": []
                  },
                  "templateData": {
                    "userName": "Jane",
                    "userId": "U1"
                  },
                  "referenceId": "EXCP001"
                }
                """;
        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andReturn();
        String notificationId = JsonPath.read(result.getResponse().getContentAsString(), "$.notificationId");

        NotificationEntity entity = notificationRepository.findByNotificationId(UUID.fromString(notificationId)).orElseThrow();
        entity.setStatus(NotificationStatus.FAILED);
        entity.setAttemptCount(1);
        entity.setFailureReason("java.sql.SQLException: Access denied for user 'admin'@'localhost' at com.cmp.ngw.email.SmtpSender.send(SmtpSender.java:45)");
        notificationRepository.save(entity);

        mockMvc.perform(get("/api/v1/notifications/{id}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failureReason").value("Notification delivery failed. Please contact support and provide the notification ID."));
    }
}
