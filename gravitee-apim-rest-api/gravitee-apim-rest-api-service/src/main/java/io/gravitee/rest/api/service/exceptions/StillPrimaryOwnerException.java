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
package io.gravitee.rest.api.service.exceptions;

import static java.lang.String.valueOf;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import java.util.HashMap;
import java.util.Map;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
public class StillPrimaryOwnerException extends AbstractManagementException {

    private final long apiCount;
    private final long applicationCount;
    private final long apiProductCount;
    private final long integrationCount;
    private final long clusterCount;
    private final ApiPrimaryOwnerMode primaryOwnerMode;

    public StillPrimaryOwnerException(long apiCount, long applicationCount) {
        this(apiCount, applicationCount, 0, 0, 0);
    }

    public StillPrimaryOwnerException(
        long apiCount,
        long applicationCount,
        long apiProductCount,
        long integrationCount,
        long clusterCount
    ) {
        this.apiCount = apiCount;
        this.applicationCount = applicationCount;
        this.apiProductCount = apiProductCount;
        this.integrationCount = integrationCount;
        this.clusterCount = clusterCount;
        this.primaryOwnerMode = ApiPrimaryOwnerMode.USER;
    }

    public StillPrimaryOwnerException(long apiCount, ApiPrimaryOwnerMode primaryOwnerMode) {
        this.apiCount = apiCount;
        this.applicationCount = 0;
        this.apiProductCount = 0;
        this.integrationCount = 0;
        this.clusterCount = 0;
        this.primaryOwnerMode = primaryOwnerMode;
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.BAD_REQUEST_400;
    }

    @Override
    public String getMessage() {
        String message = "The " + primaryOwnerMode.name().toLowerCase() + " is still primary owner of '" + apiCount + "' APIs";
        if (ApiPrimaryOwnerMode.USER == primaryOwnerMode) {
            message += " and '" + applicationCount + "' Applications.";
        }
        if (apiProductCount + integrationCount + clusterCount > 0) {
            message +=
                " It is also primary owner of '" +
                apiProductCount +
                "' API products, '" +
                integrationCount +
                "' integrations and '" +
                clusterCount +
                "' clusters.";
        }
        return message;
    }

    @Override
    public String getTechnicalCode() {
        return primaryOwnerMode.name().toLowerCase() + ".notDeletable";
    }

    @Override
    public Map<String, String> getParameters() {
        Map<String, String> parameters = new HashMap<>();
        parameters.put("apiCount", valueOf(apiCount));
        parameters.put("applicationCount", valueOf(applicationCount));
        parameters.put("primaryOwnerMode", primaryOwnerMode.name());
        // Only when set, so the parameters of the API and application case stay as they were.
        if (apiProductCount + integrationCount + clusterCount > 0) {
            parameters.put("apiProductCount", valueOf(apiProductCount));
            parameters.put("integrationCount", valueOf(integrationCount));
            parameters.put("clusterCount", valueOf(clusterCount));
        }
        return parameters;
    }
}
