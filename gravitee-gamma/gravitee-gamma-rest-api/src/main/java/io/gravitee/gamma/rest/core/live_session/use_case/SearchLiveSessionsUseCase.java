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
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.common.data.domain.Page;
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionPaginationException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionStatusException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionSearchTextTooLongException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionSearchQuery;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionStatus;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import lombok.Builder;
import lombok.RequiredArgsConstructor;

/**
 * Searches the live sessions of an API, the newest first. The sessions are kept by their status at one instant, the one
 * their statuses are answered at.
 */
@UseCase
@RequiredArgsConstructor
public class SearchLiveSessionsUseCase {

    private static final int MAX_PER_PAGE = 100;

    private final ApiCrudService apiCrudService;
    private final LiveSessionRepository liveSessionRepository;
    private final LiveSessionUsersDomainService liveSessionUsers;

    public Output execute(Input input) {
        validatePagination(input.page(), input.perPage());
        var statuses = statusesOf(input.statuses());
        var q = textOf(input.q());
        requireApi(input.apiId(), input.environmentId());
        var now = LiveSession.now();
        var query = LiveSessionSearchQuery.builder()
            .apiId(input.apiId())
            .environmentId(input.environmentId())
            .statuses(statuses)
            .now(now)
            .q(q)
            .createdBy(filterOf(input.createdBy()))
            .stoppedBy(filterOf(input.stoppedBy()))
            .build();
        var sessions = liveSessionRepository.search(query, input.page(), input.perPage());
        var content = liveSessionUsers.withUsers(sessions.getContent());
        return new Output(new Page<>(content, input.page(), content.size(), sessions.getTotalElements()), now);
    }

    private static void validatePagination(int page, int perPage) {
        if (page < 1) {
            throw InvalidLiveSessionPaginationException.page();
        }
        if (perPage < 1 || perPage > MAX_PER_PAGE) {
            throw InvalidLiveSessionPaginationException.perPage(MAX_PER_PAGE);
        }
        if ((long) (page - 1) * perPage > Integer.MAX_VALUE) {
            throw InvalidLiveSessionPaginationException.outOfRange();
        }
    }

    private static Set<LiveSessionStatus> statusesOf(List<String> values) {
        var statuses = EnumSet.noneOf(LiveSessionStatus.class);
        if (values != null) {
            values.forEach(value -> statuses.add(statusOf(value)));
        }
        return statuses;
    }

    // not valueOf: it throws on a null, and its IllegalArgumentException would answer 500
    private static LiveSessionStatus statusOf(String value) {
        return Arrays.stream(LiveSessionStatus.values())
            .filter(status -> status.name().equals(value))
            .findFirst()
            .orElseThrow(InvalidLiveSessionStatusException::new);
    }

    // the permission on an API ignores the environment: an organization admin would read here an API of another one
    private void requireApi(String apiId, String environmentId) {
        apiCrudService
            .findById(apiId)
            .filter(found -> found.belongsToEnvironment(environmentId))
            .orElseThrow(() -> new ApiNotFoundException(apiId));
    }

    // no name is longer, and a longer text would reach the MongoDB regex, which refuses a huge one
    private static String textOf(String q) {
        var text = filterOf(q);
        if (text != null && text.length() > LiveSession.MAX_NAME_LENGTH) {
            throw new LiveSessionSearchTextTooLongException(LiveSession.MAX_NAME_LENGTH);
        }
        return text;
    }

    private static String filterOf(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * @param statuses as the client sent them: checked here, after the permission
     * @param q kept as typed, unless blank; no longer than the longest name
     * @param page counted from 1
     */
    @Builder
    public record Input(
        String environmentId,
        String apiId,
        List<String> statuses,
        String q,
        String createdBy,
        String stoppedBy,
        int page,
        int perPage
    ) {}

    /** @param now the instant the sessions were kept at by their status, to answer each status at */
    public record Output(Page<LiveSessionWithUsers> page, Instant now) {}
}
