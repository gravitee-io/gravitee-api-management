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
package io.gravitee.apim.integration.tests.runtimeoverlay;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayKinds;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;

/**
 * The registry of a started gateway, fed by its generic event manager.
 */
@GatewayTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuntimeOverlayRegistryIntegrationTest extends AbstractGatewayTest {

    private RuntimeOverlayRegistry registry;

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        super.setApplicationContext(applicationContext);
        registry = applicationContext.getBean(RuntimeOverlayRegistry.class);
    }

    @Test
    void should_return_a_published_tracing_overlay() {
        // Given
        var event = tracing("session-published", "api-1", Instant.now());

        // When
        deployGenericEvent(event);

        // Then
        assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).containsExactly(
            new RuntimeOverlay<>("session-published", new TracingPayload("api-1"))
        );
    }

    @Test
    void should_move_an_overlay_whose_api_changes() {
        // Given
        var publishedAt = Instant.now();
        deployGenericEvent(tracing("session-moved", "api-1", publishedAt));

        // When
        deployGenericEvent(tracing("session-moved", "api-2", publishedAt.plusSeconds(1)));

        // Then
        assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        assertThat(registry.findActive("api-2", RuntimeOverlayKinds.TRACING)).containsExactly(
            new RuntimeOverlay<>("session-moved", new TracingPayload("api-2"))
        );
    }

    @Test
    void should_drop_an_undeployed_overlay() {
        // Given
        var event = tracing("session-undeployed", "api-1", Instant.now());
        deployGenericEvent(event);

        // When
        undeployGenericEvent(event);

        // Then
        assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
    }

    private static GenericEvent tracing(String id, String apiId, Instant updatedAt) {
        return new GenericEvent(
            TracingPayload.KIND,
            id,
            "DEFAULT",
            "DEFAULT",
            updatedAt.plus(Duration.ofHours(1)),
            updatedAt,
            "{\"apiId\":\"" + apiId + "\"}"
        );
    }
}
