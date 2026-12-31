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
package io.gravitee.rest.api.management.v2.rest.resource.integration;

import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.use_case.ReleaseCnReservationUseCase;
import io.gravitee.apim.core.federated_subscription_status.use_case.DismissWatchedAccessUseCase;
import io.gravitee.apim.core.integration.use_case.DeclareSelfHostedBrokerUseCase;
import io.gravitee.apim.core.integration.use_case.DeleteIngestedApisUseCase;
import io.gravitee.apim.core.integration.use_case.DeleteIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.DiscoveryUseCase;
import io.gravitee.apim.core.integration.use_case.GetIngestedApisUseCase;
import io.gravitee.apim.core.integration.use_case.GetIntegrationHealthUseCase;
import io.gravitee.apim.core.integration.use_case.GetIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.StartIngestIntegrationApisUseCase;
import io.gravitee.apim.core.integration.use_case.UpdateIntegrationUseCase;
import io.gravitee.apim.core.integration.use_case.WithdrawSelfHostedBrokerUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.DateMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.DeletionWarningMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.IntegrationMapper;
import io.gravitee.rest.api.management.v2.rest.model.ApisIngest;
import io.gravitee.rest.api.management.v2.rest.model.AsyncJobStatus;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationRelease;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationReleaseResponse;
import io.gravitee.rest.api.management.v2.rest.model.CnReservationReleaseResponseHolder;
import io.gravitee.rest.api.management.v2.rest.model.DeletedIngestedApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.IngestedApiNotDeleted;
import io.gravitee.rest.api.management.v2.rest.model.IngestedApisResponse;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationIngestionResponse;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationSelfHostedDeclaration;
import io.gravitee.rest.api.management.v2.rest.model.SelfHostedBrokerDeclaration;
import io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.permissions.IntegrationPermission;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.AsyncResponse;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.container.Suspended;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.CustomLog;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class IntegrationResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private GetIntegrationUseCase getIntegrationUsecase;

    @Inject
    private UpdateIntegrationUseCase updateIntegrationUsecase;

    @Inject
    private StartIngestIntegrationApisUseCase startIngestIntegrationApisUseCase;

    @Inject
    private DiscoveryUseCase discoveryUseCase;

    @Inject
    private DeleteIntegrationUseCase deleteIntegrationUseCase;

    @Inject
    private GetIngestedApisUseCase getIngestedApisUseCase;

    @Inject
    private ReleaseCnReservationUseCase releaseCnReservationUseCase;

    @Inject
    private DismissWatchedAccessUseCase dismissWatchedAccessUseCase;

    @Inject
    private GetIntegrationHealthUseCase getIntegrationHealthUseCase;

    @Inject
    private DeclareSelfHostedBrokerUseCase declareSelfHostedBrokerUseCase;

    @Inject
    private WithdrawSelfHostedBrokerUseCase withdrawSelfHostedBrokerUseCase;

    @Inject
    DeleteIngestedApisUseCase deleteIngestedApisUseCase;

    @Inject
    private ApplicationService applicationService;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.READ }) })
    public Response getIntegrationById(@PathParam("integrationId") String integrationId) {
        var integration = getIntegrationUsecase
            .execute(
                GetIntegrationUseCase.Input.builder()
                    .integrationId(integrationId)
                    .organizationId(GraviteeContext.getCurrentOrganization())
                    .environmentId(GraviteeContext.getCurrentEnvironment())
                    .withReservedPrefixClientIds(true)
                    .applicationVisibility(applicationVisibility())
                    .build()
            )
            .integration();

        return Response.ok(IntegrationMapper.INSTANCE.map(integration)).build();
    }

    /** The same applications GET /applications returns to the caller: all for an admin, else their own. */
    private GetIntegrationUseCase.ApplicationVisibility applicationVisibility() {
        var executionContext = GraviteeContext.getExecutionContext();
        if (
            !hasPermission(
                executionContext,
                RolePermission.ENVIRONMENT_APPLICATION,
                GraviteeContext.getCurrentEnvironment(),
                RolePermissionAction.READ
            )
        ) {
            return GetIntegrationUseCase.ApplicationVisibility.NONE;
        }
        if (isAdmin()) {
            return GetIntegrationUseCase.ApplicationVisibility.ALL;
        }
        var username = getAuthenticatedUser();
        return GetIntegrationUseCase.ApplicationVisibility.only(() -> applicationService.findIdsByUser(executionContext, username));
    }

    @GET
    @Path("/health")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.READ }) })
    public Response getIntegrationHealth(@PathParam("integrationId") String integrationId) {
        return getIntegrationHealthUseCase
            .execute(
                new GetIntegrationHealthUseCase.Input(
                    integrationId,
                    GraviteeContext.getCurrentOrganization(),
                    GraviteeContext.getCurrentEnvironment(),
                    applicationId ->
                        hasPermission(
                            GraviteeContext.getExecutionContext(),
                            RolePermission.APPLICATION_DEFINITION,
                            applicationId,
                            RolePermissionAction.READ
                        )
                )
            )
            .health()
            .map(health -> Response.ok(IntegrationMapper.INSTANCE.map(health)).build())
            .orElseGet(() -> Response.noContent().build());
    }

    @PUT
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.UPDATE }) })
    public Response updateIntegration(
        @PathParam("integrationId") String integrationId,
        @Valid @NotNull UpdateIntegration updateIntegration
    ) {
        AuditInfo auditInfo = getAuditInfo();

        var integrationToUpdate = IntegrationMapper.INSTANCE.map(updateIntegration);

        var input = new UpdateIntegrationUseCase.Input(integrationId, integrationToUpdate, auditInfo);
        var updatedIntegration = updateIntegrationUsecase.execute(input).integration();
        return Response.ok(IntegrationMapper.INSTANCE.map(updatedIntegration)).build();
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.DELETE }) })
    public void deleteIntegrationById(@PathParam("integrationId") String integrationId) {
        var input = DeleteIntegrationUseCase.Input.builder().integrationId(integrationId).build();
        deleteIntegrationUseCase.execute(input);
    }

    @POST
    @Path("/_ingest")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(@Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.CREATE }))
    public void ingestApis(
        @PathParam("integrationId") String integrationId,
        @Valid @NotNull ApisIngest apisIngest,
        @Suspended final AsyncResponse response
    ) {
        AuditInfo audit = getAuditInfo();

        startIngestIntegrationApisUseCase
            .execute(new StartIngestIntegrationApisUseCase.Input(integrationId, apisIngest.getApiIds(), audit))
            .subscribe(status -> response.resume(new IntegrationIngestionResponse().status(AsyncJobStatus.PENDING)), response::resume);
    }

    @POST
    @Path("/cn-reservations/_release")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(@Permission(value = RolePermission.ENVIRONMENT_INTEGRATION, acls = { RolePermissionAction.UPDATE }))
    public CnReservationReleaseResponse releaseCnReservation(
        @PathParam("integrationId") String integrationId,
        @Valid @NotNull CnReservationRelease release
    ) {
        var output = releaseCnReservationUseCase.execute(
            ReleaseCnReservationUseCase.Input.builder()
                .integrationId(integrationId)
                .commonName(release.getCommonName())
                .acknowledged(Boolean.TRUE.equals(release.getAcknowledged()))
                .auditInfo(getAuditInfo())
                .build()
        );
        return new CnReservationReleaseResponse()
            .released(output.released())
            .commonName(output.commonName())
            .holder(new CnReservationReleaseResponseHolder().id(output.holderId()).name(output.holderName()))
            .latestCertificateExpiry(DateMapper.INSTANCE.map(output.latestCertificateExpiry()))
            .warning(output.warning());
    }

    @POST
    @Path("/watched-accesses/{subscriptionId}/_dismiss")
    @Permissions(@Permission(value = RolePermission.ENVIRONMENT_INTEGRATION, acls = { RolePermissionAction.UPDATE }))
    public Response dismissWatchedAccess(
        @PathParam("integrationId") String integrationId,
        @PathParam("subscriptionId") String subscriptionId
    ) {
        dismissWatchedAccessUseCase.execute(new DismissWatchedAccessUseCase.Input(integrationId, subscriptionId, getAuditInfo()));
        return Response.noContent().build();
    }

    @PUT
    @Path("/self-hosted-brokers/{messagingServiceId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(@Permission(value = RolePermission.ENVIRONMENT_INTEGRATION, acls = { RolePermissionAction.UPDATE }))
    public IntegrationSelfHostedDeclaration declareSelfHostedBroker(
        @PathParam("integrationId") String integrationId,
        @PathParam("messagingServiceId") String messagingServiceId,
        @Valid @NotNull SelfHostedBrokerDeclaration declaration
    ) {
        var output = declareSelfHostedBrokerUseCase.execute(
            DeclareSelfHostedBrokerUseCase.Input.builder()
                .integrationId(integrationId)
                .messagingServiceId(messagingServiceId)
                .acceptance(declaration.getAcceptance())
                .auditInfo(getAuditInfo())
                .build()
        );
        return IntegrationMapper.INSTANCE.map(output.declaration()).prerequisite(output.prerequisite());
    }

    @DELETE
    @Path("/self-hosted-brokers/{messagingServiceId}")
    @Permissions(@Permission(value = RolePermission.ENVIRONMENT_INTEGRATION, acls = { RolePermissionAction.UPDATE }))
    public Response withdrawSelfHostedBroker(
        @PathParam("integrationId") String integrationId,
        @PathParam("messagingServiceId") String messagingServiceId
    ) {
        withdrawSelfHostedBrokerUseCase.execute(
            new WithdrawSelfHostedBrokerUseCase.Input(integrationId, messagingServiceId, getAuditInfo())
        );
        return Response.noContent().build();
    }

    @GET
    @Path("/_preview")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(@Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.CREATE }))
    public void previewNewIntegrationApis(@PathParam("integrationId") String integrationId, @Suspended final AsyncResponse response) {
        AuditInfo audit = getAuditInfo();

        discoveryUseCase
            .execute(new DiscoveryUseCase.Input(integrationId, audit))
            .map(IntegrationMapper::mapper)
            .subscribe(response::resume, response::resume);
    }

    @GET
    @Path("/apis")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(@Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.READ }))
    public IngestedApisResponse getIngestedApis(
        @PathParam("integrationId") String integrationId,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        var pageable = new PageableImpl(paginationParam.getPage(), paginationParam.getPerPage());
        var input = new GetIngestedApisUseCase.Input(integrationId, pageable);

        var ingestedApis = getIngestedApisUseCase.execute(input).ingestedApis();

        var totalElements = ingestedApis.getTotalElements();
        return new IngestedApisResponse()
            .data(ingestedApis.getContent().stream().map(ApiMapper.INSTANCE::map).toList())
            .pagination(
                PaginationInfo.computePaginationInfo(totalElements, Math.toIntExact(ingestedApis.getPageElements()), paginationParam)
            )
            .links(computePaginationLinks(totalElements, paginationParam));
    }

    @DELETE
    @Path("/apis")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.INTEGRATION_DEFINITION, acls = { RolePermissionAction.DELETE }),
            @Permission(value = RolePermission.ENVIRONMENT_INTEGRATION, acls = { RolePermissionAction.DELETE }),
        }
    )
    public DeletedIngestedApisResponse deleteIngestedApis(
        @PathParam("integrationId") String integrationId,
        @QueryParam("closeInGraviteeOnly") boolean closeInGraviteeOnly,
        @QueryParam("acknowledged") boolean acknowledged
    ) {
        if (closeInGraviteeOnly && !canCloseInGraviteeOnly()) {
            throw new ForbiddenAccessException();
        }
        AuditInfo audit = getAuditInfo();

        var input = DeleteIngestedApisUseCase.Input.builder()
            .integrationId(integrationId)
            .auditInfo(audit)
            .closeInGraviteeOnly(closeInGraviteeOnly)
            .acknowledged(acknowledged)
            .build();
        var output = deleteIngestedApisUseCase.execute(input);

        return new DeletedIngestedApisResponse()
            .deleted(output.deleted())
            .skipped(output.skipped().size())
            .errors(output.failed().size())
            .skippedApis(mapNotDeleted(output.skipped()))
            .failedApis(mapNotDeleted(output.failed()))
            .deletionWarning(DeletionWarningMapper.map(output.deletionWarning()))
            .accessRequestsToRemove(DeletionWarningMapper.mapAccessRequests(output.deletionWarning().accessRequestsToRemove()));
    }

    private static List<IngestedApiNotDeleted> mapNotDeleted(List<DeleteIngestedApisUseCase.NotDeleted> apis) {
        return apis
            .stream()
            .map(api -> new IngestedApiNotDeleted().id(api.id()).name(api.name()).reason(api.reason()))
            .toList();
    }

    @GET
    @Path("/permissions")
    @Produces(MediaType.APPLICATION_JSON)
    @ApiResponse(
        responseCode = "200",
        description = "Integration permissions",
        content = @Content(
            mediaType = MediaType.APPLICATION_JSON,
            array = @ArraySchema(schema = @Schema(implementation = MemberEntity.class))
        )
    )
    public Map<String, char[]> getPermissions(@PathParam("integrationId") String integrationId) {
        if (isAdmin()) {
            final char[] rights = new char[] { CREATE.getId(), READ.getId(), UPDATE.getId(), RolePermissionAction.DELETE.getId() };
            return Arrays.stream(IntegrationPermission.values()).collect(
                Collectors.toMap(IntegrationPermission::getName, ignored -> rights)
            );
        } else if (isAuthenticated()) {
            final String username = getAuthenticatedUser();
            final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
            return membershipService.getUserMemberPermissions(
                executionContext,
                MembershipReferenceType.INTEGRATION,
                integrationId,
                username
            );
        } else {
            return Map.of();
        }
    }

    @Path("/members")
    public IntegrationMembersResource getIntegrationMembersResource() {
        return resourceContext.getResource(IntegrationMembersResource.class);
    }
}
