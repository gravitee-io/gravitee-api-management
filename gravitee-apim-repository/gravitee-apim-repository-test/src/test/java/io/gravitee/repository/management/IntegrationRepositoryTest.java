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
package io.gravitee.repository.management;

import static org.assertj.core.api.Assertions.*;

import io.gravitee.common.utils.UUID;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.Integration;
import io.gravitee.repository.management.model.integration.A2aWellKnownUrl;
import io.gravitee.repository.management.model.integration.IntegrationAgentState;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.Condition;
import org.junit.jupiter.api.Test;

public class IntegrationRepositoryTest extends AbstractManagementRepositoryTest {

    @Override
    protected String getTestCasesPath() {
        return "/data/integration-tests/";
    }

    @Test
    public void shouldCreate() throws TechnicalException {
        var date = new Date();
        var uuid = UUID.random().toString();
        Integration integration = creatIntegration(uuid, date);

        Integration createdIntegration = integrationRepository.create(integration);

        assertThat(createdIntegration).isEqualTo(integration);
    }

    @Test
    public void shouldThrowExceptionWhenInsertSameIdIntegration() throws TechnicalException {
        var date = new Date();
        var uuid = UUID.random().toString();
        Integration integration = creatIntegration(uuid, date);

        integrationRepository.create(integration);
        assertThatThrownBy(() -> integrationRepository.create(integration)).isInstanceOf(Exception.class);
    }

    private static Integration creatIntegration(String uuid, Date date) {
        return Integration.builder()
            .id(uuid)
            .name("my-another-integration")
            .description("test-description")
            .provider("sample-provider")
            .environmentId("my-env")
            .createdAt(date)
            .updatedAt(date)
            .groups(Set.of("group-1"))
            .build();
    }

