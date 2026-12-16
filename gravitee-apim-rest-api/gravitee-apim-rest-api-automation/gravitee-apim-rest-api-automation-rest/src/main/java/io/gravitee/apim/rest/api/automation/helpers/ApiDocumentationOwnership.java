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
package io.gravitee.apim.rest.api.automation.helpers;

import io.gravitee.apim.core.portal_page.model.PortalPageContent;
import io.gravitee.apim.rest.api.automation.exception.HRIDNotFoundException;
import java.util.Optional;

/**
 * An API page id is derived from the API hrid string of the URL, so an API created before the Automation API, named by its
 * id, and an API whose hrid is that same string reach the same page id. A page stays with the API it was written for: under
 * another API it is not found, as an unknown page is (GKO-3517).
 */
public final class ApiDocumentationOwnership {

    private ApiDocumentationOwnership() {}

    @SuppressWarnings("deprecation")
    public static void requireOwnedBy(Optional<PortalPageContent<?>> page, String apiId, String docHrid) {
        page
            .map(PortalPageContent::getAutomationMetadata)
            .filter(metadata -> !apiId.equals(metadata.referenceId()))
            .ifPresent(metadata -> {
                throw new HRIDNotFoundException(docHrid);
            });
    }
}
