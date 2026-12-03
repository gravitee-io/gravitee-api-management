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
package io.gravitee.rest.api.management.v2.rest.resource.cluster;

import static io.gravitee.common.http.HttpStatusCode.BAD_REQUEST_400;
import static io.gravitee.common.http.HttpStatusCode.CREATED_201;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static jakarta.ws.rs.client.Entity.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.DeployedCluster;
import io.gravitee.apim.core.cluster.use_case.CountClustersByLifecycleStateUseCase;
import io.gravitee.apim.core.cluster.use_case.CreateClusterUseCase;
import io.gravitee.apim.core.cluster.use_case.GetDeployedClustersUseCase;
import io.gravitee.apim.core.cluster.use_case.SearchClusterUseCase;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.management.v2.rest.model.CreateCluster;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.GenericType;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ClustersResourceTest extends AbstractResourceTest {

    private static final String ENV_ID = "my-env";

    @Inject
    private CreateClusterUseCase createClusterUseCase;

    @Inject
    private SearchClusterUseCase searchClusterUseCase;

    @Inject
    private GetDeployedClustersUseCase getDeployedClustersUseCase;

    @Inject
    private CountClustersByLifecycleStateUseCase countClustersByLifecycleStateUseCase;

    @Override
    protected String contextPath() {
        return "/environments/" + ENV_ID + "/clusters";
    }

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();

        EnvironmentEntity environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENV_ID);
        environmentEntity.setOrganizationId(ORGANIZATION);
        when(environmentService.findById(ENV_ID)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENV_ID)).thenReturn(environmentEntity);

        GraviteeContext.setCurrentEnvironment(ENV_ID);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        reset(createClusterUseCase, getDeployedClustersUseCase, searchClusterUseCase, countClustersByLifecycleStateUseCase);
    }

    @Nested
    class CreateClusterTest {

        @Test
        void should_create_cluster() {
            CreateCluster createCluster = new CreateCluster();
            createCluster.setType(io.gravitee.rest.api.management.v2.rest.model.ClusterType.KAFKA_CLUSTER_STANDALONE);
            createCluster.setName("cluster-1");
            createCluster.setDescription("Cluster 1 description");
            createCluster.setConfiguration(Map.of("bootstrapServers", "localhost:9092"));

            Cluster output = Cluster.builder()
                .createdAt(Instant.now())
                .id("cl-id-1")
                .name(createCluster.getName())
                .environmentId(ENV_ID)
                .organizationId(ORGANIZATION)
                .description(createCluster.getDescription())
                .configuration(createCluster.getConfiguration())
                .build();

            when(createClusterUseCase.execute(any())).thenReturn(new CreateClusterUseCase.Output(output));

            final Response response = rootTarget().request().post(json(createCluster));

            assertThat(response.getStatus()).isEqualTo(CREATED_201);

            var createdCluster = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.Cluster.class);

            assertAll(
                () -> assertThat(createdCluster.getId()).isEqualTo(output.getId()),
                () ->
                    assertThat(createdCluster.getCreatedAt()).isEqualTo(
                        output.getCreatedAt().atZone(TimeProvider.clock().getZone()).toOffsetDateTime()
                    ),
                () -> assertThat(createdCluster.getUpdatedAt()).isNull(),
                () -> assertThat(createdCluster.getName()).isEqualTo(createCluster.getName()),
                () -> assertThat(createdCluster.getDescription()).isEqualTo(createCluster.getDescription()),
                () -> assertThat(createdCluster.getConfiguration()).isEqualTo(createCluster.getConfiguration())
            );

            var captor = ArgumentCaptor.forClass(CreateClusterUseCase.Input.class);
            verify(createClusterUseCase).execute(captor.capture());
            SoftAssertions.assertSoftly(soft -> {
                var input = captor.getValue();
                soft.assertThat(input.createCluster().getName()).isEqualTo(createCluster.getName());
                soft.assertThat(input.auditInfo()).isInstanceOf(AuditInfo.class);
            });
        }

        @Test
        void should_create_kafka_cluster() {
            CreateCluster createCluster = new CreateCluster();
            createCluster.setType(io.gravitee.rest.api.management.v2.rest.model.ClusterType.KAFKA_CLUSTER);
            createCluster.setName("kafka-cluster-1");
            createCluster.setConfiguration(
                Map.of("connections", java.util.List.of(Map.of("name", "conn-1", "bootstrapServers", "kafka1:9092")))
            );

            Cluster output = Cluster.builder()
                .createdAt(Instant.now())
                .id("cl-id-2")
                .type(io.gravitee.definition.model.cluster.ClusterType.KAFKA_CLUSTER)
                .name(createCluster.getName())
                .environmentId(ENV_ID)
                .organizationId(ORGANIZATION)
                .configuration(createCluster.getConfiguration())
                .build();

            when(createClusterUseCase.execute(any())).thenReturn(new CreateClusterUseCase.Output(output));

            final Response response = rootTarget().request().post(json(createCluster));

            assertThat(response.getStatus()).isEqualTo(CREATED_201);

            var createdCluster = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.Cluster.class);

            assertThat(createdCluster.getType()).isEqualTo(io.gravitee.rest.api.management.v2.rest.model.ClusterType.KAFKA_CLUSTER);
            assertThat(createdCluster.getName()).isEqualTo(createCluster.getName());
        }

        @Test
        void should_return_400_if_execute_fails_with_invalid_data_exception() {
            CreateCluster createCluster = new CreateCluster();

            when(createClusterUseCase.execute(any())).thenThrow(new InvalidDataException("Name is required."));

            final Response response = rootTarget().request().post(json(createCluster));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        void should_return_400_if_missing_body() {
            final Response response = rootTarget().request().post(json(null));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        void should_return_400_if_name_not_specified() {
            final Response response = rootTarget().request().post(json(new CreateCluster()));

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_CLUSTER, ENV_ID, RolePermissionAction.CREATE, () ->
                rootTarget().request().post(json(new CreateCluster()))
            );
        }
    }

    @Nested
    class SearchClustersTest {

        @Test
        void should_search_clusters() {
            List<Cluster> outputClusters = List.of(
                Cluster.builder().name("Cluster 1").build(),
                Cluster.builder().name("Cluster 2").build(),
                Cluster.builder().name("Cluster 3").build(),
                Cluster.builder().name("Cluster 4").build(),
                Cluster.builder().name("Cluster 5").build(),
                Cluster.builder().name("Cluster 6").build(),
                Cluster.builder().name("Cluster 7").build(),
                Cluster.builder().name("Cluster 8").build(),
                Cluster.builder().name("Cluster 9").build(),
                Cluster.builder().name("Cluster 10").build()
            );
            var output = new Page<>(outputClusters, 1, 10, 23);

            when(searchClusterUseCase.execute(any())).thenReturn(new SearchClusterUseCase.Output(output));

            final Response response = rootTarget().request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);

            var clustersResponse = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ClustersResponse.class);

            assertAll(
                () ->
                    assertThat(
                        clustersResponse.getData().stream().map(io.gravitee.rest.api.management.v2.rest.model.Cluster::getName).toList()
                    ).isEqualTo(outputClusters.stream().map(Cluster::getName).toList()),
                () -> assertThat(clustersResponse.getPagination().getPage()).isEqualTo(1),
                () -> assertThat(clustersResponse.getPagination().getPerPage()).isEqualTo(10),
                () -> assertThat(clustersResponse.getPagination().getPageCount()).isEqualTo(3),
                () -> assertThat(clustersResponse.getPagination().getTotalCount()).isEqualTo(23),
                () -> assertThat(clustersResponse.getLinks()).isNotNull()
            );
        }

        @Test
        void should_pass_a_supported_sort_to_the_use_case() {
            when(searchClusterUseCase.execute(any())).thenReturn(new SearchClusterUseCase.Output(new Page<>(List.of(), 1, 10, 0)));

            final Response response = rootTarget().queryParam("sortBy", "-updatedAt").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var captor = ArgumentCaptor.forClass(SearchClusterUseCase.Input.class);
            verify(searchClusterUseCase).execute(captor.capture());
            assertThat(captor.getValue().sortBy()).isEqualTo("-updatedAt");
        }

        @Test
        void should_not_sort_when_the_sort_is_empty() {
            when(searchClusterUseCase.execute(any())).thenReturn(new SearchClusterUseCase.Output(new Page<>(List.of(), 1, 10, 0)));

            final Response response = rootTarget().queryParam("sortBy", "").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var captor = ArgumentCaptor.forClass(SearchClusterUseCase.Input.class);
            verify(searchClusterUseCase).execute(captor.capture());
            assertThat(captor.getValue().sortBy()).isNull();
        }

        @Test
        void should_return_400_for_an_unsupported_sort() {
            final Response response = rootTarget().queryParam("sortBy", "name) , (select 1 from users").request().get();

            assertThat(response.getStatus()).isEqualTo(BAD_REQUEST_400);
            verifyNoInteractions(searchClusterUseCase);
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_CLUSTER, ENV_ID, RolePermissionAction.READ, () -> rootTarget().request().get());
        }
    }

    @Nested
    class ClusterStatsTest {

        @Test
        void should_return_lifecycle_state_stats() {
            when(countClustersByLifecycleStateUseCase.execute(any())).thenReturn(
                new CountClustersByLifecycleStateUseCase.Output(17, 12, 2, 3)
            );

            final Response response = rootTarget().path("_stats").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var stats = response.readEntity(io.gravitee.rest.api.management.v2.rest.model.ClusterLifecycleStateStats.class);
            assertAll(
                () -> assertThat(stats.getTotal()).isEqualTo(17L),
                () -> assertThat(stats.getDeployed()).isEqualTo(12L),
                () -> assertThat(stats.getPending()).isEqualTo(2L),
                () -> assertThat(stats.getUndeployed()).isEqualTo(3L)
            );
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_CLUSTER, ENV_ID, RolePermissionAction.READ, () ->
                rootTarget().path("_stats").request().get()
            );
        }
    }

    @Nested
    class GetDeployedClustersTest {

        @Test
        void should_return_deployed_clusters() {
            var deployedClusters = List.of(
                DeployedCluster.builder()
                    .crossId("my-cluster")
                    .name("My Cluster")
                    .version(1)
                    .connections(List.of(DeployedCluster.DeployedClusterConnection.builder().crossId("primary").name("Primary").build()))
                    .build()
            );
            when(getDeployedClustersUseCase.execute(any())).thenReturn(new GetDeployedClustersUseCase.Output(deployedClusters));

            final Response response = rootTarget().path("deployed").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var result = response.readEntity(List.class);
            assertThat(result).hasSize(1);
        }

        @Test
        void should_tell_the_caller_which_clusters_it_may_bind() {
            when(getDeployedClustersUseCase.execute(any())).thenReturn(
                new GetDeployedClustersUseCase.Output(
                    List.of(
                        DeployedCluster.builder().crossId("my-cluster").name("My Cluster").connections(List.of()).bindable(true).build()
                    )
                )
            );

            final Response response = rootTarget().path("deployed").queryParam("type", "KAFKA_VIRTUAL_CLUSTER").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            List<Map<String, Object>> result = response.readEntity(new GenericType<>() {});
            assertThat(result)
                .singleElement()
                .satisfies(cluster -> assertThat(cluster).containsEntry("bindable", true));
            var captor = ArgumentCaptor.forClass(GetDeployedClustersUseCase.Input.class);
            verify(getDeployedClustersUseCase).execute(captor.capture());
            assertThat(captor.getValue()).isEqualTo(
                new GetDeployedClustersUseCase.Input(
                    ORGANIZATION,
                    ENV_ID,
                    USER_NAME,
                    io.gravitee.definition.model.cluster.ClusterType.KAFKA_VIRTUAL_CLUSTER
                )
            );
        }

        @Test
        void should_return_empty_list_when_no_deployed_clusters() {
            when(getDeployedClustersUseCase.execute(any())).thenReturn(new GetDeployedClustersUseCase.Output(List.of()));

            final Response response = rootTarget().path("deployed").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var result = response.readEntity(List.class);
            assertThat(result).isEmpty();
        }

        @Test
        public void should_return_403_if_incorrect_permissions() {
            shouldReturn403(RolePermission.ENVIRONMENT_CLUSTER, ENV_ID, RolePermissionAction.READ, () ->
                rootTarget().path("deployed").request().get()
            );
        }
    }

    /**
     * Multi-value query parameters in Management v2 are comma-separated, not repeated:
     * {@link io.gravitee.rest.api.management.v2.rest.provider.CommaSeparatedQueryParamConverterProvider}
     * is registered application-wide and binds a whole {@code List}/{@code Set} from ONE value, so a
     * repeated parameter contributes only its first occurrence.
     *
     * These two tests pin that contract, which the OpenAPI declares with `explode: false`.
     */
    @Nested
    class MultiValueQueryParameters {

        @Test
        public void should_bind_every_value_of_a_comma_separated_parameter() {
            when(searchClusterUseCase.execute(any())).thenReturn(new SearchClusterUseCase.Output(new Page<>(List.of(), 1, 10, 0)));

            final Response response = rootTarget().queryParam("lifecycleState", "DEPLOYED,UNDEPLOYED").request().get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var captor = ArgumentCaptor.forClass(SearchClusterUseCase.Input.class);
            verify(searchClusterUseCase).execute(captor.capture());
            assertThat(captor.getValue().lifecycleStates()).containsExactly("DEPLOYED", "UNDEPLOYED");
        }

        @Test
        public void should_keep_only_the_first_occurrence_of_a_repeated_parameter() {
            when(searchClusterUseCase.execute(any())).thenReturn(new SearchClusterUseCase.Output(new Page<>(List.of(), 1, 10, 0)));

            final Response response = rootTarget()
                .queryParam("lifecycleState", "DEPLOYED")
                .queryParam("lifecycleState", "UNDEPLOYED")
                .request()
                .get();

            assertThat(response.getStatus()).isEqualTo(OK_200);
            var captor = ArgumentCaptor.forClass(SearchClusterUseCase.Input.class);
            verify(searchClusterUseCase).execute(captor.capture());
            // Not [DEPLOYED, UNDEPLOYED]: the second occurrence is dropped. Documenting the parameter
            // as repeatable would make a generated client filter on one state without saying so.
            assertThat(captor.getValue().lifecycleStates()).containsExactly("DEPLOYED");
        }
    }
}
