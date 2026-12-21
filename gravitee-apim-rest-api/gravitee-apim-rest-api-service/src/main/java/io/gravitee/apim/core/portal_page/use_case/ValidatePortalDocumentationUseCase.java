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
import io.gravitee.apim.core.portal_page.domain_service.ValidatePortalDocumentationWriteDomainService;
import io.gravitee.apim.core.portal_page.exception.DocumentationPortalNotFoundException;
import io.gravitee.apim.core.validation.DryRun;
import java.util.List;
import lombok.RequiredArgsConstructor;

@UseCase
@RequiredArgsConstructor
public class ValidatePortalDocumentationUseCase {

    private final ValidatePortalDocumentationWriteDomainService writeValidator;

    public CreateOrUpdatePortalDocumentationUseCase.Output execute(CreateOrUpdatePortalDocumentationUseCase.Input input) {
        var result = DryRun.resultOf(() -> writeValidator.validate(input.toValidation()), DocumentationPortalNotFoundException.class);
        return new CreateOrUpdatePortalDocumentationUseCase.Output(
            input.portalPageContentId(),
            result.errors().orElseGet(List::of),
            result
                .value()
                .map(ValidatePortalDocumentationWriteDomainService.Validated::openApiConfiguration)
                .orElseGet(() -> writeValidator.configurationFor(input.toValidation().declared(), result.severe().isEmpty()))
        );
    }
}
