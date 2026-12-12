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
package io.gravitee.apim.core.portal.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal.crud_service.PortalCrudService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalId;
import io.gravitee.apim.core.portal.model.PortalNavigationStructure;
import io.gravitee.apim.core.theme.crud_service.ThemeCrudService;
import io.gravitee.apim.core.theme.exception.ThemeNotFoundException;
import io.gravitee.apim.core.theme.model.Theme;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * Every check an Automation API portal write runs, without writing: the dry run and the write both call it, so the dry run
 * refuses what the write refuses.
 */
@DomainService
@RequiredArgsConstructor
public class ValidatePortalWriteDomainService {

    private final ValidatePortalDomainService validator;
    private final PortalCrudService portalCrudService;
    private final PortalNavigationSyncDomainService portalNavigationSyncDomainService;
    private final ThemeCrudService themeCrudService;

    public record Input(AuditInfo auditInfo, PortalId portalId, PortalNavigationStructure structure, String activeThemeHrid) {}

    /** What the checks found, so that the write does not look it up again. */
    public record Validated(
        ValidatePortalDomainService.Input sanitized,
        Optional<Portal> existing,
        String activeThemeId,
        Optional<Theme> themeToActivate
    ) {
        public PortalNavigationStructure previouslyPersisted() {
            return existing.map(Portal::getNavigationStructure).orElseGet(PortalNavigationStructure::empty);
        }

        public String currentActiveThemeId() {
            return existing.map(Portal::getActiveThemeId).orElse(null);
        }
    }

    /** The validator's errors; once it accepts, the checks against the stored portal, its navigation and themes, which throw. */
    public Validator.Result<Validated> validate(Input input) {
        var validation = validator.validateAndSanitize(
            new ValidatePortalDomainService.Input(input.auditInfo(), input.portalId(), input.structure())
        );
        var errors = validation.errors().orElseGet(List::of);
        if (validation.severe().isPresent()) {
            return Validator.Result.ofErrors(errors);
        }

        var sanitized = validation.value().orElseThrow(() -> new ValidationDomainException("Unable to sanitize portal"));
        var existing = portalCrudService.findByIdAndEnvironmentId(sanitized.portalId(), input.auditInfo().environmentId());
        var activeThemeId = input.activeThemeHrid() == null
            ? null
            : HRIDToUUID.portalTheme().context(input.auditInfo()).hrid(input.activeThemeHrid()).id();
        portalNavigationSyncDomainService.validateForConflicts(
            input.auditInfo(),
            sanitized.portalId(),
            existing.map(Portal::getNavigationStructure).orElseGet(PortalNavigationStructure::empty),
            sanitized.structure()
        );
        var themeToActivate = findThemeToActivate(input, activeThemeId, existing.map(Portal::getActiveThemeId).orElse(null));
        return Validator.Result.ofBoth(new Validated(sanitized, existing, activeThemeId, themeToActivate), errors);
    }

    /** The declared theme, when it is not the active one already. */
    private Optional<Theme> findThemeToActivate(Input input, String activeThemeId, String currentActiveThemeId) {
        if (activeThemeId == null || activeThemeId.equals(currentActiveThemeId)) {
            return Optional.empty();
        }
        return Optional.of(
            themeCrudService
                .findByIdAndEnvironmentId(activeThemeId, input.auditInfo().environmentId())
                .orElseThrow(() -> new ThemeNotFoundException(input.activeThemeHrid()))
        );
    }
}
