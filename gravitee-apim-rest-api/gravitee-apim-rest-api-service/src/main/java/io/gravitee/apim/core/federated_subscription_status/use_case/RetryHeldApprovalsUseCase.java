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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_BY;
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_REASON;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.HeldApprovalNoticeDomainService;
import io.gravitee.apim.core.federated_subscription_status.exception.FederatedAccessRecreationInFlightException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.PlanAlreadyClosedException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * At each status sync, makes every held federated mTLS approval and access recreation of the integration's APIs again,
 * from scratch: every check runs again and a send is a new subscribe command with its own time-out.
 */
@UseCase
@CustomLog
@RequiredArgsConstructor
public class RetryHeldApprovalsUseCase {

    private final ApiQueryService apiQueryService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final PlanCrudService planCrudService;
    private final AcceptSubscriptionDomainService acceptSubscriptionDomainService;
    private final RecreateFederatedAccessUseCase recreateFederatedAccessUseCase;
    private final HeldApprovalNoticeDomainService heldApprovalNoticeDomainService;
    private final PermissionDomainService permissionDomainService;
    private final CnReservationDomainService cnReservationDomainService;
    private final CnApprovalInFlightQueryService cnApprovalInFlightQueryService;
    private final FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService;

    static final String APPROVER_LOST_PERMISSION =
        "the user who approved can no longer approve subscriptions of this API: someone who can must approve it again";

    // ponytail: per node; status reports of an integration reach the node its agent is connected to
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public void execute(Input input) {
        if (input.integrationId() == null || !running.add(input.integrationId())) {
            return;
        }
        try {
            apiQueryService
                .search(
                    ApiSearchCriteria.builder().integrationId(input.integrationId()).build(),
                    null,
                    ApiFieldFilter.builder().pictureExcluded(true).definitionExcluded(true).build()
                )
                .forEach(api ->
                    // ponytail: reads every subscription of the API; a query on the hold mark if APIs get many subscriptions
                    subscriptionQueryService
                        .findAllByReferenceIdAndReferenceType(api.getId(), SubscriptionReferenceType.API)
                        .stream()
                        .filter(subscription -> FederatedSubscriptionMetadata.has(subscription, HELD_REASON))
                        .forEach(subscription -> retryOrEndHold(api, subscription, input.organizationId()))
                );
        } finally {
            running.remove(input.integrationId());
        }
    }

    private void retryOrEndHold(Api api, SubscriptionEntity held, String organizationId) {
        try {
            if (retryable(held)) {
                retry(api, held, organizationId);
            } else {
                endHoldWithoutSend(held);
            }
        } catch (RuntimeException e) {
            log.warn("Failed to retry the held federated mTLS approval of subscription {}", held.getId(), e);
        }
    }

    /** A paused subscription is not recreated, like a closed or rejected one: its hold ends. */
    private static boolean retryable(SubscriptionEntity subscription) {
        return subscription.isPending() || subscription.getStatus() == SubscriptionEntity.Status.ACCEPTED;
    }

    private boolean updateIfUnchanged(SubscriptionEntity held, UnaryOperator<SubscriptionEntity> change) {
        var current = subscriptionCrudService.get(held.getId());
        if (!unchanged(held, current)) {
            return false;
        }
        subscriptionCrudService.update(change.apply(current));
        return true;
    }

    /** Nothing was sent for the hold: the CN reservation it made ends with it. */
    private void endHoldWithoutSend(SubscriptionEntity held) {
        if (updateIfUnchanged(held, RetryHeldApprovalsUseCase::withoutHold)) {
            federatedMtlsWithdrawalDomainService.endHold(held);
        }
    }

    private static boolean unchanged(SubscriptionEntity held, SubscriptionEntity current) {
        return current.getStatus() == held.getStatus() && FederatedSubscriptionMetadata.has(current, HELD_REASON);
    }

    private static SubscriptionEntity withoutHold(SubscriptionEntity held) {
        return held.toBuilder().metadata(FederatedSubscriptionMetadata.withoutHold(held.getMetadata())).build();
    }

