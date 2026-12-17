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
package io.gravitee.apim.infra.tls_capture;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import inmemory.EventCrudInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.EventLatestQueryServiceInMemory;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventWriterDomainService;
import io.gravitee.apim.core.generic_event.model.GenericEvent;
import io.gravitee.apim.core.generic_event.use_case.PurgeGenericEventsUseCase;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureMode;
import io.gravitee.apim.core.tls_capture.model.TlsCaptureSettings;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.EventType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class GenericEventTlsCaptureSettingsProviderTest {

    private static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");

    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final EventCrudInMemory eventCrud = new EventCrudInMemory();
    private final EventLatestCrudInMemory eventLatestCrud = new EventLatestCrudInMemory();
    private final EventLatestQueryServiceInMemory eventLatestQuery = new EventLatestQueryServiceInMemory();

    private GenericEventPublicationDomainService publisher;
    private GenericEventTlsCaptureSettingsProvider provider;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneOffset.UTC));
        var writer = new GenericEventWriterDomainService(eventCrud, eventLatestCrud, objectMapper);
        publisher = new GenericEventPublicationDomainService(writer, objectMapper);
        provider = new GenericEventTlsCaptureSettingsProvider(publisher, eventLatestQuery, objectMapper);
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Test
    void should_return_default_disabled_when_nothing_was_persisted() {
        var settings = provider.findByEnvironment("DEFAULT");

        assertThat(settings.enabled()).isFalse();
        assertThat(settings.mode()).isEqualTo(TlsCaptureMode.CONTINUOUS);
        assertThat(settings.includePlainHttp()).isTrue();
        assertThat(settings.includeCertificateMetadata()).isTrue();
    }

    @Test
    void should_survive_generic_event_purge_and_restart_after_snapshot_expiry() {
        var audit = AuditInfo.builder()
            .organizationId("ORG")
            .environmentId("DEFAULT")
            .actor(AuditActor.builder().userId("ciso").build())
            .build();
        var expiresAt = NOW.plusSeconds(24 * 3600);
        var toSave = new TlsCaptureSettings(true, TlsCaptureMode.SNAPSHOT, 24, expiresAt, false, true, NOW, "ciso");

        provider.save(toSave, audit);
        assertThat(eventLatestCrud.storage()).singleElement().extracting(Event::getExpiresAt).isNull();

        eventLatestQuery.reset();
        eventLatestQuery.initWith(eventLatestCrud.storage());

        // Advance time past snapshot expiration and run the real generic-event purge use case.
        var afterExpiry = expiresAt.plusSeconds(300);
        TimeProvider.overrideClock(Clock.fixed(afterExpiry, ZoneOffset.UTC));
        var purgeUseCase = new PurgeGenericEventsUseCase(eventLatestQuery, eventLatestCrud);
        var purgeOutput = purgeUseCase.execute(new PurgeGenericEventsUseCase.Input(Duration.ofDays(7)));

        assertThat(purgeOutput.expired()).isZero();
        assertThat(eventLatestCrud.storage()).hasSize(1);

        // Fresh provider instance simulates a Management API restart reading only from events_latest.
        eventLatestQuery.reset();
        eventLatestQuery.initWith(eventLatestCrud.storage());
        var restartedProvider = new GenericEventTlsCaptureSettingsProvider(publisher, eventLatestQuery, objectMapper);
        var reloaded = restartedProvider.findByEnvironment("DEFAULT");

        assertThat(reloaded.enabled()).isTrue();
        assertThat(reloaded.isActiveAt(afterExpiry)).isFalse();
        assertThat(reloaded.mode()).isEqualTo(TlsCaptureMode.SNAPSHOT);
        assertThat(reloaded.snapshotDurationHours()).isEqualTo(24);
        assertThat(reloaded.expiresAt()).isEqualTo(expiresAt);
        assertThat(reloaded.includePlainHttp()).isFalse();
        assertThat(reloaded.includeCertificateMetadata()).isTrue();
        assertThat(reloaded.updatedBy()).isEqualTo("ciso");
        assertThat(reloaded.updatedAt()).isEqualTo(NOW);
    }

    @Test
    void should_fail_closed_when_persisted_mode_is_invalid() {
        var latestEventId = GenericEvent.latestEventId(
            "DEFAULT",
            GenericEventTlsCaptureSettingsProvider.KIND,
            GenericEventTlsCaptureSettingsProvider.EVENT_ID
        );
        var props = new EnumMap<Event.EventProperties, String>(Event.EventProperties.class);
        props.put(Event.EventProperties.GENERIC_EVENT_ID, latestEventId);
        eventLatestQuery.initWith(
            List.of(
                Event.builder()
                    .id(latestEventId)
                    .type(EventType.PUBLISH_GENERIC_EVENT)
                    .environments(Set.of("DEFAULT"))
                    .properties(props)
                    .payload("{\"payload\":{\"enabled\":true,\"mode\":\"INVALID_MODE\"}}")
                    .createdAt(NOW.atZone(ZoneOffset.UTC))
                    .updatedAt(NOW.atZone(ZoneOffset.UTC))
                    .build()
            )
        );

        var reloaded = provider.findByEnvironment("DEFAULT");

        assertThat(reloaded).isEqualTo(TlsCaptureSettings.defaultDisabled());
    }
}
