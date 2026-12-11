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
package io.gravitee.gamma.rest.core.live_session;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.NewLiveSessionCommand;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

/** Live sessions with valid defaults, for the tests to change the one thing they are about. */
public final class LiveSessionFixtures {

    public static final String ORGANIZATION_ID = "organization-id";
    public static final String ENVIRONMENT_ID = "environment-id";
    public static final String API_ID = "api-id";
    public static final String SESSION_ID = "session-id";
    public static final String SECOND_SESSION_ID = "second-session-id";
    public static final String USER_ID = "user-id";
    public static final String DEPLOYMENT_ID = "deployment-id";
    public static final Instant NOW = Instant.parse("2026-11-30T10:15:30.123Z");
    public static final long TEN_MINUTES = 600_000;

    private LiveSessionFixtures() {}

    public static AuditInfo anAuditInfo() {
        return AuditInfo.builder()
            .organizationId(ORGANIZATION_ID)
            .environmentId(ENVIRONMENT_ID)
            .actor(AuditActor.builder().userId(USER_ID).userSource("gravitee").userSourceId("user@example.com").build())
            .build();
    }

    public static NewLiveSessionCommand aCommand() {
        return new NewLiveSessionCommand(SESSION_ID, API_ID, "Slow checkout", TEN_MINUTES, true, null);
    }

    /** Another session on the same API. */
    public static NewLiveSessionCommand aSecondCommand() {
        return new NewLiveSessionCommand(SECOND_SESSION_ID, API_ID, "Slow checkout again", TEN_MINUTES, true, null);
    }

    public static NewLiveSessionCommand aCommandNamed(String name) {
        return new NewLiveSessionCommand(SESSION_ID, API_ID, name, TEN_MINUTES, true, null);
    }

    public static NewLiveSessionCommand aCommandLasting(Long duration) {
        return new NewLiveSessionCommand(SESSION_ID, API_ID, "Slow checkout", duration, true, null);
    }

    public static NewLiveSessionCommand aCommandIncludingBodies(Boolean includeBodies) {
        return new NewLiveSessionCommand(SESSION_ID, API_ID, "Slow checkout", TEN_MINUTES, includeBodies, null);
    }

    /** Each list may be null, or hold a null, as a client may send it. */
    public static NewLiveSessionCommand aCommandFiltering(List<String> methods, List<String> paths, List<Integer> statuses) {
        return aCommandFiltering(new NewLiveSessionCommand.Filters(methods, paths, statuses));
    }

    public static NewLiveSessionCommand aCommandFiltering(NewLiveSessionCommand.Filters filters) {
        return new NewLiveSessionCommand(SESSION_ID, API_ID, "Slow checkout", TEN_MINUTES, true, filters);
    }

    /** That many different paths. */
    public static List<String> paths(int count) {
        return IntStream.rangeClosed(1, count)
            .mapToObj(i -> "/path-" + i)
            .toList();
    }

    /** One millisecond later at each read, from {@code first}: two reads of the clock never give the same instant. */
    public static Clock aClockMovingAtEachReadFrom(Instant first) {
        var reads = new AtomicLong();
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return first.plusMillis(reads.getAndIncrement());
            }
        };
    }

    /** A session of {@link #API_ID} that started at {@link #NOW} for ten minutes. */
    public static LiveSession.LiveSessionBuilder aLiveSession() {
        return LiveSession.builder()
            .id(SESSION_ID)
            .environmentId(ENVIRONMENT_ID)
            .apiId(API_ID)
            .name("Slow checkout")
            .createdBy(USER_ID)
            .createdAt(NOW)
            .duration(TEN_MINUTES)
            .includeBodies(true)
            .deploymentId(DEPLOYMENT_ID)
            .filters(LiveSession.Filters.none());
    }

    /**
     * The call numbered {@code number}, started {@code number} milliseconds after {@link #NOW}: the higher the number, the
     * newer the call. Its ids are hexadecimal like the ones of the traces, so that they sort as their numbers do.
     */
    public static LiveSessionCall.LiveSessionCallBuilder aCall(int number) {
        return LiveSessionCall.builder()
            .id("%016x".formatted(number))
            .traceId("%032x".formatted(number))
            .method("GET")
            .path("/pets/" + number + "?verbose=true")
            .status(200)
            .durationMs(number)
            .startedAt(NOW.plusMillis(number));
    }

    /** As a client builds it from a row: its {@code startedAt}, an underscore, its {@code id}. */
    public static String positionOf(LiveSessionCall call) {
        return call.startedAt() + "_" + call.id();
    }
}
