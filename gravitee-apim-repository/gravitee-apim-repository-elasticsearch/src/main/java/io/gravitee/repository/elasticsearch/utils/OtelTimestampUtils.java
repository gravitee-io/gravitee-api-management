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
package io.gravitee.repository.elasticsearch.utils;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/**
 * Reads the {@code @timestamp} the OpenTelemetry Collector's {@code elasticsearch} exporter writes in
 * {@code mapping.mode: otel}: {@code "<epoch milliseconds>.<nanoseconds past the millisecond>"}, the nanoseconds without
 * leading zeros (e.g. {@code "1778515640168.95125"}, 168 ms and 95 125 ns), or plain epoch milliseconds from older
 * collectors.
 *
 * @author GraviteeSource Team
 */
public final class OtelTimestampUtils {

    private static final long NANOS_PER_MILLISECOND = 1_000_000L;

    private OtelTimestampUtils() {}

    /**
     * Older collectors may write an ISO 8601 instant: it is read first, then the exporter's epoch form.
     *
     * @return the instant, or empty when the text is in neither form
     */
    public static Optional<Instant> parseInstant(String text) {
        try {
            return Optional.of(Instant.parse(text));
        } catch (DateTimeParseException e) {
            return parseEpochMillisDecimalString(text);
        }
    }

    /**
     * Parses each side of the point as a {@code long}, which keeps every digit: a {@code double} would lose those past
     * about 15 significant figures and drift the instant by tens of nanoseconds.
     *
     * @return the instant, or empty when the text is not epoch milliseconds followed by fewer nanoseconds than a
     *         millisecond
     */
    private static Optional<Instant> parseEpochMillisDecimalString(String text) {
        try {
            int dot = text.indexOf('.');
            if (dot < 0) {
                return Optional.of(Instant.ofEpochMilli(Long.parseLong(text)));
            }
            long epochMillis = Long.parseLong(text.substring(0, dot));
            // A count written without leading zeros, not a decimal fraction of the millisecond: "95125" is 95 125 ns,
            // "67" is 67 ns. Padding it on the right misreads every count below 100 000 ns.
            long nanosPastMillisecond = Long.parseLong(text.substring(dot + 1));
            if (nanosPastMillisecond < 0 || nanosPastMillisecond >= NANOS_PER_MILLISECOND) {
                return Optional.empty();
            }
            return Optional.of(Instant.ofEpochMilli(epochMillis).plusNanos(nanosPastMillisecond));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
