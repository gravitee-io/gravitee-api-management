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
package io.gravitee.gateway.handlers.api.manager.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.handlers.api.manager.DeployedApprovalState;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApprovalStateReaderTest {

    private static final String STATE = """
        {"approvalRequestId":"%s","environmentId":"%s","apiId":"%s","ruleId":"%s","ruleUpdatedAt":"2026-11-01T10:00:00Z",
         "openKey":"key","status":"%s","createdAt":"2026-11-02T09:55:00Z","keepUntil":"2026-11-02T10:30:00Z",
         "updatedAt":"2026-11-02T09:55:00Z"%s}
        """;
    private static final String GRANT = """
        ,"grant":{"scope":"ONCE","caller":{"applicationId":"%s"},"argumentsDigest":"abc"}
        """;

    private static final String DETAILS = """
        ,"reason":"needs a manager",
         "grant":{"scope":"TIMED","coversUntil":"2026-11-02T10:25:00Z","caller":{"applicationId":"app-1","subject":"alice"},"argumentsDigest":"abc"},
         "executor":{"nodeId":"node-1","leaseId":"lease-1","leaseUntil":"2026-11-02T10:01:00Z"}
        """;

    private final ApprovalStateReader reader = new ApprovalStateReader(new ObjectMapper());

    @Test
    void should_share_the_repeated_ids_of_states_read_from_different_events() {
        DeployedApprovalState first = reader.read(event("ar-1", "env-1", "api-1", "rule-1", "PENDING", "app-1"));
        DeployedApprovalState second = reader.read(event("ar-2", "env-1", "api-1", "rule-1", "PENDING", "app-1"));

        assertThat(second.environmentId()).isSameAs(first.environmentId());
        assertThat(second.apiId()).isSameAs(first.apiId());
        assertThat(second.ruleId()).isSameAs(first.ruleId());
        assertThat(second.status()).isSameAs(first.status());
        assertThat(second.grant().applicationId()).isSameAs(first.grant().applicationId());
    }

    @Test
    void should_keep_every_value_correct_when_distinct_values_outnumber_what_is_shared() {
        for (int i = 0; i < 20_000; i++) {
            String api = "api-" + i;
            DeployedApprovalState state = reader.read(event("ar-" + i, "env-1", api, "rule-" + i, "PENDING", "app-" + i));

            assertThat(state.apiId()).isEqualTo(api);
            assertThat(state.ruleId()).isEqualTo("rule-" + i);
            assertThat(state.grant().applicationId()).isEqualTo("app-" + i);
        }
        DeployedApprovalState early = reader.read(event("ar-x", "env-1", "api-0", "rule-0", "PENDING", "app-0"));
        DeployedApprovalState again = reader.read(event("ar-y", "env-1", "api-0", "rule-0", "PENDING", "app-0"));

        assertThat(early.apiId()).isEqualTo("api-0");
        assertThat(again.apiId()).isSameAs(early.apiId());
    }

    @Test
    void should_not_share_a_value_longer_than_an_id_can_reasonably_be() {
        String longId = "a".repeat(129);

        DeployedApprovalState first = reader.read(event("ar-1", "env-1", longId, "rule-1", "PENDING", "app-1"));
        DeployedApprovalState second = reader.read(event("ar-2", "env-1", longId, "rule-1", "PENDING", "app-1"));

        assertThat(first.apiId()).isEqualTo(longId);
        assertThat(second.apiId()).isEqualTo(longId).isNotSameAs(first.apiId());
    }

    @Test
    void should_read_a_state_without_a_grant() {
        DeployedApprovalState state = reader.read(event("ar-1", "env-1", "api-1", "rule-1", "PENDING", null));

        assertThat(state.grant()).isNull();
        assertThat(state.apiId()).isEqualTo("api-1");
    }

    @Test
    void should_share_the_scope_subject_node_and_reason_of_states_read_from_different_events() {
        DeployedApprovalState first = reader.read(detailedEvent("ar-1"));
        DeployedApprovalState second = reader.read(detailedEvent("ar-2"));

        assertThat(second.reason()).isEqualTo("needs a manager").isSameAs(first.reason());
        assertThat(second.grant().scope()).isEqualTo("TIMED").isSameAs(first.grant().scope());
        assertThat(second.grant().subject()).isEqualTo("alice").isSameAs(first.grant().subject());
        assertThat(second.executor().nodeId()).isEqualTo("node-1").isSameAs(first.executor().nodeId());
    }

    @Test
    void should_hold_the_id_of_the_event_it_was_read_from() {
        GenericEvent event = event("ar-1", "env-1", "api-1", "rule-1", "PENDING", null);

        assertThat(reader.read(event).id()).isSameAs(event.id());
    }

    @Test
    void should_reject_an_event_whose_id_is_not_the_one_of_its_payload() {
        String payload = STATE.formatted("ar-1", "env-1", "api-1", "rule-1", "PENDING", "");
        GenericEvent mismatched = new GenericEvent(
            "approval.state",
            "ar-2",
            "env-1",
            "org-1",
            Instant.parse("2026-11-02T10:30:00Z"),
            Instant.parse("2026-11-02T09:55:00Z"),
            payload
        );

        assertThatThrownBy(() -> reader.read(mismatched)).isInstanceOf(UnreadableApprovalEventException.class);
    }

    private static GenericEvent detailedEvent(String id) {
        String payload = STATE.formatted(id, "env-1", "api-1", "rule-1", "APPROVED", DETAILS);
        return new GenericEvent(
            "approval.state",
            id,
            "env-1",
            "org-1",
            Instant.parse("2026-11-02T10:30:00Z"),
            Instant.parse("2026-11-02T09:55:00Z"),
            payload
        );
    }

    private static GenericEvent event(String id, String env, String api, String rule, String status, String applicationId) {
        String payload = STATE.formatted(id, env, api, rule, status, applicationId == null ? "" : GRANT.formatted(applicationId).strip());
        return new GenericEvent(
            "approval.state",
            id,
            env,
            "org-1",
            Instant.parse("2026-11-02T10:30:00Z"),
            Instant.parse("2026-11-02T09:55:00Z"),
            payload
        );
    }
}
