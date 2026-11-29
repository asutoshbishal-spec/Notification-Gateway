package com.cmp.ngw.api;

import com.cmp.ngw.infrastructure.persistence.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static com.cmp.ngw.api.NotificationRequestBodies.MAX_REQUEST_SIZE_BYTES;
import static com.cmp.ngw.api.NotificationRequestBodies.exactSizeJson;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Embedded-Tomcat coverage for requests whose body length is not declared in
 * Content-Length. The client writes a real chunked request over a socket so the
 * test does not depend on MockMvc request simulation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestSizeLimitFilterIntegrationTest {

    private static final String ENDPOINT = "/api/v1/notifications/email";
    private static final int CHUNK_SIZE = 16 * 1024;

    @LocalServerPort
    private int port;

    @Autowired
    private NotificationRepository notificationRepository;

    @Test
    void oversizedChunkedRequestReturns413BeforeControllerProcessing() throws Exception {
        String requestId = UUID.randomUUID().toString();
        byte[] body = exactSizeJson(MAX_REQUEST_SIZE_BYTES + 1);
        long countBefore = notificationRepository.count();

        RawHttpResponse response = sendChunkedJson(requestId, body);

        assertEquals(413, response.status(), "Chunked oversized request must be rejected with HTTP 413");
        assertEquals(requestId, response.headers().get("X-Request-Id"),
                "The supplied correlation ID must be preserved on the 413 response");
        assertTrue(response.body().contains("\"status\":413"),
                "413 response must use the safe JSON error body");
        assertTrue(response.body().contains("\"path\":\"" + ENDPOINT + "\""),
                "413 response must identify the rejected request path");
        assertEquals(countBefore, notificationRepository.count(),
                "No notification record may be created for a request rejected before controller processing");
    }

    private RawHttpResponse sendChunkedJson(String requestId, byte[] body) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5_000);
            socket.setSoTimeout(10_000);

            OutputStream output = socket.getOutputStream();
            String headers = "POST " + ENDPOINT + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + port + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Transfer-Encoding: chunked\r\n"
                    + "X-Request-Id: " + requestId + "\r\n"
                    + "Connection: close\r\n"
                    + "\r\n";
            output.write(headers.getBytes(StandardCharsets.US_ASCII));

            try {
                writeChunkedBody(output, body);
                output.flush();
            } catch (SocketException ignored) {
                // The filter may reject as soon as the body crosses the limit and
                // Tomcat may close the connection before the final chunk is sent.
                // The response assertions below determine whether rejection worked.
            }

            return RawHttpResponse.parse(socket.getInputStream().readAllBytes());
        }
    }

    private void writeChunkedBody(OutputStream output, byte[] body) throws IOException {
        int offset = 0;
        while (offset < body.length) {
            int length = Math.min(CHUNK_SIZE, body.length - offset);
            output.write(Integer.toHexString(length).getBytes(StandardCharsets.US_ASCII));
            output.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            output.write(body, offset, length);
            output.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            offset += length;
        }
        output.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    private record RawHttpResponse(int status, Map<String, String> headers, String body) {

        private static RawHttpResponse parse(byte[] rawResponse) {
            int headerEnd = indexOfHeaderEnd(rawResponse);
            assertTrue(headerEnd >= 0, "HTTP response must contain a header terminator");

            String head = new String(rawResponse, 0, headerEnd, StandardCharsets.UTF_8);
            String[] lines = head.split("\r\n");
            String[] statusParts = lines[0].split(" ");
            assertTrue(statusParts.length >= 2, "HTTP response must contain a status code");

            Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 1; i < lines.length; i++) {
                int colon = lines[i].indexOf(':');
                if (colon > 0) {
                    headers.put(lines[i].substring(0, colon).trim(),
                            lines[i].substring(colon + 1).trim());
                }
            }

            String body = new String(rawResponse, headerEnd + 4, rawResponse.length - headerEnd - 4,
                    StandardCharsets.UTF_8);
            return new RawHttpResponse(Integer.parseInt(statusParts[1]), headers, body);
        }

        private static int indexOfHeaderEnd(byte[] rawResponse) {
            for (int i = 0; i <= rawResponse.length - 4; i++) {
                if (rawResponse[i] == '\r' && rawResponse[i + 1] == '\n'
                        && rawResponse[i + 2] == '\r' && rawResponse[i + 3] == '\n') {
                    return i;
                }
            }
            return -1;
        }
    }
}
