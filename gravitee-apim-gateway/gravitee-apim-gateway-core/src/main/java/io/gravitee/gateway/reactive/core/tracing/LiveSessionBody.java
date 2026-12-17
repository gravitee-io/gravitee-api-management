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
package io.gravitee.gateway.reactive.core.tracing;

import io.gravitee.gateway.api.buffer.Buffer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A body followed by a live session while it goes through the gateway, until it is sent, given up or dropped.
 * <p>
 * Each chunk is reserved in the {@link LiveSessionBodyBudget} before it is copied, with what its array takes besides the
 * content: a body received byte by byte takes far more than its size. A body is never cut: one that does not
 * fit gives back at once everything it holds.
 * <p>
 * Thread safe: a request can be cancelled while its body flows, and the body is read by the thread that sends it.
 */
public final class LiveSessionBody {

    /** The budget is used up. */
    static final String BUDGET = "budget";
    /** The body is above the max size of a captured body. */
    static final String MAX_SIZE = "max_size";
    /** The body failed or was cancelled before its end. */
    public static final String INTERRUPTED = "interrupted";
    /** The request ended and nothing had read the body. */
    public static final String NOT_READ = "not_read";

    /** The header and the padding of an array, and its slot in the list. */
    private static final int CHUNK_OVERHEAD = 32;

    private final LiveSessionBodyBudget budget;
    private final long maxSize;
    private List<byte[]> chunks = new ArrayList<>();
    private long held;
    private long size;
    private @Nullable String notCapturedReason;
    private boolean closed;

    LiveSessionBody(final LiveSessionBodyBudget budget, final long maxSize) {
        this.budget = budget;
        this.maxSize = maxSize;
    }

    public synchronized void add(final Buffer chunk) {
        int length = chunk.length();
        if (closed || length == 0) {
            return;
        }
        size += length;
        if (notCapturedReason != null) {
            return;
        }
        if (size > maxSize) {
            giveUp(MAX_SIZE);
        } else if (!budget.tryReserve(length + CHUNK_OVERHEAD)) {
            giveUp(BUDGET);
        } else {
            held += length + CHUNK_OVERHEAD;
            chunks.add(chunk.getBytes());
        }
    }

    /**
     * Gives back what the body holds. It must still be sent, for its log to tell the reason. The first reason is kept.
     */
    public synchronized void giveUp(final String reason) {
        if (!closed && notCapturedReason == null) {
            refuse(reason);
        }
    }

    /**
     * Gives back what the body holds, and leaves no log.
     */
    public synchronized void drop() {
        if (!closed) {
            closed = true;
            release();
        }
    }

    /**
     * @return {@code false} when the body was already dropped or sent
     */
    synchronized boolean close() {
        boolean wasOpen = !closed;
        closed = true;
        return wasOpen;
    }

    synchronized long size() {
        return size;
    }

    synchronized @Nullable String notCapturedReason() {
        return notCapturedReason;
    }

    /**
     * Hands over the content, whose bytes stay reserved until {@link #release()}.
     */
    synchronized String takeText(final Charset charset) {
        byte[] content = new byte[Math.toIntExact(size)];
        int position = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk, 0, content, position, chunk.length);
            position += chunk.length;
        }
        chunks = List.of();
        return new String(content, charset);
    }

    /**
     * Makes the reservation match what the text to send takes.
     *
     * @return {@code false} when it does not fit: nothing more is reserved
     */
    synchronized boolean resize(final long bytes) {
        if (bytes > held && !budget.tryReserve(bytes - held)) {
            return false;
        }
        if (bytes < held) {
            budget.release(held - bytes);
        }
        held = bytes;
        return true;
    }

    /**
     * As {@link #giveUp(String)}, for a body being sent.
     */
    synchronized void refuse(final String reason) {
        notCapturedReason = reason;
        release();
    }

    synchronized void release() {
        chunks = List.of();
        budget.release(held);
        held = 0;
    }
}
