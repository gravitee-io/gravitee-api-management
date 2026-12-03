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
import static fixtures.core.model.ClusterConfigurationFixtures.SASL_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.TRUSTSTORE_PASSWORD;
import static fixtures.core.model.ClusterConfigurationFixtures.aConfigurationWithCredentials;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;
import static net.javacrumbs.jsonunit.assertj.JsonAssertions.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.AbstractUseCaseTest;
import inmemory.ClusterCrudServiceInMemory;
import inmemory.ClusterQueryServiceInMemory;
import inmemory.CredentialCrudServiceInMemory;
import inmemory.MembershipCrudServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationSchemaService;
import io.gravitee.apim.core.cluster.domain_service.ValidateClusterService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.ClusterAuditEvent;
import io.gravitee.apim.core.cluster.model.ClusterLifecycleState;
import io.gravitee.apim.core.cluster.model.CreateCluster;
import io.gravitee.apim.core.json.JsonSchemaChecker;
import io.gravitee.apim.core.membership.crud_service.MembershipCrudService;
import io.gravitee.apim.core.membership.model.Membership;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.core.secret.exception.SecretReferenceNotAllowedException;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.apim.infra.json.JsonSchemaCheckerImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.json.validation.JsonSchemaValidatorImpl;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.impl.JsonSchemaServiceImpl;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class CreateClusterUseCaseTest extends AbstractUseCaseTest {

    private final String ROLE_ID = "role-id";

    private final ClusterCrudServiceInMemory clusterCrudService = new ClusterCrudServiceInMemory();
    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();
    private final MembershipCrudService membershipCrudService = new MembershipCrudServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);

    private CreateClusterUseCase createClusterUseCase;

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
        createClusterUseCase = new CreateClusterUseCase(
            clusterCrudService,
            validateClusterService,
            auditService,
            membershipCrudService,
            roleQueryService,
            objectMapper,
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                permissionDomainService,
                new CredentialCrudServiceInMemory(),
                objectMapper
            ),
            new ClusterBindingPermissionDomainService(clusterQueryService, permissionDomainService, objectMapper)
        );
        clusterQueryService.reset();
        initRoles();
    }

    @Test
    void should_create() {
        String name = "Cluster 1";
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name(name).configuration(configuration).build();

        // When
        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        // Then
        var expected = Cluster.builder()
            .id(GENERATED_UUID)
            .crossId("cluster-1")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name(name)
            .createdAt(INSTANT_NOW)
            .updatedAt(INSTANT_NOW)
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .configuration(configuration)
            .lifecycleState(ClusterLifecycleState.UNDEPLOYED)
            .build();

        assertThat(output.cluster()).usingRecursiveComparison().isEqualTo(expected);
    }

    @Test
    void should_refuse_a_configuration_referencing_a_store_secret_without_the_secret_read_permission_and_create_nothing() {
        Object configuration = Map.of(
            "bootstrapServers",
            "localhost:9092",
            "security",
            Map.of("protocol", "SASL_SSL", "password", "{#secrets.get('/gravitee/kafka-password:value?envId=" + ENV_ID + "')}")
        );
        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("Cluster 1")
            .configuration(configuration)
            .build();

        assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO))).isInstanceOf(
            SecretReferenceNotAllowedException.class
        );
        assertThat(clusterCrudService.storage()).isEmpty();
    }

    @Test
    void should_create_an_audit() {
        String name = "Cluster 1";
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name(name).configuration(configuration).build();

        // When
        createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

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
                    .event(ClusterAuditEvent.CLUSTER_CREATED.name())
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
    }

    @Test
    void should_keep_credentials_out_of_the_audit() {
        // Given
        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("Cluster 1")
            .configuration(aConfigurationWithCredentials())
            .build();

        // When
        createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        // Then
        var patch = auditCrudService.storage().get(0).getPatch();
        assertThatJson(patch)
            .inPath("$[?(@.path == '/configuration')].value")
            .isArray()
            .containsExactly(json(Map.of("bootstrapServers", BOOTSTRAP_SERVERS, "security", Map.of("protocol", "SASL_SSL"))));
        assertThat(patch).doesNotContain(SASL_PASSWORD, TRUSTSTORE_PASSWORD, KEYSTORE_PASSWORD);
        assertThat(clusterCrudService.storage().get(0).getConfiguration()).isEqualTo(aConfigurationWithCredentials());
    }

    @Test
    void should_create_a_primary_owner_membership() {
        String name = "Cluster 1";
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name(name).configuration(configuration).build();

        // When
        createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        // Then
        Membership membership = ((MembershipCrudServiceInMemory) membershipCrudService).storage().get(0);
        assertAll(
            () -> assertThat(membership.getId()).isEqualTo(GENERATED_UUID),
            () -> assertThat(membership.getMemberId()).isEqualTo(USER_ID),
            () -> assertThat(membership.getMemberType()).isEqualTo(Membership.Type.USER),
            () -> assertThat(membership.getReferenceType()).isEqualTo(Membership.ReferenceType.CLUSTER),
            () -> assertThat(membership.getReferenceId()).isEqualTo(GENERATED_UUID),
            () -> assertThat(membership.getRoleId()).isEqualTo(ROLE_ID),
            () -> assertThat(membership.getCreatedAt()).isEqualTo(INSTANT_NOW.atZone(TimeProvider.clock().getZone())),
            () -> assertThat(membership.getUpdatedAt()).isEqualTo(INSTANT_NOW.atZone(TimeProvider.clock().getZone()))
        );
    }

    @Test
    void should_throw_exception_when_name_is_null() {
        Object configuration = Map.of("protocol", "PLAINTEXT");
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).configuration(configuration).build();

        // When
        var throwable = Assertions.catchThrowable(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)));

        // Then
        Assertions.assertThat(throwable).isInstanceOf(InvalidDataException.class).hasMessage("Name is required.");
    }

    @Test
    void should_throw_exception_when_configuration_is_null() {
        String name = "Cluster 1";
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name(name).build();

        // When
        var throwable = Assertions.catchThrowable(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)));

        // Then
        Assertions.assertThat(throwable).isInstanceOf(InvalidDataException.class).hasMessage("Configuration is required.");
    }

    @Test
    void should_create_kafka_cluster() {
        String name = "Kafka Cluster";
        Object configuration = Map.of(
            "connections",
            List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT")))
        );
        // Given
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER).name(name).configuration(configuration).build();

        // When
        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        // Then
        assertThat(output.cluster().getType()).isEqualTo(ClusterType.KAFKA_CLUSTER);
        assertThat(output.cluster().getName()).isEqualTo(name);
        assertThat(output.cluster().getCrossId()).isEqualTo("kafka-cluster");
        var config = objectMapper.convertValue(output.cluster().getConfiguration(), Map.class);
        var connections = (List<Map<String, Object>>) config.get("connections");
        assertThat(connections).hasSize(1);
        assertThat(connections.get(0).get("crossId")).isEqualTo("conn-1");
        assertThat(connections.get(0).get("name")).isEqualTo("conn-1");
    }

    @Test
    void should_create_with_explicit_crossId() {
        String name = "Cluster 1";
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .crossId("custom-cross-id")
            .name(name)
            .configuration(configuration)
            .build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        assertThat(output.cluster().getCrossId()).isEqualTo("custom-cross-id");
    }

    @Test
    void should_generate_crossId_from_name_when_not_provided() {
        Object configuration = Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Super Cluster!!")
            .configuration(configuration)
            .build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        assertThat(output.cluster().getCrossId()).isEqualTo("my-super-cluster");
    }

    @Test
    void should_throw_when_crossId_already_exists_in_environment() {
        Cluster existingCluster = Cluster.builder()
            .id("existing-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId(ENV_ID)
            .organizationId(ORG_ID)
            .configuration(Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT")))
            .build();
        clusterQueryService.initWith(List.of(existingCluster));

        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .crossId("my-cluster")
            .name("Another Cluster")
            .configuration(Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT")))
            .build();

        Assertions.assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("A cluster with crossId 'my-cluster' already exists");
    }

    @Test
    void should_generate_connection_crossIds_for_kafka_cluster() {
        Object configuration = Map.of(
            "connections",
            List.of(Map.of("name", "Primary Connection", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT")))
        );
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER).name("Kafka Cluster").configuration(configuration).build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        var config = objectMapper.convertValue(output.cluster().getConfiguration(), Map.class);
        var connections = (List<Map<String, Object>>) config.get("connections");
        assertThat(connections.get(0).get("crossId")).isEqualTo("primary-connection");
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
        var toCreate = CreateCluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("Kafka Cluster")
            .configuration(Map.of("connections", connections))
            .build();

        assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("connections");
    }

    @Test
    void should_keep_the_backend_metadata_max_age_of_a_kafka_cluster() {
        Object configuration = Map.of(
            "connections",
            List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT"))),
            "backendMetadataMaxAge",
            30
        );
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER).name("Kafka Cluster").configuration(configuration).build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        var config = objectMapper.convertValue(output.cluster().getConfiguration(), Map.class);
        assertThat(config.get("backendMetadataMaxAge")).isEqualTo(30);
    }

    static Stream<Map<String, Object>> saslMechanisms() {
        return Stream.of(
            Map.of(
                "type",
                "OAUTHBEARER",
                "tokenUrl",
                "https://idp.example.com/token",
                "clientId",
                "gateway",
                "clientSecret",
                "{#secrets.get('/vault/kafka', 'clientSecret')}",
                "scopes",
                "kafka",
                "saslExtensions",
                List.of(Map.of("extensionKey", "logicalCluster", "extensionValue", "lkc-1"))
            ),
            Map.of(
                "type",
                "OAUTHBEARER_TOKEN",
                "token",
                "{#secrets.get('/vault/kafka', 'token')}",
                "saslExtensions",
                List.of(Map.of("extensionKey", "logicalCluster", "extensionValue", "lkc-1"))
            ),
            Map.of("type", "GSSAPI", "saslJaasConfig", "com.sun.security.auth.module.Krb5LoginModule required useKeyTab=true;"),
            Map.of("type", "AWS_MSK_IAM", "saslJaasConfig", "software.amazon.msk.auth.iam.IAMLoginModule required;")
        );
    }

    @ParameterizedTest
    @MethodSource("saslMechanisms")
    void should_keep_every_field_of_the_sasl_mechanism_of_a_kafka_cluster_connection(Map<String, Object> mechanism) {
        Object configuration = Map.of(
            "connections",
            List.of(
                Map.of(
                    "name",
                    "conn-1",
                    "bootstrapServers",
                    "kafka1:9092",
                    "security",
                    Map.of("protocol", "SASL_PLAINTEXT", "sasl", Map.of("mechanism", mechanism))
                )
            )
        );
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER).name("Kafka Cluster").configuration(configuration).build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        var config = objectMapper.convertValue(output.cluster().getConfiguration(), Map.class);
        var connection = ((List<Map<String, Object>>) config.get("connections")).get(0);
        assertThat(connection).extracting("security").extracting("sasl").extracting("mechanism").isEqualTo(mechanism);
    }

    @Test
    void should_reject_a_backend_metadata_max_age_that_is_not_a_whole_number_of_seconds() {
        for (Object maxAge : List.of(1.5, "abc", "30")) {
            Object configuration = Map.of(
                "connections",
                List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT"))),
                "backendMetadataMaxAge",
                maxAge
            );
            var toCreate = CreateCluster.builder()
                .type(ClusterType.KAFKA_CLUSTER)
                .name("Kafka Cluster")
                .configuration(configuration)
                .build();

            assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)))
                .as("max age %s", maxAge)
                .isInstanceOf(InvalidDataException.class);
        }
    }

    @Test
    void should_not_add_a_backend_metadata_max_age_to_a_kafka_cluster_that_sets_none() {
        Object configuration = Map.of(
            "connections",
            List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT")))
        );
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_CLUSTER).name("Kafka Cluster").configuration(configuration).build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        assertThat(objectMapper.convertValue(output.cluster().getConfiguration(), Map.class)).doesNotContainKey("backendMetadataMaxAge");
    }

    @Test
    void should_create_kafka_virtual_cluster() {
        givenAMemberOfTheRegisteredCluster();
        String name = "Virtual Cluster";
        Object configuration = Map.of("backends", List.of(Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-1")));
        var toCreate = CreateCluster.builder().type(ClusterType.KAFKA_VIRTUAL_CLUSTER).name(name).configuration(configuration).build();

        var output = createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO));

        assertThat(output.cluster().getType()).isEqualTo(ClusterType.KAFKA_VIRTUAL_CLUSTER);
        assertThat(output.cluster().getName()).isEqualTo(name);
        assertThat(output.cluster().getCrossId()).isEqualTo("virtual-cluster");
        var config = objectMapper.convertValue(output.cluster().getConfiguration(), Map.class);
        var backends = (List<Map<String, Object>>) config.get("backends");
        assertThat(backends).hasSize(1);
        assertThat(backends.get(0).get("clusterCrossId")).isEqualTo("kafka-cluster-1");
        assertThat(backends.get(0).get("connectionCrossId")).isEqualTo("conn-1");
    }

    @Test
    void should_refuse_a_non_member_creating_a_virtual_cluster_on_a_registered_cluster_and_create_nothing() {
        clusterQueryService.initWith(List.of(registeredCluster()));
        var toCreate = aVirtualClusterOn("kafka-cluster-1");

        assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .hasMessageContaining("[Kafka Cluster 1]");
        assertThat(clusterCrudService.storage()).isEmpty();
    }

    @Test
    void should_refuse_a_virtual_cluster_backend_on_a_cluster_that_does_not_exist_and_create_nothing() {
        givenAMemberOfTheRegisteredCluster();
        var toCreate = aVirtualClusterOn("unknown");

        assertThatThrownBy(() -> createClusterUseCase.execute(new CreateClusterUseCase.Input(toCreate, AUDIT_INFO)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("[unknown]");
        assertThat(clusterCrudService.storage()).isEmpty();
    }

    private static CreateCluster aVirtualClusterOn(String clusterCrossId) {
        Object configuration = Map.of("backends", List.of(Map.of("clusterCrossId", clusterCrossId, "connectionCrossId", "conn-1")));
        return CreateCluster.builder().type(ClusterType.KAFKA_VIRTUAL_CLUSTER).name("Virtual Cluster").configuration(configuration).build();
    }

    private void givenAMemberOfTheRegisteredCluster() {
        clusterQueryService.initWith(List.of(registeredCluster()));
        when(
            permissionDomainService.hasPermission(
                ORG_ID,
                USER_ID,
                RolePermission.CLUSTER_DEFINITION,
                "kafka-cluster-1-id",
                RolePermissionAction.READ
            )
        ).thenReturn(true);
    }

    private Cluster registeredCluster() {
        return Cluster.builder()
            .id("kafka-cluster-1-id")
            .crossId("kafka-cluster-1")
            .name("Kafka Cluster 1")
            .type(ClusterType.KAFKA_CLUSTER)
            .environmentId(ENV_ID)
            .build();
    }

    private void initRoles() {
        List<Role> roles = List.of(
            Role.builder()
                .id(ROLE_ID)
                .scope(Role.Scope.CLUSTER)
                .name("PRIMARY_OWNER")
                .referenceType(Role.ReferenceType.ORGANIZATION)
                .referenceId(GraviteeContext.getExecutionContext().getOrganizationId())
                .build()
        );
        roleQueryService.initWith(roles);
    }
}
