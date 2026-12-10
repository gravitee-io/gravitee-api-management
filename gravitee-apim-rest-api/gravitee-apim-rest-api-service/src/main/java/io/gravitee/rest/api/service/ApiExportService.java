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
package io.gravitee.rest.api.service;

import io.gravitee.rest.api.model.kubernetes.v1alpha1.ApiExportQuery;
import io.gravitee.rest.api.service.common.ExecutionContext;

public interface ApiExportService {
    String exportAsJson(ExecutionContext executionContext, String apiId, String exportVersion, String... filteredFields);

    /**
     * Exports the API like {@link #exportAsJson}, leaving out what the caller may not read.
     */
    String exportAsRedactedJson(
        ExecutionContext executionContext,
        String apiId,
        String exportVersion,
        Redaction redaction,
        String... filteredFields
    );

    /**
     * @param maskEncryptedValues masks the value of every encrypted property, for a caller who cannot update the API
     * @param dropPlanSecurityConfiguration keeps the security type of every plan without its definition, for a caller who cannot
     *                                      read the API gateway definition and its plans
     */
    record Redaction(boolean maskEncryptedValues, boolean dropPlanSecurityConfiguration) {}

    String exportAsCustomResourceDefinition(ExecutionContext executionContext, String apiId, ApiExportQuery exportQuery);
}
