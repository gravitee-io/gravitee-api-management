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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.parameters.Key.APPLICATION_DEFAULT_APPLICATION_ENABLED;

import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class DefaultApplicationCreationPolicy {

    private final boolean installationValue;
    private final ParameterService parameterService;

    public DefaultApplicationCreationPolicy(
        @Value("${user.login.defaultApplication:true}") boolean installationValue,
        ParameterService parameterService
    ) {
        this.installationValue = installationValue;
        this.parameterService = parameterService;
    }

    public boolean isLockedByInstallation() {
        return !installationValue;
    }

    // ParameterService.find memoizes by key for the whole request, which would give every environment the first one's value.
    public boolean isEnabledIn(ExecutionContext environmentContext) {
        if (isLockedByInstallation()) {
            return false;
        }
        return parameterService
            .findAll(
                environmentContext,
                APPLICATION_DEFAULT_APPLICATION_ENABLED,
                Boolean::parseBoolean,
                environmentContext.getEnvironmentId(),
                ParameterReferenceType.ENVIRONMENT
            )
            .stream()
            .findFirst()
            .orElse(Boolean.parseBoolean(APPLICATION_DEFAULT_APPLICATION_ENABLED.defaultValue()));
    }
}