    private boolean approvalInFlight(SubscriptionEntity subscription, Plan plan) {
        var commonName = subscription.getFederatedMtlsCommonName();
        return (
            commonName != null &&
            cnReservationDomainService
                .organizationOf(plan)
                .filter(organizationId -> cnApprovalInFlightQueryService.isInFlight(organizationId, commonName))
                .isPresent()
        );
    }

    /** Runs outside any request: the organization admin role is read from the user's roles, not from a security context. */
    private boolean canApprove(String organizationId, String userId, Api api) {
        return (
            permissionDomainService.hasOrganizationAdminRole(organizationId, userId) ||
            permissionDomainService.hasPermission(
                organizationId,
                userId,
                RolePermission.API_SUBSCRIPTION,
                api.getId(),
                RolePermissionAction.UPDATE
            )
        );
    }

    /**
     * Sends the held approval or recreation again, as the user who made it.
     * <p>
     * A refused approval stays held with the refusal as its reason and is made again at the next sync, until it is sent,
     * rejected or closed. A refused recreation ends its hold: it is not recreated later without a new request.
     */
    private void retry(Api api, SubscriptionEntity held, String organizationId) {
        var heldBy = held.getMetadata().get(HELD_BY);
        var auditInfo = new AuditInfo(organizationId, api.getEnvironmentId(), new AuditActor(heldBy, null, null));
        try {
            if (heldBy == null || !canApprove(organizationId, heldBy, api)) {
                // The retry acts for the user who approved: with no such user, or without the permission now,
                // it waits for someone who has it.
                updateIfUnchanged(held, current -> FederatedSubscriptionMetadata.held(current, APPROVER_LOST_PERMISSION, null));
            } else if (held.isPending()) {
                if (!sendHeldApproval(held, auditInfo)) {
                    return;
                }
            } else {
                recreateFederatedAccessUseCase.execute(new RecreateFederatedAccessUseCase.Input(api.getId(), held.getId(), auditInfo));
            }
        } catch (PlanAlreadyClosedException closed) {
            endHoldWithoutSend(held);
            return;
        } catch (FederatedAccessRecreationInFlightException inFlight) {
            // Someone recreates it right now: the hold ends with that recreation, or is retried at the next sync
            return;
        } catch (FederatedMtlsApprovalHeldException stillHeld) {
            // recorded as held again, with its current reason
        } catch (ValidationDomainException refused) {
            if (held.isPending()) {
                updateIfUnchanged(held, current -> FederatedSubscriptionMetadata.held(current, refused.getMessage(), null));
            } else {
                endHoldWithoutSend(held);
            }
        } catch (RuntimeException e) {
            log.warn("Failed to make the held federated mTLS approval of subscription {} again", held.getId(), e);
        }
        try {
            heldApprovalNoticeDomainService.noticeIfHeldForLong(organizationId, api, held.getId());
        } catch (RuntimeException e) {
            log.warn("Failed to tell the owners that the federated mTLS approval of subscription {} is held", held.getId(), e);
        }
    }

    /**
     * The checks of AcceptSubscriptionUseCase, which runs as the request's user and cannot be called here.
     *
     * @return false when nothing was tried: the subscription changed since the list was read, or another approval of its
     * common name is in flight
     */
    private boolean sendHeldApproval(SubscriptionEntity held, AuditInfo auditInfo) {
        var current = subscriptionCrudService.get(held.getId());
        if (!unchanged(held, current)) {
            // Accepted, rejected or approved again since the list was read: a send now would duplicate it
            return false;
        }
        var plan = planCrudService.getById(current.getPlanId());
        if (plan.isClosed()) {
            throw new PlanAlreadyClosedException(plan.getId());
        }
        if (approvalInFlight(current, plan)) {
            // Someone approves it again right now: a send from here would be a second subscribe command
            return false;
        }
        acceptSubscriptionDomainService.accept(current, plan, auditInfo);
        return true;
    }

    public record Input(String integrationId, String organizationId) {}
}
