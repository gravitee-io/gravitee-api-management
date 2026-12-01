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
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import lombok.RequiredArgsConstructor;

/** Lists the live sessions of an API, the newest first. */
@UseCase
@RequiredArgsConstructor
public class ListLiveSessionsUseCase {

    private static final int MAX_PER_PAGE = 100;

    private final ApiCrudService apiCrudService;
    private final LiveSessionRepository liveSessionRepository;
    private final LiveSessionUsersDomainService liveSessionUsers;

    public Output execute(Input input) {
        validatePagination(input.page(), input.perPage());
        requireApi(input.apiId(), input.environmentId());
        var sessions = liveSessionRepository.findByApiId(input.apiId(), input.page(), input.perPage());
        var content = liveSessionUsers.withUsers(sessions.getContent());
        return new Output(new Page<>(content, input.page(), content.size(), sessions.getTotalElements()));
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

    // the permission on an API ignores the environment: an organization admin would read here an API of another one
    private void requireApi(String apiId, String environmentId) {
        apiCrudService
            .findById(apiId)
            .filter(found -> found.belongsToEnvironment(environmentId))
            .orElseThrow(() -> new ApiNotFoundException(apiId));
    }

    /** @param page counted from 1 */
    public record Input(String environmentId, String apiId, int page, int perPage) {}

    public record Output(Page<LiveSessionWithUsers> page) {}
}
