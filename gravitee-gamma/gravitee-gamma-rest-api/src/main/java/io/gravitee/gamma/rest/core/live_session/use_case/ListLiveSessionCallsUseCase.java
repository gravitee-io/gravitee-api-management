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
package io.gravitee.gamma.rest.core.live_session.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionLookupDomainService;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionCallPositionException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionPaginationException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionCallNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionCallPosition;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCall;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallAnchor;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallPage;
import io.gravitee.gamma.rest.core.tracing.model.LiveSessionCallScope;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Lists the calls a live session captured, read from the traces, the newest first, one page at a time: from a call, or
 * just before one. Each page is one search, which asks for one call more than the page: the first call of the page
 * beyond, when there is one.
 */
@UseCase
@RequiredArgsConstructor
public class ListLiveSessionCallsUseCase {

    public static final int MAX_PER_PAGE = 100;

    private final LiveSessionLookupDomainService liveSessionLookup;
    private final TracingPort tracingPort;

    public Output execute(Input input) {
        var session = liveSessionLookup.get(input.sessionId(), input.environmentId());
        if (input.perPage() < 1 || input.perPage() > MAX_PER_PAGE) {
            throw InvalidLiveSessionPaginationException.perPage(MAX_PER_PAGE);
        }
        if (input.from() != null && input.before() != null) {
            throw InvalidLiveSessionCallPositionException.fromAndBefore();
        }
        var scope = scopeOf(session);
        if (input.from() != null) {
            return from(input, scope, positionIn(scope, "from", input.from()));
        }
        if (input.before() != null) {
            return before(input, scope, positionIn(scope, "before", input.before()));
        }
        return olderCalls(search(input, scope, null), input.perPage(), null);
    }

    // The whole window, even once stopped: the stop reaches the gateways at their next sync, and the calls they receive
    // meanwhile still carry the session id.
    private static LiveSessionCallScope scopeOf(LiveSession session) {
        return new LiveSessionCallScope(session.id(), session.apiId(), session.createdAt(), session.expiresAt());
    }

    /** A start time outside the window of the session is refused, so it never reaches the tracing backend. */
    private static LiveSessionCallPosition positionIn(LiveSessionCallScope scope, String parameter, String value) {
        var position = LiveSessionCallPosition.parse(parameter, value);
        if (!scope.includes(position.startedAt())) {
            throw InvalidLiveSessionCallPositionException.outsideTheSession(parameter);
        }
        return position;
    }

    /** The backend starts on the closest older call when the position names no call of the session. */
    private Output from(Input input, LiveSessionCallScope scope, LiveSessionCallPosition position) {
        var page = search(input, scope, position.fromHere());
        if (page.calls().isEmpty() || !position.names(page.calls().getFirst())) {
            throw new LiveSessionCallNotFoundException(position);
        }
        return olderCalls(page, input.perPage(), page.hasNewer() ? position : null);
    }

    private Output before(Input input, LiveSessionCallScope scope, LiveSessionCallPosition position) {
        var page = search(input, scope, position.beforeHere());
        var calls = page.calls();
        // newest first: the call beyond the page, when there is one, is the farthest from the position
        var newerExist = calls.size() > input.perPage();
        var shown = newerExist ? calls.subList(1, calls.size()) : calls;
        return new Output(shown, page.total(), position.toString(), newerExist ? positionOf(shown.getFirst()) : null);
    }

    private LiveSessionCallPage search(Input input, LiveSessionCallScope scope, LiveSessionCallAnchor anchor) {
        return tracingPort.searchLiveSessionCalls(input.organizationId(), input.environmentId(), scope, anchor, input.perPage() + 1);
    }

    private static Output olderCalls(LiveSessionCallPage page, int perPage, LiveSessionCallPosition prev) {
        var calls = page.calls();
        var next = calls.size() > perPage ? positionOf(calls.get(perPage)) : null;
        return new Output(calls.subList(0, Math.min(perPage, calls.size())), page.total(), next, prev == null ? null : prev.toString());
    }

    private static String positionOf(LiveSessionCall call) {
        return LiveSessionCallPosition.of(call).toString();
    }

    /**
     * @param from null, or the position of the call the page starts on
     * @param before null, or the position of the call the page ends just before
     */
    public record Input(String organizationId, String environmentId, String sessionId, String from, String before, int perPage) {}

    /**
     * @param calls newest first
     * @param totalCount every call of the session at that time
     * @param next the position of the first call of the next page, the older calls, to pass as {@code from}; null when
     *     none exists
     * @param prev the position of the first call of this page, to pass as {@code before} for the newer calls; null when
     *     none exists
     */
    public record Output(List<LiveSessionCall> calls, long totalCount, String next, String prev) {}
}
