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
package io.gravitee.apim.core.portal_listing.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.portal_listing.domain_service.ValidatePortalListingDomainService;
<<<<<<< HEAD
import io.gravitee.apim.core.validation.Validator;
import java.util.List;
=======
import io.gravitee.apim.core.portal_listing.domain_service.ValidatePortalListingWriteDomainService;
import io.gravitee.apim.core.validation.DryRun;
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ValidatePortalListingUseCase {

<<<<<<< HEAD
    private final ValidatePortalListingDomainService validator;
=======
    private final ValidatePortalListingWriteDomainService writeValidator;
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))

    public CreateOrUpdatePortalListingUseCase.Output execute(CreateOrUpdatePortalListingUseCase.Input input) {
        var errors = DryRun.errorsOf(() ->
            writeValidator.validate(
                new ValidatePortalListingDomainService.Input(input.auditInfo(), input.listingId(), input.portalId(), input.apis())
            )
        );
<<<<<<< HEAD
        List<Validator.Error> errors = result.errors().orElseGet(List::of);
=======
>>>>>>> f15abe0 (fix(automation): report in the dry run what a portal listing write refuses (GKO-3518))
        return new CreateOrUpdatePortalListingUseCase.Output(input.listingId(), errors);
    }
}
