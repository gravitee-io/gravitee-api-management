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
package io.gravitee.gamma.rest.core.live_session.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.event.query_service.EventLatestQueryService;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.gamma.rest.core.live_session.exception.ApiCannotRunLiveSessionException;
import io.gravitee.gamma.rest.core.live_session.exception.InvalidLiveSessionDurationException;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionAlreadyRunningException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionFieldException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionNameException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.NewLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.port.repository.LiveSessionRepository;
import io.gravitee.gamma.rest.core.live_session.port.service_provider.LiveSessionSettingsPort;
import io.gravitee.rest.api.model.EventType;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/**
 * Decides whether a live session can start (the request first, then the API, then the session it may already run) and
 * whether a name can replace the name of a session.
 */
@DomainService
@RequiredArgsConstructor
public class ValidateLiveSessionDomainService {

    private final ApiCrudService apiCrudService;
    private final EventLatestQueryService eventLatestQueryService;
    private final LiveSessionRepository liveSessionRepository;
    private final LiveSessionSettingsPort liveSessionSettings;
    private final LiveSessionUsersDomainService liveSessionUsers;

    /** @return the id of the deployment the gateways run for the API */
    public String validateStart(NewLiveSessionCommand command, String environmentId, Instant now) {
        validateDuration(command.duration());
        validateIncludeBodies(command.includeBodies());
        validateName(command.name());
        var deploymentId = validateApi(command.apiId(), environmentId);
        validateNoRunningSession(command.apiId(), now);
        return deploymentId;
    }

    /**
     * The name rule of the start, except that the name may not be left out.
     *
     * @return the name as it is kept
     */
    public String validateNewName(String name) {
        var normalized = LiveSession.normalizeName(name);
        if (normalized.isEmpty()) {
            throw new MissingLiveSessionNameException();
        }
        return normalized;
    }

    private void validateDuration(Long duration) {
        var maxDuration = liveSessionSettings.maxDuration();
        if (duration == null || duration <= 0 || duration > maxDuration) {
            throw new InvalidLiveSessionDurationException(maxDuration);
        }
    }

    private static void validateIncludeBodies(Boolean includeBodies) {
        if (includeBodies == null) {
            throw new MissingLiveSessionFieldException("includeBodies");
        }
    }

    private static void validateName(String name) {
        LiveSession.normalizeName(name);
    }

    private String validateApi(String apiId, String environmentId) {
        var api = apiCrudService
            .findById(apiId)
            .filter(found -> found.belongsToEnvironment(environmentId))
            .orElseThrow(() -> new ApiNotFoundException(apiId));
        if (api.getDefinitionVersion() != DefinitionVersion.V4) {
            throw ApiCannotRunLiveSessionException.notV4(apiId);
        }
        if (api.getType() != ApiType.PROXY || api.isTcpProxy()) {
            throw ApiCannotRunLiveSessionException.notAnHttpProxy(apiId);
        }
        // a stopped API can have a deployment, which the gateways load disabled
        if (api.getLifecycleState() != Api.LifecycleState.STARTED) {
            throw api.getDeployedAt() == null
                ? ApiCannotRunLiveSessionException.notDeployed(apiId)
                : ApiCannotRunLiveSessionException.notStarted(apiId);
        }
        return deploymentId(apiId).orElseThrow(() -> ApiCannotRunLiveSessionException.notDeployed(apiId));
    }

    // Not EventLatestQueryService#findRunningApiDeployment: the event id it answers is the id of the row, so of the API.
    private Optional<String> deploymentId(String apiId) {
        return Stream.of(EventType.PUBLISH_API, EventType.START_API)
            .flatMap(type -> eventLatestQueryService.findLatestByEntityIds(Set.of(apiId), type, Event.EventProperties.API_ID).stream())
            .map(event -> event.getProperties().get(Event.EventProperties.ID))
            .filter(Objects::nonNull)
            .findFirst();
    }

    private void validateNoRunningSession(String apiId, Instant now) {
        liveSessionRepository
            .findLatestByApiId(apiId)
            .filter(session -> session.isRunningAt(now))
            .ifPresent(running -> {
                throw new LiveSessionAlreadyRunningException(liveSessionUsers.withUsers(running));
            });
    }
}
