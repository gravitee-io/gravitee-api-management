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
package io.gravitee.rest.api.portal.rest.resource;

import static io.gravitee.rest.api.model.permissions.RolePermission.APPLICATION_SUBSCRIPTION;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;

import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.DeletionWarningDomainService;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.apim.core.portal_page.model.PortalNavigationItemViewerContext;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.use_case.CloseSubscriptionUseCase;
import io.gravitee.apim.core.subscription.use_case.GetPortalApiProductSubscriptionDetailsUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.portal.rest.mapper.ApiProductSubscriptionDetailsMapper;
import io.gravitee.rest.api.portal.rest.mapper.DateMapper;
import io.gravitee.rest.api.portal.rest.mapper.KeyMapper;
import io.gravitee.rest.api.portal.rest.mapper.SubscriptionMapper;
import io.gravitee.rest.api.portal.rest.model.Key;
import io.gravitee.rest.api.portal.rest.model.Subscription;
import io.gravitee.rest.api.portal.rest.model.SubscriptionApprovalHold;
import io.gravitee.rest.api.portal.rest.model.SubscriptionCloseWarning;
import io.gravitee.rest.api.portal.rest.model.SubscriptionConfigurationInput;
import io.gravitee.rest.api.portal.rest.model.SubscriptionProviderAccess;
import io.gravitee.rest.api.portal.rest.model.UpdateSubscriptionInput;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
public class SubscriptionResource extends AbstractResource {

    @Context
    private ResourceContext resourceContext;

    @Inject
    private CloseSubscriptionUseCase closeSubscriptionUsecase;

    @Inject
    private GetPortalApiProductSubscriptionDetailsUseCase getPortalApiProductSubscriptionDetailsUseCase;

    @Inject
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Inject
    private GetFederatedSubscriptionAccessUseCase getFederatedSubscriptionAccessUseCase;

    @Inject
    private DeletionWarningDomainService deletionWarningDomainService;

    @Inject
    private SubscriptionService subscriptionService;

    @Inject
    private ApiKeyService apiKeyService;

    @Inject
    private KeyMapper keyMapper;

    @Inject
    private GraviteeMapper graviteeMapper;

