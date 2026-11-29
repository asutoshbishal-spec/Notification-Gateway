package com.cmp.ngw.api;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class NotificationRequestBodies {

    static final int MAX_REQUEST_SIZE_BYTES = 1_048_576;

    private static final String JSON_PREFIX =
            "{\"notificationType\":\"PARTNER_ONBOARDING\",\"recipients\":{\"to\":[\"admin@example.com\"]},"
                    + "\"templateData\":{\"partnerName\":\"ABC\",\"contactName\":\"John\",\"partnerId\":\"P1\",\"padding\":\"";
    private static final String JSON_SUFFIX = "\"},\"referenceId\":\"BOUNDARY\"}";

    private NotificationRequestBodies() {
    }

    static byte[] exactSizeJson(int targetBytes) {
        int fixedBytes = JSON_PREFIX.getBytes(StandardCharsets.UTF_8).length
                + JSON_SUFFIX.getBytes(StandardCharsets.UTF_8).length;
        int paddingLength = targetBytes - fixedBytes;
        assertTrue(paddingLength >= 0, "Target size is too small for the JSON template");

        String body = JSON_PREFIX + "x".repeat(paddingLength) + JSON_SUFFIX;
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        assertEquals(targetBytes, bytes.length, "Generated JSON body must match the requested UTF-8 byte length");
        return bytes;
    }

    static byte[] oversizedJson() {
        return exactSizeJson(MAX_REQUEST_SIZE_BYTES + 1);
    }
}
