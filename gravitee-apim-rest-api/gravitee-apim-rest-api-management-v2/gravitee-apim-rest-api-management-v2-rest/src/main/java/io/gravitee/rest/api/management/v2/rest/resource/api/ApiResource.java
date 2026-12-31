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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static io.gravitee.apim.core.utils.CollectionUtils.stream;
import static io.gravitee.rest.api.model.permissions.SystemRole.PRIMARY_OWNER;
import static java.util.Collections.emptyList;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api.exception.ApiInvalidDefinitionVersionException;
import io.gravitee.apim.core.api.exception.ApiInvalidTypeException;
import io.gravitee.apim.core.api.model.HttpListenerPathMappings;
import io.gravitee.apim.core.api.model.UpdateNativeApi;
import io.gravitee.apim.core.api.model.crd.IDExportStrategy;
import io.gravitee.apim.core.api.model.import_definition.GraviteeDefinition;
import io.gravitee.apim.core.api.model.import_definition.ImportDefinition;
import io.gravitee.apim.core.api.model.property.EncryptedPropertyAuditMarker;
import io.gravitee.apim.core.api.model.utils.MigrationResult;
import io.gravitee.apim.core.api.use_case.DetachAutomatedApiUseCase;
import io.gravitee.apim.core.api.use_case.ExportApiCRDUseCase;
import io.gravitee.apim.core.api.use_case.ExportApiUseCase;
import io.gravitee.apim.core.api.use_case.GetApiDefinitionUseCase;
import io.gravitee.apim.core.api.use_case.GetExposedEntrypointsUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiDefinitionFromUrlUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiDefinitionUseCase;
import io.gravitee.apim.core.api.use_case.ImportApiPathMappingsUseCase;
import io.gravitee.apim.core.api.use_case.MigrateApiUseCase;
import io.gravitee.apim.core.api.use_case.OAIToUpdateApiUseCase;
import io.gravitee.apim.core.api.use_case.PatchApiUseCase;
import io.gravitee.apim.core.api.use_case.RollbackApiUseCase;
import io.gravitee.apim.core.api.use_case.UpdateApiDefinitionFromImportUseCase;
import io.gravitee.apim.core.api.use_case.UpdateApiGroupsUseCase;
import io.gravitee.apim.core.api.use_case.UpdateFederatedApiUseCase;
import io.gravitee.apim.core.api.use_case.UpdateNativeApiUseCase;
import io.gravitee.apim.core.api.use_case.WsdlToUpdateApiUseCase;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.Excludable;
import io.gravitee.apim.core.documentation.domain_service.PageSourceDomainService;
import io.gravitee.apim.core.promotion.use_case.CreatePromotionUseCase;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.apim.infra.json.jackson.PlanGatewayDetailsPayloadMask;
import io.gravitee.common.component.Lifecycle;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.nativeapi.mqtt.MqttListener;
import io.gravitee.rest.api.exception.InvalidImageException;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiCRDMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.ApiMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.ApplicationMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.DeletionWarningMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.DuplicateApiMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.ImportExportApiMapper;
import io.gravitee.rest.api.management.v2.rest.mapper.PromotionMapper;
import io.gravitee.rest.api.management.v2.rest.model.ApiCRD;
import io.gravitee.rest.api.management.v2.rest.model.ApiPathMappings;
import io.gravitee.rest.api.management.v2.rest.model.ApiReview;
import io.gravitee.rest.api.management.v2.rest.model.ApiRollback;
import io.gravitee.rest.api.management.v2.rest.model.ApiTransferOwnership;
import io.gravitee.rest.api.management.v2.rest.model.ApiWorkflowState;
import io.gravitee.rest.api.management.v2.rest.model.DuplicateApiOptions;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.ExportApiV4;
import io.gravitee.rest.api.management.v2.rest.model.ImportApiPathMappings;
import io.gravitee.rest.api.management.v2.rest.model.ImportSwaggerDescriptor;
import io.gravitee.rest.api.management.v2.rest.model.ImportWsdlDescriptor;
import io.gravitee.rest.api.management.v2.rest.model.MigrationReportResponses;
import io.gravitee.rest.api.management.v2.rest.model.MigrationReportResponsesIssuesInner;
import io.gravitee.rest.api.management.v2.rest.model.MigrationStateType;
import io.gravitee.rest.api.management.v2.rest.model.Pagination;
import io.gravitee.rest.api.management.v2.rest.model.PlanV4;
import io.gravitee.rest.api.management.v2.rest.model.PromotionRequest;
import io.gravitee.rest.api.management.v2.rest.model.SubscribersResponse;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiFederated;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiV2;
import io.gravitee.rest.api.management.v2.rest.model.UpdateApiV4;
import io.gravitee.rest.api.management.v2.rest.model.UpdateGenericApi;
import io.gravitee.rest.api.management.v2.rest.model.VerifyApiDeploymentResponse;
import io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo;
import io.gravitee.rest.api.management.v2.rest.provider.ObjectMapperResolver;
import io.gravitee.rest.api.management.v2.rest.provider.YamlWriter;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.analytics.ApiAnalyticsResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.audit.ApiAuditsResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.debug.ApiDebugResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.event.ApiEventsResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.health.ApiHealthResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.log.ApiLogsResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.scoring.ApiScoringResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.specgen.ApiSpecGenResource;
import io.gravitee.rest.api.management.v2.rest.resource.documentation.ApiPagesResource;
import io.gravitee.rest.api.management.v2.rest.resource.param.LifecycleAction;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.management.v2.rest.utils.ApiDefinitionFilter;
import io.gravitee.rest.api.model.ImportSwaggerDescriptorEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.WorkflowState;
import io.gravitee.rest.api.model.api.ApiDeploymentEntity;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.application.ApplicationQuery;
import io.gravitee.rest.api.model.common.Sortable;
import io.gravitee.rest.api.model.common.SortableImpl;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativeApiEntity;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.rest.security.StoredImageResponse;
import io.gravitee.rest.api.service.ApiDuplicatorService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiDefinitionVersionNotSupportedException;
import io.gravitee.rest.api.service.exceptions.ApiDuplicateException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException;
import io.gravitee.rest.api.service.exceptions.InvalidLicenseException;
import io.gravitee.rest.api.service.exceptions.MissingPermissionException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.TransferOwnershipNotAllowedException;
import io.gravitee.rest.api.service.sanitizer.ImageUtils;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.v4.ApiDuplicateService;
import io.gravitee.rest.api.service.v4.ApiImagesService;
import io.gravitee.rest.api.service.v4.ApiLicenseService;
import io.gravitee.rest.api.service.v4.ApiStateService;
import io.gravitee.rest.api.service.v4.ApiWorkflowStateService;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.CacheControl;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.SneakyThrows;

