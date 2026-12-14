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
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_NOTICE_SENT_AT;
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_REASON;
import static io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata.HELD_SINCE;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.ApiPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.Recipient;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApiHookContext;
import io.gravitee.apim.core.notification.model.hook.FederatedMtlsApprovalHeldApplicationHookContext;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.exceptions.PlanAlreadyClosedException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
    private final FederatedAccessProperties federatedAccessProperties;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;
    private final PermissionDomainService permissionDomainService;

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
                        .forEach(subscription -> {
                            try {
                                if (retryable(subscription)) {
                                    retry(api, subscription, input.organizationId());
                                } else {
                                    endHoldIfUnchanged(subscription);
                                }
                            } catch (RuntimeException e) {
                                log.warn("Failed to retry the held federated mTLS approval of subscription {}", subscription.getId(), e);
                            }
                        })
                );
        } finally {
            running.remove(input.integrationId());
        }
    }

    private static boolean retryable(SubscriptionEntity subscription) {
        return subscription.isPending() || subscription.getStatus() == SubscriptionEntity.Status.ACCEPTED;
    }

    /** A hold that can no longer be sent (subscription closed or rejected, plan closed) ends. */
    private void endHoldIfUnchanged(SubscriptionEntity held) {
        var current = subscriptionCrudService.get(held.getId());
        if (unchanged(held, current)) {
            endHold(current);
        }
    }

    /** Still in the status it was read in, and still held: nobody acted on it since. */
    private static boolean unchanged(SubscriptionEntity held, SubscriptionEntity current) {
        return current.getStatus() == held.getStatus() && FederatedSubscriptionMetadata.has(current, HELD_REASON);
    }

    private void endHold(SubscriptionEntity held) {
        subscriptionCrudService.update(held.toBuilder().metadata(FederatedSubscriptionMetadata.withoutHold(held.getMetadata())).build());
    }

    private void retry(Api api, SubscriptionEntity held, String organizationId) {
        var heldBy = held.getMetadata().get(HELD_BY);
        var auditInfo = new AuditInfo(organizationId, api.getEnvironmentId(), new AuditActor(heldBy, null, null));
        try {
            if (
                !permissionDomainService.hasPermission(
                    organizationId,
                    heldBy,
                    RolePermission.API_SUBSCRIPTION,
                    api.getId(),
                    RolePermissionAction.UPDATE
                )
            ) {
                // The retry acts for the user who approved: without the permission now, it waits for someone who has it.
                var current = subscriptionCrudService.get(held.getId());
                if (unchanged(held, current)) {
                    subscriptionCrudService.update(FederatedSubscriptionMetadata.held(current, APPROVER_LOST_PERMISSION, null));
                }
            } else if (held.isPending()) {
                // The checks of the accept use case, which this use case must not call
                var current = subscriptionCrudService.get(held.getId());
                if (!current.isPending()) {
                    throw new IllegalStateException("Cannot accept subscription");
                }
                var plan = planCrudService.getById(current.getPlanId());
                if (plan.isClosed()) {
                    throw new PlanAlreadyClosedException(plan.getId());
                }
                acceptSubscriptionDomainService.accept(current, plan, null, null, null, null, auditInfo);
            } else {
                recreateFederatedAccessUseCase.execute(new RecreateFederatedAccessUseCase.Input(api.getId(), held.getId(), auditInfo));
            }
        } catch (PlanAlreadyClosedException closed) {
            endHold(subscriptionCrudService.get(held.getId()));
            return;
        } catch (FederatedMtlsApprovalHeldException stillHeld) {
            // recorded as held again, with its current reason
        } catch (ValidationDomainException refused) {
            endOrRecordRefusal(held, refused.getMessage());
        } catch (RuntimeException e) {
            log.warn("Failed to make the held federated mTLS approval of subscription {} again", held.getId(), e);
        }
        try {
            noticeIfHeldForLong(organizationId, api, held.getId());
        } catch (RuntimeException e) {
            log.warn("Failed to tell the owners that the federated mTLS approval of subscription {} is held", held.getId(), e);
        }
    }

    /**
     * A refused approval stays held with the refusal as its reason and is made again at the next sync, until it is sent,
     * rejected or closed. A refused recreation ends its hold: it is not recreated later without a new request.
     */
    private void endOrRecordRefusal(SubscriptionEntity held, String refusal) {
        var current = subscriptionCrudService.get(held.getId());
        if (!unchanged(held, current)) {
            return;
        }
        if (current.isPending()) {
            subscriptionCrudService.update(FederatedSubscriptionMetadata.held(current, refusal, null));
        } else {
            endHold(current);
        }
    }

    private void noticeIfHeldForLong(String organizationId, Api api, String subscriptionId) {
        var current = subscriptionCrudService.get(subscriptionId);
        if (
            !current.isPending() ||
            !FederatedSubscriptionMetadata.has(current, HELD_SINCE) ||
            FederatedSubscriptionMetadata.has(current, HELD_NOTICE_SENT_AT)
        ) {
            return;
        }
        var now = TimeProvider.instantNow();
        var heldSince = Instant.ofEpochMilli(Long.parseLong(current.getMetadata().get(HELD_SINCE)));
        if (now.isBefore(heldSince.plus(federatedAccessProperties.heldApprovalNotice()))) {
            return;
        }
        // Marked before sending, so a notice that fails is not sent again at each sync
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(current, Map.of(HELD_NOTICE_SENT_AT, String.valueOf(now.toEpochMilli())))
        );
        var reason = current.getMetadata().get(HELD_REASON);
        var apiOwnerTold = false;
        try {
            triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
                organizationId,
                api.getEnvironmentId(),
                new FederatedMtlsApprovalHeldApiHookContext(
                    api.getId(),
                    current.getApplicationId(),
                    current.getPlanId(),
                    current.getId(),
                    reason
                )
            );
            apiOwnerTold = true;
        } catch (RuntimeException e) {
            log.warn("Failed to tell the API owner that the federated mTLS approval of subscription {} is held", current.getId(), e);
        }
        try {
            var applicationOwnerEmail = applicationPrimaryOwnerDomainService
                .getApplicationPrimaryOwner(organizationId, current.getApplicationId())
                .email();
            triggerNotificationDomainService.triggerApplicationNotification(
                organizationId,
                api.getEnvironmentId(),
                new FederatedMtlsApprovalHeldApplicationHookContext(
                    current.getApplicationId(),
                    api.getId(),
                    current.getPlanId(),
                    current.getId(),
                    reason
                ),
                applicationOwnerRecipients(organizationId, api, applicationOwnerEmail, apiOwnerTold)
            );
        } catch (RuntimeException e) {
            log.warn(
                "Failed to tell the application owner that the federated mTLS approval of subscription {} is held",
                current.getId(),
                e
            );
        }
    }

    /** One email per person: when the API owner was already told at the same address, the same email is not sent again. */
    private List<Recipient> applicationOwnerRecipients(String organizationId, Api api, String applicationOwnerEmail, boolean apiOwnerTold) {
        if (applicationOwnerEmail == null || applicationOwnerEmail.isBlank()) {
            return List.of();
        }
        if (apiOwnerTold && applicationOwnerEmail.equalsIgnoreCase(apiOwnerEmail(organizationId, api))) {
            return List.of();
        }
        return List.of(Recipient.email(applicationOwnerEmail));
    }

    private String apiOwnerEmail(String organizationId, Api api) {
        try {
            return apiPrimaryOwnerDomainService.getApiPrimaryOwner(organizationId, api.getId()).email();
        } catch (ApiPrimaryOwnerNotFoundException e) {
            return null;
        }
    }

    public record Input(String integrationId, String organizationId) {}
}
