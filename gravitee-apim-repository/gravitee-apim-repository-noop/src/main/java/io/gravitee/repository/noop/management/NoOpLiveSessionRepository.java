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
package io.gravitee.repository.noop.management;

import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.search.LiveSessionCriteria;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.model.LiveSession;
import java.util.Date;
import java.util.List;
import java.util.Optional;

public class NoOpLiveSessionRepository extends AbstractNoOpManagementRepository<LiveSession, String> implements LiveSessionRepository {

    @Override
    public Optional<LiveSession> findLatestByApiId(String apiId) throws TechnicalException {
        return Optional.empty();
    }

    @Override
    public Page<LiveSession> findByApiId(String apiId, Pageable pageable) throws TechnicalException {
        return new Page<>(List.of(), 0, 0, 0L);
    }

    @Override
    public Page<LiveSession> search(LiveSessionCriteria criteria, Pageable pageable) throws TechnicalException {
        return new Page<>(List.of(), 0, 0, 0L);
    }

    @Override
    public boolean stop(String id, Date stoppedAt, String stoppedBy) throws TechnicalException {
        return false;
    }

    @Override
    public LiveSession updateName(String id, String name) throws TechnicalException {
        return null;
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {}

    @Override
    public void deleteByApiId(String apiId) throws TechnicalException {}
}
