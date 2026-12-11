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
package io.gravitee.apim.core.deployment.service_provider;

import io.gravitee.definition.model.v4.Api;
import io.gravitee.definition.model.v4.plan.Plan;
import java.util.List;
import java.util.Optional;

/**
 * The contributions of every {@link ApiDeploymentContributor} the platform holds, asked part by part, so a deployment
 * uses them without the core knowing which modules are installed.
 *
 * @author GraviteeSource Team
 */
public interface ApiDeploymentContributions {
    /**
     * @param definition the definition about to be deployed
     * @return the plans of the contributor that manages the API's plans, empty when none does.
     */
    Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition);
}
