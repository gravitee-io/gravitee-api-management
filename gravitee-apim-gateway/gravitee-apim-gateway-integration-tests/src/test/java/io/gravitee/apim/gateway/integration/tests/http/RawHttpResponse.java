/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.apim.gateway.integration.tests.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * One HTTP/1.1 response read from a raw client socket, so that a test observes the connection itself rather than what
 * an HTTP client library makes of it: whether the body is complete per its own framing, and whether the connection was
 * closed or left waiting.
 */
record RawHttpResponse(String head, String body, boolean bodyComplete, boolean connectionClosed, boolean timedOut) {
    /**
     * Reads one response the way an HTTP client frames it: by Content-Length or by chunks. Stops as soon as the body is
     * complete, the connection is closed or the read times out.
     */
    static RawHttpResponse read(InputStream in) throws IOException {
        final ByteArrayOutputStream received = new ByteArrayOutputStream();
        boolean closed = false;
        boolean timedOut = false;
        final byte[] buffer = new byte[1024];
        try {
            while (!isComplete(received.toString(StandardCharsets.US_ASCII))) {
                final int read = in.read(buffer);
                if (read == -1) {
                    closed = true;
                    break;
                }
                received.write(buffer, 0, read);
            }
        } catch (SocketTimeoutException e) {
            timedOut = true;
        } catch (IOException e) {
            // A reset of the client connection is a close too.
            closed = true;
        }
        final String raw = received.toString(StandardCharsets.US_ASCII);
        final int headEnd = raw.indexOf("\r\n\r\n");
        final String head = headEnd < 0 ? raw : raw.substring(0, headEnd);
        final String body = headEnd < 0 ? "" : raw.substring(headEnd + 4);
        return new RawHttpResponse(head, body, isComplete(raw), closed, timedOut);
    }

    private static boolean isComplete(String raw) {
        final int headEnd = raw.indexOf("\r\n\r\n");
        if (headEnd < 0) {
            return false;
        }
        final String head = raw.substring(0, headEnd).toLowerCase(Locale.ROOT);
        final String body = raw.substring(headEnd + 4);
        if (head.contains("transfer-encoding: chunked")) {
            return body.endsWith("0\r\n\r\n");
        }
        for (String line : head.split("\r\n")) {
            if (line.startsWith("content-length:")) {
                return body.length() >= Integer.parseInt(line.substring("content-length:".length()).trim());
            }
        }
        return false;
    }
}
