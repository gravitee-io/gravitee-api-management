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
package io.gravitee.rest.api.management.v2.rest.resource.environment;

import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.tls_capture.use_case.GetTlsCaptureStateUseCase;
import io.gravitee.apim.core.tls_capture.use_case.UpdateTlsCaptureSettingsUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.TlsCaptureMapper;
import io.gravitee.rest.api.management.v2.rest.model.TlsCaptureState;
import io.gravitee.rest.api.management.v2.rest.model.UpdateTlsCaptureSettings;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Produces;

public class EnvironmentTlsCaptureResource extends AbstractResource {

    @Inject
    private GetTlsCaptureStateUseCase getTlsCaptureStateUseCase;

    @Inject
    private UpdateTlsCaptureSettingsUseCase updateTlsCaptureSettingsUseCase;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = { RolePermissionAction.READ }),
            @Permission(value = RolePermission.ENVIRONMENT_PLATFORM, acls = { RolePermissionAction.READ }),
        }
    )
    public TlsCaptureState getTlsCaptureState() {
        var executionContext = GraviteeContext.getExecutionContext();
        var output = getTlsCaptureStateUseCase.execute(
            new GetTlsCaptureStateUseCase.Input(
                executionContext.getOrganizationId(),
                executionContext.getEnvironmentId(),
                canReadInstances(executionContext)
            )
        );
        return TlsCaptureMapper.INSTANCE.map(output.state());
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.ENVIRONMENT_SETTINGS, acls = { RolePermissionAction.UPDATE }) })
    public TlsCaptureState updateTlsCaptureSettings(@Valid @NotNull UpdateTlsCaptureSettings request) {
        var executionContext = GraviteeContext.getExecutionContext();
        var userDetails = getAuthenticatedUserDetails();
        var auditInfo = AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .environmentId(executionContext.getEnvironmentId())
            .actor(
                AuditActor.builder()
                    .userId(userDetails.getUsername())
                    .userSource(userDetails.getSource())
                    .userSourceId(userDetails.getSourceId())
                    .build()
            )
            .build();

        var output = updateTlsCaptureSettingsUseCase.execute(
            new UpdateTlsCaptureSettingsUseCase.Input(
                Boolean.TRUE.equals(request.getEnabled()),
                TlsCaptureMapper.INSTANCE.map(request.getMode()),
                request.getSnapshotDurationHours(),
                !Boolean.FALSE.equals(request.getIncludePlainHttp()),
                !Boolean.FALSE.equals(request.getIncludeCertificateMetadata()),
                auditInfo,
                canReadInstances(executionContext)
            )
        );
        return TlsCaptureMapper.INSTANCE.map(output.state());
    }

    private boolean canReadInstances(ExecutionContext executionContext) {
        return hasPermission(
            executionContext,
            RolePermission.ENVIRONMENT_INSTANCE,
            executionContext.getEnvironmentId(),
            RolePermissionAction.READ
        );
    }
}
