package com.cmp.ngw.infrastructure.configuration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Enforces a maximum JSON request-body size of 1 MiB (1,048,576 bytes).
 * Rejects oversized requests with HTTP 413 Payload Too Large.
 * Handles both Content-Length requests and chunked transfer encoding.
 *
 * This filter also handles correlation ID assignment to ensure 413 responses
 * include proper correlation tracking.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestSizeLimitFilter.class);
    private static final long MAX_REQUEST_SIZE_BYTES = 1_048_576; // 1 MiB
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final String MDC_KEY = "requestId";

    private final ObjectMapper objectMapper;

    public RequestSizeLimitFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        // Establish correlation ID first (consistent with CorrelationIdFilter behavior)
        String requestId = request.getHeader(REQUEST_ID_HEADER);
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        MDC.put(MDC_KEY, requestId);
        response.setHeader(REQUEST_ID_HEADER, requestId);

        try {
            log.info("Incoming HTTP request: {} {}", request.getMethod(), request.getRequestURI());

            // Skip size check for non-JSON requests (actuator, health, etc.)
            if (!isJsonContentType(request.getContentType())) {
                filterChain.doFilter(request, response);
                return;
            }

            // Check Content-Length header if present (most efficient path)
            long contentLength = request.getContentLengthLong();
            if (contentLength > MAX_REQUEST_SIZE_BYTES) {
                log.warn("Request rejected: Content-Length {} exceeds {} MiB limit",
                        contentLength, MAX_REQUEST_SIZE_BYTES / (1024 * 1024));
                send413Response(response, request.getRequestURI());
                return;
            }

            // Content-Length is absent for chunked requests and cannot be trusted
            // to describe the actual streamed body. Buffer the body here, before
            // controller processing, so an unknown-length overflow always returns 413.
            byte[] body;
            try {
                body = readBodyWithinLimit(request.getInputStream(), MAX_REQUEST_SIZE_BYTES);
            } catch (SizeLimitExceededException e) {
                log.warn("Request rejected: body exceeds {} MiB limit",
                        MAX_REQUEST_SIZE_BYTES / (1024 * 1024));
                send413Response(response, request.getRequestURI());
                return;
            }

            filterChain.doFilter(new CachedBodyRequestWrapper(request, body), response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /**
     * Matches JSON media types case-insensitively, ignoring parameters such as
     * {@code ; charset=UTF-8}, and accepts structured-syntax suffix types like
     * {@code application/problem+json} so they cannot bypass the size limit.
     */
    private static boolean isJsonContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        String mediaType = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return mediaType.equals("application/json") || mediaType.endsWith("+json");
    }

    private static byte[] readBodyWithinLimit(ServletInputStream inputStream, long maxSize)
            throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long totalBytesRead = 0;

        while (true) {
            // Never request more than the remaining allowance plus one byte; the
            // extra byte exists solely to detect overflow without buffering it.
            int chunkSize = (int) Math.min(buffer.length, maxSize - totalBytesRead + 1);
            int bytesRead = inputStream.read(buffer, 0, chunkSize);
            if (bytesRead == -1) {
                break;
            }
            totalBytesRead += bytesRead;
            if (totalBytesRead > maxSize) {
                // Stop reading immediately to avoid buffering oversized content. The
                // container remains responsible for closing the original request stream.
                throw new SizeLimitExceededException(
                        "Request body exceeds maximum size of " + maxSize + " bytes");
            }
            body.write(buffer, 0, bytesRead);
        }

        return body.toByteArray();
    }

    private void send413Response(HttpServletResponse response, String path) throws IOException {
        response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE); // 413
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());

        Map<String, Object> errorBody = new LinkedHashMap<>();
        errorBody.put("timestamp", "");
        errorBody.put("status", 413);
        errorBody.put("error", "Payload Too Large");
        errorBody.put("message", "Request body exceeds maximum size of 1 MiB");
        errorBody.put("path", path);

        response.getWriter().write(objectMapper.writeValueAsString(errorBody));
    }

    /**
     * Request wrapper that replays the body already buffered by the filter.
     * The original container-managed stream is intentionally not closed by this
     * filter; the servlet container owns its lifecycle.
     */
    private static class CachedBodyRequestWrapper extends HttpServletRequestWrapper {

        private final byte[] body;

        public CachedBodyRequestWrapper(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        @Override
        public ServletInputStream getInputStream() {
            return new CachedBodyServletInputStream(body);
        }

        @Override
        public BufferedReader getReader() throws IOException {
            Charset charset = getCharacterEncoding() == null
                    ? StandardCharsets.UTF_8
                    : Charset.forName(getCharacterEncoding());
            return new BufferedReader(new InputStreamReader(
                    new ByteArrayInputStream(body), charset));
        }
    }

    private static class CachedBodyServletInputStream extends ServletInputStream {

        private final ByteArrayInputStream inputStream;

        public CachedBodyServletInputStream(byte[] cachedBody) {
            this.inputStream = new ByteArrayInputStream(cachedBody);
        }

        @Override
        public boolean isFinished() {
            return inputStream.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException("Non-blocking I/O not supported");
        }

        @Override
        public int available() {
            return inputStream.available();
        }

        @Override
        public int read() throws IOException {
            return inputStream.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            return inputStream.read(b, off, len);
        }
    }

    private static class SizeLimitExceededException extends IOException {
        public SizeLimitExceededException(String message) {
            super(message);
        }
    }
}
