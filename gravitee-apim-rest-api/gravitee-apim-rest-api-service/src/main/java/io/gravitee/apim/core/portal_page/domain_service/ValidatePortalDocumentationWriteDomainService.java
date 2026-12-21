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
package io.gravitee.apim.core.portal_page.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.async_api.AsyncApi;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.gravitee_markdown.GraviteeMarkdown;
import io.gravitee.apim.core.open_api.OpenApi;
import io.gravitee.apim.core.portal.domain_service.PortalAutomationScopeDomainService;
import io.gravitee.apim.core.portal.model.PortalArea;
import io.gravitee.apim.core.portal.model.PortalVisibility;
import io.gravitee.apim.core.portal_page.exception.DocumentationPortalNotFoundException;
import io.gravitee.apim.core.portal_page.model.AsyncApiPageContent;
import io.gravitee.apim.core.portal_page.model.AutomationMetadata;
import io.gravitee.apim.core.portal_page.model.GraviteeMarkdownPageContent;
import io.gravitee.apim.core.portal_page.model.OpenApiConfiguration;
import io.gravitee.apim.core.portal_page.model.OpenApiPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.core.portal_page.model.PortalPageContentType;
import io.gravitee.apim.core.portal_page.model.UpdatePortalPageContent;
import io.gravitee.apim.core.portal_page.query_service.PortalPageContentQueryService;
import io.gravitee.apim.core.validation.Validator;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Every check an Automation API portal documentation write runs, without writing: the dry run and the write both call it,
 * so the dry run refuses what the write refuses.
 */
@DomainService
@RequiredArgsConstructor
public class ValidatePortalDocumentationWriteDomainService {

    private final ValidatePortalDocumentationDomainService validator;
    private final PortalPageContentQueryService portalPageContentQueryService;
    private final PortalPageContentValidatorService pageContentValidatorService;
    private final PortalDocumentationSyncDomainService syncDomainService;
    private final PortalAutomationScopeDomainService portalAutomationScopeEnforcer;

    public record Input(ValidatePortalDocumentationDomainService.Input declared, PortalVisibility visibility) {}

    /** What the checks found, and the page the write stores. */
    public record Validated(ValidatePortalDocumentationDomainService.Input sanitized, Optional<PortalPageContent<?>> existing) {
        /** The stored page, when the write updates it in place: a page of another type is replaced. */
        public Optional<PortalPageContent<?>> sameTypeUpdate() {
            return existing.filter(current -> current.getType() == sanitized.type());
        }

        public UpdatePortalPageContent updateContent() {
            return UpdatePortalPageContent.builder().content(sanitized.content()).configuration(openApiConfiguration()).build();
        }

        public OpenApiConfiguration openApiConfiguration() {
            return sanitized.type() == PortalPageContentType.OPENAPI
                ? OpenApiConfigurationResolver.resolve(sanitized.configuration(), sameTypeUpdate())
                : null;
        }

        public PortalArea area() {
            return sanitized.area() != null ? sanitized.area() : PortalArea.TOP_NAVBAR;
        }

        public AutomationMetadata automationMetadata() {
            return new AutomationMetadata(
                AutomationMetadata.ReferenceType.PORTAL,
                sanitized.portalId().toString(),
                sanitized.name(),
                Optional.ofNullable(sanitized.location()),
                Optional.ofNullable(sanitized.order())
            );
        }

        public PortalPageContent<?> newContent() {
            var id = sanitized.portalPageContentId();
            var orgId = sanitized.auditInfo().organizationId();
            var envId = sanitized.auditInfo().environmentId();
            var meta = automationMetadata();
            return switch (sanitized.type()) {
                case GRAVITEE_MARKDOWN -> new GraviteeMarkdownPageContent(id, orgId, envId, GraviteeMarkdown.of(sanitized.content()), meta);
                case OPENAPI -> new OpenApiPageContent(id, orgId, envId, OpenApi.of(sanitized.content()), openApiConfiguration(), meta);
                case ASYNCAPI -> new AsyncApiPageContent(id, orgId, envId, AsyncApi.of(sanitized.content()), meta);
            };
        }
    }

    /**
     * The configuration the page would end up with, for an answer the checks could not produce themselves. A refused
     * declaration is left out of the resolution, because a write that refuses it leaves the stored configuration as it
     * is. Null for a page that is not an OpenAPI one.
     */
    public OpenApiConfiguration configurationFor(ValidatePortalDocumentationDomainService.Input declared, boolean declarationAccepted) {
        return declared.type() != PortalPageContentType.OPENAPI
            ? null
            : OpenApiConfigurationResolver.resolve(
                declarationAccepted ? declared.configuration() : null,
                portalPageContentQueryService.findById(declared.portalPageContentId())
            );
    }

    /** The validator's errors; once it accepts, the checks against the portal and the stored page, which throw. */
    public Validator.Result<Validated> validate(Input input) {
        var validation = validator.validateAndSanitize(input.declared());
        var errors = validation.errors().orElseGet(List::of);
        if (validation.severe().isPresent()) {
            return Validator.Result.ofErrors(errors);
        }

        var sanitized = validation.value().orElseThrow(() -> new ValidationDomainException("Unable to sanitize portal documentation"));
        if (!portalAutomationScopeEnforcer.portalExistsInEnvironment(sanitized.auditInfo(), sanitized.portalId())) {
            throw new DocumentationPortalNotFoundException();
        }

        var validated = new Validated(sanitized, portalPageContentQueryService.findById(sanitized.portalPageContentId()));
        validated.sameTypeUpdate().ifPresent(current -> pageContentValidatorService.validateForUpdate(current, validated.updateContent()));
        syncDomainService.validatePlacement(sanitized.auditInfo(), validated.newContent(), validated.area(), input.visibility());
        return Validator.Result.ofBoth(validated, errors);
    }
}
