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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.KafkaVirtualClusterConfiguration;
import io.gravitee.apim.core.cluster.query_service.ClusterQueryService;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpoint;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpointGroup;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Only the members of a registered Kafka cluster or of a virtual cluster, with {@code CLUSTER_DEFINITION[READ]} on it, can
 * bind a Kafka Native API to it, through a {@code native-kafka-cluster} or a {@code native-kafka-virtual-cluster} endpoint:
 * the gateway then uses the credentials of that cluster, or of the backends of the virtual cluster, on behalf of that API.
 * For the same reason, only the members of a registered Kafka cluster can make it a backend of a virtual cluster. Org
 * admins pass. Only the bindings a save adds, or whose connection it changes, are checked: an API or a virtual cluster
 * keeps the bindings it has, whoever edits it, and dropping one needs no permission. A save without a user cannot add a
 * binding.
 */
@CustomLog
@DomainService
@RequiredArgsConstructor
public class ClusterBindingPermissionDomainService {

    /** Endpoint plugin id a Kafka Native API uses to target a connection of a registered cluster. */
    private static final String NATIVE_KAFKA_CLUSTER_ENDPOINT_TYPE = "native-kafka-cluster";
    private static final String VIRTUAL_CLUSTER_CROSS_ID_FIELD = "virtualClusterCrossId";
    private static final String CLUSTER_CROSS_ID_FIELD = "clusterCrossId";
    private static final String CONNECTION_CROSS_ID_FIELD = "connectionCrossId";

    private final ClusterQueryService clusterQueryService;
    private final PermissionDomainService permissionDomainService;
    private final ObjectMapper objectMapper;

    /**
     * A cluster an API or a virtual cluster uses.
     *
     * @param connectionCrossId the connection of a registered cluster an API or a backend uses; {@code null} for a virtual
     *     cluster, or when the endpoint names none
     */
    public record ClusterUse(String clusterCrossId, String connectionCrossId) {}

    /**
     * Throws {@link ClusterBindingNotAllowedException} naming the first cluster, by cross id, that {@code uses} binds and
     * {@code previousUses} did not bind with the same connection, when {@code userId} is not a member of it, or when there
     * is no user. Unknown clusters are left to the binding validation.
     */
    public void validate(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        Collection<ClusterUse> previousUses,
        Collection<ClusterUse> uses
    ) {
        var changedClusterCrossIds = changedUses(previousUses, uses)
            .stream()
            .map(ClusterUse::clusterCrossId)
            .filter(Objects::nonNull)
            .collect(Collectors.toCollection(TreeSet::new));
        for (String crossId : changedClusterCrossIds) {
            clusterQueryService
                .findByCrossIdAndEnvironmentId(crossId, environmentId)
                .filter(cluster -> !canBind(organizationId, userId, cluster))
                .ifPresent(cluster -> {
                    throw new ClusterBindingNotAllowedException(cluster.getName());
                });
        }
    }

    /** {@link #validate(String, String, String, Collection, Collection)} for a Kafka Native API definition replacing {@code previous}, {@code null} on create. */
    public void validate(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        @Nullable NativeApi previous,
        NativeApi definition
    ) {
        validate(organizationId, environmentId, userId, nativeClusterUses(previous), nativeClusterUses(definition));
    }

    /** The clusters the endpoints of a Kafka Native API definition use. An unreadable endpoint configuration uses none. */
    private List<ClusterUse> nativeClusterUses(@Nullable NativeApi definition) {
        List<ClusterUse> uses = new ArrayList<>();
        if (definition == null || definition.getEndpointGroups() == null) {
            return uses;
        }
        for (NativeEndpointGroup group : definition.getEndpointGroups()) {
            if (group == null || group.getEndpoints() == null) {
                continue;
            }
            for (NativeEndpoint endpoint : group.getEndpoints()) {
                if (endpoint == null) {
                    continue;
                }
                if (VirtualClusterBoundApisQueryService.NATIVE_KAFKA_VIRTUAL_CLUSTER_ENDPOINT_TYPE.equals(endpoint.getType())) {
                    read(endpoint.getConfiguration())
                        .flatMap(node -> text(node, VIRTUAL_CLUSTER_CROSS_ID_FIELD))
                        .ifPresent(crossId -> uses.add(new ClusterUse(crossId, null)));
                } else if (NATIVE_KAFKA_CLUSTER_ENDPOINT_TYPE.equals(endpoint.getType())) {
                    read(endpoint.getConfiguration()).ifPresent(node ->
                        text(node, CLUSTER_CROSS_ID_FIELD).ifPresent(crossId ->
                            uses.add(new ClusterUse(crossId, text(node, CONNECTION_CROSS_ID_FIELD).orElse(null)))
                        )
                    );
                }
            }
        }
        return uses;
    }

