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
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import lombok.RequiredArgsConstructor;

/**
 * Reads a live session of an environment as it is stored, without looking up its users: enough to check what a caller
 * may do with it before acting on it.
 */
@UseCase
@RequiredArgsConstructor
public class FindLiveSessionUseCase {

    private final LiveSessionLookupDomainService liveSessionLookup;

    public Output execute(Input input) {
        return new Output(liveSessionLookup.get(input.sessionId(), input.environmentId()));
    }

    public record Input(String environmentId, String sessionId) {}

    public record Output(LiveSession session) {}
}
