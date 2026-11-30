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
package io.gravitee.apim.core.cluster.domain_service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.ClusterQueryServiceInMemory;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.json.JsonSchemaChecker;
import io.gravitee.apim.infra.json.JsonSchemaCheckerImpl;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.json.validation.JsonSchemaValidatorImpl;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.impl.JsonSchemaServiceImpl;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidateClusterServiceTest {

    private ValidateClusterService validateClusterService;
    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();

    @BeforeEach
    void setUp() {
        JsonSchemaChecker jsonSchemaChecker = new JsonSchemaCheckerImpl(new JsonSchemaServiceImpl(new JsonSchemaValidatorImpl()));
        ClusterConfigurationSchemaService clusterConfigurationSchemaService = new ClusterConfigurationSchemaService();
        validateClusterService = new ValidateClusterService(
            jsonSchemaChecker,
            clusterConfigurationSchemaService,
            new ObjectMapper(),
            clusterQueryService
        );
        clusterQueryService.reset();
    }

    private static Map<String, Object> validConfig() {
        return Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "PLAINTEXT"));
    }

    @Test
    void should_throw_when_name_is_empty() {
        Cluster cluster = Cluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name("").configuration(validConfig()).build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Name is required.");
    }

    @Test
    void should_throw_when_name_is_null() {
        Cluster cluster = Cluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name(null).configuration(validConfig()).build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Name is required.");
    }

    @Test
    void should_throw_when_type_is_null() {
        Cluster cluster = Cluster.builder().name("my-cluster").configuration(validConfig()).build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Type is required.");
    }

    @Test
    void should_throw_when_configuration_is_null() {
        Cluster cluster = Cluster.builder().type(ClusterType.KAFKA_CLUSTER_STANDALONE).name("my-cluster").configuration(null).build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Configuration is required.");
    }

    @Test
    void should_pass_with_valid_plaintext_configuration() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("my-cluster")
            .configuration(validConfig())
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_protocol_has_invalid_value() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("my-cluster")
            .configuration(Map.of("bootstrapServers", "localhost:9092", "security", Map.of("protocol", "INVALID_PROTOCOL")))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_throw_when_bootstrap_servers_is_missing() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("my-cluster")
            .configuration(Map.of("security", Map.of("protocol", "PLAINTEXT")))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_pass_with_valid_kafka_cluster_configuration() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of(
                    "connections",
                    List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT")))
                )
            )
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_pass_when_kafka_cluster_has_empty_connections() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(Map.of("connections", List.of()))
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_kafka_cluster_connection_missing_bootstrap_servers() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(Map.of("connections", List.of(Map.of("name", "conn-1", "security", Map.of("protocol", "PLAINTEXT")))))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_throw_when_kafka_cluster_connection_missing_name() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of("connections", List.of(Map.of("bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT"))))
            )
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_throw_when_kafka_cluster_has_duplicate_connection_names() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of(
                    "connections",
                    List.of(
                        Map.of("name", "same-name", "bootstrapServers", "kafka1:9092", "security", Map.of("protocol", "PLAINTEXT")),
                        Map.of("name", "same-name", "bootstrapServers", "kafka2:9092", "security", Map.of("protocol", "PLAINTEXT"))
                    )
                )
            )
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("Connection names must be unique");
    }

    @Test
    void should_throw_when_a_kafka_cluster_connection_jaas_config_loads_another_login_module() {
        Cluster cluster = kafkaClusterWithMechanism(
            Map.of("type", "GSSAPI", "saslJaasConfig", "com.sun.security.auth.module.JndiLoginModule required;")
        );

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage(
                "Connection [conn-1]: The JAAS configuration of GSSAPI must use the login module com.sun.security.auth.module.Krb5LoginModule, not com.sun.security.auth.module.JndiLoginModule."
            );
    }

    @Test
    void should_pass_when_a_kafka_cluster_connection_jaas_config_loads_the_login_module_of_its_mechanism() {
        Cluster cluster = kafkaClusterWithMechanism(
            Map.of("type", "AWS_MSK_IAM", "saslJaasConfig", "software.amazon.msk.auth.iam.IAMLoginModule required;")
        );

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_pass_when_a_delegated_connection_names_the_principal_claim_of_the_broker() {
        Cluster cluster = kafkaClusterWithMechanism(Map.of("type", "DELEGATE_TO_BROKER", "principalClaimName", "azp"));

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_a_delegated_connection_names_a_principal_claim_with_whitespace() {
        Cluster cluster = kafkaClusterWithMechanism(Map.of("type", "DELEGATE_TO_BROKER", "principalClaimName", "client id"));

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_throw_when_a_kafka_cluster_connection_token_endpoint_is_not_http() {
        Cluster cluster = kafkaClusterWithMechanism(
            Map.of("type", "OAUTHBEARER", "tokenUrl", "file:///etc/token.jwt", "clientId", "gateway", "clientSecret", "s3cr3t")
        );

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Connection [conn-1]: The OAUTHBEARER token endpoint must be an http or https URL.");
    }

    @Test
    void should_tell_what_a_sasl_extension_key_must_be_rather_than_the_schema_pattern() {
        Cluster cluster = kafkaClusterWithMechanism(
            Map.of(
                "type",
                "OAUTHBEARER_TOKEN",
                "token",
                "t",
                "saslExtensions",
                List.of(Map.of("extensionKey", "trace1", "extensionValue", "v"))
            )
        );

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Connection [conn-1]: A SASL extension key must be made of letters only, and not be auth: trace1.");
    }

    @Test
    void should_leave_a_configuration_of_another_shape_to_the_schema() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(Map.of("connections", "not-a-list"))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("$.connections")
            .hasMessageNotContaining("Connection [");
    }

    @Test
    void should_leave_a_missing_jaas_configuration_to_the_schema() {
        Cluster cluster = kafkaClusterWithMechanism(Map.of("type", "GSSAPI"));

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("saslJaasConfig")
            .hasMessageNotContaining("Connection [");
    }

    @Test
    void should_name_a_value_the_schema_accepts_but_the_connection_cannot_hold() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of(
                    "connections",
                    List.of(
                        Map.of(
                            "name",
                            "conn-1",
                            "bootstrapServers",
                            "kafka1:9092",
                            "security",
                            Map.of("protocol", "SSL", "ssl", Map.of("trustAll", true, "openSsl", "abc"))
                        )
                    )
                )
            )
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("Configuration has an invalid value at connections[0].security.ssl.openSsl.");
    }

    @Test
    void should_ignore_the_sasl_mechanism_of_a_kafka_cluster_connection_without_sasl() {
        Cluster cluster = kafkaClusterWithMechanism(
            "SSL",
            Map.of("type", "GSSAPI", "saslJaasConfig", "com.sun.security.auth.module.JndiLoginModule required;")
        );

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    private static Cluster kafkaClusterWithMechanism(Map<String, Object> mechanism) {
        return kafkaClusterWithMechanism("SASL_SSL", mechanism);
    }

    private static Cluster kafkaClusterWithMechanism(String protocol, Map<String, Object> mechanism) {
        return Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of(
                    "connections",
                    List.of(
                        Map.of(
                            "name",
                            "conn-1",
                            "bootstrapServers",
                            "kafka1:9092",
                            "security",
                            Map.of("protocol", protocol, "sasl", Map.of("mechanism", mechanism))
                        )
                    )
                )
            )
            .build();
    }

    @Test
    void should_throw_when_crossId_is_not_unique_in_environment() {
        Cluster existingCluster = Cluster.builder()
            .id("existing-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();
        clusterQueryService.initWith(List.of(existingCluster));

        Cluster newCluster = Cluster.builder()
            .id("new-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster 2")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        assertThatThrownBy(() -> validateClusterService.validateForCreate(newCluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("A cluster with crossId 'my-cluster' already exists");
    }

    @Test
    void should_pass_when_crossId_is_unique_in_environment() {
        Cluster existingCluster = Cluster.builder()
            .id("existing-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();
        clusterQueryService.initWith(List.of(existingCluster));

        Cluster newCluster = Cluster.builder()
            .id("new-id")
            .crossId("my-other-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Other Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        assertThatCode(() -> validateClusterService.validateForCreate(newCluster)).doesNotThrowAnyException();
    }

    @Test
    void should_pass_when_same_crossId_in_different_environment() {
        Cluster existingCluster = Cluster.builder()
            .id("existing-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();
        clusterQueryService.initWith(List.of(existingCluster));

        Cluster newCluster = Cluster.builder()
            .id("new-id")
            .crossId("my-cluster")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-2")
            .configuration(validConfig())
            .build();

        assertThatCode(() -> validateClusterService.validateForCreate(newCluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_crossId_is_empty() {
        Cluster cluster = Cluster.builder()
            .id("new-id")
            .crossId("")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        assertThatThrownBy(() -> validateClusterService.validateForCreate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("CrossId is required.");
    }

    @Test
    void should_throw_when_kafka_cluster_has_duplicate_connection_crossIds() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(
                Map.of(
                    "connections",
                    List.of(
                        Map.of(
                            "crossId",
                            "same-cross-id",
                            "name",
                            "conn-1",
                            "bootstrapServers",
                            "kafka1:9092",
                            "security",
                            Map.of("protocol", "PLAINTEXT")
                        ),
                        Map.of(
                            "crossId",
                            "same-cross-id",
                            "name",
                            "conn-2",
                            "bootstrapServers",
                            "kafka2:9092",
                            "security",
                            Map.of("protocol", "PLAINTEXT")
                        )
                    )
                )
            )
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("Connection crossIds must be unique within a cluster");
    }

    @Test
    void should_pass_with_valid_kafka_virtual_cluster_configuration() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(Map.of("backends", List.of(Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-1"))))
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_pass_with_a_backend_metadata_max_age_on_a_kafka_cluster_and_a_kafka_virtual_cluster() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_CLUSTER)
            .name("my-kafka-cluster")
            .configuration(Map.of("connections", List.of(), "backendMetadataMaxAge", 30))
            .build();
        Cluster virtualCluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(Map.of("backends", List.of(), "backendMetadataMaxAge", 0))
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
        assertThatCode(() -> validateClusterService.validate(virtualCluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_the_backend_metadata_max_age_is_out_of_bounds_or_not_a_whole_number() {
        for (Object ttl : List.of(-1, 3601, 1.5, "30")) {
            Cluster cluster = Cluster.builder()
                .type(ClusterType.KAFKA_CLUSTER)
                .name("my-kafka-cluster")
                .configuration(Map.of("connections", List.of(), "backendMetadataMaxAge", ttl))
                .build();

            assertThatThrownBy(() -> validateClusterService.validate(cluster))
                .as("ttl %s", ttl)
                .isInstanceOf(InvalidDataException.class);
        }
    }

    @Test
    void should_throw_when_kafka_virtual_cluster_has_duplicate_backends() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(
                Map.of(
                    "backends",
                    List.of(
                        Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-1"),
                        Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-1")
                    )
                )
            )
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("Backend references must be unique within a virtual cluster");
    }

    @Test
    void should_pass_when_kafka_virtual_cluster_has_different_backends() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(
                Map.of(
                    "backends",
                    List.of(
                        Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-1"),
                        Map.of("clusterCrossId", "kafka-cluster-1", "connectionCrossId", "conn-2")
                    )
                )
            )
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_kafka_virtual_cluster_backend_missing_clusterCrossId() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(Map.of("backends", List.of(Map.of("connectionCrossId", "conn-1"))))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_throw_when_kafka_virtual_cluster_backend_missing_connectionCrossId() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(Map.of("backends", List.of(Map.of("clusterCrossId", "kafka-cluster-1"))))
            .build();

        assertThatThrownBy(() -> validateClusterService.validate(cluster)).isInstanceOf(InvalidDataException.class);
    }

    @Test
    void should_pass_when_kafka_virtual_cluster_has_empty_backends() {
        Cluster cluster = Cluster.builder()
            .type(ClusterType.KAFKA_VIRTUAL_CLUSTER)
            .name("my-virtual-cluster")
            .configuration(Map.of("backends", List.of()))
            .build();

        assertThatCode(() -> validateClusterService.validate(cluster)).doesNotThrowAnyException();
    }

    @Test
    void should_throw_when_crossId_is_changed_on_update() {
        Cluster existingCluster = Cluster.builder()
            .id("cluster-id")
            .crossId("original-cross-id")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        Cluster updatedCluster = Cluster.builder()
            .id("cluster-id")
            .crossId("modified-cross-id")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        assertThatThrownBy(() -> validateClusterService.validateForUpdate(existingCluster, updatedCluster))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("CrossId is immutable");
    }

    @Test
    void should_pass_when_crossId_is_unchanged_on_update() {
        Cluster existingCluster = Cluster.builder()
            .id("cluster-id")
            .crossId("my-cross-id")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("My Cluster")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        Cluster updatedCluster = Cluster.builder()
            .id("cluster-id")
            .crossId("my-cross-id")
            .type(ClusterType.KAFKA_CLUSTER_STANDALONE)
            .name("Updated Name")
            .environmentId("env-1")
            .configuration(validConfig())
            .build();

        assertThatCode(() -> validateClusterService.validateForUpdate(existingCluster, updatedCluster)).doesNotThrowAnyException();
    }
}
