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
import io.gravitee.gamma.rest.core.live_session.domain_service.LiveSessionUsersDomainService;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import lombok.RequiredArgsConstructor;

/** Reads a live session of an environment. */
@UseCase
@RequiredArgsConstructor
public class GetLiveSessionUseCase {

    private final LiveSessionLookupDomainService liveSessionLookup;
    private final LiveSessionUsersDomainService liveSessionUsers;

    public Output execute(Input input) {
        var session = liveSessionLookup.get(input.sessionId(), input.environmentId());
        return new Output(liveSessionUsers.withUsers(session));
    }

    public record Input(String environmentId, String sessionId) {}

    public record Output(LiveSessionWithUsers session) {}
}
