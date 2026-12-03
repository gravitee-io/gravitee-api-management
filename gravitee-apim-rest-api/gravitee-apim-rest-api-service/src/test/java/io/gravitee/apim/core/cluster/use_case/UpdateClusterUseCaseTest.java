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

import static fixtures.core.model.ClusterConfigurationFixtures.BOOTSTRAP_SERVERS;
import static fixtures.core.model.ClusterConfigurationFixtures.KEYSTORE_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.NEW_SASL_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.SASL_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.TRUSTSTORE_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.aConfigurationWithCredentials;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiFixtures;
import inmemory.AbstractUseCaseTest;
import inmemory.ApiQueryServiceInMemory;
import inmemory.ClusterCrudServiceInMemory;
import inmemory.ClusterQueryServiceInMemory;
import inmemory.CredentialCrudServiceInMemory;
import inmemory.EventCrudInMemory;
import inmemory.EventLatestCrudInMemory;
import inmemory.EventLatestQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.cluster.crud_service.ClusterCrudService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBoundApisQueryService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationAccessDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationSchemaService;
import io.gravitee.apim.core.cluster.domain_service.ClusterInUseDomainService;
import io.gravitee.apim.core.cluster.domain_service.DeployedClustersDomainService;
import io.gravitee.apim.core.cluster.domain_service.ValidateClusterService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.ClusterAuditEvent;
import io.gravitee.apim.core.cluster.model.ClusterLifecycleState;
import io.gravitee.apim.core.cluster.model.UpdateCluster;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.core.secret.exception.SecretReferenceNotAllowedException;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.apim.infra.json.JsonSchemaCheckerImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpoint;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpointGroup;
import io.gravitee.json.validation.JsonSchemaValidatorImpl;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.ClusterInUseException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.impl.JsonSchemaServiceImpl;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class UpdateClusterUseCaseTest extends AbstractUseCaseTest {

    private UpdateClusterUseCase updateClusterUseCase;
    private final ClusterCrudService clusterCrudService = spy(new ClusterCrudServiceInMemory());
    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();
    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory();
    private final EventCrudInMemory eventCrudInMemory = new EventCrudInMemory();
    private final EventLatestCrudInMemory eventLatestCrudInMemory = new EventLatestCrudInMemory();
    private Cluster existingCluster;

    @BeforeEach
    void setUp() {
        var jsonSchemaChecker = new JsonSchemaCheckerImpl(new JsonSchemaServiceImpl(new JsonSchemaValidatorImpl()));
        var clusterConfigurationSchemaService = new ClusterConfigurationSchemaService();
        var validateClusterService = new ValidateClusterService(
            jsonSchemaChecker,
            clusterConfigurationSchemaService,
            objectMapper,
            clusterQueryService
        );
        var auditService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        updateClusterUseCase = new UpdateClusterUseCase(
            clusterCrudService,
            validateClusterService,
            auditService,
            permissionDomainService,
            objectMapper,
            new ClusterConfigurationAccessDomainService(permissionDomainService),
            new ClusterInUseDomainService(
                new ClusterBoundApisQueryService(apiQueryService, objectMapper),
                new DeployedClustersDomainService(new EventLatestQueryServiceInMemory(), objectMapper),
                objectMapper
            ),
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                permissionDomainService,
                new CredentialCrudServiceInMemory(),
                objectMapper
            ),
            new ClusterBindingPermissionDomainService(clusterQueryService, permissionDomainService, objectMapper)
        );
        clusterQueryService.reset();
        apiQueryService.reset();

        existingCluster = Cluster.builder()
            .id(GENERATED_UUID)
            .crossId("cluster-1")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("Cluster 1")
            .createdAt(INSTANT_NOW)
            .description("The cluster no 1")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .configuration(Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT")))
            .build();
        ((ClusterCrudServiceInMemory) clusterCrudService).initWith(List.of(existingCluster));

        lenient()
            .when(
                permissionDomainService.hasPermission(
                    ORG_ID,
                    USER_ID,
                    RolePermission.CLUSTER_CONFIGURATION,
                    GENERATED_UUID,
                    RolePermissionAction.UPDATE
                )
            )
            .thenReturn(true);
    }

    @Test
    void should_update_name() {
        // Given
        String name = "Cluster 1 - 2";
        var toUpdate = UpdateCluster.builder().name(name).build();

        // When
        var updatedCluster = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        var expected = existingCluster;
        expected.setName(name);
        expected.setUpdatedAt(INSTANT_NOW);

        assertThat(updatedCluster.cluster()).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    void should_refuse_a_configuration_adding_a_store_secret_reference_without_the_secret_read_permission() {
        Object configuration = Map.of(
            "bootstrapServers",
            "localhost:9092",
            "security",
            Map.of("protocol", "SASL_SSL", "password", "{#secrets.get('/gravitee/kafka-password:value?envId=" + ENV_ID + "')}")
        );
        var toUpdate = UpdateCluster.builder().configuration(configuration).build();

        assertThatThrownBy(() ->
            updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO))
        ).isInstanceOf(SecretReferenceNotAllowedException.class);
    }

    @Test
    void should_update_description() {
        // Given
        String description = "The cluster no 1 - 2";
        var toUpdate = UpdateCluster.builder().description(description).build();

        // When
        var updatedCluster = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        var expected = existingCluster;
        expected.setDescription(description);
        expected.setUpdatedAt(INSTANT_NOW);

        assertThat(updatedCluster.cluster()).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    void should_update_configuration() {
        // Given
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "SSL"));
        var toUpdate = UpdateCluster.builder().configuration(configuration).build();

        // When
        var updatedCluster = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        var expected = existingCluster;
        expected.setConfiguration(configuration);
        expected.setUpdatedAt(INSTANT_NOW);

        assertThat(updatedCluster.cluster()).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    void should_keep_the_backend_metadata_max_age_of_a_kafka_cluster() {
        givenAKafkaCluster();
        var toUpdate = UpdateCluster.builder().configuration(kafkaClusterConfiguration(45)).build();

        var updated = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(KAFKA_CLUSTER_ID, toUpdate, AUDIT_INFO));

        assertThat(new ObjectMapper().convertValue(updated.cluster().getConfiguration(), Map.class)).containsEntry(
            "backendMetadataMaxAge",
            45
        );
    }

    @Test
    void should_reject_a_backend_metadata_max_age_that_is_not_a_whole_number_of_seconds() {
        for (Object maxAge : List.of(1.5, "abc", "30")) {
            // Afresh each time: the in-memory store hands out the stored cluster, which an update edits before validating.
            givenAKafkaCluster();
            var toUpdate = UpdateCluster.builder().configuration(kafkaClusterConfiguration(maxAge)).build();

            assertThatThrownBy(() -> updateClusterUseCase.execute(new UpdateClusterUseCase.Input(KAFKA_CLUSTER_ID, toUpdate, AUDIT_INFO)))
                .as("max age %s", maxAge)
                .isInstanceOf(InvalidDataException.class);
        }
    }

    static Stream<Object> unmappableConnections() {
        return Stream.of(
            "not-a-list",
            Collections.singletonList(null),
            List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "FOO")))
        );
    }

    @ParameterizedTest
    @MethodSource("unmappableConnections")
    void should_reject_a_kafka_cluster_whose_connections_do_not_map(Object connections) {
        givenAKafkaCluster();
        var toUpdate = UpdateCluster.builder().configuration(Map.of("connections", connections)).build();

        assertThatThrownBy(() -> updateClusterUseCase.execute(new UpdateClusterUseCase.Input(KAFKA_CLUSTER_ID, toUpdate, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("connections");
    }

    private static final String KAFKA_CLUSTER_ID = "kafka-cluster-id";

    private void givenAKafkaCluster() {
        Cluster kafkaCluster = Cluster.builder()
            .id(KAFKA_CLUSTER_ID)
            .crossId("kafka-cluster")
            .type(ClusterType.KAFKA_CLUSTER)
            .name("Kafka cluster")
            .createdAt(INSTANT_NOW)
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .configuration(kafkaClusterConfiguration(30))
            .build();
        ((ClusterCrudServiceInMemory) clusterCrudService).initWith(List.of(existingCluster, kafkaCluster));
        lenient()
            .when(
                permissionDomainService.hasPermission(
                    ORG_ID,
                    USER_ID,
                    RolePermission.CLUSTER_CONFIGURATION,
                    KAFKA_CLUSTER_ID,
                    RolePermissionAction.UPDATE
                )
            )
            .thenReturn(true);
    }

    private static Object kafkaClusterConfiguration(Object maxAge) {
        return Map.of(
            "connections",
            List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT"))),
            "backendMetadataMaxAge",
            maxAge
        );
    }

    @Test
    void should_create_an_audit() {
        // Given
        String name = "Cluster 1 - 2";
        var toUpdate = UpdateCluster.builder().name(name).build();
        updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .containsExactly(
                AuditEntity.builder()
                    .id(GENERATED_UUID)
                    .organizationId(ORG_ID)
                    .environmentId(ENV_ID)
                    .referenceType(AuditEntity.AuditReferenceType.ENVIRONMENT)
                    .referenceId(ENV_ID)
                    .user(USER_ID)
                    .properties(Map.of(AuditProperties.CLUSTER.name(), GENERATED_UUID))
                    .event(ClusterAuditEvent.CLUSTER_UPDATED.name())
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
    }

    @Test
    void should_preserve_crossId_on_update() {
        // Given
        var toUpdate = UpdateCluster.builder().name("New Name").build();

        // When
        var updatedCluster = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then - crossId remains unchanged
        assertThat(updatedCluster.cluster().getCrossId()).isEqualTo("cluster-1");
    }

    @Test
    void should_not_update_configuration_without_CLUSTER_CONFIGURATION_UPDATE_permission() {
        // Given
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_CONFIGURATION,
                GENERATED_UUID,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
        var toUpdate = UpdateCluster.builder()
            .configuration(Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "SSL")))
            .build();

        // When
        updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(clusterCrudService.findByIdAndEnvironmentId(GENERATED_UUID, ENV_ID).getConfiguration()).isEqualTo(
            Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"))
        );
    }

    @Test
    void should_not_return_credentials_to_a_caller_who_cannot_edit_the_configuration() {
        // Given
        givenStoredClusterWithCredentials();
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_CONFIGURATION,
                GENERATED_UUID,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_CONFIGURATION,
                GENERATED_UUID,
                RolePermissionAction.READ
            )
        ).thenReturn(true);
        var toUpdate = UpdateCluster.builder().description("new description").build();

        // When
        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(output.cluster().getDescription()).isEqualTo("new description");
        assertThat(output.cluster().getConfiguration()).isEqualTo(
            Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "SASL_SSL"))
        );
    }

    @Test
    void should_not_return_configuration_to_a_caller_who_cannot_read_it() {
        // Given
        givenStoredClusterWithCredentials();
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_CONFIGURATION,
                GENERATED_UUID,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
        var toUpdate = UpdateCluster.builder().description("new description").build();

        // When
        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(output.cluster().getConfiguration()).isNull();
        assertThat(clusterCrudService.findByIdAndEnvironmentId(GENERATED_UUID, ENV_ID).getConfiguration()).isEqualTo(
            aConfigurationWithCredentials()
        );
    }

    @Test
    void should_return_credentials_to_a_configuration_editor() {
        // Given
        givenStoredClusterWithCredentials();
        var toUpdate = UpdateCluster.builder().description("new description").build();

        // When
        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(output.cluster().getConfiguration()).isEqualTo(aConfigurationWithCredentials());
    }

    @Test
    void should_audit_the_fields_that_changed() {
        // Given
        givenStoredClusterWithCredentials();
        var toUpdate = UpdateCluster.builder().name("Cluster 1 - 2").build();

        // When
        updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThatJson(auditCrudService.storage().get(0).getPatch()).isEqualTo(
            "[{\"op\": \"replace\", \"path\": \"/name\", \"value\": \"Cluster 1 - 2\"}]"
        );
    }

    @Test
    void should_keep_credentials_out_of_the_audit() {
        // Given
        givenStoredClusterWithCredentials();
        var toUpdate = UpdateCluster.builder().configuration(aConfigurationWithCredentials("localhost:9093", NEW_SASL_PASSWORD)).build();

        // When
        updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        var patch = auditCrudService.storage().get(0).getPatch();
        assertThatJson(patch).isEqualTo(
            "[{\"op\": \"replace\", \"path\": \"/configuration/bootstrapServers\", \"value\": \"localhost:9093\"}]"
        );
        assertThat(patch).doesNotContain(SASL_PASSWORD, TRUSTSTORE_PASSWORD, KEYSTORE_PASSWORD);
    }

    @Test
    void should_record_a_credential_only_update_without_the_credentials() {
        // Given
        givenStoredClusterWithCredentials();
        var toUpdate = UpdateCluster.builder().configuration(aConfigurationWithCredentials(BOOTSTRAP_SERVERS, NEW_SASL_PASSWORD)).build();

        // When
        updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Then
        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo(ClusterAuditEvent.CLUSTER_UPDATED.name());
                assertThatJson(audit.getPatch()).isEqualTo("[]");
            });
        assertThat(clusterCrudService.findByIdAndEnvironmentId(GENERATED_UUID, ENV_ID).getConfiguration()).isEqualTo(
            aConfigurationWithCredentials(BOOTSTRAP_SERVERS, NEW_SASL_PASSWORD)
        );
    }

    private void givenStoredClusterWithCredentials() {
        existingCluster.setConfiguration(aConfigurationWithCredentials());
        ((ClusterCrudServiceInMemory) clusterCrudService).initWith(List.of(existingCluster));
    }

    @Test
    void should_flip_deployed_virtual_cluster_to_pending_when_removing_all_backends() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));

        var toUpdate = UpdateCluster.builder().configuration(Map.of("backends", List.of())).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        // Emptying the backends is a plain edit: no undeploy, the gateway keeps the previous
        // configuration and the emptied one is rejected at deploy time.
        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
        assertThat(eventCrudInMemory.storage()).isEmpty();
    }

    @Test
    void should_accept_removing_all_backends_even_with_started_bound_apis() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        apiQueryService.initWith(
            List.of(ApiFixtures.aNativeApiBoundToVirtualCluster("started-api", ENV_ID, Api.LifecycleState.STARTED, "mesh"))
        );

        var toUpdate = UpdateCluster.builder().configuration(Map.of("backends", List.of())).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
    }

    @Test
    void should_keep_pending_virtual_cluster_pending_when_removing_all_backends() {
        seedVirtualCluster(ClusterLifecycleState.PENDING, backends("kafka-1", "conn-1"));

        var toUpdate = UpdateCluster.builder().configuration(Map.of("backends", List.of())).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
    }

    @Test
    void should_keep_pending_flow_when_backends_are_kept() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        givenAMemberOf(registeredCluster("kafka-2-id", "kafka-2", "Kafka 2"));

        var toUpdate = UpdateCluster.builder().configuration(backends("kafka-2", "conn-2")).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
    }

    @Test
    void should_refuse_a_non_member_adding_a_backend_on_a_registered_cluster_to_a_virtual_cluster() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        clusterQueryService.initWith(List.of(registeredCluster("kafka-2-id", "kafka-2", "Kafka 2")));
        var toUpdate = UpdateCluster.builder().configuration(backends("kafka-2", "conn-1")).build();

        assertThatThrownBy(() -> updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO)))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .hasMessageContaining("[Kafka 2]");
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_let_a_member_add_a_backend_on_a_registered_cluster_to_a_virtual_cluster() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        givenAMemberOf(registeredCluster("kafka-2-id", "kafka-2", "Kafka 2"));
        var toUpdate = UpdateCluster.builder().configuration(backends("kafka-2", "conn-1")).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getConfiguration()).isEqualTo(backends("kafka-2", "conn-1"));
    }

    @Test
    void should_refuse_a_virtual_cluster_backend_on_a_cluster_that_does_not_exist_and_store_nothing() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        var toUpdate = UpdateCluster.builder().configuration(backends("unknown", "conn-1")).build();

        assertThatThrownBy(() -> updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("[unknown]");
        verify(clusterCrudService, never()).update(any());
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_let_a_non_member_save_a_virtual_cluster_keeping_its_backends() {
        seedVirtualCluster(ClusterLifecycleState.DEPLOYED, backends("kafka-1", "conn-1"));
        clusterQueryService.initWith(List.of(registeredCluster("kafka-1-id", "kafka-1", "Kafka 1")));
        var toUpdate = UpdateCluster.builder().name("Renamed").configuration(backends("kafka-1", "conn-1")).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getName()).isEqualTo("Renamed");
    }

    @Test
    void should_not_undeploy_already_undeployed_virtual_cluster_when_emptying_backends() {
        seedVirtualCluster(ClusterLifecycleState.UNDEPLOYED, backends("kafka-1", "conn-1"));

        var toUpdate = UpdateCluster.builder().configuration(Map.of("backends", List.of())).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.UNDEPLOYED);
        // The plain update path ran: no UNDEPLOY_CLUSTER event was emitted.
        assertThat(eventCrudInMemory.storage()).isEmpty();
    }

    @Test
    void should_refuse_removing_a_connection_a_started_api_uses() {
        seedRegisteredCluster(connection("sasl"), connection("plain"));
        apiQueryService.initWith(
            List.of(ApiFixtures.aMessageApiBoundToCluster("started-api", ENV_ID, Api.LifecycleState.STARTED, "kafka-1", "sasl"))
        );

        var toUpdate = UpdateCluster.builder().configuration(Map.of("connections", List.of(connection("plain")))).build();

        assertThatThrownBy(() -> updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO)))
            .isInstanceOf(ClusterInUseException.class)
            .hasMessage(
                "Cannot save cluster 'My Cluster': it removes connection 'sasl', and 1 started API (started-api) uses it. Stop it first."
            );
        assertThat(clusterCrudService.findByIdAndEnvironmentId(GENERATED_UUID, ENV_ID).getLifecycleState()).isEqualTo(
            ClusterLifecycleState.DEPLOYED
        );
    }

    @Test
    void should_accept_removing_a_connection_only_stopped_apis_use() {
        seedRegisteredCluster(connection("sasl"), connection("plain"));
        apiQueryService.initWith(
            List.of(
                ApiFixtures.aMessageApiBoundToCluster("stopped-api", ENV_ID, Api.LifecycleState.STOPPED, "kafka-1", "sasl"),
                ApiFixtures.aMessageApiBoundToCluster("started-api", ENV_ID, Api.LifecycleState.STARTED, "kafka-1", "plain")
            )
        );

        var toUpdate = UpdateCluster.builder().configuration(Map.of("connections", List.of(connection("plain")))).build();

        var output = updateClusterUseCase.execute(new UpdateClusterUseCase.Input(GENERATED_UUID, toUpdate, AUDIT_INFO));

        assertThat(output.cluster().getLifecycleState()).isEqualTo(ClusterLifecycleState.PENDING);
    }

    private void seedRegisteredCluster(Map<String, Object>... connections) {
        Cluster cluster = Cluster.builder()
            .id(GENERATED_UUID)
            .crossId("kafka-1")
            .type(ClusterType.KAFKA_CLUSTER)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(ClusterLifecycleState.DEPLOYED)
            .version(1)
            .configuration(Map.of("connections", List.of(connections)))
            .build();
        ((ClusterCrudServiceInMemory) clusterCrudService).initWith(List.of(cluster));
    }

    private static Map<String, Object> connection(String crossId) {
        return Map.of("crossId", crossId, "name", crossId, "bootstrapServers", "kafka:9092", "security", Map.of("protocol", "PLAINTEXT"));
    }

    private void seedVirtualCluster(ClusterLifecycleState lifecycleState, Object configuration) {
        Cluster virtualCluster = Cluster.builder()
            .id(GENERATED_UUID)
            .crossId("mesh")
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("My Virtual Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .lifecycleState(lifecycleState)
            .version(1)
            .configuration(configuration)
            .build();
        ((ClusterCrudServiceInMemory) clusterCrudService).initWith(List.of(virtualCluster));
    }

    private void givenAMemberOf(Cluster cluster) {
        clusterQueryService.initWith(List.of(cluster));
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_DEFINITION,
                cluster.getId(),
                RolePermissionAction.READ
            )
        ).thenReturn(true);
    }

    private Cluster registeredCluster(String id, String crossId, String name) {
        return Cluster.builder().id(id).crossId(crossId).name(name).type(ClusterType.KAFKA_CLUSTER).environmentId(ENV_ID).build();
    }

    private static Map<String, Object> backends(String clusterCrossId, String connectionCrossId) {
        return Map.of("backends", List.of(Map.of("clusterCrossId", clusterCrossId, "connectionCrossId", connectionCrossId)));
    }
}
