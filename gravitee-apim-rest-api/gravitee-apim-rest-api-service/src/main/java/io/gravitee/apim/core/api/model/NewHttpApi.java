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
package io.gravitee.apim.core.api.model;

import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.failover.Failover;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.listener.Listener;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

@EqualsAndHashCode(callSuper = true)
@Data
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Setter(lombok.AccessLevel.NONE)
public class NewHttpApi extends AbstractNewApi {

    /**
     * Optional caller-supplied API id; null lets the platform generate one. Lets id-deterministic callers — the
     * Automation API derives ids from HRIDs — create the API under the id they will resolve it by.
     */
    private String id;

    private List<Listener> listeners;

    private List<EndpointGroup> endpointGroups;

    private Analytics analytics;

    private FlowExecution flowExecution;

    @Builder.Default
    private List<Flow> flows = List.of();

    private Failover failover;

    /**
     * The flow the platform manages, created with the API so that its first deployment already runs it. A module sets
     * it; no publisher request carries it.
     */
    private Flow internalFlow;

    private Boolean allowedInApiProducts;

    /**
     * @return An instance of {@link io.gravitee.definition.model.v4.Api.ApiBuilder} based on the current state of this NewV4Api.
     */
    public io.gravitee.definition.model.v4.Api.ApiBuilder<?, ?> toApiDefinitionBuilder() {
        // Currently we can't use MapStruct in core. We will need to discuss as team if we want to introduce a rule to allow MapStruct in core.
        var builder = io.gravitee.definition.model.v4.Api.builder()
            .name(name)
            .type(type)
            .apiVersion(apiVersion)
            .definitionVersion(definitionVersion)
            .analytics(analytics)
            .tags(tags)
            .listeners(listeners)
            .endpointGroups(endpointGroups)
            .flows(flows)
            .internalFlow(internalFlow)
            .flowExecution(flowExecution)
            .failover(failover)
            .allowedInApiProducts(allowedInApiProducts);

        return builder;
    }
}
