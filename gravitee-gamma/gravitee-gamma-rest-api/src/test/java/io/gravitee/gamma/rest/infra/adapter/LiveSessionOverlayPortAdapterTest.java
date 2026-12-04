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
package io.gravitee.gamma.rest.infra.adapter;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.TEN_MINUTES;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import inmemory.EventCrudInMemory;
import inmemory.EventLatestCrudInMemory;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventPublicationDomainService;
import io.gravitee.apim.core.generic_event.domain_service.GenericEventWriterDomainService;
import io.gravitee.apim.core.generic_event.model.GenericEvent;
import io.gravitee.apim.core.json.JsonProcessingException;
import io.gravitee.apim.core.json.JsonSerializer;
import io.gravitee.apim.infra.adapter.GraviteeJacksonMapper;
import io.gravitee.apim.infra.json.jackson.JacksonJsonSerializer;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.rest.api.model.EventType;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Publishes through the production writer, so what is asserted is the row the gateways read. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionOverlayPortAdapterTest {

    private static final String KIND = "runtime-overlay.tracing";
    private static final Instant EXPIRES_AT = NOW.plusMillis(TEN_MINUTES);

    private final EventCrudInMemory history = new EventCrudInMemory();
    private final EventLatestCrudInMemory latest = new EventLatestCrudInMemory();
    private final LiveSessionOverlayPortAdapter adapter = adapter(new JacksonJsonSerializer());

    @Test
    void should_publish_the_session_for_the_gateways_of_its_environment() {
        // Given
        var session = aLiveSession().build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        var event = publishedEvent();
        assertSoftly(softly -> {
            softly.assertThat(event.getType()).isEqualTo(EventType.PUBLISH_GENERIC_EVENT);
            softly.assertThat(event.getId()).isEqualTo(GenericEvent.latestEventId(ENVIRONMENT_ID, KIND, SESSION_ID));
            softly.assertThat(event.getEnvironments()).containsExactly(ENVIRONMENT_ID);
            softly.assertThat(event.getProperties()).containsEntry(Event.EventProperties.GENERIC_EVENT_KIND, KIND);
            softly.assertThat(event.getProperties()).containsEntry(Event.EventProperties.USER, USER_ID);
        });
    }

    @Test
    void should_describe_the_session_in_the_envelope_the_gateways_read() throws Exception {
        // Given
        var session = aLiveSession().build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        var envelope = publishedEnvelope();
        assertSoftly(softly -> {
            softly.assertThat(envelope.path("kind").asText()).isEqualTo(KIND);
            softly.assertThat(envelope.path("id").asText()).isEqualTo(SESSION_ID);
            softly.assertThat(envelope.path("environmentId").asText()).isEqualTo(ENVIRONMENT_ID);
            softly.assertThat(envelope.path("organizationId").asText()).isEqualTo(ORGANIZATION_ID);
        });
    }

    @Test
    void should_publish_the_api_the_body_capture_and_the_filters_sorted() throws Exception {
        // Given
        var session = aLiveSession()
            .includeBodies(true)
            .filters(new LiveSession.Filters(Set.of("POST", "GET"), Set.of("/pets", "/orders", "/admin"), Set.of(502, 500)))
            .build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        assertThat(publishedEnvelope().get("payload")).hasToString(
            ("{'apiId':'%s','includeBodies':true,'methods':['GET','POST'],'paths':['/admin','/orders','/pets'],'statuses':[500,502]}").formatted(
                API_ID
            ).replace('\'', '"')
        );
    }

    @Test
    void should_publish_three_empty_lists_for_a_session_that_filters_nothing() throws Exception {
        // Given
        var session = aLiveSession().includeBodies(false).filters(LiveSession.Filters.none()).build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        assertThat(publishedEnvelope().get("payload")).hasToString(
            ("{'apiId':'%s','includeBodies':false,'methods':[],'paths':[],'statuses':[]}").formatted(API_ID).replace('\'', '"')
        );
    }

    /** A gateway keeps an overlay without an expiry until it is withdrawn. */
    @Test
    void should_make_the_event_expire_with_the_session() throws Exception {
        // Given
        var session = aLiveSession().build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        var event = publishedEvent();
        var envelope = publishedEnvelope();
        assertSoftly(softly -> {
            softly.assertThat(event.getExpiresAt()).as("row").isEqualTo(EXPIRES_AT.atZone(ZoneOffset.UTC));
            softly.assertThat(envelope.path("expiresAt").asText()).as("envelope").isEqualTo(EXPIRES_AT.toString());
        });
    }

    @Test
    void should_keep_the_session_out_of_the_deployment_history() {
        // Given
        var session = aLiveSession().build();

        // When
        adapter.publish(session, anAuditInfo());

        // Then
        assertThat(history.storage()).isEmpty();
    }

    @Test
    void should_report_a_payload_it_cannot_write() {
        // Given
        var failure = new JsonProcessingException("unwritable", new IllegalStateException());
        var failing = adapter(object -> {
            throw failure;
        });

        // When
        var thrown = catchThrowable(() -> failing.publish(aLiveSession().build(), anAuditInfo()));

        // Then
        assertThat(thrown).isInstanceOf(TechnicalDomainException.class).hasMessageContaining(SESSION_ID).hasCause(failure);
        assertThat(latest.storage()).isEmpty();
    }

    /** The row the gateways read: its new type withdraws the overlay its publication made them apply. */
    @Test
    void should_withdraw_the_session_on_the_row_of_its_publication() {
        // Given
        var session = aLiveSession().build();
        adapter.publish(session, anAuditInfo());

        // When
        adapter.withdraw(session, anAuditInfo());

        // Then
        assertThat(latest.storage())
            .singleElement()
            .satisfies(event ->
                assertSoftly(softly -> {
                    softly.assertThat(event.getType()).isEqualTo(EventType.UNPUBLISH_GENERIC_EVENT);
                    softly.assertThat(event.getId()).isEqualTo(GenericEvent.latestEventId(ENVIRONMENT_ID, KIND, SESSION_ID));
                    softly.assertThat(event.getEnvironments()).containsExactly(ENVIRONMENT_ID);
                    softly.assertThat(event.getProperties()).containsEntry(Event.EventProperties.USER, USER_ID);
                })
            );
    }

    @Test
    void should_keep_the_withdrawal_out_of_the_deployment_history() {
        // Given
        var session = aLiveSession().build();
        adapter.publish(session, anAuditInfo());

        // When
        adapter.withdraw(session, anAuditInfo());

        // Then
        assertThat(history.storage()).isEmpty();
    }

    @Test
    void should_report_a_payload_it_cannot_write_for_a_withdrawal() {
        // Given
        var failure = new JsonProcessingException("unwritable", new IllegalStateException());
        var failing = adapter(object -> {
            throw failure;
        });

        // When
        var thrown = catchThrowable(() -> failing.withdraw(aLiveSession().build(), anAuditInfo()));

        // Then
        assertThat(thrown).isInstanceOf(TechnicalDomainException.class).hasMessageContaining(SESSION_ID).hasCause(failure);
        assertThat(latest.storage()).isEmpty();
    }

    private LiveSessionOverlayPortAdapter adapter(JsonSerializer jsonSerializer) {
        var mapper = GraviteeJacksonMapper.getInstance();
        return new LiveSessionOverlayPortAdapter(
            new GenericEventPublicationDomainService(new GenericEventWriterDomainService(history, latest, mapper), mapper),
            jsonSerializer
        );
    }

    private Event publishedEvent() {
        assertThat(latest.storage()).hasSize(1);
        return latest.storage().getFirst();
    }

    private JsonNode publishedEnvelope() throws Exception {
        return GraviteeJacksonMapper.getInstance().readTree(publishedEvent().getPayload());
    }
}
