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

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toMap;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionWithUsers;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
public class LiveSessionUsersDomainService {

    private final UserCrudService userCrudService;

    public LiveSessionWithUsers withUsers(LiveSession session) {
        var ids = Stream.of(session.createdBy(), session.stoppedBy()).filter(Objects::nonNull).distinct().toList();
        var known = userCrudService.findBaseUsersByIds(ids).stream().collect(toMap(BaseUserEntity::getId, identity()));
        return new LiveSessionWithUsers(session, user(session.createdBy(), known), user(session.stoppedBy(), known));
    }

    /** The users of all the sessions are read in one query. */
    public List<LiveSessionWithUsers> withUsers(List<LiveSession> sessions) {
        var ids = sessions
            .stream()
            .flatMap(session -> Stream.of(session.createdBy(), session.stoppedBy()))
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        var known = userCrudService.findBaseUsersByIds(ids).stream().collect(toMap(BaseUserEntity::getId, identity()));
        return sessions
            .stream()
            .map(session -> new LiveSessionWithUsers(session, user(session.createdBy(), known), user(session.stoppedBy(), known)))
            .toList();
    }

    private static BaseUserEntity user(String id, Map<String, BaseUserEntity> known) {
        return id == null ? null : known.getOrDefault(id, BaseUserEntity.builder().id(id).build());
    }
}
