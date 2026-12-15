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
package io.gravitee.apim.core.portal.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.portal.domain_service.ValidatePortalWriteDomainService;
import io.gravitee.apim.core.theme.exception.ThemeNotFoundException;
import io.gravitee.apim.core.validation.DryRun;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ValidatePortalUseCase {

    private final ValidatePortalWriteDomainService writeValidator;

    public CreateOrUpdatePortalUseCase.Output execute(CreateOrUpdatePortalUseCase.Input input) {
        var errors = DryRun.errorsOf(
            () ->
                writeValidator.validate(
                    new ValidatePortalWriteDomainService.Input(
                        input.auditInfo(),
                        input.portal(),
                        input.structure(),
                        input.activeThemeHrid()
                    )
                ),
            ThemeNotFoundException.class
        );
        return new CreateOrUpdatePortalUseCase.Output(input.portal(), input.structure(), input.activeThemeHrid(), errors);
    }
}
