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
package io.gravitee.gateway.genericevent;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.handlers.api.runtimeoverlay.DefaultRuntimeOverlayRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayEventSubscriber;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayKinds;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The registry fed by the real generic event manager. In the manager's package for its constructor taking a clock, which
 * the registry shares: a registry on another clock would not prove the expiry check at lookup.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuntimeOverlayRegistryTest {

    private static final Instant NOW = Instant.parse("2026-11-30T10:00:00Z");
    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(10));
    private static final String ENV = "env-1";
    private static final String ORG = "org-1";

    private final AtomicReference<Instant> now = new AtomicReference<>(NOW);
    private final Clock clock = new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };
    private final DefaultGenericEventManager genericEventManager = new DefaultGenericEventManager(clock);
    private final DefaultRuntimeOverlayRegistry registry = new DefaultRuntimeOverlayRegistry(clock, List.of(), apiId -> null);

    @BeforeEach
    void subscribe() {
        genericEventManager.subscribe("runtime-overlay", new RuntimeOverlayEventSubscriber(registry, new ObjectMapper()));
    }

    @Nested
    class Publication {

        @Test
        void should_return_a_published_tracing_overlay_for_its_api() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            var overlays = registry.findActive("api-1", RuntimeOverlayKinds.TRACING);

            // Then
            assertThat(overlays).containsExactly(new RuntimeOverlay<>("session-1", new TracingPayload("api-1")));
        }

        @Test
        void should_return_nothing_for_another_api() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            var overlays = registry.findActive("api-2", RuntimeOverlayKinds.TRACING);

            // Then
            assertThat(overlays).isEmpty();
        }

        @Test
        void should_return_every_overlay_of_the_same_api() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));
            publish(tracing("session-2", "{\"apiId\":\"api-1\"}", NOW));

            // When
            var overlays = registry.findActive("api-1", RuntimeOverlayKinds.TRACING);

            // Then
            assertThat(overlays).containsExactlyInAnyOrder(
                new RuntimeOverlay<>("session-1", new TracingPayload("api-1")),
                new RuntimeOverlay<>("session-2", new TracingPayload("api-1"))
            );
        }

        @Test
        void should_ignore_an_unknown_kind_under_the_prefix() {
            // Given
            publish(new GenericEvent("runtime-overlay.other", "session-1", ENV, ORG, EXPIRES_AT, NOW, "{\"apiId\":\"api-1\"}"));

            // When
            var overlays = registry.findActive("api-1", RuntimeOverlayKinds.TRACING);

            // Then
            assertThat(overlays).isEmpty();
        }
    }

    @Nested
    class Replay {

        @Test
        void should_feed_a_late_subscriber_with_the_overlays_held() {
            // Given
            var manager = new DefaultGenericEventManager(clock);
            var lateRegistry = new DefaultRuntimeOverlayRegistry(clock, List.of(), apiId -> null);
            manager.upsert(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));
            manager.commit();

            // When
            manager.subscribe("runtime-overlay", new RuntimeOverlayEventSubscriber(lateRegistry, new ObjectMapper()));

            // Then
            assertThat(lateRegistry.findActive("api-1", RuntimeOverlayKinds.TRACING)).containsExactly(
                new RuntimeOverlay<>("session-1", new TracingPayload("api-1"))
            );
        }
    }

    @Nested
    class Update {

        @Test
        void should_replace_the_end_of_window_of_an_overlay() {
            // Given
            var shortenedExpiresAt = NOW.plus(Duration.ofMinutes(5));
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(
                new GenericEvent(
                    TracingPayload.KIND,
                    "session-1",
                    ENV,
                    ORG,
                    shortenedExpiresAt,
                    NOW.plusSeconds(1),
                    "{\"apiId\":\"api-1\"}"
                )
            );

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).containsExactly(
                new RuntimeOverlay<>("session-1", new TracingPayload("api-1"))
            );
            now.set(shortenedExpiresAt);
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_move_an_overlay_whose_api_changes() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(tracing("session-1", "{\"apiId\":\"api-2\"}", NOW.plusSeconds(1)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
            assertThat(registry.findActive("api-2", RuntimeOverlayKinds.TRACING)).containsExactly(
                new RuntimeOverlay<>("session-1", new TracingPayload("api-2"))
            );
        }
    }

    @Nested
    class Removal {

        @Test
        void should_drop_a_removed_overlay() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            genericEventManager.remove(ENV, TracingPayload.KIND, "session-1");

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_keep_the_other_overlays_of_the_api() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));
            publish(tracing("session-2", "{\"apiId\":\"api-1\"}", NOW));

            // When
            genericEventManager.remove(ENV, TracingPayload.KIND, "session-1");

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).containsExactly(
                new RuntimeOverlay<>("session-2", new TracingPayload("api-1"))
            );
        }
    }

    @Nested
    class Expiry {

        @Test
        void should_hide_an_expired_overlay_before_its_removal() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            now.set(EXPIRES_AT);

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_return_an_overlay_until_it_expires() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            now.set(EXPIRES_AT.minusMillis(1));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).hasSize(1);
        }

        @Test
        void should_never_expire_an_overlay_without_end_of_window() {
            // Given
            publish(new GenericEvent(TracingPayload.KIND, "session-1", ENV, ORG, null, NOW, "{\"apiId\":\"api-1\"}"));

            // When
            now.set(NOW.plus(Duration.ofDays(365)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).hasSize(1);
        }
    }

    @Nested
    class Unreadable_payload {

        @Test
        void should_ignore_invalid_json() {
            // Given
            publish(tracing("session-1", "{not json", NOW));

            // When
            var overlays = registry.findActive("api-1", RuntimeOverlayKinds.TRACING);

            // Then
            assertThat(overlays).isEmpty();
        }

        @Test
        void should_drop_the_held_version_on_invalid_json() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(tracing("session-1", "{not json", NOW.plusSeconds(1)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_drop_the_held_version_on_a_missing_api_id() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(tracing("session-1", "{}", NOW.plusSeconds(1)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_drop_the_held_version_on_a_blank_api_id() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(tracing("session-1", "{\"apiId\":\" \"}", NOW.plusSeconds(1)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }

        @Test
        void should_drop_the_held_version_on_a_null_payload() {
            // Given
            publish(tracing("session-1", "{\"apiId\":\"api-1\"}", NOW));

            // When
            publish(tracing("session-1", null, NOW.plusSeconds(1)));

            // Then
            assertThat(registry.findActive("api-1", RuntimeOverlayKinds.TRACING)).isEmpty();
        }
    }

    private void publish(GenericEvent event) {
        genericEventManager.upsert(event);
        genericEventManager.commit();
    }

    private static GenericEvent tracing(String id, String payload, Instant updatedAt) {
        return new GenericEvent(TracingPayload.KIND, id, ENV, ORG, EXPIRES_AT, updatedAt, payload);
    }
}
