package com.cmp.ngw.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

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

        MvcResult second = mockMvc.perform(post("/api/v1/notifications/email")
                        .header("Idempotency-Key", "dup-key-1")
                        .header("X-Client-Id", "test-client")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.notificationId").value(firstId))
                .andReturn();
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
                .andExpect(status().isUnprocessableEntity())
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
}
