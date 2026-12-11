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
package io.gravitee.apim.infra.domain_service.application;

import io.gravitee.apim.core.application.domain_service.ValidateApplicationMetadataDomainService;
import io.gravitee.apim.core.application.model.crd.ApplicationMetadataCRD;
import io.gravitee.apim.core.application_metadata.query_service.ApplicationMetadataQueryService;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.rest.api.model.ApplicationMetadataEntity;
import io.gravitee.rest.api.service.MetadataService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.DuplicateMetadataNameException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
public class ValidateApplicationMetadataDomainServiceImpl implements ValidateApplicationMetadataDomainService {

    private final MetadataService metadataService;
    private final ApplicationMetadataQueryService applicationMetadataQueryService;

    public ValidateApplicationMetadataDomainServiceImpl(
        @Lazy MetadataService metadataService,
        ApplicationMetadataQueryService applicationMetadataQueryService
    ) {
        this.metadataService = metadataService;
        this.applicationMetadataQueryService = applicationMetadataQueryService;
    }

    @Override
    public Result<Input> validateAndSanitize(Input input) {
        if (CollectionUtils.isEmpty(input.metadata())) {
            return Result.ofValue(input);
        }
        var errors = new ArrayList<Error>();
        input.metadata().forEach(metadata -> validateFormat(input, metadata).ifPresent(errors::add));
        findTakenName(input).ifPresent(errors::add);
        return Result.ofBoth(input, errors);
    }

    // The write fills a template from the application as the spec leaves it, which only the write has: not checked here
    private Optional<Error> validateFormat(Input input, ApplicationMetadataCRD metadata) {
        if (metadata.getFormat() == null || (metadata.getValue() != null && metadata.getValue().startsWith("${"))) {
            return Optional.empty();
        }
        try {
            metadataService.checkMetadataFormat(
                new ExecutionContext(input.auditInfo().organizationId(), input.auditInfo().environmentId()),
                metadata.getFormat(),
                metadata.getValue()
            );
            return Optional.empty();
        } catch (TechnicalManagementException e) {
            return Optional.of(Error.severe("%s", e.getMessage()));
        }
    }

    // As the import writes them, in order: a name equal to a stored one updates it, any other is created and refused
    // when a stored or already written metadata takes its name, ignoring case
    private Optional<Error> findTakenName(Input input) {
        var notUpdated = storedNames(input.applicationId());
        var taken = new ArrayList<>(notUpdated);
        for (var metadata : input.metadata()) {
            if (notUpdated.remove(metadata.getName())) {
                continue;
            }
            var takenBy = taken
                .stream()
                .filter(name -> name.equalsIgnoreCase(metadata.getName()))
                .findFirst();
            if (takenBy.isPresent()) {
                return Optional.of(Error.severe("%s", new DuplicateMetadataNameException(takenBy.get()).getMessage()));
            }
            taken.add(metadata.getName());
        }
        return Optional.empty();
    }

    private List<String> storedNames(String applicationId) {
        if (applicationId == null) {
            return new ArrayList<>();
        }
        return applicationMetadataQueryService
            .findAllByApplication(applicationId)
            .stream()
            .map(ApplicationMetadataEntity::getName)
            .collect(Collectors.toCollection(ArrayList::new));
    }
}
