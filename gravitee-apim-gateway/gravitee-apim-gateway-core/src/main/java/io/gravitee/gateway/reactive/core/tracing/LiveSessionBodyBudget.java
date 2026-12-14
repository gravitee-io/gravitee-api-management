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

import io.gravitee.common.utils.SizeUtils;
import java.util.concurrent.atomic.AtomicLong;
import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * The memory all the live sessions of a gateway may hold to capture request and response bodies. A capture reserves the
 * bytes it is about to hold before allocating them, and its request gives them back when it ends.
 * <p>
 * It is not a bound on the heap: the body text of a span stays in memory until the span is exported, after its request
 * has given its bytes back, and that text takes twice the bytes reserved for it when it holds a character outside
 * Latin-1, such as an emoji.
 */
@CustomLog
public class LiveSessionBodyBudget {

    public static final String MAX_MEMORY_PROPERTY = "services.opentelemetry.liveSessions.bodies.maxMemory";
    static final String DEFAULT_MAX_MEMORY = "25MB";
    private static final String MAX_SIZE_PROPERTY = "reporters.logging.max_size";

    private final long limit;
    private final AtomicLong reserved = new AtomicLong();

    public LiveSessionBodyBudget(final long limit) {
        this.limit = limit;
    }

    /**
     * A wrong setting is logged and corrected rather than refused: it must not keep the gateway from starting.
     *
     * @param maxMemory the configured size, such as {@code 25MB}, in megabytes without a unit; the default is used when it
     * is {@code null}, blank or not a positive size
     * @param maxSize the size a captured body is cut to: the budget is raised to hold at least one body read and its text
     */
    public static LiveSessionBodyBudget fromConfiguration(final @Nullable String maxMemory, final int maxSize) {
        long limit = parseSize(maxMemory);
        long minimum = 2L * maxSize;
        if (limit < minimum) {
            log.warn(
                "{} ({} bytes) should be at least twice {} ({} bytes). Setting it to {} bytes",
                MAX_MEMORY_PROPERTY,
                limit,
                MAX_SIZE_PROPERTY,
                maxSize,
                minimum
            );
            return new LiveSessionBodyBudget(minimum);
        }
        return new LiveSessionBodyBudget(limit);
    }

    private static long parseSize(final @Nullable String maxMemory) {
        if (maxMemory == null || maxMemory.isBlank()) {
            return SizeUtils.toBytes(DEFAULT_MAX_MEMORY);
        }
        long size;
        try {
            size = SizeUtils.toBytes(withUnit(maxMemory.trim()));
        } catch (NumberFormatException e) {
            size = -1;
        }
        if (size <= 0) {
            log.warn("{} [{}] is not a positive size. Setting it to default value: {}", MAX_MEMORY_PROPERTY, maxMemory, DEFAULT_MAX_MEMORY);
            return SizeUtils.toBytes(DEFAULT_MAX_MEMORY);
        }
        return size;
    }

    /**
     * A number alone is in megabytes, as for {@code reporters.logging.max_size}. The unit is written out because
     * {@link SizeUtils} converts a number alone on 32 bits, which overflows from 2048.
     */
    private static String withUnit(final String maxMemory) {
        return maxMemory.chars().allMatch(Character::isDigit) ? maxMemory + "MB" : maxMemory;
    }

    /**
     * @return whether the bytes were reserved; nothing is reserved when they do not fit
     */
    public boolean tryReserve(final long bytes) {
        long current;
        do {
            current = reserved.get();
            if (current + bytes > limit) {
                return false;
            }
        } while (!reserved.compareAndSet(current, current + bytes));
        return true;
    }

    public void release(final long bytes) {
        reserved.addAndGet(-bytes);
    }

    public long reserved() {
        return reserved.get();
    }

    public long limit() {
        return limit;
    }
}
