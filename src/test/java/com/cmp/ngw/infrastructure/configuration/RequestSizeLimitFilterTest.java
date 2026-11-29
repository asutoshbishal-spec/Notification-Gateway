package com.cmp.ngw.infrastructure.configuration;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit coverage for the bounded body reader used by {@link RequestSizeLimitFilter}.
 * The reader is invoked reflectively so the test does not need a servlet container.
 */
class RequestSizeLimitFilterTest {

    private static final int MAX_REQUEST_SIZE_BYTES = 1_048_576;

    @Test
    void oversizedStreamIsRejectedAfterReadingAtMostLimitPlusOneByte() throws Exception {
        CountingServletInputStream stream =
                new CountingServletInputStream(MAX_REQUEST_SIZE_BYTES + 4096);

        InvocationTargetException exception = assertThrows(InvocationTargetException.class,
                () -> readBodyWithinLimit(stream, MAX_REQUEST_SIZE_BYTES));

        assertTrue(exception.getCause() instanceof IOException,
                "Overflow must surface as an IOException so the filter can return 413");
        assertEquals(MAX_REQUEST_SIZE_BYTES + 1L, stream.bytesRead,
                "The reader must not consume more than the limit plus one overflow-detection byte");
    }

    @Test
    void streamAtExactLimitIsFullyBuffered() throws Exception {
        byte[] expected = new byte[MAX_REQUEST_SIZE_BYTES];
        for (int i = 0; i < expected.length; i++) {
            expected[i] = (byte) (i % 251);
        }
        CountingServletInputStream stream = new CountingServletInputStream(expected);

        byte[] body = readBodyWithinLimit(stream, MAX_REQUEST_SIZE_BYTES);

        assertArrayEquals(expected, body, "A body of exactly the limit must be accepted intact");
        assertEquals(MAX_REQUEST_SIZE_BYTES, stream.bytesRead);
    }

    @Test
    void streamOneByteBelowLimitLeavesTheExtraByteUnread() throws Exception {
        CountingServletInputStream stream =
                new CountingServletInputStream(MAX_REQUEST_SIZE_BYTES - 1);

        byte[] body = readBodyWithinLimit(stream, MAX_REQUEST_SIZE_BYTES);

        assertEquals(MAX_REQUEST_SIZE_BYTES - 1, body.length);
        assertEquals(MAX_REQUEST_SIZE_BYTES - 1L, stream.bytesRead);
    }

    private static byte[] readBodyWithinLimit(ServletInputStream stream, long maxSize)
            throws Exception {
        Method method = RequestSizeLimitFilter.class.getDeclaredMethod(
                "readBodyWithinLimit", ServletInputStream.class, long.class);
        method.setAccessible(true);
        return (byte[]) method.invoke(null, stream, maxSize);
    }

    private static final class CountingServletInputStream extends ServletInputStream {

        private final byte[] data;
        private int position;
        private long bytesRead;

        private CountingServletInputStream(int size) {
            this.data = new byte[size];
        }

        private CountingServletInputStream(byte[] data) {
            this.data = data;
        }

        @Override
        public int read() {
            if (position >= data.length) {
                return -1;
            }
            bytesRead++;
            return data[position++] & 0xFF;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            if (position >= data.length) {
                return -1;
            }
            int count = Math.min(length, data.length - position);
            System.arraycopy(data, position, buffer, offset, count);
            position += count;
            bytesRead += count;
            return count;
        }

        @Override
        public boolean isFinished() {
            return position >= data.length;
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
            return data.length - position;
        }
    }
}
