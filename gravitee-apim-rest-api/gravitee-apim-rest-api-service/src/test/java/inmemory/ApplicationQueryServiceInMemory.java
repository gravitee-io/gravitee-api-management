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
package inmemory;

import io.gravitee.apim.core.application.model.ApplicationClientId;
import io.gravitee.apim.core.application.query_service.ApplicationQueryService;
import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.common.Pageable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public class ApplicationQueryServiceInMemory implements ApplicationQueryService, InMemoryAlternative<BaseApplicationEntity> {

    private final List<BaseApplicationEntity> storage;

    public ApplicationQueryServiceInMemory() {
        this.storage = new ArrayList<>();
    }

    public ApplicationQueryServiceInMemory(ApplicationCrudServiceInMemory applicationCrudServiceInMemory) {
        storage = applicationCrudServiceInMemory.storage;
    }

    @Override
    public void initWith(List<BaseApplicationEntity> items) {
        storage.clear();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<BaseApplicationEntity> storage() {
        return Collections.unmodifiableList(storage);
    }

    @Override
    public Page<BaseApplicationEntity> searchByIds(Set<String> ids, String environmentId, Pageable pageable) {
        var matches = storage.stream().filter(app -> ids.contains(app.getId()));
        if (environmentId != null) {
            matches = matches.filter(app -> environmentId.equals(app.getEnvironmentId()));
        }
        var allMatches = matches.toList();
        int pageNumber = pageable.getPageNumber();
        int pageSize = pageable.getPageSize();
        int startIndex = (pageNumber - 1) * pageSize;
        int endIndex = Math.min(startIndex + pageSize, allMatches.size());
        var pageContent = (startIndex >= allMatches.size()) ? List.<BaseApplicationEntity>of() : allMatches.subList(startIndex, endIndex);
        return new Page<>(pageContent, pageNumber, pageSize, allMatches.size());
    }

    @Override
    public List<ApplicationClientId> findByClientIdPrefix(String environmentId, String prefix) {
        return storage
            .stream()
            .filter(application -> environmentId.equals(application.getEnvironmentId()))
            .filter(ApplicationEntity.class::isInstance)
            .map(ApplicationEntity.class::cast)
            .filter(application -> application.getSettings() != null)
            .map(application -> new ApplicationClientId(application.getId(), application.getName(), clientIdOf(application.getSettings())))
            .filter(application -> Objects.nonNull(application.clientId()))
            .filter(application -> application.clientId().regionMatches(true, 0, prefix, 0, prefix.length()))
            .sorted(Comparator.comparing(ApplicationClientId::applicationName, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    }

    @Override
    public Set<BaseApplicationEntity> findByEnvironment(String environmentId) {
        return storage
            .stream()
            .filter(application -> application.getEnvironmentId().equals(environmentId))
            .collect(Collectors.toSet());
    }

    private static String clientIdOf(ApplicationSettings settings) {
        if (settings.getApp() != null) {
            return settings.getApp().getClientId();
        }
        if (settings.getAgent() != null) {
            return settings.getAgent().getClientId();
        }
        return null;
    }
}
