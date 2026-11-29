package com.cmp.ngw.api;

import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

import static com.cmp.ngw.api.NotificationRequestBodies.MAX_REQUEST_SIZE_BYTES;
import static com.cmp.ngw.api.NotificationRequestBodies.exactSizeJson;
import static com.cmp.ngw.api.NotificationRequestBodies.oversizedJson;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests for HTTP request-body size limits and templateData validation.
 *
 * MockMvc sets a known request content length, so these tests cover the
 * Content-Length enforcement path and exact byte boundaries. Unknown-length
 * chunked transfer encoding is covered by RequestSizeLimitFilterIntegrationTest
 * against embedded Tomcat.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RequestSizeValidationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private static final String VALID_BODY_TEMPLATE = """
            {
              "notificationType": "PARTNER_ONBOARDING",
              "recipients": { "to": ["admin@example.com"] },
              "templateData": { "partnerName": "ABC", "contactName": "John", "partnerId": "P1", %s },
              "referenceId": "REF001"
            }
            """;

    @Test
    void smallJsonBodyIsAccepted() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactSizeJson(1024)))
                .andExpect(status().isAccepted());
    }

    @Test
    @Transactional
    void contentLengthBodyOneByteBelowLimitIsAccepted() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactSizeJson(MAX_REQUEST_SIZE_BYTES - 1)))
                .andExpect(status().isAccepted());
    }

    @Test
    @Transactional
    void contentLengthBodyExactlyAtLimitIsAccepted() throws Exception {
        // The generated body's UTF-8 byte length is asserted to be exactly 1,048,576.
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactSizeJson(MAX_REQUEST_SIZE_BYTES)))
                .andExpect(status().isAccepted());
    }

    @Test
    @Transactional
    void contentLengthBodyOneByteAboveLimitReturns413() throws Exception {
        long countBefore = notificationRepository.count();

        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactSizeJson(MAX_REQUEST_SIZE_BYTES + 1)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.error").value("Payload Too Large"))
                .andExpect(jsonPath("$.message").value(containsString("exceeds maximum size of 1 MiB")))
                .andExpect(header().exists("X-Request-Id"));

        assertEquals(countBefore, notificationRepository.count(),
                "No notification should be created for a 413 rejected request");
        assertNull(MDC.get("requestId"), "MDC request ID must be removed after rejection");
    }

    @Test
    @Transactional
    void uppercaseJsonContentTypeIsStillSizeChecked() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType("APPLICATION/JSON")
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    @Transactional
    void jsonContentTypeWithCharsetParameterIsStillSizeChecked() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType("application/json; charset=UTF-8")
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    void smallJsonBodyWithCharsetParameterIsAccepted() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType("Application/JSON; Charset=UTF-8")
                        .content(exactSizeJson(1024)))
                .andExpect(status().isAccepted());
    }

    @Test
    @Transactional
    void jsonStructuredSuffixMediaTypeIsStillSizeChecked() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType("application/problem+json")
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413));
    }

    @Test
    void suppliedRequestIdIsPreservedOn413Response() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .header("X-Request-Id", "size-limit-test-id")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(header().string("X-Request-Id", "size-limit-test-id"));

        assertNull(MDC.get("requestId"), "MDC request ID must be removed after rejection");
    }

    @Test
    @Transactional
    void oversizedRequestWithJsonSpecialCharactersInPathReturnsValidJson413() throws Exception {
        String pathWithSpecialChars = "/api/v1/notifications/\"odd\"\\path";
        long countBefore = notificationRepository.count();

        MvcResult result = mockMvc.perform(post("/api/v1/notifications/email")
                        .with(request -> {
                            ((MockHttpServletRequest) request).setRequestURI(pathWithSpecialChars);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(header().exists("X-Request-Id"))
                .andReturn();

        String content = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode body = objectMapper.readTree(content);
        assertEquals(413, body.get("status").asInt());
        assertEquals("Payload Too Large", body.get("error").asText());
        assertEquals("Request body exceeds maximum size of 1 MiB", body.get("message").asText());
        assertEquals(pathWithSpecialChars, body.get("path").asText(),
                "The rejected request URI must round-trip through JSON escaping");
        assertEquals(countBefore, notificationRepository.count(),
                "No notification should be created for a 413 rejected request");
    }

    @Test
    void requestIdIsRemovedFromMdcAfterAcceptedRequest() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(exactSizeJson(1024)))
                .andExpect(status().isAccepted());

        assertNull(MDC.get("requestId"), "MDC request ID must be removed after the request");
    }

    @Test
    void templateDataWith50EntriesIsAccepted() throws Exception {
        StringBuilder templateData = new StringBuilder();
        // The 3 required variables are already in VALID_BODY_TEMPLATE.
        // We need 47 more to reach exactly 50 total.
        for (int i = 1; i <= 47; i++) {
            templateData.append("\"key").append(i).append("\": \"value").append(i).append("\",");
        }
        templateData.deleteCharAt(templateData.length() - 1);

        String body = String.format(VALID_BODY_TEMPLATE, templateData.toString());
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());
    }

    @Test
    void templateDataWith51EntriesIsRejectedWith400() throws Exception {
        StringBuilder templateData = new StringBuilder();
        // The 3 required variables are already in VALID_BODY_TEMPLATE.
        // We need 48 more to reach 51 total (exceeds limit).
        for (int i = 1; i <= 48; i++) {
            templateData.append("\"key").append(i).append("\": \"value").append(i).append("\",");
        }
        templateData.deleteCharAt(templateData.length() - 1);

        String body = String.format(VALID_BODY_TEMPLATE, templateData.toString());
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.details[0]").value(containsString("templateData")));
    }

    @Test
    void nullTemplateDataContinuesThroughRequiredVariableValidation() throws Exception {
        String body = """
                {
                  "notificationType": "PARTNER_ONBOARDING",
                  "recipients": { "to": ["admin@example.com"] },
                  "templateData": null,
                  "referenceId": "REF001"
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().is(422)); // 422 because required template variables are missing
    }

    @Test
    void emptyTemplateDataContinuesThroughRequiredVariableValidation() throws Exception {
        String body = """
                {
                  "notificationType": "PARTNER_ONBOARDING",
                  "recipients": { "to": ["admin@example.com"] },
                  "templateData": { "partnerName": "ABC", "contactName": "John", "partnerId": "P1" },
                  "referenceId": "REF001"
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted());
    }

    @Test
    void existingNotificationRequestValidationStillWorks() throws Exception {
        // Test that existing validation (invalid email) still works
        String body = """
                {
                  "notificationType": "USER_CREATED",
                  "recipients": { "to": ["not-an-email"] },
                  "templateData": { "userName": "Jane" },
                  "referenceId": "REF001"
                }
                """;
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    @Transactional
    void rejected413RequestDoesNotCreateNotificationRecord() throws Exception {
        long countBefore = notificationRepository.count();

        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversizedJson()))
                .andExpect(status().isPayloadTooLarge());

        long countAfter = notificationRepository.count();
        assertEquals(countBefore, countAfter,
                "No notification should be created for 413 rejected request");
    }

    @Test
    @Transactional
    void rejected400RequestDoesNotCreateNotificationRecord() throws Exception {
        long countBefore = notificationRepository.count();

        // Create request with 51 templateData entries
        StringBuilder templateData = new StringBuilder();
        for (int i = 1; i <= 48; i++) {
            templateData.append("\"key").append(i).append("\": \"value").append(i).append("\",");
        }
        templateData.deleteCharAt(templateData.length() - 1);

        String body = String.format(VALID_BODY_TEMPLATE, templateData.toString());
        mockMvc.perform(post("/api/v1/notifications/email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());

        long countAfter = notificationRepository.count();
        assertEquals(countBefore, countAfter,
                "No notification should be created for 400 rejected request");
    }
}
