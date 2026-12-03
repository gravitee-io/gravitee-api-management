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

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.EnvironmentAuditLogEntity;
import io.gravitee.apim.core.cluster.crud_service.ClusterCrudService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterConfigurationAccessDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterInUseDomainService;
import io.gravitee.apim.core.cluster.domain_service.ValidateClusterService;
import io.gravitee.apim.core.cluster.model.Cluster;
import io.gravitee.apim.core.cluster.model.ClusterAuditEvent;
import io.gravitee.apim.core.cluster.model.KafkaClusterConfiguration;
import io.gravitee.apim.core.cluster.model.UpdateCluster;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.cluster.ClusterType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.util.Map;
import lombok.AllArgsConstructor;

@AllArgsConstructor
@UseCase
public class UpdateClusterUseCase {

    private final ClusterCrudService clusterCrudService;
    private final ValidateClusterService validateClusterService;
    private final AuditDomainService auditService;
    private final PermissionDomainService permissionDomainService;
    private final ObjectMapper objectMapper;
    private final ClusterConfigurationAccessDomainService clusterConfigurationAccessDomainService;
    private final ClusterInUseDomainService clusterInUseDomainService;
    private final SecretReferencePermissionDomainService secretReferencePermissionDomainService;
    private final ClusterBindingPermissionDomainService clusterBindingPermissionDomainService;

    public record Input(String clusterId, UpdateCluster updateCluster, AuditInfo auditInfo) {}

    public record Output(Cluster cluster) {}

    public Output execute(Input input) {
        Cluster clusterToUpdate = clusterCrudService.findByIdAndEnvironmentId(input.clusterId, input.auditInfo.environmentId());

        if (
            !permissionDomainService.hasPermission(
                input.auditInfo.organizationId(),
                input.auditInfo.actor().userId(),
                RolePermission.CLUSTER_CONFIGURATION,
                input.clusterId,
                RolePermissionAction.UPDATE
            )
        ) {
            input.updateCluster().setConfiguration(null);
        }

        if (input.updateCluster().getConfiguration() != null && clusterToUpdate.getType() == ClusterType.KAFKA_CLUSTER) {
            input
                .updateCluster()
                .setConfiguration(
                    KafkaClusterConfiguration.withGeneratedConnectionCrossIds(input.updateCluster().getConfiguration(), objectMapper)
                );
            // Connections that do not map are rejected by the validation below
            KafkaClusterConfiguration.connectionsOf(input.updateCluster().getConfiguration(), objectMapper).ifPresent(sent ->
                clusterInUseDomainService.checkRemovedConnectionsNotUsed(
                    clusterToUpdate,
                    clusterToUpdate.getKafkaClusterConfiguration(objectMapper),
                    sent,
                    input.auditInfo.environmentId(),
                    "save"
                )
            );
        }
        Cluster clusterBeforeUpdate = clusterToUpdate.withoutCredentials();

        // Emptying the backends of a virtual cluster is a plain edit: a DEPLOYED cluster flips to
        // PENDING (gateway keeps serving the previous configuration) and the emptied configuration
        // is simply not deployable (DeployClusterUseCase rejects virtual clusters without backends).
        Cluster existingClusterSnapshot = Cluster.builder()
            .id(clusterToUpdate.getId())
            .crossId(clusterToUpdate.getCrossId())
            .type(clusterToUpdate.getType())
            .name(clusterToUpdate.getName())
            .environmentId(clusterToUpdate.getEnvironmentId())
            .organizationId(clusterToUpdate.getOrganizationId())
            .build();

        var storedConfiguration = clusterToUpdate.getConfiguration();
        clusterToUpdate.update(input.updateCluster());
        secretReferencePermissionDomainService.validate(
            input.auditInfo().organizationId(),
            input.auditInfo().environmentId(),
            input.auditInfo().actor().userId(),
            storedConfiguration,
            clusterToUpdate.getConfiguration()
        );

        validateClusterService.validateForUpdate(existingClusterSnapshot, clusterToUpdate);
        clusterBindingPermissionDomainService.validateBackends(
            input.auditInfo().organizationId(),
            input.auditInfo().environmentId(),
            input.auditInfo().actor().userId(),
            storedConfiguration,
            clusterToUpdate
        );

        Cluster updatedCluster = clusterCrudService.update(clusterToUpdate);

        createAuditLog(clusterBeforeUpdate, updatedCluster.withoutCredentials(), input.auditInfo());

        return new Output(
            clusterConfigurationAccessDomainService.visibleTo(
                updatedCluster,
                input.auditInfo().organizationId(),
                input.auditInfo().actor().userId()
            )
        );
    }

    private void createAuditLog(Cluster clusterBeforeUpdate, Cluster updatedCluster, AuditInfo auditInfo) {
        auditService.createEnvironmentAuditLog(
            EnvironmentAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .event(ClusterAuditEvent.CLUSTER_UPDATED)
                .actor(auditInfo.actor())
                .oldValue(clusterBeforeUpdate)
                .newValue(updatedCluster)
                .createdAt(updatedCluster.getUpdatedAt().atZone(TimeProvider.clock().getZone()))
                .properties(Map.of(AuditProperties.CLUSTER, updatedCluster.getId()))
                .build()
        );
    }
}