    @Test
    public void shouldFindByEnvironmentId() throws TechnicalException {
        var integrations = integrationRepository
            .findAllByEnvironment("my-env", new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getContent();

        assertThat(integrations).hasSize(3).are(declaredInEnv("my-env"));
    }

    @Test
    public void shouldFindByEnvironmentIdAndGroups() throws TechnicalException {
        var integrations = integrationRepository
            .findAllByEnvironmentAndGroups("my-env", Set.of(), Set.of("group-1"), new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getContent();

        assertThat(integrations).hasSize(2).are(associateToGroup("group-1"));
    }

    @Test
    public void shouldFindByEnvironmentIdIds() throws TechnicalException {
        var integrations = integrationRepository
            .findAllByEnvironmentAndGroups(
                "my-env",
                Set.of("f66274c9-3d8f-44c5-a274-c93d8fb4c5f3"),
                Set.of(),
                new PageableBuilder().pageSize(10).pageNumber(0).build()
            )
            .getContent();

        assertThat(integrations).hasSize(1).are(haveId("f66274c9-3d8f-44c5-a274-c93d8fb4c5f3"));
    }

    @Test
    public void shouldReturnEmptyPageWithoutIdsNorGroups() throws TechnicalException {
        var integrations = integrationRepository
            .findAllByEnvironmentAndGroups("my-env", Set.of(), Set.of(), new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getContent();

        assertThat(integrations).isEmpty();
    }

    @Test
    public void shouldFindByEnvironmentIdAndGroupsAndIds() throws TechnicalException {
        var integrations = integrationRepository
            .findAllByEnvironmentAndGroups(
                "my-env",
                Set.of("f66274c9-3d8f-44c5-a274-c93d8fb4c5f3"),
                Set.of("group-2"),
                new PageableBuilder().pageSize(10).pageNumber(0).build()
            )
            .getContent();

        assertThat(integrations).hasSize(2).are(anyOf(haveId("f66274c9-3d8f-44c5-a274-c93d8fb4c5f3"), associateToGroup("group-2")));
    }

    @Test
    public void shouldReturnEmptyListWhenEnvironmentIdNotFound() throws TechnicalException {
        final List<Integration> integrations = integrationRepository
            .findAllByEnvironment("other-env", new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getContent();

        assertThat(integrations).isEmpty();
    }

    @Test
    public void should_get_integration_by_id() throws TechnicalException {
        var id = "f66274c9-3d8f-44c5-a274-c93d8fb4c5f3";
        var date = new Date(1_470_157_767_000L);
        var expectedIntegration = creatIntegration(id, date);

        final Optional<Integration> integration = integrationRepository.findByIntegrationId(id);

        assertThat(integration).hasValue(expectedIntegration);
    }

    @Test
    public void should_store_and_update_the_agent_state() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L))
            .toBuilder()
            .provider("solace")
            .agentState(
                IntegrationAgentState.builder()
                    .capabilities(Set.of("mtls", "identity"))
                    .identityReported(true)
                    .recordedOrganizationId("org-1")
                    .lastOrganizationId("org-2")
                    .productPlanSettings(
                        Map.of(
                            "evtapiprod-7qx2l",
                            new IntegrationAgentState.ProductPlanSetting(List.of("OAUTH2", "MTLS"), "ATTRIBUTE"),
                            "evtapiprod-9mwk4",
                            new IntegrationAgentState.ProductPlanSetting(List.of(), "UNREADABLE")
                        )
                    )
                    .brokers(
                        Map.of(
                            "evtapiprod-7qx2l",
                            List.of(
                                new IntegrationAgentState.Broker(
                                    "ms-1",
                                    "cs-1",
                                    "EXISTS",
                                    "ENABLED",
                                    "REACHABLE",
                                    new Date(1700000000000L),
                                    "vpn-1",
                                    "MISSION_CONTROL",
                                    new Date(1700000030000L)
                                ),
                                new IntegrationAgentState.Broker("ms-2", null, null, null, null, new Date(1700000060000L), null, null, null)
                            ),
                            "evtapiprod-9mwk4",
                            List.of(new IntegrationAgentState.Broker("ms-3", "cs-3", "EXISTS", "DISABLED", null, null, null, null, null)),
                            "evtapiprod-held",
                            List.of()
                        )
                    )
                    .statusSyncFailure("Status sync not started: not supported by this agent")
                    .couldNotSyncSince(new Date(1700000120000L))
                    .tokenRefused(true)
                    .selfHostedDeclarations(
                        List.of(
                            new IntegrationAgentState.SelfHostedDeclaration(
                                "ms-2",
                                "admin-1",
                                new Date(1700000120000L),
                                "Basic authentication is disabled on the Message VPN",
                                new Date(1700000180000L)
                            )
                        )
                    )
                    .build()
            )
            .build();
        integrationRepository.create(integration);

        assertThat(integrationRepository.findByIntegrationId(integration.getId())).hasValue(integration);

        var newState = integration
            .getAgentState()
            .toBuilder()
            .lastOrganizationId("org-1")
            .heldSince(new Date(1700000180000L))
            .productPlanSettings(Map.of("evtapiprod-7qx2l", new IntegrationAgentState.ProductPlanSetting(List.of("OAUTH2"), "BUILT_IN")))
            .build();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, "org-1", newState)).isTrue();

