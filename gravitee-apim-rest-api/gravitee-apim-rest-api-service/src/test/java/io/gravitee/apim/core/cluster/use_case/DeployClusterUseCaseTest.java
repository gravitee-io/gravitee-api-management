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
package io.gravitee.apim.core.cluster.use_case;

import static fixtures.core.model.ClusterConnectionsFixtures.aConnectionsConfigurationWithCredentials;
import static io.gravitee.apim.core.cluster.use_case.ClusterAuditAssertions.assertCredentialsKeptOutOfTheAuditOnly;
import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiFixtures;
import inmemory.ApiQueryServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.ClusterCrudServiceInMemory;
import inmemory.ClusterQueryServiceInMemory;
import inmemory.EventCrudInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.EventLatestQueryServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cluster.domain_service.ClusterBoundApisQueryService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationAccessDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterInUseDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterResolutionDomainService;
import io.gravitee.apim.core.cluster.domain_service.DeployedClustersDomainService;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.ClusterLifecycleState;
import io.gravitee.apim.core.event.model.Event;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ClusterInUseException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeployClusterUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String CLUSTER_ID = "cluster-id";
    private static final String CLUSTER_CROSS_ID = "my-cluster";
    private final String ORG_ID = "org-id";
    private final String ENV_ID = "env-id";
    private final String USER_ID = "user-id";
    private final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId(ORG_ID)
        .environmentId(ENV_ID)
        .actor(AuditActor.builder().userId(USER_ID).build())
        .build();

    private final ClusterCrudServiceInMemory clusterCrudService = new ClusterCrudServiceInMemory();
    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();
    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final EventCrudInMemory eventCrudInMemory = new EventCrudInMemory();
    private final EventLatestCrudInMemory eventLatestCrudInMemory = new EventLatestCrudInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();
    private final UserCrudServiceInMemory userCrudService = new UserCrudServiceInMemory();
    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory();
    private final EventLatestQueryServiceInMemory eventLatestQueryService = new EventLatestQueryServiceInMemory();
    private final ObjectMapper objectMapper = new ObjectMapper();

    private DeployClusterUseCase useCase;

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        var deployedClustersDomainService = new DeployedClustersDomainService(eventLatestQueryService, objectMapper);
        var auditService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        useCase = new DeployClusterUseCase(
            clusterCrudService,
            eventCrudInMemory,
            eventLatestCrudInMemory,
            auditService,
            objectMapper,
            new ClusterConfigurationAccessDomainService(permissionDomainService),
            deployedClustersDomainService,
            new ClusterInUseDomainService(
                new ClusterBoundApisQueryService(apiQueryService, objectMapper),
                deployedClustersDomainService,
                objectMapper
            ),
            new ClusterResolutionDomainService(clusterQueryService, deployedClustersDomainService, objectMapper)
        );
        apiQueryService.reset();
        clusterQueryService.reset();
        eventLatestQueryService.reset();
    }

    @Test
    void should_not_deploy_a_cluster_that_removes_a_connection_a_started_api_uses() throws Exception {
        Cluster deployed = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.DEPLOYED)
            .version(1)
            .configuration(Map.of("connections", List.of(connection("sasl"), connection("plain"))))
            .build();
        eventLatestQueryService.initWith(
            List.of(
                Event.builder()
                    .id("deploy-event")
                    .type(EventType.DEPLOY_CLUSTER)
                    .payload(objectMapper.writeValueAsString(deployed))
                    .environments(Set.of(ENV_ID))
                    .properties(new EnumMap<>(Map.of(Event.EventProperties.CLUSTER_ID, CLUSTER_CROSS_ID)))
                    .build()
            )
        );
        // Saved while no started API used "sasl"; an API was started on it before the redeploy.
        clusterCrudService.initWith(
            List.of(
                deployed
                    .toBuilder()
                    .lifecycleState(ClusterLifecycleState.PENDING)
                    .configuration(Map.of("connections", List.of(connection("plain"))))
                    .build()
            )
        );
        apiQueryService.initWith(
            List.of(ApiFixtures.aMessageApiBoundToCluster("started-api", ENV_ID, Api.LifecycleState.STARTED, CLUSTER_CROSS_ID, "sasl"))
        );

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(ClusterInUseException.class)
            .hasMessageContaining("Cannot deploy cluster 'My Cluster': it removes connection 'sasl'");
        assertThat(clusterCrudService.storage().get(0).getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
        assertThat(eventCrudInMemory.storage()).isEmpty();
    }

    private static Map<String, Object> connection(String crossId) {
        return Map.of("crossId", crossId, "name", crossId, "bootstrapServers", "kafka:9092");
    }

    @Test
    void should_deploy_cluster() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(Map.of("connections", List.of()))
            .build();
        clusterCrudService.initWith(List.of(existing));

        var output = useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.DEPLOYED);
        assertThat(output.cluster().getVersion()).isEqualTo(1);
        assertThat(output.cluster().getDeployedAt()).isEqualTo(INSTANT_NOW);
    }

    @Test
    void should_increment_version_on_redeploy() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.PENDING)
            .version(2)
            .configuration(Map.of("connections", List.of()))
            .build();
        clusterCrudService.initWith(List.of(existing));

        var output = useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(output.cluster().getVersion()).isEqualTo(3);
    }

    @Test
    void should_deploy_virtual_cluster_with_backends() throws Exception {
        givenBackendCluster(ClusterLifecycleState.DEPLOYED, "conn-1");
        clusterCrudService.initWith(List.of(virtualClusterWithBackendOn("conn-1")));

        var output = useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.DEPLOYED);
        assertThat(output.cluster().getVersion()).isEqualTo(1);
    }

    @Test
    void should_not_deploy_a_virtual_cluster_with_a_backend_on_a_cluster_that_is_not_deployed() throws Exception {
        givenBackendCluster(ClusterLifecycleState.UNDEPLOYED, "conn-1");
        clusterCrudService.initWith(List.of(virtualClusterWithBackendOn("conn-1")));

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage(
                "The virtual cluster {my-cluster} cannot be deployed because it has a backend on cluster {kafka-1}, which is not deployed."
            );
        assertThat(eventCrudInMemory.storage()).isEmpty();
    }

    @Test
    void should_not_deploy_a_virtual_cluster_with_a_backend_on_a_connection_the_deployed_cluster_does_not_have() throws Exception {
        givenBackendCluster(ClusterLifecycleState.DEPLOYED, "conn-1");
        clusterCrudService.initWith(List.of(virtualClusterWithBackendOn("conn-2")));

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage(
                "The virtual cluster {my-cluster} cannot be deployed because it has a backend on connection {conn-2}, which does not exist in the deployed cluster {kafka-1}."
            );
    }

    @Test
    void should_not_deploy_a_virtual_cluster_with_a_backend_on_another_virtual_cluster() throws Exception {
        givenBackendCluster(ClusterLifecycleState.DEPLOYED, "conn-1", ClusterType.KAFKA_VIRTUAL_CLUSTER);
        clusterCrudService.initWith(List.of(virtualClusterWithBackendOn("conn-1")));

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage(
                "The virtual cluster {my-cluster} cannot be deployed because it has a backend on cluster {kafka-1}, which is not a registered Kafka cluster."
            );
    }

    private Cluster virtualClusterWithBackendOn(String connectionCrossId) {
        return Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("My Virtual Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(Map.of("backends", List.of(Map.of("clusterCrossId", "kafka-1", "connectionCrossId", connectionCrossId))))
            .build();
    }

    private void givenBackendCluster(ClusterLifecycleState lifecycleState, String connectionCrossId) throws Exception {
        givenBackendCluster(lifecycleState, connectionCrossId, ClusterType.KAFKA_CLUSTER);
    }

    private void givenBackendCluster(ClusterLifecycleState lifecycleState, String connectionCrossId, ClusterType type) throws Exception {
        Cluster backend = Cluster.builder()
            .id("kafka-1-id")
            .crossId("kafka-1")
            .type(type)
            .name("Kafka 1")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(lifecycleState)
            .configuration(Map.of("connections", List.of(connection(connectionCrossId))))
            .build();
        clusterQueryService.initWith(List.of(backend));
        eventLatestQueryService.initWith(
            List.of(
                Event.builder()
                    .id("deploy-kafka-1")
                    .type(EventType.DEPLOY_CLUSTER)
                    .payload(objectMapper.writeValueAsString(backend))
                    .environments(Set.of(ENV_ID))
                    .properties(new EnumMap<>(Map.of(Event.EventProperties.CLUSTER_ID, "kafka-1")))
                    .build()
            )
        );
    }

    @Test
    void should_throw_when_deploying_virtual_cluster_without_backends() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("My Virtual Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(Map.of("backends", List.of()))
            .build();
        clusterCrudService.initWith(List.of(existing));

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("without at least one backend");
    }

    @Test
    void should_throw_when_deploying_virtual_cluster_with_null_configuration() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("My Virtual Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .build();
        clusterCrudService.initWith(List.of(existing));

        assertThatThrownBy(() -> useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("without at least one backend");
    }

    @Test
    void should_publish_deploy_event() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(Map.of("connections", List.of()))
            .build();
        clusterCrudService.initWith(List.of(existing));

        useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(eventCrudInMemory.storage()).hasSize(1);
        assertThat(eventCrudInMemory.storage().get(0).getType()).isEqualTo(EventType.DEPLOY_CLUSTER);
        assertThat(eventCrudInMemory.storage().get(0).getProperties()).containsAllEntriesOf(
            Map.ofEntries(entry(Event.EventProperties.USER, USER_ID), entry(Event.EventProperties.CLUSTER_ID, CLUSTER_CROSS_ID))
        );
    }

    @Test
    void should_create_audit_log() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(Map.of("connections", List.of()))
            .build();
        clusterCrudService.initWith(List.of(existing));

        useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(auditCrudService.storage()).hasSize(1);
        assertThat(auditCrudService.storage().get(0).getEvent()).isEqualTo("CLUSTER_DEPLOYED");
    }

    @Test
    void should_not_return_credentials_to_a_caller_who_cannot_edit_the_configuration() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(
                Map.of("bootstrapServers", "broker:9093", "security", Map.of("protocol", "SASL_SSL", "sasl", Map.of("password", "secret")))
            )
            .build();
        clusterCrudService.initWith(List.of(existing));
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_CONFIGURATION,
                CLUSTER_ID,
                RolePermissionAction.READ
            )
        ).thenReturn(true);

        var output = useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(output.cluster().getConfiguration()).isEqualTo(
            Map.of("bootstrapServers", "broker:9093", "security", Map.of("protocol", "SASL_SSL"))
        );
    }

    @Test
    void should_not_return_configuration_to_a_caller_who_cannot_read_it() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(
                Map.of("bootstrapServers", "broker:9093", "security", Map.of("protocol", "SASL_SSL", "sasl", Map.of("password", "secret")))
            )
            .build();
        clusterCrudService.initWith(List.of(existing));

        var output = useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertThat(output.cluster().getConfiguration()).isNull();
    }

    @Test
    void should_keep_credentials_out_of_the_audit() {
        Cluster existing = Cluster.builder()
            .id(CLUSTER_ID)
            .crossId(CLUSTER_CROSS_ID)
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .configuration(aConnectionsConfigurationWithCredentials())
            .build();
        clusterCrudService.initWith(List.of(existing));

        useCase.execute(new DeployClusterUseCase.Input(CLUSTER_ID, AUDIT_INFO));

        assertCredentialsKeptOutOfTheAuditOnly(
            auditCrudService.storage().get(0).getPatch(),
            eventCrudInMemory.storage().get(0).getPayload(),
            clusterCrudService.storage().get(0).getConfiguration()
        );
    }
}
