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
package io.gravitee.gamma.rest.core.live_session.domain_service;

import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.API_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ENVIRONMENT_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.NOW;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.ORGANIZATION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.SESSION_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.USER_ID;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.aLiveSession;
import static io.gravitee.gamma.rest.core.live_session.LiveSessionFixtures.anAuditInfo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.gamma.rest.core.live_session.LiveSessionFixture;
import io.gravitee.gamma.rest.core.live_session.model.LiveSessionAuditEvent;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionAuditDomainServiceTest {

    private static final Instant AT = NOW.plusSeconds(60);

    private final LiveSessionFixture fixture = new LiveSessionFixture();

    @Test
    void should_audit_the_change_on_the_api_of_the_session_in_the_name_of_the_caller() {
        // Given
        var running = aLiveSession().build();
        var stopped = running.toBuilder().stoppedAt(AT).stoppedBy(USER_ID).build();

        // When
        fixture.liveSessionAudit.audit(anAuditInfo(), LiveSessionAuditEvent.LIVE_SESSION_STOPPED, running, stopped, AT);

        // Then
        assertThat(fixture.audits.storage())
            .singleElement()
            .satisfies(audit ->
                assertSoftly(softly -> {
                    softly.assertThat(audit.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
                    softly.assertThat(audit.getEnvironmentId()).isEqualTo(ENVIRONMENT_ID);
                    softly.assertThat(audit.getReferenceType()).isEqualTo(AuditEntity.AuditReferenceType.API);
                    softly.assertThat(audit.getReferenceId()).isEqualTo(API_ID);
                    softly.assertThat(audit.getEvent()).isEqualTo("LIVE_SESSION_STOPPED");
                    softly.assertThat(audit.getUser()).isEqualTo(USER_ID);
                    softly.assertThat(audit.getProperties()).isEqualTo(Map.of("LIVE_SESSION", SESSION_ID));
                    softly.assertThat(audit.getCreatedAt()).isEqualTo(AT.atZone(ZoneOffset.UTC));
                })
            );
    }

    @Test
    void should_record_only_what_changed() throws Exception {
        // Given
        var session = aLiveSession().build();

        // When
        fixture.liveSessionAudit.audit(
            anAuditInfo(),
            LiveSessionAuditEvent.LIVE_SESSION_UPDATED,
            session,
            session.toBuilder().name("Renamed").build(),
            AT
        );

        // Then
        assertThat(operations())
            .extracting(operation -> operation.path("path").asText())
            .containsExactly("/name");
    }

    @Test
    void should_audit_a_created_session_on_its_api_with_every_field_added() throws Exception {
        // Given
        var created = aLiveSession().apiId("created-api").build();

        // When
        fixture.liveSessionAudit.audit(anAuditInfo(), LiveSessionAuditEvent.LIVE_SESSION_CREATED, null, created, NOW);

        // Then
        assertThat(fixture.audits.storage().getFirst().getReferenceId()).isEqualTo("created-api");
        assertThat(operations())
            .extracting(operation -> operation.path("op").asText())
            .containsOnly("add");
    }

    @Test
    void should_audit_a_deleted_session_on_its_api_with_every_field_removed() throws Exception {
        // Given
        var deleted = aLiveSession().apiId("deleted-session-api").build();

        // When
        fixture.liveSessionAudit.audit(anAuditInfo(), LiveSessionAuditEvent.LIVE_SESSION_DELETED, deleted, null, AT);

        // Then
        assertThat(fixture.audits.storage().getFirst().getReferenceId()).isEqualTo("deleted-session-api");
        assertThat(operations())
            .extracting(operation -> operation.path("op").asText())
            .containsOnly("remove");
    }

    private List<JsonNode> operations() throws Exception {
        return new ObjectMapper().readTree(fixture.audits.storage().getFirst().getPatch()).valueStream().toList();
    }
}
