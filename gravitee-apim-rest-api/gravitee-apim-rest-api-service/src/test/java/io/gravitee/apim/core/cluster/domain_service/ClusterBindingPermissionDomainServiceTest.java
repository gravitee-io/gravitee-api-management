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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiFixtures;
import inmemory.ClusterQueryServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.cluster.domain_service.ClusterBoundApisQueryService.ClusterUse;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClusterBindingPermissionDomainServiceTest {

    private static final String ORG_ID = "org-id";
    private static final String ENV_ID = "env-id";
    private static final String USER_ID = "user-id";

    private final ClusterQueryServiceInMemory clusterQueryService = new ClusterQueryServiceInMemory();
    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final ClusterBindingPermissionDomainService service = new ClusterBindingPermissionDomainService(
        clusterQueryService,
        permissionDomainService,
        new ObjectMapper()
    );

    @BeforeEach
    void setUp() {
        clusterQueryService.initWith(
            List.of(
                cluster("prod-id", "prod", "Production", ClusterType.KAFKA_CLUSTER),
                cluster("staging-id", "staging", "Staging", ClusterType.KAFKA_CLUSTER),
                cluster("mesh-id", "mesh", "Mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER)
            )
        );
        givenMemberOf("staging-id");
    }

    @Test
    void should_let_a_member_bind_an_api_to_the_cluster() {
        assertThatCode(() -> validate(List.of(), List.of(new ClusterUse("staging", "plain")))).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_a_non_member_binding_an_api_to_the_cluster_with_its_name() {
        assertThatThrownBy(() -> validate(List.of(), List.of(new ClusterUse("prod", "plain"))))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .isInstanceOf(NotAllowedDomainException.class)
            .hasMessageContaining("[Production]");
    }

    @Test
    void should_refuse_a_non_member_changing_the_connection_of_a_binding() {
        assertThatThrownBy(() -> validate(List.of(new ClusterUse("prod", "plain")), List.of(new ClusterUse("prod", "sasl")))).isInstanceOf(
            ClusterBindingNotAllowedException.class
        );
    }

    @Test
    void should_let_a_non_member_keep_or_drop_an_existing_binding() {
        var previous = List.of(new ClusterUse("prod", "plain"), new ClusterUse("prod", "sasl"));

        assertThatCode(() -> validate(previous, List.of(new ClusterUse("prod", "plain")))).doesNotThrowAnyException();
        assertThatCode(() -> validate(previous, List.of())).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_a_non_member_binding_an_api_to_a_virtual_cluster() {
        assertThatThrownBy(() -> validate(List.of(), List.of(new ClusterUse("mesh", null, ClusterType.KAFKA_VIRTUAL_CLUSTER))))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .hasMessageContaining("[Mesh]");
    }

    @Test
    void should_let_a_member_bind_an_api_to_a_virtual_cluster() {
        givenMemberOf("mesh-id");

        assertThatCode(() ->
            validate(List.of(), List.of(new ClusterUse("mesh", null, ClusterType.KAFKA_VIRTUAL_CLUSTER)))
        ).doesNotThrowAnyException();
    }

    @Test
    void should_let_a_non_member_keep_a_virtual_cluster_binding() {
        var uses = List.of(new ClusterUse("mesh", null, ClusterType.KAFKA_VIRTUAL_CLUSTER));

        assertThatCode(() -> validate(uses, uses)).doesNotThrowAnyException();
    }

    @Test
    void should_not_check_a_standalone_cluster() {
        clusterQueryService.initWith(List.of(cluster("standalone-id", "standalone", "Standalone", ClusterType.KAFKA_CLUSTER_STANDALONE)));

        assertThatCode(() -> validate(List.of(), List.of(new ClusterUse("standalone", null)))).doesNotThrowAnyException();
        verifyNoInteractions(permissionDomainService);
    }

    @Test
    void should_leave_unknown_clusters_to_the_binding_validation() {
        assertThatCode(() -> validate(List.of(), List.of(new ClusterUse("unknown", "plain")))).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_a_call_without_user_adding_a_binding() {
        assertThatThrownBy(() -> service.validate(ORG_ID, ENV_ID, null, List.of(), List.of(new ClusterUse("staging", "plain"))))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .hasMessageContaining("[Staging]");
        assertThatThrownBy(() ->
            service.validate(ORG_ID, ENV_ID, null, List.of(), List.of(new ClusterUse("mesh", null, ClusterType.KAFKA_VIRTUAL_CLUSTER)))
        ).isInstanceOf(ClusterBindingNotAllowedException.class);
        verifyNoInteractions(permissionDomainService);
    }

    @Test
    void should_let_a_call_without_user_keep_its_bindings() {
        var uses = List.of(new ClusterUse("prod", "plain"), new ClusterUse("mesh", null, ClusterType.KAFKA_VIRTUAL_CLUSTER));

        assertThatCode(() -> service.validate(ORG_ID, ENV_ID, null, uses, uses)).doesNotThrowAnyException();
    }

    @Test
    void should_not_check_an_endpoint_of_another_type_carrying_a_virtual_cluster_key() {
        var definition = ApiFixtures.aNativeApiBoundToVirtualCluster(
            "api-id",
            ENV_ID,
            Api.LifecycleState.STARTED,
            "mesh"
        ).getApiDefinitionNativeV4();
        definition.getEndpointGroups().forEach(group -> group.getEndpoints().forEach(endpoint -> endpoint.setType("native-kafka")));

        assertThatCode(() -> service.validate(ORG_ID, ENV_ID, USER_ID, null, definition)).doesNotThrowAnyException();
        verifyNoInteractions(permissionDomainService);
    }

    @Test
    void should_tell_which_clusters_a_user_can_bind() {
        givenMemberOf("mesh-id");

        assertThat(service.canBind(ORG_ID, USER_ID, cluster("staging-id", "staging", "Staging", ClusterType.KAFKA_CLUSTER))).isTrue();
        assertThat(service.canBind(ORG_ID, USER_ID, cluster("prod-id", "prod", "Production", ClusterType.KAFKA_CLUSTER))).isFalse();
        assertThat(service.canBind(ORG_ID, USER_ID, cluster("mesh-id", "mesh", "Mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER))).isTrue();
        assertThat(
            service.canBind(ORG_ID, USER_ID, cluster("other-mesh-id", "other-mesh", "Other mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER))
        ).isFalse();
        assertThat(
            service.canBind(ORG_ID, USER_ID, cluster("standalone-id", "standalone", "Standalone", ClusterType.KAFKA_CLUSTER_STANDALONE))
        ).isTrue();
    }

    @Test
    void should_not_let_a_call_without_user_bind_a_cluster() {
        assertThat(service.canBind(ORG_ID, null, cluster("staging-id", "staging", "Staging", ClusterType.KAFKA_CLUSTER))).isFalse();
        assertThat(service.canBind(ORG_ID, null, cluster("mesh-id", "mesh", "Mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER))).isFalse();
    }

    @Test
    void should_refuse_a_non_member_adding_a_backend_to_a_virtual_cluster() {
        assertThatThrownBy(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, virtualCluster(backends("prod", "plain"))))
            .isInstanceOf(ClusterBindingNotAllowedException.class)
            .hasMessageContaining("[Production]");
    }

    @Test
    void should_refuse_a_non_member_changing_the_connection_of_a_backend() {
        assertThatThrownBy(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("prod", "plain"), virtualCluster(backends("prod", "sasl")))
        ).isInstanceOf(ClusterBindingNotAllowedException.class);
    }

    @Test
    void should_let_a_member_add_a_backend_to_a_virtual_cluster() {
        assertThatCode(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("prod", "plain"), virtualCluster(backends("staging", "plain")))
        ).doesNotThrowAnyException();
    }

    @Test
    void should_let_a_non_member_keep_the_backends_of_a_virtual_cluster() {
        assertThatCode(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("prod", "plain"), virtualCluster(backends("prod", "plain")))
        ).doesNotThrowAnyException();
        assertThatCode(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("prod", "plain"), virtualCluster(Map.of()))
        ).doesNotThrowAnyException();
    }

    @Test
    void should_refuse_a_backend_on_a_cluster_that_does_not_exist() {
        givenMemberOf("prod-id");

        assertThatThrownBy(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("prod", "plain"), virtualCluster(backends("unknown", "plain")))
        )
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("[unknown]");
    }

    @Test
    void should_refuse_a_backend_naming_no_cluster() {
        var noCluster = Map.of("backends", List.of(Map.of("connectionCrossId", "plain")));
        var blankCluster = Map.of("backends", List.of(Map.of("clusterCrossId", " ", "connectionCrossId", "plain")));

        assertThatThrownBy(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, virtualCluster(noCluster)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("names no cluster");
        assertThatThrownBy(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, virtualCluster(blankCluster)))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("names no cluster");
    }

    @Test
    void should_refuse_a_backend_on_a_cluster_that_is_not_a_registered_kafka_cluster() {
        givenMemberOf("mesh-id");
        clusterQueryService.initWith(
            List.of(
                cluster("mesh-id", "mesh", "Mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER),
                cluster("standalone-id", "standalone", "Standalone", ClusterType.KAFKA_CLUSTER_STANDALONE)
            )
        );

        assertThatThrownBy(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, virtualCluster(backends("mesh", "plain"))))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("[mesh]");
        assertThatThrownBy(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, virtualCluster(backends("standalone", "plain"))))
            .isInstanceOf(InvalidDataException.class)
            .hasMessageContaining("[standalone]");
    }

    @Test
    void should_let_a_virtual_cluster_keep_a_backend_on_a_cluster_that_does_not_exist() {
        assertThatCode(() ->
            service.validateBackends(ORG_ID, ENV_ID, USER_ID, backends("unknown", "plain"), virtualCluster(backends("unknown", "plain")))
        ).doesNotThrowAnyException();
    }

    @Test
    void should_not_check_the_configuration_of_another_type_of_cluster() {
        var registered = cluster("new-id", "new", "New", ClusterType.KAFKA_CLUSTER);
        registered.setConfiguration(backends("prod", "plain"));

        assertThatCode(() -> service.validateBackends(ORG_ID, ENV_ID, USER_ID, null, registered)).doesNotThrowAnyException();
        verifyNoInteractions(permissionDomainService);
    }

    @Test
    void should_check_the_bindings_a_native_api_definition_changes() {
        var onPlain = ApiFixtures.aNativeApiBoundToCluster(
            "api-id",
            ENV_ID,
            Api.LifecycleState.STARTED,
            "prod",
            "plain"
        ).getApiDefinitionNativeV4();
        var onSasl = ApiFixtures.aNativeApiBoundToCluster(
            "api-id",
            ENV_ID,
            Api.LifecycleState.STARTED,
            "prod",
            "sasl"
        ).getApiDefinitionNativeV4();

        assertThatCode(() -> service.validate(ORG_ID, ENV_ID, USER_ID, onPlain, onPlain)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service.validate(ORG_ID, ENV_ID, USER_ID, onPlain, onSasl)).isInstanceOf(
            ClusterBindingNotAllowedException.class
        );
        assertThatThrownBy(() -> service.validate(ORG_ID, ENV_ID, USER_ID, null, onPlain)).isInstanceOf(
            ClusterBindingNotAllowedException.class
        );
    }

    private void validate(List<ClusterUse> previousUses, List<ClusterUse> uses) {
        service.validate(ORG_ID, ENV_ID, USER_ID, previousUses, uses);
    }

    private void givenMemberOf(String clusterId) {
        when(
            permissionDomainService.hasPermission(ORG_ID, USER_ID, RolePermission.CLUSTER_DEFINITION, clusterId, RolePermissionAction.READ)
        ).thenReturn(true);
    }

    private static Cluster virtualCluster(Object configuration) {
        var virtualCluster = cluster("new-mesh-id", "new-mesh", "New mesh", ClusterType.KAFKA_VIRTUAL_CLUSTER);
        virtualCluster.setConfiguration(configuration);
        return virtualCluster;
    }

    private static Map<String, Object> backends(String clusterCrossId, String connectionCrossId) {
        return Map.of("backends", List.of(Map.of("clusterCrossId", clusterCrossId, "connectionCrossId", connectionCrossId)));
    }

    private static Cluster cluster(String id, String crossId, String name, ClusterType type) {
        return Cluster.builder().id(id).crossId(crossId).name(name).type(type).environmentId(ENV_ID).build();
    }
}
