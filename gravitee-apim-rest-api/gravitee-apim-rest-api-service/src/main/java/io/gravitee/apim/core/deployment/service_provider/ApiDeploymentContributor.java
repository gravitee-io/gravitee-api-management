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
 * What a module contributes to the deployments of the v4 HTTP APIs it manages, part by part. Each part is a method
 * answering empty when the contributor has nothing to say for the API, which is the default: a contributor implements
 * only the parts it manages, and every other API is deployed as the store holds it.
 *
 * <p>Implementations are collected from the Spring context, including the ones a Gamma module registers.
 *
 * @author GraviteeSource Team
 */
public interface ApiDeploymentContributor {
    /**
     * The plans the gateways are given for the API, on every deployment and every start, whoever asks for it.
     *
     * <p>The answer must follow from the definition alone, its internal flow in the first place: a start deploys the last
     * published definition with the stored internal flow, and a rollback compares the answer for the current definition
     * with the answer for the restored one, refusing when they differ. At most one contributor may answer for an API.
     *
     * <p>The plans are deployed as given, whatever their status: unlike the stored ones, closed plans are not filtered
     * out. The paths that read the stored plans still do: the definition endpoint, the synchronization state, export
     * and promotion, and debug.
     *
     * @param definition the definition about to be deployed. It holds what a contributor decides on: read the store
     *     for it and every part of every deployment pays one more read.
     * @return the plans to deploy, empty when this contributor does not manage the API's plans, never {@code null}. A
     *     present list replaces the stored plans entirely, so a plan created on the API by other means never reaches
     *     the gateways.
     */
    default Optional<List<Plan>> plans(String organizationId, String environmentId, Api definition) {
        return Optional.empty();
    }
}
