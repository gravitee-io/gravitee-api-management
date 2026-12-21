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
package io.gravitee.apim.core.portal_page.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.crud_service.PortalPageContentCrudService;
import io.gravitee.apim.core.portal_page.domain_service.PortalDocumentationSyncDomainService;
import io.gravitee.apim.core.portal_page.domain_service.ValidatePortalDocumentationDomainService;
import io.gravitee.apim.core.portal_page.domain_service.ValidatePortalDocumentationWriteDomainService;
import io.gravitee.apim.core.portal_page.model.DeclaredOpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentId;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.RedocConfiguration;
import io.gravitee.apim.core.validation.Validator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class CreateOrUpdatePortalDocumentationUseCase {

    private final ValidatePortalDocumentationWriteDomainService writeValidator;
    private final PortalPageContentCrudService portalPageContentCrudService;
    private final PortalDocumentationSyncDomainService syncDomainService;

    public record Input(
        AuditInfo auditInfo,
        PortalPageContentId portalPageContentId,
        PortalId portalId,
        String name,
        PortalPageContentType type,
        String content,
        String location,
        Integer order,
        PortalArea area,
        PortalVisibility visibility,
        DeclaredOpenApiConfiguration configuration
    ) {
        ValidatePortalDocumentationWriteDomainService.Input toValidation() {
            return new ValidatePortalDocumentationWriteDomainService.Input(
                new ValidatePortalDocumentationDomainService.Input(
                    auditInfo,
                    portalPageContentId,
                    portalId,
                    name,
                    type,
                    content,
                    location,
                    order,
                    area,
                    configuration
                ),
                visibility
            );
        }
    }

    /** {@code configuration} is the configuration the page ends up with, so a read of the answer sees what is stored. */
    public record Output(PortalPageContentId id, List<Validator.Error> errors, OpenApiConfiguration configuration) {}

    public Output execute(Input input) {
        var validation = writeValidator.validate(input.toValidation());

        validation
            .severe()
            .ifPresent(errors -> {
                throw new ValidationDomainException(errors.stream().map(Validator.Error::getMessage).collect(Collectors.joining(", ")));
            });

        var warnings = validation.warning().orElseGet(List::of);
        var validated = validation.value().orElseThrow(() -> new ValidationDomainException("Unable to sanitize portal documentation"));
        var sameTypeUpdate = validated.sameTypeUpdate();

        PortalPageContent<?> saved;
        if (sameTypeUpdate.isPresent()) {
            var current = sameTypeUpdate.get();
            current.update(validated.updateContent(), validated.automationMetadata());
            saved = portalPageContentCrudService.update(current);
        } else {
            validated.existing().ifPresent(current -> portalPageContentCrudService.delete(current.getId()));
            saved = portalPageContentCrudService.create(validated.newContent());
        }

        syncDomainService.materialize(input.auditInfo(), saved, validated.area(), input.visibility());

        return new Output(saved.getId(), warnings, saved instanceof OpenApiPageContent openApi ? openApi.getViewerSettings() : null);
    }
}