    private static final String INCLUDE_KEYS = "keys";
    private static final String INCLUDE_CONSUMER_CONFIGURATION = "consumerConfiguration";
    private static final String INCLUDE_API_PRODUCT = "apiProduct";
    private static final Set<SubscriptionStatus> API_PRODUCT_CLOSABLE_STATUSES = Set.of(
        SubscriptionStatus.PENDING,
        SubscriptionStatus.ACCEPTED,
        SubscriptionStatus.PAUSED
    );
    // Closing a pending subscription only rejects it, and a closed one has nothing left to close.
    private static final Set<SubscriptionStatus> CLOSE_WARNING_STATUSES = Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED);

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response getSubscriptionBySubscriptionId(
        @PathParam("subscriptionId") String subscriptionId,
        @QueryParam("include") List<String> include
    ) {
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        boolean apiProductSubscription = isApiProductSubscription(subscriptionEntity);

        if (!hasReadPermission(executionContext, subscriptionEntity, apiProductSubscription)) {
            throw new ForbiddenAccessException();
        }
        validateApiProductEnvironment(executionContext, subscriptionEntity, apiProductSubscription);
        Subscription subscription = SubscriptionMapper.INSTANCE.map(subscriptionEntity);
        federatedMtlsCertificateRulesDomainService
            .subscriptionCertificateFlag(
                subscriptionEntity.getId(),
                String.valueOf(subscriptionEntity.getStatus()),
                subscriptionEntity.getPlan(),
                subscriptionEntity.getApplication()
            )
            .map(SubscriptionMapper.INSTANCE::map)
            .ifPresent(subscription::setCertificateFlag);
        showProviderAccess(subscription, subscriptionEntity);
        showApprovalHold(subscription, subscriptionEntity);
        if (apiProductSubscription && include.contains(INCLUDE_API_PRODUCT)) {
            var output = getPortalApiProductSubscriptionDetailsUseCase.execute(
                new GetPortalApiProductSubscriptionDetailsUseCase.Input(
                    executionContext.getOrganizationId(),
                    executionContext.getEnvironmentId(),
                    subscriptionEntity.getReferenceId(),
                    subscriptionEntity.getPlan(),
                    PortalNavigationItemViewerContext.forPortal(getAuthenticatedUserOrNull())
                )
            );
            subscription.setApiProduct(ApiProductSubscriptionDetailsMapper.INSTANCE.map(output.apiProduct()));
        }
        if (include.contains(INCLUDE_KEYS)) {
            List<Key> keys = apiKeyService
                .findBySubscription(executionContext, subscriptionId)
                .stream()
                .sorted((o1, o2) -> o2.getCreatedAt().compareTo(o1.getCreatedAt()))
                .map(keyMapper::convert)
                .toList();
            subscription.setKeys(keys);
        }

        if (include.contains(INCLUDE_CONSUMER_CONFIGURATION)) {
            subscription.setConsumerConfiguration(SubscriptionMapper.INSTANCE.map(subscriptionEntity.getConfiguration()));
        }

        return Response.ok(subscription).build();
    }

    /** A read that fails shows the subscription without its provider access, as for the certificate flag. */
    private void showProviderAccess(Subscription subscription, SubscriptionEntity subscriptionEntity) {
        try {
            var output = getFederatedSubscriptionAccessUseCase.execute(
                new GetFederatedSubscriptionAccessUseCase.Input(
                    List.of(
                        new GetFederatedSubscriptionAccessUseCase.Subscription(
                            subscriptionEntity.getId(),
                            subscriptionEntity.getApplication(),
                            subscriptionEntity.getFederatedMtlsCommonName()
                        )
                    )
                )
            );
            var status = output.statuses().get(subscriptionEntity.getId());
            if (status != null) {
                subscription.setProviderAccess(
                    new SubscriptionProviderAccess()
                        .status(
                            status.unknown()
                                ? SubscriptionProviderAccess.StatusEnum.UNKNOWN
                                : SubscriptionProviderAccess.StatusEnum.fromValue(status.status().name())
                        )
                        .lastReadAt(DateMapper.INSTANCE.map(status.lastReadAt()))
                );
            } else if (
                (subscriptionEntity.getStatus() == SubscriptionStatus.ACCEPTED ||
                    subscriptionEntity.getStatus() == SubscriptionStatus.PAUSED) &&
                subscriptionEntity.getFederatedMtlsCommonName() != null
            ) {
                // A live mTLS access with nothing read yet
                subscription.setProviderAccess(new SubscriptionProviderAccess().status(SubscriptionProviderAccess.StatusEnum.UNKNOWN));
            }
        } catch (RuntimeException e) {
            log.warn("Unable to read the provider access of subscription {}", subscriptionEntity.getId(), e);
        }
    }

    /** The hold reason names brokers: a consumer only sees that the approval waits. */
    private void showApprovalHold(Subscription subscription, SubscriptionEntity subscriptionEntity) {
        var metadata = subscriptionEntity.getMetadata();
        var held =
            (subscriptionEntity.getStatus() == SubscriptionStatus.PENDING ||
                subscriptionEntity.getStatus() == SubscriptionStatus.ACCEPTED) &&
            metadata != null &&
            metadata.get(FederatedSubscriptionMetadata.HELD_REASON) != null;
        if (held) {
            subscription.setApprovalHold(new SubscriptionApprovalHold().since(heldSince(subscriptionEntity.getId(), metadata)));
        }
    }

    /** A hold date that cannot be read leaves the hold without its date. */
    private OffsetDateTime heldSince(String subscriptionId, Map<String, String> metadata) {
        try {
            return FederatedSubscriptionMetadata.heldSince(metadata).map(DateMapper.INSTANCE::map).orElse(null);
        } catch (NumberFormatException e) {
            log.warn("Unreadable hold date {} of subscription {}", metadata.get(FederatedSubscriptionMetadata.HELD_SINCE), subscriptionId);
            return null;
        }
    }

    private boolean hasReadPermission(ExecutionContext executionContext, SubscriptionEntity subscription, boolean apiProductSubscription) {
        boolean hasApplicationPermission = hasPermission(
            executionContext,
            APPLICATION_SUBSCRIPTION,
            subscription.getApplication(),
            RolePermissionAction.READ
        );
        if (apiProductSubscription) {
            return hasApplicationPermission;
        }
        return (
            hasApplicationPermission ||
            hasPermission(executionContext, RolePermission.API_SUBSCRIPTION, subscription.getApi(), RolePermissionAction.READ)
        );
    }

    @POST
    @Path("/_close")
    @Produces(MediaType.APPLICATION_JSON)
    public Response closeSubscription(@PathParam("subscriptionId") String subscriptionId) {
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        boolean apiProductSubscription = isApiProductSubscription(subscriptionEntity);
        validateApiProductEnvironment(executionContext, subscriptionEntity, apiProductSubscription);
        if (!hasPermission(executionContext, APPLICATION_SUBSCRIPTION, subscriptionEntity.getApplication(), RolePermissionAction.DELETE)) {
            throw new ForbiddenAccessException();
        }
        if (apiProductSubscription && !API_PRODUCT_CLOSABLE_STATUSES.contains(subscriptionEntity.getStatus())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        closeSubscriptionUsecase.execute(new CloseSubscriptionUseCase.Input(subscriptionId, getAuditInfo()));
        return Response.noContent().build();
    }

    @GET
    @Path("/_close-warning")
    @Produces(MediaType.APPLICATION_JSON)
    public SubscriptionCloseWarning getSubscriptionCloseWarning(@PathParam("subscriptionId") String subscriptionId) {
        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        validateApiProductEnvironment(executionContext, subscriptionEntity, isApiProductSubscription(subscriptionEntity));
        if (!hasPermission(executionContext, APPLICATION_SUBSCRIPTION, subscriptionEntity.getApplication(), RolePermissionAction.DELETE)) {
            throw new ForbiddenAccessException();
        }
        var warning = CLOSE_WARNING_STATUSES.contains(subscriptionEntity.getStatus())
            ? deletionWarningDomainService.of(subscriptionId)
            : DeletionWarning.NONE;
        return new SubscriptionCloseWarning().messageVpns(warning.messageVpns()).message(warning.message());
    }

    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response updateSubscription(
        @PathParam("subscriptionId") String subscriptionId,
        @Valid @NotNull UpdateSubscriptionInput updateSubscriptionInput
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        validateApiProductEnvironment(executionContext, subscriptionEntity, isApiProductSubscription(subscriptionEntity));

        if (!hasPermission(executionContext, APPLICATION_SUBSCRIPTION, subscriptionEntity.getApplication(), UPDATE)) {
            throw new ForbiddenAccessException();
        }

        UpdateSubscriptionConfigurationEntity updateSubscriptionConfigurationEntity = new UpdateSubscriptionConfigurationEntity();
        updateSubscriptionConfigurationEntity.setSubscriptionId(subscriptionId);
        updateSubscriptionConfigurationEntity.setUpdateMetadata(false);
        updateSubscriptionConfigurationEntity.setSubscriptionFormMetadataValidationRequired(true);
        SubscriptionConfigurationInput subscriptionConfigurationInput = updateSubscriptionInput.getConfiguration();

        if (subscriptionConfigurationInput != null) {
            SubscriptionConfigurationEntity subscriptionConfigurationEntity = new SubscriptionConfigurationEntity();
            subscriptionConfigurationEntity.setChannel(subscriptionConfigurationInput.getChannel());
            subscriptionConfigurationEntity.setEntrypointId(subscriptionConfigurationInput.getEntrypointId());
            subscriptionConfigurationEntity.setEntrypointConfiguration(
                graviteeMapper.valueToTree(subscriptionConfigurationInput.getEntrypointConfiguration())
            );
            updateSubscriptionConfigurationEntity.setConfiguration(subscriptionConfigurationEntity);
        }

        SubscriptionEntity updatedSubscription = subscriptionService.update(executionContext, updateSubscriptionConfigurationEntity);
        Subscription subscription = SubscriptionMapper.INSTANCE.map(updatedSubscription);
        subscription.setConsumerConfiguration(SubscriptionMapper.INSTANCE.map(updatedSubscription.getConfiguration()));
        return Response.ok(subscription).build();
    }

    @POST
    @Path("_changeConsumerStatus")
    @Produces(MediaType.APPLICATION_JSON)
    public Response updateSubscriptionConsumerStatus(
        @PathParam("subscriptionId") String subscriptionId,
        @Parameter(required = true, schema = @Schema(allowableValues = { "STARTED", "STOPPED" })) @QueryParam(
            "status"
        ) SubscriptionConsumerStatus subscriptionConsumerStatus
    ) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        boolean apiProductSubscription = isApiProductSubscription(subscriptionEntity);
        validateApiProductEnvironment(executionContext, subscriptionEntity, apiProductSubscription);

        if (!hasPermission(executionContext, APPLICATION_SUBSCRIPTION, subscriptionEntity.getApplication(), UPDATE)) {
            throw new ForbiddenAccessException();
        }

        if (subscriptionConsumerStatus == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (apiProductSubscription && subscriptionEntity.getStatus() != SubscriptionStatus.ACCEPTED) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        return switch (subscriptionConsumerStatus) {
            case STARTED -> {
                SubscriptionEntity updatedSubscriptionEntity = subscriptionService.resumeConsumer(executionContext, subscriptionId);
                yield Response.ok(SubscriptionMapper.INSTANCE.map(updatedSubscriptionEntity)).build();
            }
            case STOPPED -> {
                SubscriptionEntity updatedSubscriptionEntity = subscriptionService.pauseConsumer(executionContext, subscriptionId);
                yield Response.ok(SubscriptionMapper.INSTANCE.map(updatedSubscriptionEntity)).build();
            }
            default -> Response.status(Response.Status.BAD_REQUEST).build();
        };
    }

    @POST
    @Path("_resumeFailure")
    @Produces(MediaType.APPLICATION_JSON)
    public Response resumeFailedSubscription(@PathParam("subscriptionId") String subscriptionId) {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();

        SubscriptionEntity subscriptionEntity = subscriptionService.findById(subscriptionId);
        validateApiProductEnvironment(executionContext, subscriptionEntity, isApiProductSubscription(subscriptionEntity));

        if (!hasPermission(executionContext, APPLICATION_SUBSCRIPTION, subscriptionEntity.getApplication(), UPDATE)) {
            throw new ForbiddenAccessException();
        }

        if (subscriptionEntity.getConsumerStatus() != SubscriptionConsumerStatus.FAILURE) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        SubscriptionEntity updatedSubscriptionEntity = subscriptionService.resumeFailed(executionContext, subscriptionId);
        return Response.ok(SubscriptionMapper.INSTANCE.map(updatedSubscriptionEntity)).build();
    }

    @Path("keys")
    public SubscriptionKeysResource getSubscriptionKeysResource() {
        return resourceContext.getResource(SubscriptionKeysResource.class);
    }

    private static boolean isApiProductSubscription(SubscriptionEntity subscription) {
        return SubscriptionReferenceType.API_PRODUCT.name().equals(subscription.getReferenceType());
    }

    private static void validateApiProductEnvironment(
        ExecutionContext executionContext,
        SubscriptionEntity subscription,
        boolean apiProductSubscription
    ) {
        if (apiProductSubscription && !Objects.equals(executionContext.getEnvironmentId(), subscription.getEnvironmentId())) {
            throw new SubscriptionNotFoundException(subscription.getId());
        }
    }
}
