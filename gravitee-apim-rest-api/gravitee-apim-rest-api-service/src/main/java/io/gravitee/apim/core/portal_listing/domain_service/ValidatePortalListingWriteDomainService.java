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
package io.gravitee.apim.core.portal_listing.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.portal_listing.model.PortalListing;
import io.gravitee.apim.core.validation.Validator;
import java.util.List;
import lombok.RequiredArgsConstructor;

/**
 * Every check an Automation API portal listing write runs, without writing: the dry run and the write both call it, so the
 * dry run refuses what the write refuses.
 */
@DomainService
@RequiredArgsConstructor
public class ValidatePortalListingWriteDomainService {

    private final ValidatePortalListingDomainService validator;
    private final PortalListingSyncDomainService syncDomainService;

    /** The validator's errors; once it accepts, the conflicts with the portal's navigation, which throw. */
    public Validator.Result<PortalListing> validate(ValidatePortalListingDomainService.Input input) {
        var validation = validator.validateAndSanitize(input);
        var errors = validation.errors().orElseGet(List::of);
        if (validation.severe().isPresent()) {
            return Validator.Result.ofErrors(errors);
        }

        var sanitized = validation.value().orElseThrow(() -> new ValidationDomainException("Unable to sanitize portal listing"));
        var listing = PortalListing.of(
            sanitized.listingId(),
            input.auditInfo().environmentId(),
            input.auditInfo().organizationId(),
            sanitized.portalId(),
            sanitized.apis() == null ? List.of() : sanitized.apis()
        );
        syncDomainService.validateForConflicts(input.auditInfo(), sanitized.portalId(), listing);
        return Validator.Result.ofBoth(listing, errors);
    }
}
