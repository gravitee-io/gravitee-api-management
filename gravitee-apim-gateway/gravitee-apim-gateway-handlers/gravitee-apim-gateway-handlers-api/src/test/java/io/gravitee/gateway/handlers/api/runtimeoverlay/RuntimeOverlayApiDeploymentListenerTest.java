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
package io.gravitee.gateway.handlers.api.runtimeoverlay;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.common.event.impl.SimpleEvent;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.reactive.handlers.api.v4.Api;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.ReactorEvent;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuntimeOverlayApiDeploymentListenerTest {

    private static final RuntimeOverlayKind<Payload> KIND = new RuntimeOverlayKind<>("test", Payload.class);

    private final List<RuntimeOverlayContribution> built = new ArrayList<>();
    private final List<RuntimeOverlayContribution> released = new ArrayList<>();
    private final DefaultRuntimeOverlayRegistry registry = new DefaultRuntimeOverlayRegistry(
        Clock.systemUTC(),
        List.of(new RecordingContributor()),
        apiId -> null,
        Runnable::run
    );
    private final RuntimeOverlayApiDeploymentListener cut = new RuntimeOverlayApiDeploymentListener(registry);

    @Test
    void should_build_the_contributions_of_a_deployed_api() {
        // Given
        hold("api-1");
        var api = api("api-1", 1_000);

        // When
        cut.onEvent(new SimpleEvent<ReactorEvent, Reactable>(ReactorEvent.DEPLOY, api));

        // Then
        assertThat(registry.activeFor(api.getId())).containsExactlyElementsOf(built);
        assertThat(built).hasSize(1);
    }

    @Test
    void should_rebuild_the_contributions_of_an_updated_api() {
        // Given
        hold("api-1");
        cut.onEvent(new SimpleEvent<ReactorEvent, Reactable>(ReactorEvent.DEPLOY, api("api-1", 1_000)));

        // When
        cut.onEvent(new SimpleEvent<ReactorEvent, Reactable>(ReactorEvent.UPDATE, api("api-1", 2_000)));

        // Then
        assertThat(built).hasSize(2);
        assertThat(released).containsExactly(built.getFirst());
    }

    @Test
    void should_release_the_contributions_of_an_undeployed_api() {
        // Given
        hold("api-1");
        var api = api("api-1", 1_000);
        cut.onEvent(new SimpleEvent<ReactorEvent, Reactable>(ReactorEvent.DEPLOY, api));

        // When
        cut.onEvent(new SimpleEvent<ReactorEvent, Reactable>(ReactorEvent.UNDEPLOY, api));

        // Then
        assertThat(released).containsExactlyElementsOf(built);
        assertThat(registry.activeFor(api.getId())).isEmpty();
    }

    private void hold(String apiId) {
        registry.deploy("env-1", apiId, KIND, new RuntimeOverlay<>("session-1", new Payload()), Instant.now().plusSeconds(600));
    }

    private static Api api(String id, long deployedAt) {
        var definition = new io.gravitee.definition.model.v4.Api();
        definition.setId(id);
        var api = new Api(definition);
        api.setDeployedAt(new Date(deployedAt));
        return api;
    }

    record Payload() {}

    private class RecordingContributor implements RuntimeOverlayContributor<Payload, Api> {

        @Override
        public RuntimeOverlayKind<Payload> kind() {
            return KIND;
        }

        @Override
        public Class<Api> apiType() {
            return Api.class;
        }

        @Override
        public Optional<RuntimeOverlayContribution> contribute(RuntimeOverlay<Payload> overlay, Api api) {
            var contribution = new RuntimeOverlayContribution(null, Map.of("deployed-at", api.getDeployedAt().getTime()));
            built.add(contribution);
            return Optional.of(contribution);
        }

        @Override
        public void release(RuntimeOverlayContribution contribution) {
            released.add(contribution);
        }
    }
}