/**
 * Defines the REST resources to manage API v4.
 *
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
public class ApiResource extends AbstractResource {

    private static final jakarta.ws.rs.core.MediaType JSON_PATCH_MEDIA_TYPE = new jakarta.ws.rs.core.MediaType(
        "application",
        "json-patch+json"
    );

    private static final ObjectMapper RESPONSE_MAPPER = new ObjectMapperResolver().getContext(Object.class);
    private static final String REVIEWS_ACTION_ASK = "ask";
    private static final String REVIEWS_ACTION_ACCEPT = "accept";
    private static final String REVIEWS_ACTION_REJECT = "reject";
    private static final Map<String, Excludable> MAPPING_EXCLUDE_EXPORT_PARAMS = Map.of(
        "groups",
        Excludable.GROUPS,
        "plans",
        Excludable.PLANS,
        "members",
        Excludable.MEMBERS,
        "pages",
        Excludable.PAGES_MEDIA,
        "metadata",
        Excludable.METADATA
    );

    private static final Map<DuplicateApiOptions.FilteredFieldsEnum, Excludable> MAPPING_EXCLUDE_DUPLICATE_PARAMS = Map.of(
        DuplicateApiOptions.FilteredFieldsEnum.GROUPS,
        Excludable.GROUPS,
        DuplicateApiOptions.FilteredFieldsEnum.PLANS,
        Excludable.PLANS,
        DuplicateApiOptions.FilteredFieldsEnum.MEMBERS,
        Excludable.MEMBERS,
        DuplicateApiOptions.FilteredFieldsEnum.PAGES,
        Excludable.PAGES_MEDIA
    );

    @Context
    private ResourceContext resourceContext;

    @Inject
    private ParameterService parameterService;

    @Inject
    private ApiStateService apiStateService;

    @Inject
    private ApiImagesService apiImagesService;

    @Inject
    private ExportApiUseCase exportApiUseCase;

    @Inject
    private PageSourceDomainService pageSourceDomainService;

    @Inject
    private ImportApiDefinitionUseCase importApiDefinitionUseCase;

    @Inject
    private SubscriptionService subscriptionService;

    @Inject
    private ApplicationService applicationService;

    @Inject
    private ApiLicenseService apiLicenseService;

    @Inject
    private ApiWorkflowStateService apiWorkflowStateService;

    @Inject
    private ApiDuplicatorService apiDuplicatorService;

    @Inject
    private ApiDuplicateService duplicateApiService;

    @Inject
    private PatchApiUseCase patchApiUseCase;

    @Inject
    UpdateFederatedApiUseCase updateFederatedApiUseCase;

    @Inject
    ExportApiCRDUseCase exportApiCRDUseCase;

    @Inject
    private RollbackApiUseCase rollbackApiUseCase;

    @Inject
    private GetApiDefinitionUseCase getApiDefinitionUseCase;

    @Inject
    UpdateNativeApiUseCase updateNativeApiUseCase;

    @Inject
    GetExposedEntrypointsUseCase getExposedEntrypointsUseCase;

    @Inject
    MigrateApiUseCase migrateApiUseCase;

    @Inject
    CreatePromotionUseCase promotionUseCase;

    @Inject
    private DetachAutomatedApiUseCase detachAutomatedApiUseCase;

    @Inject
    private UpdateApiDefinitionFromImportUseCase updateApiDefinitionUseCase;

    @Inject
    private ImportApiDefinitionFromUrlUseCase importApiDefinitionFromUrlUseCase;

    @Inject
    private ImportConfiguration importConfiguration;

    @Inject
    private RemoteApiDefinitionParser remoteApiDefinitionParser;

    @Inject
    private OAIToUpdateApiUseCase oaiToUpdateApiUseCase;

    @Inject
    private WsdlToUpdateApiUseCase wsdlToUpdateApiUseCase;

    @Inject
    private UpdateApiGroupsUseCase updateApiGroupsUseCase;

    @Inject
    private ImportApiPathMappingsUseCase importApiPathMappingsUseCase;

    @Context
    protected UriInfo uriInfo;

    @Path("/plans")
    public ApiPlansResource getApiPlansResource() {
        return resourceContext.getResource(ApiPlansResource.class);
    }

    @Path("/subscriptions")
    public ApiSubscriptionsResource getApiSubscriptionsResource() {
        return resourceContext.getResource(ApiSubscriptionsResource.class);
    }

    @Path("/members")
    public ApiMembersResource getApiMembersResource() {
        return resourceContext.getResource(ApiMembersResource.class);
    }

    @Path("/primaryowner")
    public PrimaryOwnerResource getApiPrimaryOwner() {
        return resourceContext.getResource(PrimaryOwnerResource.class);
    }

    @Path("/logs")
    public ApiLogsResource getApiLogsResource() {
        return resourceContext.getResource(ApiLogsResource.class);
    }

    @Path("/analytics")
    public ApiAnalyticsResource getApiAnalyticsResource() {
        return resourceContext.getResource(ApiAnalyticsResource.class);
    }

    @Path("/health")
    public ApiHealthResource geApiHealthResource() {
        return resourceContext.getResource(ApiHealthResource.class);
    }

    @Path("/audits")
    public ApiAuditsResource getApiAuditsResource() {
        return resourceContext.getResource(ApiAuditsResource.class);
    }

    @Path("/events")
    public ApiEventsResource getApiEventsResource() {
        return resourceContext.getResource(ApiEventsResource.class);
    }

    @Path("/pages")
    public ApiPagesResource getApiPagesResource() {
        return resourceContext.getResource(ApiPagesResource.class);
    }

    @Path("/portal-navigation-items")
    public ApiDocumentationNavigationResource getApiDocumentationNavigationResource() {
        return resourceContext.getResource(ApiDocumentationNavigationResource.class);
    }

    @Path("/metadata")
    public ApiMetadataResource getApiMetadataResource() {
        return resourceContext.getResource(ApiMetadataResource.class);
    }

    @Path("/debug")
    public ApiDebugResource getApiDebugResource() {
        return resourceContext.getResource(ApiDebugResource.class);
    }

    @Path("/api-products")
    public ApiProductsResource getApiProductsResource() {
        return resourceContext.getResource(ApiProductsResource.class);
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response getApiById(@PathParam("apiId") String apiId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final GenericApiEntity apiEntity = getGenericApiEntityById(apiId, false);
        // The deployment state compares the API with its deployed definition: compute it before any filtering
        final boolean isSynchronized = apiStateService.isSynchronized(executionContext, apiEntity);
        prepareDataForResponse(apiId, executionContext, apiEntity);
        return apiResponse(apiEntity, isSynchronized);
    }

    @PUT
    @Path("/_import/definition")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiWithDefinition(@PathParam("apiId") String apiId, @Valid ExportApiV4 apiToImport) {
        verifyImage(apiToImport.getApiPicture(), "picture");
        verifyImage(apiToImport.getApiBackground(), "background");

        ImportDefinition importDefinition = ImportExportApiMapper.INSTANCE.toImportDefinition(apiToImport);
        if (!canReadFullApiPlan(apiId)) {
            // The caller exports the plans without their gateway details: what it sends back for them is not its own
            importDefinition.setPlans(null);
        }

        var audit = getAuditInfo();
        UpdateApiDefinitionFromImportUseCase.Output output = updateApiDefinitionUseCase.execute(
            new UpdateApiDefinitionFromImportUseCase.Input(apiId, importDefinition, audit)
        );

        if (cannotReadApiDefinition(apiId)) {
            // Like the other write responses: the API as the caller reads it
            return apiResponseFor(apiId, getGenericApiEntityById(apiId, false));
        }

        boolean isSynchronized = apiStateService.isSynchronized(
            GraviteeContext.getExecutionContext(),
            getGenericApiEntityById(apiId, false)
        );

        return Response.ok().entity(ApiMapper.INSTANCE.map(output.apiWithFlows(), uriInfo, isSynchronized)).build();
    }

    @PUT
    @Path("/_import/definition-url")
    @Consumes(MediaType.TEXT_PLAIN)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiWithDefinitionFromUrl(@PathParam("apiId") String apiId, @NotNull String apiDefinitionUrl) {
        var input = new ImportApiDefinitionFromUrlUseCase.Input(
            GraviteeContext.getExecutionContext().getOrganizationId(),
            apiDefinitionUrl,
            importConfiguration.getImportWhitelist(),
            importConfiguration.isAllowImportFromPrivate()
        );
        var output = importApiDefinitionFromUrlUseCase.execute(input);

        ExportApiV4 apiToImport = remoteApiDefinitionParser.parseAndValidate(output.apiDefinitionContent());
        return updateApiWithDefinition(apiId, apiToImport);
    }

    @PUT
    @Path("/_import/swagger")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiFromSwagger(@PathParam("apiId") String apiId, @Valid @NotNull ImportSwaggerDescriptor descriptor) {
        var audit = getAuditInfo();
        var importSwaggerDescriptor = ImportSwaggerDescriptorEntity.builder()
            .payload(descriptor.getPayload())
            .withPolicies(descriptor.getWithPolicies() != null ? new ArrayList<>(descriptor.getWithPolicies()) : null)
            .withPolicyPaths(Boolean.TRUE.equals(descriptor.getWithPolicyPaths()))
            .withPathMapping(Boolean.TRUE.equals(descriptor.getWithPathMapping()))
            .build();

        var output = oaiToUpdateApiUseCase.execute(
            OAIToUpdateApiUseCase.Input.builder()
                .apiId(apiId)
                .importSwaggerDescriptor(importSwaggerDescriptor)
                .withDocumentation(Boolean.TRUE.equals(descriptor.getWithDocumentation()))
                .withOASValidationPolicy(Boolean.TRUE.equals(descriptor.getWithOASValidationPolicy()))
                .withPolicyPaths(Boolean.TRUE.equals(descriptor.getWithPolicyPaths()))
                .auditInfo(audit)
                .build()
        );

        boolean isSynchronized = apiStateService.isSynchronized(
            GraviteeContext.getExecutionContext(),
            getGenericApiEntityById(apiId, false)
        );
        return Response.ok().entity(ApiMapper.INSTANCE.map(output.apiWithFlows(), uriInfo, isSynchronized)).build();
    }

    @POST
    @Path("/path-mappings/_import")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response importApiPathMappings(@PathParam("apiId") String apiId, @Valid @NotNull ImportApiPathMappings body) {
        var output = importApiPathMappingsUseCase.execute(
            new ImportApiPathMappingsUseCase.Input(apiId, body.getPageId(), Boolean.TRUE.equals(body.getOverwrite()), getAuditInfo())
        );
        return Response.ok().entity(new ApiPathMappings().pathMappings(new ArrayList<>(output.pathMappings()))).build();
    }

    @PUT
    @Path("/_import/wsdl")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiFromWsdl(@PathParam("apiId") String apiId, @Valid @NotNull ImportWsdlDescriptor descriptor) {
        var audit = getAuditInfo();
        var output = wsdlToUpdateApiUseCase.execute(
            WsdlToUpdateApiUseCase.Input.of(
                apiId,
                descriptor.getPayload(),
                ImportWsdlDescriptor.TypeEnum.URL.equals(descriptor.getType()),
                Boolean.TRUE.equals(descriptor.getWithDocumentation()),
                Boolean.TRUE.equals(descriptor.getWithOASValidationPolicy()),
                Optional.ofNullable(descriptor.getWithPolicies()).map(ArrayList::new).orElse(null),
                audit
            )
        );

        boolean isSynchronized = apiStateService.isSynchronized(
            GraviteeContext.getExecutionContext(),
            getGenericApiEntityById(apiId, false)
        );
        return Response.ok().entity(ApiMapper.INSTANCE.map(output.apiWithFlows(), uriInfo, isSynchronized)).build();
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE),
            @Permission(value = RolePermission.API_GATEWAY_DEFINITION, acls = RolePermissionAction.UPDATE),
        }
    )
    public Response updateApi(
        @Context HttpHeaders headers,
        @PathParam("apiId") String apiId,
        @Valid @NotNull final UpdateGenericApi updateApi
    ) {
        return switch (updateApi.getDefinitionVersion()) {
            case V4 -> {
                final boolean keepStoredFlows = cannotReadApiDefinition(apiId);
                final GenericApiEntity currentEntity = getGenericApiEntityById(apiId, false, keepStoredFlows, false, false);
                evaluateIfMatch(headers, Long.toString(currentEntity.getUpdatedAt().getTime()));
                if (!(currentEntity instanceof ApiEntity) && !(currentEntity instanceof NativeApiEntity)) {
                    yield Response.status(Response.Status.BAD_REQUEST).entity(apiInvalid(apiId)).build();
                }
                yield apiResponseFor(apiId, updateApiV4(currentEntity, (UpdateApiV4) updateApi, keepStoredFlows));
            }
            case V2 -> {
                final boolean keepStoredFlows = cannotReadApiDefinition(apiId);
                final GenericApiEntity currentEntity = getGenericApiEntityById(apiId, false, keepStoredFlows, false, false);
                evaluateIfMatch(headers, Long.toString(currentEntity.getUpdatedAt().getTime()));
                yield currentEntity instanceof io.gravitee.rest.api.model.api.ApiEntity
                    ? apiResponseFor(apiId, updateApiV2(currentEntity, (UpdateApiV2) updateApi, keepStoredFlows))
                    : Response.status(Response.Status.BAD_REQUEST).entity(apiInvalid(apiId)).build();
            }
            case FEDERATED -> {
                var input = UpdateFederatedApiUseCase.Input.builder()
                    .apiToUpdate(ApiMapper.INSTANCE.mapToApiCore((UpdateApiFederated) updateApi, apiId))
                    .auditInfo(getAuditInfo())
                    .build();
                var output = updateFederatedApiUseCase.execute(input);

                yield apiResponse(
                    ApiAdapter.INSTANCE.toFederatedApiEntity(
                        ApiAdapter.INSTANCE.toRepository(output.updatedApi()),
                        output.primaryOwnerEntity()
                    )
                );
            }
            default -> throw new ApiDefinitionVersionNotSupportedException(updateApi.getDefinitionVersion().name());
        };
    }

    @PATCH
    @Consumes({ MediaType.APPLICATION_JSON, "application/merge-patch+json", "application/json-patch+json" })
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions(
        {
            @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE),
            @Permission(value = RolePermission.API_GATEWAY_DEFINITION, acls = RolePermissionAction.UPDATE),
        }
    )
    public Response patchApi(
        @PathParam("apiId") String apiId,
        @QueryParam("dryRun") @DefaultValue("false") boolean dryRun,
        @Context HttpHeaders headers,
        String body
    ) {
        final var currentEntity = getGenericApiEntityById(apiId, false, false, false, false);

        if (!DefinitionVersion.V4.equals(currentEntity.getDefinitionVersion())) {
            throw new ApiInvalidDefinitionVersionException(apiId);
        }
        if (!(currentEntity instanceof ApiEntity httpApi) || !ApiType.PROXY.equals(httpApi.getType())) {
            throw new ApiInvalidTypeException(apiId, ApiType.PROXY);
        }

        if (currentEntity.getUpdatedAt() != null) {
            evaluateIfMatchStrictly(headers, Long.toString(currentEntity.getUpdatedAt().getTime()));
        }

        var contentType = headers.getMediaType();
        var patchType = contentType != null && JSON_PATCH_MEDIA_TYPE.isCompatible(contentType)
            ? PatchApiUseCase.PatchType.JSON_PATCH
            : PatchApiUseCase.PatchType.MERGE_PATCH;

        var input = PatchApiUseCase.Input.builder()
            .apiId(apiId)
            .patchType(patchType)
            .patchBody(body)
            .dryRun(dryRun)
            .auditInfo(getAuditInfo())
            .withoutDefinitionRead(cannotReadApiDefinition(apiId))
            .build();
        var output = patchApiUseCase.execute(input);
        if (cannotReadApiDefinition(apiId)) {
            ApiDefinitionFilter.filterSensitiveDefinitionData(output.api().getApiDefinitionHttpV4());
        }
        var apiV4 = ApiMapper.INSTANCE.mapToV4(output.api(), uriInfo, null);
        apiV4.primaryOwner(ApiMapper.INSTANCE.map(output.primaryOwner()));
        apiV4.workflowState(output.workflowState() != null ? ApiWorkflowState.valueOf(output.workflowState().name()) : null);
        var rawUpdatedAt = output.api().getUpdatedAt();
        var updatedAt = rawUpdatedAt != null ? Date.from(rawUpdatedAt.toInstant()) : null;
        return applyCacheHeaders(Response.ok(apiV4), updatedAt).build();
    }

    @PUT
    @Path("groups")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_MEMBER, acls = { RolePermissionAction.UPDATE }) })
    public Response updateApiGroups(@PathParam("apiId") String apiId, @Valid @NotNull final List<@NotNull String> groups) {
        var groupsSet = Set.copyOf(groups);
        var output = updateApiGroupsUseCase.execute(new UpdateApiGroupsUseCase.Input(apiId, groupsSet, getAuditInfo()));
        return Response.ok().entity(output.groups()).build();
    }

    /**
     * The API is returned without its flows to a caller who cannot read its definition, so the flows such a caller sends back are not
     * its own: the stored ones are kept.
     */
    private boolean cannotReadApiDefinition(String apiId) {
        return !hasPermission(GraviteeContext.getExecutionContext(), RolePermission.API_DEFINITION, apiId, RolePermissionAction.READ);
    }

    private GenericApiEntity updateApiV4(GenericApiEntity currentEntity, UpdateApiV4 updateApiV4, boolean keepStoredFlows) {
        return currentEntity instanceof NativeApiEntity nativeApi
            ? updateNativeApiV4(nativeApi, updateApiV4, keepStoredFlows)
            : updateHttpApiV4(currentEntity, updateApiV4, keepStoredFlows);
    }

    private NativeApiEntity updateNativeApiV4(NativeApiEntity currentEntity, UpdateApiV4 updateApiV4, boolean keepStoredFlows) {
        UpdateNativeApi apiToUpdate = ApiMapper.INSTANCE.mapToUpdateNativeApi(updateApiV4, currentEntity.getId());

        if (
            !hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                currentEntity.getId(),
                RolePermissionAction.UPDATE
            ) &&
            !Objects.equals(currentEntity.getPrimaryOwner().getId(), getAuthenticatedUser()) &&
            !isAdmin()
        ) {
            apiToUpdate.setListeners(currentEntity.getListeners());
        }
        if (keepStoredFlows) {
            apiToUpdate.setFlows(currentEntity.getFlows());
        }

        var result = updateNativeApiUseCase.execute(new UpdateNativeApiUseCase.Input(apiToUpdate, getAuditInfo()));
        return ApiAdapter.INSTANCE.toNativeApiEntity(result.updatedApi());
    }

    private ApiEntity updateHttpApiV4(GenericApiEntity currentEntity, UpdateApiV4 updateApiV4, boolean keepStoredFlows) {
        UpdateApiEntity apiToUpdate = ApiMapper.INSTANCE.map(updateApiV4, currentEntity.getId());
        // Force listeners if user is not the primary_owner or an administrator
        if (
            !hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                currentEntity.getId(),
                RolePermissionAction.UPDATE
            ) &&
            !Objects.equals(currentEntity.getPrimaryOwner().getId(), getAuthenticatedUser()) &&
            !isAdmin()
        ) {
            keepStoredListenersExceptPathMappings(apiToUpdate, (ApiEntity) currentEntity);
        }
        if (keepStoredFlows) {
            apiToUpdate.setFlows(((ApiEntity) currentEntity).getFlows());
        }

        final ApiEntity updatedApi = apiServiceV4.update(
            GraviteeContext.getExecutionContext(),
            currentEntity.getId(),
            apiToUpdate,
            false, //TODO as plans should be updated in a separate endpoint, we don't need to check for plans. Once "/v4" resources in MAPI V1 are removed, we can remove this parameter.
            getAuthenticatedUser()
        );
        return updatedApi;
    }

    private void keepStoredListenersExceptPathMappings(UpdateApiEntity apiToUpdate, ApiEntity currentEntity) {
        var storedListeners = currentEntity.getListeners();
        var requestedMappings = HttpListenerPathMappings.firstHttpListenerMappings(apiToUpdate.getListeners());
        if (requestedMappings.isPresent()) {
            apiToUpdate.setListeners(HttpListenerPathMappings.withFirstHttpListenerMappings(storedListeners, requestedMappings.get()));
        } else {
            apiToUpdate.setListeners(storedListeners);
        }
    }

    private GenericApiEntity updateApiV2(GenericApiEntity currentEntity, UpdateApiV2 updateApiV2, boolean keepStoredFlows) {
        io.gravitee.rest.api.model.api.UpdateApiEntity apiToUpdate = ApiMapper.INSTANCE.map(updateApiV2);
        // Force context-path if user is not the primary_owner or an administrator
        if (
            !hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_GATEWAY_DEFINITION,
                currentEntity.getId(),
                RolePermissionAction.UPDATE
            ) &&
            !Objects.equals(currentEntity.getPrimaryOwner().getId(), getAuthenticatedUser()) &&
            !isAdmin()
        ) {
            apiToUpdate.getProxy().setVirtualHosts(((io.gravitee.rest.api.model.api.ApiEntity) currentEntity).getProxy().getVirtualHosts());
        }
        if (keepStoredFlows) {
            apiToUpdate.setFlows(((io.gravitee.rest.api.model.api.ApiEntity) currentEntity).getFlows());
        }
        final io.gravitee.rest.api.model.api.ApiEntity updatedApi = apiService.update(
            GraviteeContext.getExecutionContext(),
            currentEntity.getId(),
            apiToUpdate,
            false
        );
        return updatedApi;
    }

    @DELETE
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.DELETE) })
    public Response deleteApi(
        @PathParam("apiId") String apiId,
        @QueryParam("closePlans") boolean closePlans,
        @QueryParam("acknowledged") boolean acknowledged
    ) {
        return DeletionWarningMapper.answer(apiServiceV4.delete(GraviteeContext.getExecutionContext(), apiId, closePlans, acknowledged));
    }

    @POST
    @Path("/deployments")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response deployApi(@PathParam("apiId") String apiId, @Valid final ApiDeploymentEntity apiDeploymentEntity) {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        apiLicenseService.checkLicense(executionContext, apiId);
        GenericApiEntity apiEntity = apiStateService.deploy(executionContext, apiId, getAuthenticatedUser(), apiDeploymentEntity);
        return applyCacheHeaders(Response.accepted(), apiEntity.getUpdatedAt()).build();
    }

    @GET
    @Path("/deployments/current")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response getApiDeployments(@PathParam("apiId") String apiId) {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        apiLicenseService.checkLicense(executionContext, apiId);

        var output = getApiDefinitionUseCase.execute(new GetApiDefinitionUseCase.Input(apiId));
        if (output.apiDefinition() == null) {
            return Response.status(Response.Status.BAD_REQUEST)
                .entity(
                    new Error()
                        .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
                        .message("Get current deployment for FEDERATED API is not supported")
                        .technicalCode("api.deployment.federated")
                )
                .build();
        }
        if (!canReadFullApiPlan(apiId)) {
            // Like the deployment events: the plans of the deployed definition come without their gateway details
            return Response.ok(withoutPlanGatewayDetails(output.apiDefinition()), MediaType.APPLICATION_JSON).build();
        }
        return Response.ok(output.apiDefinition()).build();
    }

    private static String withoutPlanGatewayDetails(Object apiDefinition) {
        try {
            return PlanGatewayDetailsPayloadMask.mask(RESPONSE_MAPPER.writeValueAsString(apiDefinition));
        } catch (JsonProcessingException e) {
            throw new TechnicalManagementException("An error occurs while trying to serialize the API definition", e);
        }
    }

    @GET
    @Path("/deployments/_verify")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response verifyApiDeployment(@PathParam("apiId") String apiId) {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        try {
            apiLicenseService.checkLicense(executionContext, apiId);
            return Response.ok(new VerifyApiDeploymentResponse().ok(true)).build();
        } catch (ForbiddenFeatureException | InvalidLicenseException | TechnicalManagementException e) {
            return Response.ok(new VerifyApiDeploymentResponse().ok(false).reason(e.getMessage())).build();
        }
    }

    @GET
    @Path("/_export/definition")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response exportApiDefinition(
        @PathParam("apiId") String apiId,
        @QueryParam("excludeAdditionalData") Set<String> excludeAdditionalData
    ) {
        var auditInfo = getAuditInfo();
        var excluded = stream(excludeAdditionalData).flatMap(ApiResource::mapExcludedExportParams).toList();
        var input = canUpdateApiDefinition(GraviteeContext.getExecutionContext(), apiId)
            ? ExportApiUseCase.Input.withEncryptedValues(apiId, auditInfo, excluded)
            : ExportApiUseCase.Input.of(apiId, auditInfo, excluded);
        var export = exportApiUseCase.execute(input);
        maskPageSources(export.definition());
        var exportedApi = ImportExportApiMapper.INSTANCE.map(export.definition());
        if (!canReadFullApiPlan(apiId)) {
            leavePlanGatewayDetailsOut(exportedApi);
        }

        return Response.ok(exportedApi)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment;filename=%s".formatted(export.filename()))
            .build();
    }

    /**
     * The plans exported to a caller who cannot read their gateway details come without them, like the plan summary. The fields are
     * left out rather than emptied. The stored plans survive a re-import by the same caller because the imports ignore the plans of
     * such a caller; a caller holding the permissions who imports this definition replaces the stored plans with these partial ones.
     */
    private static void leavePlanGatewayDetailsOut(ExportApiV4 exportedApi) {
        stream(exportedApi.getPlans()).forEach(plan -> {
            if (plan.getSecurity() != null) {
                plan.getSecurity().setConfiguration(null);
            }
            plan.setFlows(null);
            plan.setSelectionRule(null);
            plan.setTags(null);
            plan.setExcludedGroups(null);
        });
    }

    /**
     * The downloaded definition leaves the server, so its page sources lose their secrets. The duplication reuses the same export
     * and keeps them, as the copy needs them to fetch.
     */
    private void maskPageSources(GraviteeDefinition definition) {
        stream(definition.pages()).forEach(page -> page.setSource(pageSourceDomainService.withoutSensitiveData(page.getSource())));
    }

    @GET
    @Path("/_export/crd")
    @Produces(YamlWriter.MEDIA_TYPE)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response exportApiCRD(@PathParam("apiId") String apiId) {
        var executionContext = GraviteeContext.getExecutionContext();
        // The CRD is applied as exported, possibly by another actor: only the full plans are safe to export
        checkCanReadFullApiPlan(apiId);
        var userDetails = getAuthenticatedUserDetails();
        var input = new ExportApiCRDUseCase.Input(
            apiId,
            IDExportStrategy.GUID,
            AuditInfo.builder()
                .organizationId(executionContext.getOrganizationId())
                .environmentId(executionContext.getEnvironmentId())
                .actor(
                    AuditActor.builder()
                        .userId(userDetails.getUsername())
                        .userSource(userDetails.getSource())
                        .userSourceId(userDetails.getSourceId())
                        .build()
                )
                .build(),
            false,
            canUpdateApiDefinition(GraviteeContext.getExecutionContext(), apiId)
        );
        var output = exportApiCRDUseCase.execute(input);
        var spec = ApiCRDMapper.INSTANCE.mapForKubernetes(output.spec());
        return Response.ok(new ApiCRD(spec)).build();
    }

    @POST
    @Path("/_duplicate")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response duplicateAPI(@PathParam("apiId") String apiId, @Valid @NotNull DuplicateApiOptions duplicateOptions) {
        if (
            !hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.ENVIRONMENT_API,
                GraviteeContext.getCurrentEnvironment(),
                RolePermissionAction.CREATE
            ) ||
            !hasPermission(GraviteeContext.getExecutionContext(), RolePermission.API_DEFINITION, apiId, RolePermissionAction.READ)
        ) {
            throw new ForbiddenAccessException();
        }

        final GenericApiEntity currentEntity = getGenericApiEntityById(apiId, false);
        if (holdsEncryptedProperty(currentEntity) && !canUpdateApiDefinition(GraviteeContext.getExecutionContext(), apiId)) {
            throw new MissingPermissionException(RolePermission.API_DEFINITION, RolePermissionAction.UPDATE, apiId);
        }
        if (
            duplicateOptions.getFilteredFields() == null ||
            !duplicateOptions.getFilteredFields().contains(DuplicateApiOptions.FilteredFieldsEnum.PLANS)
        ) {
            // The caller owns the copy, so the copied plans would show it what it cannot read here
            checkCanReadFullApiPlan(apiId);
        }

        GenericApiEntity duplicate;

        return switch (currentEntity.getDefinitionVersion()) {
            case FEDERATED -> Response.status(Response.Status.BAD_REQUEST)
                .entity(
                    new Error()
                        .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
                        .message("Duplicating FEDERATED API is not supported")
                        .technicalCode("api.duplicate.federated")
                )
                .build();
            case V4 -> {
                // NATIVE APIs are V4 too, but ApiDuplicateService is typed on ApiEntity end to end
                if (currentEntity instanceof NativeApiEntity nativeApiEntity) {
                    var duplicatedId = duplicateNativeApi(nativeApiEntity, duplicateOptions);
                    yield apiResponse(getGenericApiEntityById(duplicatedId, false));
                }
                duplicate = duplicateApiService.duplicate(
                    GraviteeContext.getExecutionContext(),
                    (ApiEntity) currentEntity,
                    DuplicateApiMapper.INSTANCE.map(duplicateOptions)
                );
                yield apiResponse(duplicate);
            }
            case V2 -> {
                duplicate = apiDuplicatorService.duplicate(
                    GraviteeContext.getExecutionContext(),
                    (io.gravitee.rest.api.model.api.ApiEntity) currentEntity,
                    DuplicateApiMapper.INSTANCE.mapToV2(duplicateOptions)
                );
                yield apiResponse(duplicate);
            }
            case FEDERATED_AGENT -> Response.status(Response.Status.BAD_REQUEST)
                .entity(
                    new Error()
                        .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
                        .message("Duplicating FEDERATED Agent is not supported")
                        .technicalCode("api.duplicate.federated")
                )
                .build();
            default -> Response.status(Response.Status.BAD_REQUEST)
                .entity(
                    new Error()
                        .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
                        .message("Duplicating this API definition version is not supported")
                        .technicalCode("api.duplicate.unsupported")
                )
                .build();
        };
    }

    @POST
    @Path("/_start")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response startAPI(@Context HttpHeaders headers, @PathParam("apiId") String apiId) {
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        GenericApiEntity genericApiEntity = getGenericApiEntityById(apiId, false, false, false, false);

        apiLicenseService.checkLicense(executionContext, apiId);

        evaluateIfMatch(headers, Long.toString(genericApiEntity.getUpdatedAt().getTime()));

        checkApiLifeCycle(genericApiEntity, LifecycleAction.START);
        GenericApiEntity updatedApi = apiStateService.start(executionContext, genericApiEntity.getId(), getAuthenticatedUser());

        return applyCacheHeaders(Response.noContent(), updatedApi.getUpdatedAt()).build();
    }

    @POST
    @Path("/_stop")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response stopAPI(@Context HttpHeaders headers, @PathParam("apiId") String apiId) {
        GenericApiEntity genericApiEntity = getGenericApiEntityById(apiId, false, false, false, false);
        evaluateIfMatch(headers, Long.toString(genericApiEntity.getUpdatedAt().getTime()));

        checkApiLifeCycle(genericApiEntity, LifecycleAction.STOP);
        GenericApiEntity updatedApi = apiStateService.stop(
            GraviteeContext.getExecutionContext(),
            genericApiEntity.getId(),
            getAuthenticatedUser()
        );

        return applyCacheHeaders(Response.noContent(), updatedApi.getUpdatedAt()).build();
    }

    @Path("/scoring")
    public ApiScoringResource getApiScoringResource() {
        return resourceContext.getResource(ApiScoringResource.class);
    }

    @Path("/spec-gen")
    public ApiSpecGenResource getApiSpecGenResource() {
        return resourceContext.getResource(ApiSpecGenResource.class);
    }

    @POST
    @Path("/_transfer-ownership")
    @Permissions({ @Permission(value = RolePermission.API_MEMBER, acls = RolePermissionAction.UPDATE) })
    public Response transferOwnership(@PathParam("apiId") String apiId, ApiTransferOwnership apiTransferOwnership) {
        if (!apiSearchService.exists(apiId)) {
            throw new ApiNotFoundException(apiId);
        }

        List<RoleEntity> newRoles = new ArrayList<>();

        if (apiTransferOwnership.getPoRole() != null) {
            assertNoPrimaryOwnerReassignment(apiTransferOwnership.getPoRole());
            roleService
                .findByScopeAndName(RoleScope.API, apiTransferOwnership.getPoRole(), GraviteeContext.getCurrentOrganization())
                .ifPresent(newRoles::add);
        }

        membershipService.transferApiOwnership(
            GraviteeContext.getExecutionContext(),
            apiId,
            new MembershipService.MembershipMember(
                apiTransferOwnership.getUserId(),
                apiTransferOwnership.getUserReference(),
                apiTransferOwnership.getUserType() != null ? MembershipMemberType.valueOf(apiTransferOwnership.getUserType().name()) : null
            ),
            newRoles
        );
        return Response.noContent().build();
    }

    @GET
    @Path("picture")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response getApiPicture(@Context Request request, @PathParam("apiId") String apiId) {
        return imageResponse(request, apiImagesService.getApiPicture(GraviteeContext.getExecutionContext(), apiId));
    }

    @PUT
    @Path("picture")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiPicture(@PathParam("apiId") String apiId, String pictureContent) {
        try {
            ImageUtils.verify(pictureContent);
            apiImagesService.updateApiPicture(GraviteeContext.getExecutionContext(), apiId, pictureContent);
            return Response.noContent().build();
        } catch (InvalidImageException e) {
            log.warn("Error while parsing picture for api {}", apiId, e);
            throw new BadRequestException("Invalid image format");
        }
    }

    @DELETE
    @Path("picture")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response deleteApiPicture(@PathParam("apiId") String apiId) {
        apiImagesService.updateApiPicture(GraviteeContext.getExecutionContext(), apiId, null);
        return Response.noContent().build();
    }

    @GET
    @Path("background")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response getApiBackground(@Context Request request, @PathParam("apiId") String apiId) {
        return imageResponse(request, apiImagesService.getApiBackground(GraviteeContext.getExecutionContext(), apiId));
    }

    @PUT
    @Path("background")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response updateApiBackground(@PathParam("apiId") String apiId, String backgroundContent) {
        try {
            ImageUtils.verifyAndRescale(backgroundContent);
            apiImagesService.updateApiBackground(GraviteeContext.getExecutionContext(), apiId, backgroundContent);
            return Response.noContent().build();
        } catch (InvalidImageException e) {
            log.warn("Error while parsing background image for api {}", apiId, e);
            throw new BadRequestException("Invalid image format");
        }
    }

    @DELETE
    @Path("background")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response deleteApiBackground(@PathParam("apiId") String apiId) {
        apiImagesService.updateApiBackground(GraviteeContext.getExecutionContext(), apiId, null);
        return Response.noContent().build();
    }

    @GET
    @Path("subscribers")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_SUBSCRIPTION, acls = RolePermissionAction.READ) })
    public SubscribersResponse getApiSubscribers(
        @PathParam("apiId") String apiId,
        @QueryParam("name") String name,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        requireCanManageApi(apiId);
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        Set<String> applicationIds = subscriptionService
            .findByApi(executionContext, apiId)
            .stream()
            .map(SubscriptionEntity::getApplication)
            .collect(Collectors.toSet());

        if (applicationIds.isEmpty()) {
            return new SubscribersResponse().data(emptyList()).pagination(new Pagination()).links(null);
        }

        ApplicationQuery applicationQuery = new ApplicationQuery();
        applicationQuery.setIds(applicationIds);
        if (name != null && !name.isEmpty()) {
            applicationQuery.setName(name);
        }

        Sortable sortable = new SortableImpl("name", true);

        Page<ApplicationListItem> subscribersApplicationPage = applicationService.search(
            executionContext,
            applicationQuery,
            sortable,
            paginationParam.toPageable()
        );

        long totalCount = subscribersApplicationPage.getTotalElements();
        Integer pageItemsCount = Math.toIntExact(subscribersApplicationPage.getPageElements());
        return new SubscribersResponse()
            .data(ApplicationMapper.INSTANCE.mapToBaseApplicationList(subscribersApplicationPage.getContent()))
            .pagination(PaginationInfo.computePaginationInfo(totalCount, pageItemsCount, paginationParam))
            .links(computePaginationLinks(totalCount, paginationParam));
    }

    @POST
    @Path("/reviews/_ask")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response reviewsAsk(@Context HttpHeaders headers, @PathParam("apiId") String apiId, @Valid ApiReview apiReview) {
        GenericApiEntity genericApiEntity = getGenericApiEntityById(apiId, false, false, false, false);
        evaluateIfMatch(headers, Long.toString(genericApiEntity.getUpdatedAt().getTime()));

        checkApiReviewWorkflow(genericApiEntity, REVIEWS_ACTION_ASK);
        GenericApiEntity updatedApi = apiWorkflowStateService.askForReview(
            GraviteeContext.getExecutionContext(),
            apiId,
            getAuthenticatedUser(),
            ApiMapper.INSTANCE.map(apiReview)
        );

        return applyCacheHeaders(Response.noContent(), updatedApi.getUpdatedAt()).build();
    }

    @POST
    @Path("/reviews/_accept")
    @Permissions({ @Permission(value = RolePermission.API_REVIEWS, acls = RolePermissionAction.UPDATE) })
    public Response reviewsAccept(@Context HttpHeaders headers, @PathParam("apiId") String apiId, @Valid ApiReview apiReview) {
        GenericApiEntity genericApiEntity = getGenericApiEntityById(apiId, false, false, false, false);
        evaluateIfMatch(headers, Long.toString(genericApiEntity.getUpdatedAt().getTime()));

        checkApiReviewWorkflow(genericApiEntity, REVIEWS_ACTION_ACCEPT);
        GenericApiEntity updatedApi = apiWorkflowStateService.acceptReview(
            GraviteeContext.getExecutionContext(),
            apiId,
            getAuthenticatedUser(),
            ApiMapper.INSTANCE.map(apiReview)
        );

        return applyCacheHeaders(Response.noContent(), updatedApi.getUpdatedAt()).build();
    }

    @POST
    @Path("/reviews/_reject")
    @Permissions({ @Permission(value = RolePermission.API_REVIEWS, acls = RolePermissionAction.UPDATE) })
    public Response reviewsReject(@Context HttpHeaders headers, @PathParam("apiId") String apiId, @Valid ApiReview apiReview) {
        GenericApiEntity genericApiEntity = getGenericApiEntityById(apiId, false, false, false, false);
        evaluateIfMatch(headers, Long.toString(genericApiEntity.getUpdatedAt().getTime()));

        checkApiReviewWorkflow(genericApiEntity, REVIEWS_ACTION_REJECT);
        GenericApiEntity updatedApi = apiWorkflowStateService.rejectReview(
            GraviteeContext.getExecutionContext(),
            apiId,
            getAuthenticatedUser(),
            ApiMapper.INSTANCE.map(apiReview)
        );

        return applyCacheHeaders(Response.noContent(), updatedApi.getUpdatedAt()).build();
    }

    /**
     * Duplicates a NATIVE API by replaying its own definition export through the import pipeline, which already
     * handles NATIVE end to end - plans, pages, members and metadata included. {@link ApiDuplicateService} cannot be
     * reused: it is typed on {@code ApiEntity}, and the legacy {@code createWithImport} it delegates to has no native
     * path at all.
     *
     * <p>Two deliberate differences from the HTTP path, both from reusing the import pipeline rather than
     * reimplementing it:
     * <ul>
     *   <li>metadata travel with the copy. {@link ApiDuplicateService} does not copy them, although it copies plans,
     *       pages and members - which reads as an oversight rather than intent, since a copy that silently drops
     *       metadata breaks any {@code api.metadata[...]} the definition resolves. Aligning the HTTP path up is worth
     *       its own change;</li>
     *   <li>identifiers are regenerated by {@code ApiIdsCalculatorDomainService}, which also remaps the page
     *       hierarchy and the plans' general conditions. The HTTP path does that remapping by hand.</li>
     * </ul>
     */
    private String duplicateNativeApi(NativeApiEntity sourceApi, DuplicateApiOptions duplicateOptions) {
        if (duplicateOptions.getHost() == null || duplicateOptions.getHost().isBlank()) {
            // the host is part of the gateway's unique Kafka or MQTT hostname, so the copy cannot share the source's
            var protocol = stream(sourceApi.getListeners()).anyMatch(MqttListener.class::isInstance) ? "MQTT" : "Kafka";
            throw new ApiDuplicateException("Cannot find a host for " + protocol + " Listener");
        }

        var auditInfo = getAuditInfo();
        var excluded = stream(duplicateOptions.getFilteredFields())
            .map(MAPPING_EXCLUDE_DUPLICATE_PARAMS::get)
            .filter(Objects::nonNull)
            .toList();

        var exported = exportApiUseCase.execute(ExportApiUseCase.Input.withEncryptedValues(sourceApi.getId(), auditInfo, excluded));
        var toImport = exportedForImport(exported.definition());

        var api = toImport.getApi();
        // a duplicate is a new API: let the platform generate its identifiers, and let the caller own it rather
        // than inheriting the source's primary owner - the HTTP path nulls it for the same reason
        api.setId(null);
        api.setCrossId(null);
        api.setPrimaryOwner(null);
        if (duplicateOptions.getName() != null && !duplicateOptions.getName().isBlank()) {
            api.setName(duplicateOptions.getName());
        }
        if (duplicateOptions.getVersion() != null) {
            api.setApiVersion(duplicateOptions.getVersion());
        }
        api.setListeners(rehostNativeListeners(api.getListeners(), duplicateOptions.getHost()));
        clearPlanPortRouting(toImport.getPlans());

        var output = importApiDefinitionUseCase.execute(
            new ImportApiDefinitionUseCase.Input(ImportExportApiMapper.INSTANCE.toImportDefinition(toImport), auditInfo)
        );
        return output.apiWithFlows().getId();
    }

    /**
     * Turns the source's export into the payload the import reads, through its JSON text.
     *
     * <p>{@link ImportExportApiMapper#map(GraviteeDefinition)} shapes the export for its JSON output: it turns
     * every entrypoint and endpoint configuration into a JSON tree. The import mappers only take a configuration
     * as a map or a JSON string, and refuse a tree with "Configuration must be a JSON object", so handing them
     * the mapped export directly failed every Kafka Service duplicate. Going through the JSON text is exactly
     * what an export followed by an import does, and what a promotion does with its stored definition.
     */
    @SneakyThrows
    private static ExportApiV4 exportedForImport(GraviteeDefinition definition) {
        var json = ImportExportApiMapper.JSON_MAPPER.writeValueAsString(ImportExportApiMapper.INSTANCE.map(definition));
        return ImportExportApiMapper.INSTANCE.definitionToExportApiV4(json);
    }

    /**
     * Drops port-based routing from the copied plans.
     *
     * <p>A Kafka port range is unique per environment, exactly like the listener host: the source plans still
     * own theirs, so importing the copy with the same ranges makes
     * {@code CreatePlanDomainService#validatePortRoutingIfConfigured} raise a port conflict. That happens
     * after the API row has been created and nothing here is transactional, so the caller would be left with
     * a planless copy holding the new host - and a retry would then fail on host uniqueness.
     *
     * <p>The copy therefore falls back to host-based routing, which is the default; port ranges are for the
     * operator to reassign afterwards. Asking for one range per plan up front would make the dialog unusable,
     * and skipping port-routed plans would silently produce a copy with no subscription path.
     */
    private static void clearPlanPortRouting(Set<PlanV4> plans) {
        stream(plans).forEach(plan -> {
            plan.setBootstrapPort(null);
            plan.setBrokerRangeStart(null);
            plan.setBrokerRangeEnd(null);
        });
    }

    private static List<io.gravitee.rest.api.management.v2.rest.model.Listener> rehostNativeListeners(
        List<io.gravitee.rest.api.management.v2.rest.model.Listener> listeners,
        String host
    ) {
        return stream(listeners)
            .map(listener ->
                switch (listener.getActualInstance()) {
                    case io.gravitee.rest.api.management.v2.rest.model.KafkaListener kafkaListener -> new io.gravitee.rest.api.management.v2.rest.model.Listener(
                        kafkaListener.host(host)
                    );
                    case io.gravitee.rest.api.management.v2.rest.model.MqttListener mqttListener -> new io.gravitee.rest.api.management.v2.rest.model.Listener(
                        mqttListener.host(host)
                    );
                    case null, default -> listener;
                }
            )
            .toList();
    }

    @POST
    @Path("/_rollback")
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response rollback(@PathParam("apiId") String apiId, ApiRollback apiRollback) {
        if (apiRollback.getEventId() == null) {
            log.warn("Event ID is required");
            throw new BadRequestException("Event ID is required");
        }

        var executionContext = GraviteeContext.getExecutionContext();
        var userDetails = getAuthenticatedUserDetails();

        // The API of the path, which the permission filter checked, and not the one the event names: the use case
        // refuses a deployment of another API rather than restoring it on this authorization.
        this.rollbackApiUseCase.execute(
            new RollbackApiUseCase.Input(
                apiId,
                apiRollback.getEventId(),
                AuditInfo.builder()
                    .organizationId(executionContext.getOrganizationId())
                    .environmentId(executionContext.getEnvironmentId())
                    .actor(
                        AuditActor.builder()
                            .userId(userDetails.getUsername())
                            .userSource(userDetails.getSource())
                            .userSourceId(userDetails.getSourceId())
                            .build()
                    )
                    .build()
            )
        );

        return Response.noContent().build();
    }

    @GET
    @Path("/exposedEntrypoints")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.READ) })
    public Response exposedEntrypoints(@PathParam("apiId") String apiId) {
        var executionContext = GraviteeContext.getExecutionContext();

        var input = new GetExposedEntrypointsUseCase.Input(
            executionContext.getOrganizationId(),
            executionContext.getEnvironmentId(),
            apiId
        );
        var output = getExposedEntrypointsUseCase.execute(input);

        return Response.ok().entity(ApiMapper.INSTANCE.map(output.exposedEntrypoints())).build();
    }

    @POST
    @Path("/_migrate")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public MigrationReportResponses migrateApi(@PathParam("apiId") String apiId, @QueryParam("mode") MigrateMode mode) {
        var upgradeMode = mode != null ? MigrateApiUseCase.Input.UpgradeMode.valueOf(mode.name()) : null;
        var output = migrateApiUseCase.execute(new MigrateApiUseCase.Input(apiId, upgradeMode, getAuditInfo()));
        return new MigrationReportResponses()
            .state(mapState(output.state()))
            .issues(
                stream(output.issues())
                    .map(issue -> new MigrationReportResponsesIssuesInner().message(issue.message()).state(mapState(issue.state())))
                    .toList()
            );
    }

    @POST
    @Path("_promote")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response promoteAPI(@RequestBody @Valid @NotNull final PromotionRequest promotionRequest, @PathParam("apiId") String apiId) {
        var input = new CreatePromotionUseCase.Input(apiId, PromotionMapper.INSTANCE.map(promotionRequest), getAuditInfo());
        var output = promotionUseCase.execute(input);
        var promotion = PromotionMapper.INSTANCE.map(output.promotion());
        if (!canReadFullApiPlan(apiId)) {
            promotion.setApiDefinition(PlanGatewayDetailsPayloadMask.mask(promotion.getApiDefinition()));
        }
        return Response.ok(promotion).build();
    }

    @POST
    @Path("/_detach")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_DEFINITION, acls = RolePermissionAction.UPDATE) })
    public Response detachAutomatedApi(@PathParam("apiId") String apiId) {
        var input = new DetachAutomatedApiUseCase.Input(apiId, getAuditInfo());
        detachAutomatedApiUseCase.execute(input);
        return Response.ok().build();
    }

    private static MigrationStateType mapState(MigrationResult.State state) {
        return switch (state) {
            case MIGRATED -> MigrationStateType.MIGRATED;
            case MIGRATABLE -> MigrationStateType.MIGRATABLE;
            case IMPOSSIBLE -> MigrationStateType.IMPOSSIBLE;
            case CAN_BE_FORCED -> MigrationStateType.CAN_BE_FORCED;
        };
    }

    public enum MigrateMode {
        DRY_RUN,
        FORCE,
    }

    private GenericApiEntity getGenericApiEntityById(
        String apiId,
        boolean prepareData,
        boolean withApiFlow,
        boolean withPlans,
        boolean withApiCategories
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        GenericApiEntity apiEntity = findManageableApi(apiId, withApiFlow, withPlans, withApiCategories);

        if (prepareData) {
            prepareDataForResponse(apiId, executionContext, apiEntity);
        }
        return apiEntity;
    }

    private GenericApiEntity getGenericApiEntityById(String apiId, boolean prepareData) {
        return getGenericApiEntityById(apiId, prepareData, true, true, true);
    }

    private static boolean holdsEncryptedProperty(GenericApiEntity api) {
        return switch (api) {
            case ApiEntity v4Api -> EncryptedPropertyAuditMarker.holdsEncryptedProperty(v4Api.getProperties());
            case NativeApiEntity nativeApi -> EncryptedPropertyAuditMarker.holdsEncryptedProperty(nativeApi.getProperties());
            case io.gravitee.rest.api.model.api.ApiEntity v2Api -> v2Api
                .getPropertyList()
                .stream()
                .anyMatch(property -> property != null && property.isEncrypted());
            default -> false;
        };
    }

    private void prepareDataForResponse(String apiId, ExecutionContext executionContext, GenericApiEntity apiEntity) {
        if (hasPermission(executionContext, RolePermission.API_DEFINITION, apiId, RolePermissionAction.READ)) {
            setPicturesUrl(apiEntity);
        } else {
            ApiDefinitionFilter.filterSensitiveData(apiEntity);
        }
    }

    private void setPicturesUrl(final GenericApiEntity apiEntity) {
        UriBuilder uriBuilder = uriInfo.getAbsolutePathBuilder().path("picture");
        // force browser to get if updated
        uriBuilder.queryParam("hash", apiEntity.getUpdatedAt().getTime());
        String pictureUrl = uriBuilder.build().toString();

        uriBuilder = uriInfo.getAbsolutePathBuilder().path("background");
        // force browser to get if updated
        uriBuilder.queryParam("hash", apiEntity.getUpdatedAt().getTime());
        String backgroundUrl = uriBuilder.build().toString();

        switch (apiEntity) {
            case ApiEntity apiEntityV4 -> {
                apiEntityV4.setPictureUrl(pictureUrl);
                apiEntityV4.setPicture(null);
                apiEntityV4.setBackgroundUrl(backgroundUrl);
                apiEntityV4.setBackground(null);
            }
            case NativeApiEntity nativeApiEntityV4 -> {
                nativeApiEntityV4.setPictureUrl(pictureUrl);
                nativeApiEntityV4.setPicture(null);
                nativeApiEntityV4.setBackgroundUrl(backgroundUrl);
                nativeApiEntityV4.setBackground(null);
            }
            case io.gravitee.rest.api.model.api.ApiEntity apiEntityV2 -> {
                apiEntityV2.setPictureUrl(pictureUrl);
                apiEntityV2.setPicture(null);
                apiEntityV2.setBackgroundUrl(backgroundUrl);
                apiEntityV2.setBackground(null);
            }
            default -> {}
        }
    }

    private void checkApiLifeCycle(GenericApiEntity api, LifecycleAction action) {
        if (ApiLifecycleState.ARCHIVED.equals(api.getLifecycleState())) {
            var actionKeyword = LifecycleAction.START.equals(action) ? "started" : "stopped";
            throw new BadRequestException("Deleted API cannot be " + actionKeyword);
        }
        if (Lifecycle.State.STARTED.equals(api.getState()) && LifecycleAction.START.equals(action)) {
            throw new BadRequestException("API is already started");
        }
        if (Lifecycle.State.STOPPED.equals(api.getState())) {
            if (LifecycleAction.STOP.equals(action)) {
                throw new BadRequestException("API is already stopped");
            }

            if (
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.API_REVIEW_ENABLED,
                    ParameterReferenceType.ENVIRONMENT
                ) &&
                !WorkflowState.REVIEW_OK.equals(api.getWorkflowState())
            ) {
                throw new BadRequestException("API cannot be started without being reviewed");
            }
        }
    }

    private Response imageResponse(final Request request, InlinePictureEntity image) {
        CacheControl cc = new CacheControl();
        cc.setNoTransform(true);
        cc.setMustRevalidate(false);
        cc.setNoCache(false);
        cc.setMaxAge(86400);

        if (image == null || image.getContent() == null) {
            return Response.ok().cacheControl(cc).build();
        }
        EntityTag etag = new EntityTag(Integer.toString(new String(image.getContent()).hashCode()));
        Response.ResponseBuilder builder = request.evaluatePreconditions(etag);

        if (builder != null) {
            // Preconditions are not met, returning HTTP 304 'not-modified'
            return builder.cacheControl(cc).build();
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        baos.write(image.getContent(), 0, image.getContent().length);

        return StoredImageResponse.withContentType(Response.ok(baos).cacheControl(cc).tag(etag), image.getType()).build();
    }

    /**
     * Responds with an API the caller has just written, filtered like the API read: what the caller cannot read is removed.
     */
    private Response apiResponseFor(String apiId, GenericApiEntity apiEntity) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        // The deployment state compares the API with its deployed definition: compute it before any filtering
        final boolean isSynchronized = apiStateService.isSynchronized(executionContext, apiEntity);
        prepareDataForResponse(apiId, executionContext, apiEntity);
        return apiResponse(apiEntity, isSynchronized);
    }

    private Response apiResponse(GenericApiEntity apiEntity) {
        return apiResponse(apiEntity, apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity));
    }

    private Response apiResponse(GenericApiEntity apiEntity, boolean isSynchronized) {
        return applyCacheHeaders(Response.ok(ApiMapper.INSTANCE.map(apiEntity, uriInfo, isSynchronized)), apiEntity.getUpdatedAt()).build();
    }

    private Error apiInvalid(String apiId) {
        return new Error()
            .httpStatus(Response.Status.BAD_REQUEST.getStatusCode())
            .message("Api [" + apiId + "] is not valid.")
            .putParametersItem("apiId", apiId)
            .technicalCode("api.invalid");
    }

    private void checkApiReviewWorkflow(final GenericApiEntity api, final String action) {
        if (ApiLifecycleState.ARCHIVED.equals(api.getLifecycleState())) {
            throw new BadRequestException("Deleted API cannot be reviewed.");
        }
        if (api.getWorkflowState() != null) {
            switch (api.getWorkflowState()) {
                case IN_REVIEW:
                    if (REVIEWS_ACTION_ASK.equals(action)) {
                        throw new BadRequestException("Review is still in progress.");
                    }
                    break;
                case DRAFT:
                    if (REVIEWS_ACTION_ACCEPT.equals(action) || REVIEWS_ACTION_REJECT.equals(action)) {
                        throw new BadRequestException("State invalid to accept/reject a review.");
                    }
                    break;
                default:
                    break;
            }
        }
    }

    private static Stream<Excludable> mapExcludedExportParams(@Nullable String ex) {
        if (ex == null) {
            return Stream.empty();
        }
        var excludable = MAPPING_EXCLUDE_EXPORT_PARAMS.get(ex);
        if (excludable == null) {
            log.debug("Unknown excluded '{}'", ex);
        }
        return Stream.ofNullable(excludable);
    }

    private void assertNoPrimaryOwnerReassignment(String poRole) {
        if (PRIMARY_OWNER.name().equals(poRole)) {
            throw new TransferOwnershipNotAllowedException(poRole);
        }
    }

    private static void verifyImage(String imageContent, String imageUsage) {
        try {
            ImageUtils.verify(imageContent);
        } catch (InvalidImageException e) {
            throw new BadRequestException("Invalid image format for api " + imageUsage);
        }
    }
}
