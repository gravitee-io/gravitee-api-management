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
package io.gravitee.gateway.reactive.core.tls;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TlsCaptureEventSubscriberTest {

    private static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");

    private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);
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
            return currentTime.get();
        }
    };

    private final DefaultTlsCaptureRegistry registry = new DefaultTlsCaptureRegistry(clock, true, TlsCapturePolicy.DISABLED);
    private final TlsCaptureEventSubscriber subscriber = new TlsCaptureEventSubscriber(registry, new ObjectMapper());

    @Test
    void should_default_to_disabled_when_no_event_was_published() {
        assertThat(registry.policyFor("DEFAULT").enabled()).isFalse();
        assertThat(TlsCapturePolicy.DISABLED.includePlainHttp()).isFalse();
        assertThat(TlsCapturePolicy.DISABLED.includeCertificateMetadata()).isFalse();
    }

    @Test
    void should_enable_capture_for_the_target_environment_only() {
        subscriber.onUpsert(
            new GenericEvent(
                TlsCaptureEventSubscriber.KIND,
                "default",
                "env-a",
                "org-1",
                null,
                NOW,
                "{\"enabled\":true,\"mode\":\"CONTINUOUS\",\"includePlainHttp\":false,\"includeCertificateMetadata\":true}"
            )
        );

        var envA = registry.policyFor("env-a");
        assertThat(envA.enabled()).isTrue();
        assertThat(envA.includePlainHttp()).isFalse();
        assertThat(envA.includeCertificateMetadata()).isTrue();
        assertThat(registry.policyFor("env-b").enabled()).isFalse();
    }

    @Test
    void should_stop_capture_automatically_once_payload_snapshot_expires_even_with_enabled_default() {
        var enabledByDefault = new DefaultTlsCaptureRegistry(clock, true, TlsCapturePolicy.ENABLED_DEFAULT);
        var cut = new TlsCaptureEventSubscriber(enabledByDefault, new ObjectMapper());
        var expiresAt = NOW.plusSeconds(3600);

        cut.onUpsert(
            new GenericEvent(
                TlsCaptureEventSubscriber.KIND,
                "default",
                "DEFAULT",
                "DEFAULT",
                null,
                NOW,
                "{\"enabled\":true,\"mode\":\"SNAPSHOT\",\"includePlainHttp\":true,\"includeCertificateMetadata\":false,\"expiresAt\":\"" +
                    expiresAt +
                    "\"}"
            )
        );

        assertThat(enabledByDefault.policyFor("DEFAULT").enabled()).isTrue();
        assertThat(enabledByDefault.policyFor("DEFAULT").includeCertificateMetadata()).isFalse();

        currentTime.set(expiresAt);
        assertThat(enabledByDefault.policyFor("DEFAULT")).isEqualTo(TlsCapturePolicy.DISABLED);
    }

    @Test
    void should_override_static_enabled_default_when_event_disables_capture() {
        var enabledByDefault = new DefaultTlsCaptureRegistry(clock, true, TlsCapturePolicy.ENABLED_DEFAULT);
        var cut = new TlsCaptureEventSubscriber(enabledByDefault, new ObjectMapper());

        assertThat(enabledByDefault.policyFor("DEFAULT").enabled()).isTrue();

        cut.onUpsert(new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":false}"));

        assertThat(enabledByDefault.policyFor("DEFAULT").enabled()).isFalse();
    }

    @Test
    void should_fail_closed_on_malformed_or_invalid_mode_payload_even_with_enabled_default() {
        var enabledByDefault = new DefaultTlsCaptureRegistry(clock, true, TlsCapturePolicy.ENABLED_DEFAULT);
        var cut = new TlsCaptureEventSubscriber(enabledByDefault, new ObjectMapper());

        cut.onUpsert(new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, "{not-json"));
        assertThat(enabledByDefault.policyFor("DEFAULT")).isEqualTo(TlsCapturePolicy.DISABLED);

        cut.onUpsert(
            new GenericEvent(
                TlsCaptureEventSubscriber.KIND,
                "default",
                "DEFAULT",
                "DEFAULT",
                null,
                NOW,
                "{\"enabled\":true,\"mode\":\"BOGUS\"}"
            )
        );
        assertThat(enabledByDefault.policyFor("DEFAULT")).isEqualTo(TlsCapturePolicy.DISABLED);
    }

    @Test
    void should_restore_default_policy_when_default_event_is_removed() {
        subscriber.onUpsert(
            new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":true}")
        );
        assertThat(registry.policyFor("DEFAULT").enabled()).isTrue();

        subscriber.onRemove(new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, null));
        assertThat(registry.policyFor("DEFAULT").enabled()).isFalse();
    }

    @Test
    void should_ignore_events_with_unexpected_id_or_other_kinds() {
        subscriber.onUpsert(new GenericEvent("runtime-overlay.tracing", "default", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":true}"));
        subscriber.onUpsert(
            new GenericEvent(TlsCaptureEventSubscriber.KIND, "other-id", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":true}")
        );
        assertThat(registry.policyFor("DEFAULT").enabled()).isFalse();

        subscriber.onUpsert(
            new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":true}")
        );
        assertThat(registry.policyFor("DEFAULT").enabled()).isTrue();

        subscriber.onRemove(new GenericEvent(TlsCaptureEventSubscriber.KIND, "other-id", "DEFAULT", "DEFAULT", null, NOW, null));
        assertThat(registry.policyFor("DEFAULT").enabled()).isTrue();
    }

    @Test
    void should_stay_disabled_when_feature_flag_is_off() {
        var disabledRegistry = DefaultTlsCaptureRegistry.featureDisabled();
        var cut = new TlsCaptureEventSubscriber(disabledRegistry, new ObjectMapper());

        cut.onUpsert(new GenericEvent(TlsCaptureEventSubscriber.KIND, "default", "DEFAULT", "DEFAULT", null, NOW, "{\"enabled\":true}"));

        assertThat(disabledRegistry.policyFor("DEFAULT")).isEqualTo(TlsCapturePolicy.DISABLED);
    }
}
