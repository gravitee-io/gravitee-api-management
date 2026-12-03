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
package io.gravitee.apim.infra.query_service.application;

import static io.gravitee.apim.core.utils.CollectionUtils.stream;

import io.gravitee.apim.core.application.model.ApplicationClientId;
import io.gravitee.apim.core.application.query_service.ApplicationQueryService;
import io.gravitee.apim.infra.adapter.ApplicationAdapter;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.search.ApplicationCriteria;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.AbstractService;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class ApplicationQueryServiceImpl extends AbstractService implements ApplicationQueryService {

    private final ApplicationRepository applicationRepository;

    public ApplicationQueryServiceImpl(@Lazy ApplicationRepository applicationRepository) {
        this.applicationRepository = applicationRepository;
    }

    @Override
    public Page<BaseApplicationEntity> searchByIds(Set<String> ids, String environmentId, Pageable pageable) {
        try {
            var criteriaBuilder = ApplicationCriteria.builder().restrictedToIds(ids);
            if (environmentId != null) {
                criteriaBuilder.environmentIds(Set.of(environmentId));
            }
            var repoPageable = convert(pageable);
            var page = applicationRepository.search(criteriaBuilder.build(), repoPageable);
            var content = page.getContent().stream().map(ApplicationAdapter.INSTANCE::toEntity).toList();
            return new Page<>(content, page.getPageNumber(), (int) page.getPageElements(), page.getTotalElements());
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurred while searching applications by ids", e);
        }
    }

    @Override
    public List<ApplicationClientId> findByClientIdPrefix(String environmentId, String prefix) {
        try {
            return stream(applicationRepository.findAllByEnvironment(environmentId, ApplicationStatus.ACTIVE))
                .filter(application -> application.getMetadata() != null)
                .map(application ->
                    new ApplicationClientId(
                        application.getId(),
                        application.getName(),
                        application.getMetadata().get(Application.METADATA_CLIENT_ID)
                    )
                )
                .filter(application -> startsWithIgnoringCase(application.clientId(), prefix))
                .sorted(Comparator.comparing(ApplicationClientId::applicationName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurred while finding applications by client id prefix: " + environmentId, e);
        }
    }

    private static boolean startsWithIgnoringCase(String value, String prefix) {
        return value != null && value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    @Override
    public Set<BaseApplicationEntity> findByEnvironment(String environmentId) {
        try {
            return stream(applicationRepository.findAllByEnvironment(environmentId, ApplicationStatus.values()))
                .map(ApplicationAdapter.INSTANCE::toEntity)
                .collect(Collectors.toSet());
        } catch (TechnicalException e) {
            log.error("An error occurred while finding applications by environment", e);
            throw new TechnicalManagementException("An error occurred while finding applications by environment id: " + environmentId, e);
        }
    }
}
