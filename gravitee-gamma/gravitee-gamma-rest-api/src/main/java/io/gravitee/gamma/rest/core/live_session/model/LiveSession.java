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
package io.gravitee.gamma.rest.core.live_session.model;

import io.gravitee.common.utils.TimeProvider;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameTooLongException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNameWithControlCharactersException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import lombok.Builder;

/**
 * A time-boxed tracing of the traffic of one API, which the gateways apply without a redeployment.
 *
 * @param id also the id of the generic event of the session
 * @param duration in milliseconds
 * @param deploymentId the API event the gateways ran when the session started
 * @param filters never null, its sets sorted
 * @param stoppedAt null until the session is stopped, by a user or because its API was stopped
 * @param stoppedBy id of the user who stopped the session or its API; null until a stop, and when that stop has no user
 */
@Builder(toBuilder = true)
public record LiveSession(
    String id,
    String environmentId,
    String apiId,
    String name,
    String createdBy,
    Instant createdAt,
    long duration,
    boolean includeBodies,
    String deploymentId,
    Filters filters,
    Instant stoppedAt,
    String stoppedBy
) {
    public static final int MAX_NAME_LENGTH = 256;

    /** A longer name is refused before it is cleaned: the patterns below take a time that grows with its length. */
    private static final int MAX_NAME_LENGTH_BEFORE_CLEANING = 1024;

    // the Unicode class, so that the non-breaking spaces a name is pasted with count too
    private static final Pattern WHITESPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    // PostgreSQL refuses a NUL character, the other control characters would be stored invisible, and half of a
    // surrogate pair would be stored as another character
    private static final Pattern REFUSED = Pattern.compile("[\\p{Cc}\\p{Cs}]");

    // not refused, as an emoji is joined by U+200D and a right-to-left text may carry U+200F
    private static final Pattern FORMAT = Pattern.compile("\\p{Cf}");

    private static final DateTimeFormatter DEFAULT_NAME = DateTimeFormatter.ofPattern(
        "'Session' yyyy-MM-dd HH:mm 'UTC'",
        Locale.ROOT
    ).withZone(ZoneOffset.UTC);

    public LiveSession {
        filters = filters == null ? Filters.none() : filters;
    }

    /** The current instant, cut to the millisecond, the precision the stores keep. */
    public static Instant now() {
        return TimeProvider.instantNow().truncatedTo(ChronoUnit.MILLIS);
    }

    /**
     * A session that starts now.
     *
     * @param now from {@link #now()}, cut to the millisecond the stores keep
     */
    public static LiveSession start(
        NewLiveSessionCommand command,
        String environmentId,
        String createdBy,
        Instant now,
        String deploymentId
    ) {
        var name = normalizeName(command.name());
        return LiveSession.builder()
            .id(command.id())
            .environmentId(environmentId)
            .apiId(command.apiId())
            .name(name.isEmpty() ? DEFAULT_NAME.format(now) : name)
            .createdBy(createdBy)
            .createdAt(now)
            .duration(command.duration())
            .includeBodies(command.includeBodies())
            .deploymentId(deploymentId)
            .filters(Filters.of(command.filters()))
            .build();
    }

    /**
     * The name as it is kept: any whitespace, line breaks included, becomes one space, and none is left around it.
     * A name made only of format characters, such as U+200B or U+FEFF, and spaces is blank.
     *
     * @return an empty name when there is nothing to keep
     */
    public static String normalizeName(String name) {
        if (name != null && name.length() > MAX_NAME_LENGTH_BEFORE_CLEANING) {
            throw new LiveSessionNameTooLongException(MAX_NAME_LENGTH);
        }
        var normalized = name == null ? "" : WHITESPACE.matcher(name).replaceAll(" ").strip();
        if (FORMAT.matcher(normalized).replaceAll("").isBlank()) {
            return "";
        }
        if (REFUSED.matcher(normalized).find()) {
            throw new LiveSessionNameWithControlCharactersException();
        }
        if (normalized.length() > MAX_NAME_LENGTH) {
            throw new LiveSessionNameTooLongException(MAX_NAME_LENGTH);
        }
        return normalized;
    }

    public Instant expiresAt() {
        return createdAt.plusMillis(duration);
    }

    public boolean isRunningAt(Instant instant) {
        return stoppedAt == null && expiresAt().isAfter(instant);
    }

    /** A session not stopped is expired from the exact end of its duration, when {@link #isRunningAt} turns false. */
    public LiveSessionStatus statusAt(Instant instant) {
        if (stoppedAt != null) {
            return LiveSessionStatus.STOPPED;
        }
        return isRunningAt(instant) ? LiveSessionStatus.RUNNING : LiveSessionStatus.EXPIRED;
    }

    /**
     * What a session captures. An empty set does not filter. Each set iterates in the natural order of its values, so that
     * every reader, the answers and the gateways included, gets the same order whatever order the values came in.
     */
    public record Filters(Set<String> methods, Set<String> paths, Set<Integer> statuses) {
        public static final int MAX_PATH_LENGTH = 256;
        // the event the gateways read is capped at 256 KB: at most about 41 KB with 50 paths of 256 characters
        public static final int MAX_PATHS = 50;
        public static final int MIN_STATUS = 100;
        public static final int MAX_STATUS = 599;

        public Filters {
            methods = sorted(methods);
            paths = sorted(paths);
            statuses = sorted(statuses);
        }

        public static Filters none() {
            return new Filters(Set.of(), Set.of(), Set.of());
        }

        private static Filters of(NewLiveSessionCommand.Filters requested) {
            return requested == null
                ? none()
                : new Filters(setOf(requested.methods()), setOf(requested.paths()), setOf(requested.statuses()));
        }

        private static <T> Set<T> setOf(Collection<T> values) {
            return values == null ? Set.of() : new HashSet<>(values);
        }

        private static <T extends Comparable<? super T>> Set<T> sorted(Set<T> values) {
            return values == null ? Set.of() : Collections.unmodifiableSortedSet(new TreeSet<>(values));
        }
    }
}