        assertThat(integrationRepository.findByIntegrationId(integration.getId())).hasValue(
            integration.toBuilder().agentState(newState.toBuilder().revision(1).build()).build()
        );
    }

    @Test
    public void should_keep_the_agent_state_on_an_update_and_the_other_fields_on_an_agent_state_update() throws TechnicalException {
        var state = IntegrationAgentState.builder()
            .capabilities(Set.of("identity"))
            .identityReported(true)
            .recordedOrganizationId("org-1")
            .build();
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L))
            .toBuilder()
            .provider("solace")
            .agentState(state)
            .build();
        integrationRepository.create(integration);

        // A rename built from a copy read before the agent connected carries no agent state
        var updated = integrationRepository.update(integration.toBuilder().name("renamed").agentState(null).build());
        assertThat(updated.getAgentState()).isEqualTo(state);
        assertThat(integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getAgentState()).isEqualTo(state);

        var newState = state.toBuilder().lastOrganizationId("org-2").build();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, "org-1", newState)).isTrue();

        assertThat(integrationRepository.findByIntegrationId(integration.getId())).hasValue(
            integration.toBuilder().name("renamed").agentState(newState.toBuilder().revision(1).build()).build()
        );
    }

    @Test
    public void should_record_the_first_organization_only_where_none_is_recorded() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L)).toBuilder().provider("solace").build();
        integrationRepository.create(integration);
        var oldAgent = IntegrationAgentState.builder().capabilities(Set.of()).build();
        var first = IntegrationAgentState.builder()
            .capabilities(Set.of("identity"))
            .identityReported(true)
            .recordedOrganizationId("org-1")
            .lastOrganizationId("org-1")
            .build();
        var other = first.toBuilder().recordedOrganizationId("org-2").lastOrganizationId("org-2").build();

        // no state yet
        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, "org-1", first)).isFalse();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, null, oldAgent)).isTrue();
        // a state without a recorded organization
        assertThat(integrationRepository.updateAgentState(integration.getId(), 1, "org-1", first)).isFalse();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 1, null, first)).isTrue();
        // a state with a recorded organization
        assertThat(integrationRepository.updateAgentState(integration.getId(), 2, null, other)).isFalse();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 2, "org-2", other)).isFalse();
        assertThat(integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getAgentState()).isEqualTo(
            first.toBuilder().revision(2).build()
        );

        var reconnected = first.toBuilder().lastOrganizationId("org-2").build();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 2, "org-1", reconnected)).isTrue();
        assertThat(integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getAgentState()).isEqualTo(
            reconnected.toBuilder().revision(3).build()
        );
    }

    @Test
    public void should_refuse_a_connection_write_read_before_a_plan_setting_write_and_keep_both_after_its_retry()
        throws TechnicalException {
        var integration = anIntegrationWithAnAgentState();
        var connectionRead = agentStateOf(integration);

        var settingsRead = agentStateOf(integration);
        assertThat(
            integrationRepository.updateAgentState(integration.getId(), settingsRead.getRevision(), "org-1", withSettings(settingsRead))
        ).isTrue();

        assertThat(
            integrationRepository.updateAgentState(integration.getId(), connectionRead.getRevision(), "org-1", withMtls(connectionRead))
        ).isFalse();
        var reread = agentStateOf(integration);
        assertThat(integrationRepository.updateAgentState(integration.getId(), reread.getRevision(), "org-1", withMtls(reread))).isTrue();

        assertBothChangesKept(integration);
    }

    @Test
    public void should_refuse_a_plan_setting_write_read_before_a_connection_write_and_keep_both_after_its_retry()
        throws TechnicalException {
        var integration = anIntegrationWithAnAgentState();
        var settingsRead = agentStateOf(integration);

        var connectionRead = agentStateOf(integration);
        assertThat(
            integrationRepository.updateAgentState(integration.getId(), connectionRead.getRevision(), "org-1", withMtls(connectionRead))
        ).isTrue();

        assertThat(
            integrationRepository.updateAgentState(integration.getId(), settingsRead.getRevision(), "org-1", withSettings(settingsRead))
        ).isFalse();
        var reread = agentStateOf(integration);
        assertThat(
            integrationRepository.updateAgentState(integration.getId(), reread.getRevision(), "org-1", withSettings(reread))
        ).isTrue();

        assertBothChangesKept(integration);
    }

    private Integration anIntegrationWithAnAgentState() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L)).toBuilder().provider("solace").build();
        integrationRepository.create(integration);
        var connected = IntegrationAgentState.builder()
            .capabilities(Set.of("identity"))
            .identityReported(true)
            .recordedOrganizationId("org-1")
            .lastOrganizationId("org-1")
            .build();
        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, null, connected)).isTrue();
        return integration;
    }

    private IntegrationAgentState agentStateOf(Integration integration) throws TechnicalException {
        return integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getAgentState();
    }

    private static IntegrationAgentState withMtls(IntegrationAgentState state) {
        return state.toBuilder().capabilities(Set.of("identity", "mtls")).build();
    }

    private static IntegrationAgentState withSettings(IntegrationAgentState state) {
        return state
            .toBuilder()
            .productPlanSettings(
                Map.of("evtapiprod-7qx2l", new IntegrationAgentState.ProductPlanSetting(List.of("OAUTH2", "MTLS"), "ATTRIBUTE"))
            )
            .build();
    }

    private void assertBothChangesKept(Integration integration) throws TechnicalException {
        var stored = agentStateOf(integration);
        assertThat(stored.getCapabilities()).containsExactlyInAnyOrder("identity", "mtls");
        assertThat(stored.getProductPlanSettings()).containsOnlyKeys("evtapiprod-7qx2l");
        assertThat(stored.getRevision()).isEqualTo(3);
    }

    @Test
    public void should_not_update_the_agent_state_of_an_unknown_integration() throws TechnicalException {
        var state = IntegrationAgentState.builder().capabilities(Set.of("identity")).build();

        assertThat(integrationRepository.updateAgentState("not-existing-id", 0, null, state)).isFalse();
        assertThat(integrationRepository.findByIntegrationId("not-existing-id")).isEmpty();
    }

    @Test
    public void should_list_integrations_with_their_agent_state() throws TechnicalException {
        var state = IntegrationAgentState.builder()
            .capabilities(Set.of("identity"))
            .identityReported(true)
            .recordedOrganizationId("org-1")
            .lastOrganizationId("org-1")
            .build();
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L))
            .toBuilder()
            .environmentId("agent-state-env")
            .provider("solace")
            .agentState(state)
            .build();
        integrationRepository.create(integration);
        var pageable = new PageableBuilder().pageSize(10).pageNumber(0).build();

        assertThat(integrationRepository.findAllByEnvironment("agent-state-env", pageable).getContent())
            .extracting(Integration::getAgentState)
            .containsExactly(state);
        assertThat(
            integrationRepository.findAllByEnvironmentAndGroups("agent-state-env", Set.of(), Set.of("group-1"), pageable).getContent()
        )
            .extracting(Integration::getAgentState)
            .containsExactly(state);
    }

    @Test
    public void should_update_the_well_known_urls() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L))
            .toBuilder()
            .provider(Integration.A2A)
            .wellKnownUrls(List.of(new A2aWellKnownUrl("https://one.example.com/.well-known/agent.json")))
            .build();
        integrationRepository.create(integration);
        var changed = integration
            .toBuilder()
            .wellKnownUrls(List.of(new A2aWellKnownUrl("https://two.example.com/.well-known/agent.json")))
            .build();

        integrationRepository.update(changed);

        assertThat(
            integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getWellKnownUrls()
        ).containsExactlyElementsOf(changed.getWellKnownUrls());
    }

    @Test
    public void should_clear_the_fields_an_update_empties() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L))
            .toBuilder()
            .groups(Set.of("group-1", "group-2"))
            .wellKnownUrls(List.of(new A2aWellKnownUrl("https://one.example.com/.well-known/agent.json")))
            .build();
        integrationRepository.create(integration);

        integrationRepository.update(integration.toBuilder().description(null).groups(Set.of()).wellKnownUrls(null).build());

        var updated = integrationRepository.findByIntegrationId(integration.getId()).orElseThrow();
        assertThat(updated.getDescription()).isNull();
        assertThat(updated.getGroups()).isEmpty();
        assertThat(updated.getWellKnownUrls()).isNullOrEmpty();
        assertThat(updated.getProvider()).isEqualTo(integration.getProvider());
        assertThat(updated.getEnvironmentId()).isEqualTo(integration.getEnvironmentId());
        assertThat(updated.getCreatedAt()).isEqualTo(integration.getCreatedAt());
    }

    @Test
    public void should_store_plan_settings_of_products_whose_id_is_not_a_valid_document_key() throws TechnicalException {
        var integration = creatIntegration(UUID.random().toString(), new Date(1_470_157_767_000L)).toBuilder().provider("solace").build();
        integrationRepository.create(integration);
        var state = IntegrationAgentState.builder()
            .capabilities(Set.of("identity"))
            .productPlanSettings(
                Map.of(
                    "product.1",
                    new IntegrationAgentState.ProductPlanSetting(List.of("OAUTH2", "MTLS"), "ATTRIBUTE"),
                    "$product-2",
                    new IntegrationAgentState.ProductPlanSetting(List.of(), "UNREADABLE")
                )
            )
            .build();

        assertThat(integrationRepository.updateAgentState(integration.getId(), 0, null, state)).isTrue();

        assertThat(integrationRepository.findByIntegrationId(integration.getId()).orElseThrow().getAgentState()).isEqualTo(
            state.toBuilder().revision(1).build()
        );
    }

    @Test
    public void should_return_empty_when_integration_not_found() throws TechnicalException {
        var id = "not-existing-id";

        final Optional<Integration> integration = integrationRepository.findByIntegrationId(id);

        assertThat(integration).isNotPresent();
    }

    @Test
    public void should_update_integration() throws TechnicalException {
        var id = "f66274c9-3d8f-44c5-a274-c93d8fb4c5f3";
        var date = new Date(1_470_157_767_000L);
        var updateDate = new Date(1_712_660_289L);
        Integration integration = Integration.builder()
            .id(id)
            .name("my-updated-integration")
            .description("updated-description")
            .provider("sample-provider")
            .environmentId("my-env")
            .createdAt(date)
            .updatedAt(updateDate)
            .groups(Set.of("group-15"))
            .build();

        final Integration updatedIntegration = integrationRepository.update(integration);
        assertThat(updatedIntegration).isEqualTo(integration);
    }

    @Test
    public void should_throw_exception_when_integration_to_update_not_found() {
        var id = "not-existing-id";
        var date = new Date(1_470_157_767_000L);
        Integration integration = creatIntegration(id, date);

        assertThatThrownBy(() -> integrationRepository.update(integration)).isInstanceOf(Exception.class);
    }

    @Test
    public void should_delete_integration() throws TechnicalException {
        var id = "f66274c9-3d8f-44c5-a274-c93d8fb4c5f3";

        integrationRepository.delete(id);

        var deletedIntegration = integrationRepository.findByIntegrationId(id);

        assertThat(deletedIntegration).isEmpty();
    }

    @Test
    public void should_delete_by_environment_id() throws TechnicalException {
        long nbBeforeDeletion = integrationRepository
            .findAllByEnvironment("ToBeDeleted", new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getTotalElements();
        int deleted = integrationRepository.deleteByEnvironmentId("ToBeDeleted").size();
        long nbAfterDeletion = integrationRepository
            .findAllByEnvironment("ToBeDeleted", new PageableBuilder().pageSize(10).pageNumber(0).build())
            .getTotalElements();

        assertThat(nbBeforeDeletion).isEqualTo(2L);
        assertThat(deleted).isEqualTo(2);
        assertThat(nbAfterDeletion).isEqualTo(0);
    }

    Condition<Integration> haveId(String id) {
        return new Condition<>(e -> id.equals(e.getId()), "have the id " + id);
    }

    Condition<Integration> associateToGroup(String group) {
        return new Condition<>(e -> e.getGroups().contains(group), "associate to group " + group);
    }

    Condition<Integration> declaredInEnv(String env) {
        return new Condition<>(e -> e.getEnvironmentId().equals(env), "declared in env " + env);
    }
}