    private Optional<JsonNode> read(String configuration) {
        if (configuration == null || configuration.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(objectMapper.readTree(configuration));
        } catch (JsonProcessingException e) {
            log.warn("Unable to parse a Kafka Native cluster endpoint configuration; treating it as not bound", e);
            return Optional.empty();
        }
    }

    private static Optional<String> text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.asText());
    }

    /**
     * {@link #validate(String, String, String, Collection, Collection)} for the backends of a virtual cluster replacing
     * {@code previousConfiguration}, {@code null} on create. A backend the save adds, or moves to another connection, must
     * name a registered Kafka cluster of the environment. No-op for another type of cluster.
     */
    public void validateBackends(
        String organizationId,
        String environmentId,
        @Nullable String userId,
        @Nullable Object previousConfiguration,
        Cluster cluster
    ) {
        if (cluster.getType() != ClusterType.KAFKA_VIRTUAL_CLUSTER) {
            return;
        }
        var previousUses = backendUses(previousConfiguration);
        var uses = backendUses(cluster.getConfiguration());
        for (ClusterUse added : changedUses(previousUses, uses)) {
            var crossId = added.clusterCrossId();
            if (crossId == null || crossId.isBlank()) {
                throw new InvalidDataException("A backend names no cluster. Pick a registered Kafka cluster.");
            }
            var registered = clusterQueryService
                .findByCrossIdAndEnvironmentId(crossId, environmentId)
                .filter(found -> found.getType() == ClusterType.KAFKA_CLUSTER)
                .isPresent();
            if (!registered) {
                throw new InvalidDataException(
                    "A backend names the cluster [" + crossId + "], which is not a registered Kafka cluster of this environment."
                );
            }
        }
        validate(organizationId, environmentId, userId, previousUses, uses);
    }

    private static List<ClusterUse> changedUses(Collection<ClusterUse> previousUses, Collection<ClusterUse> uses) {
        var previous = new HashSet<>(previousUses);
        return uses
            .stream()
            .filter(use -> !previous.contains(use))
            .toList();
    }

    private List<ClusterUse> backendUses(@Nullable Object configuration) {
        var virtualClusterConfiguration = configuration == null
            ? null
            : objectMapper.convertValue(configuration, KafkaVirtualClusterConfiguration.class);
        if (virtualClusterConfiguration == null || virtualClusterConfiguration.backends() == null) {
            return List.of();
        }
        return virtualClusterConfiguration
            .backends()
            .stream()
            .filter(Objects::nonNull)
            .map(backend -> new ClusterUse(backend.clusterCrossId(), backend.connectionCrossId()))
            .toList();
    }

    /**
     * Whether {@code userId} may bind an API, or a virtual cluster, to {@code cluster}. Always for a cluster other than a
     * registered Kafka cluster or a virtual cluster; never for those without a user.
     */
    public boolean canBind(String organizationId, @Nullable String userId, Cluster cluster) {
        if (cluster.getType() != ClusterType.KAFKA_CLUSTER && cluster.getType() != ClusterType.KAFKA_VIRTUAL_CLUSTER) {
            return true;
        }
        return (
            userId != null &&
            permissionDomainService.hasPermission(
                organizationId,
                userId,
                RolePermission.CLUSTER_DEFINITION,
                cluster.getId(),
                RolePermissionAction.READ
            )
        );
    }
}
