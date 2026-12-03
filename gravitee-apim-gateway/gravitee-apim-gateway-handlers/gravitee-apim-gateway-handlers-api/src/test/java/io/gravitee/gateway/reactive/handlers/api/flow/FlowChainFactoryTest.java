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
package io.gravitee.gateway.reactive.handlers.api.flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.platform.organization.manager.OrganizationManager;
import io.gravitee.gateway.reactive.core.tracing.TracingHook;
import io.gravitee.gateway.reactive.handlers.api.flow.resolver.FlowResolverFactory;
import io.gravitee.gateway.reactive.platform.organization.policy.OrganizationPolicyChainFactoryManager;
import io.gravitee.gateway.reactor.ReactableApi;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FlowChainFactoryTest {

    private final FlowChainFactory cut = new FlowChainFactory(
        mock(OrganizationPolicyChainFactoryManager.class),
        mock(OrganizationManager.class),
        mock(FlowResolverFactory.class)
    );

    @Test
    void should_add_the_flow_tracing_hook_to_the_organization_chain_when_the_tracing_context_is_instrumented() {
        // When
        var chain = cut.createOrganizationFlow(mock(ReactableApi.class), TracingContext.instrumented());

        // Then
        assertThat(chain).extracting("hooks").asInstanceOf(LIST).hasExactlyElementsOfTypes(TracingHook.class);
    }

    @Test
    void should_not_add_the_flow_tracing_hook_to_the_organization_chain_when_the_tracing_context_is_noop() {
        // When
        var chain = cut.createOrganizationFlow(mock(ReactableApi.class), TracingContext.noop());

        // Then
        assertThat(chain).extracting("hooks").asInstanceOf(LIST).isEmpty();
    }
}
