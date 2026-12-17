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
 * The memory all the live sessions of a gateway may hold for request and response bodies. A body reserves its bytes before
 * they are copied, and they are given back once the collector has accepted or refused its log, or when it is given up.
 * <p>
 * Only the short-lived copies made to decode and redact the body being sent are not counted.
 */
@CustomLog
public class LiveSessionBodyBudget {

    public static final String MAX_MEMORY_PROPERTY = "services.opentelemetry.liveSessions.bodies.maxMemory";
    static final String DEFAULT_MAX_MEMORY = "25MB";
    /**
     * Half of the budget is for the messages being sent and a tenth for the logs of the bodies given up, see
     * {@link LiveSessionBodySender}: the rest must hold one body of the max size, on two bytes per character,
     * and its log.
     */
    private static final long MIN_MAX_SIZES = 5;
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
     * @param maxSize the size of the largest captured body: the budget is raised to hold and send at least one, up to the
     * largest one a message can hold
     */
    public static LiveSessionBodyBudget fromConfiguration(final @Nullable String maxMemory, final int maxSize) {
        long limit = parseSize(maxMemory);
        long minimum = MIN_MAX_SIZES * (Math.min(maxSize, LiveSessionBodySender.MAX_SENDING_BYTES) + LiveSessionBodySender.LOG_OVERHEAD);
        if (limit < minimum) {
            log.warn(
                "{} ({} bytes) is too low to capture a body of {} ({} bytes). Setting it to {} bytes",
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
