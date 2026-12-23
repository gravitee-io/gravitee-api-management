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
package io.gravitee.apim.core.federated_subscription_status.domain_service;

import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_ACCESS_REQUEST_ID;
import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_REGISTRATION_ID;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import jakarta.inject.Inject;
import java.util.Collection;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/**
 * The accesses of subscriptions the provider closed (rejected or revoked): still watched until an API owner releases them, then
 * listed to the agent for deletion.
 */
@DomainService
@RequiredArgsConstructor
public class ClosedByProviderAccessDomainService {

    public static final String NOT_RELEASABLE_MESSAGE =
        "Only the access of a subscription closed by Solace, and not yet released, can be released";

    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final AuditDomainService auditDomainService;
    // Null until wired: a release then warns on nothing.
    private DeletionWarningDomainService deletionWarningDomainService;

    @Inject
    public void setDeletionWarningDomainService(DeletionWarningDomainService deletionWarningDomainService) {
        this.deletionWarningDomainService = deletionWarningDomainService;
    }

    /** Releases the access of a subscription the provider closed, refused for any other subscription. */
    public DeletionWarning release(SubscriptionEntity subscription, AuditInfo auditInfo) {
        var status = statusCrudService
            .findBySubscriptionId(subscription.getId())
            .filter(stored -> releasable(subscription, stored))
            .orElseThrow(() -> new ValidationDomainException(NOT_RELEASABLE_MESSAGE, Map.of("subscription", subscription.getId())));
        return release(subscription, status, auditInfo);
    }

    /** Releases, among these subscriptions, the accesses the provider closed that are not released yet. */
    public DeletionWarning releaseAll(Collection<SubscriptionEntity> subscriptions, AuditInfo auditInfo) {
        var byId = subscriptions.stream().collect(Collectors.toMap(SubscriptionEntity::getId, Function.identity(), (a, b) -> a));
        return statusCrudService
            .findBySubscriptionIds(byId.keySet())
            .stream()
            .filter(status -> releasable(byId.get(status.subscriptionId()), status))
            .map(status -> release(byId.get(status.subscriptionId()), status, auditInfo))
            .reduce(DeletionWarning.NONE, DeletionWarning::and);
    }

    /** Among these subscription ids, those whose access the provider closed and is still watched, whatever the subscription. */
    public Set<String> watched(Collection<String> subscriptionIds) {
        return statusCrudService
            .findBySubscriptionIds(subscriptionIds)
            .stream()
            .filter(FederatedSubscriptionStatus::closedByProviderAndWatched)
            .map(FederatedSubscriptionStatus::subscriptionId)
            .collect(Collectors.toSet());
    }

    /**
     * Among these subscriptions, the ids of those whose access may still exist in the provider: closed by it and not released,
     * or with a deletion asked to the agent (access request or mTLS registration) not done yet.
     */
    public Set<String> notDeleted(Collection<SubscriptionEntity> subscriptions) {
        var byId = subscriptions.stream().collect(Collectors.toMap(SubscriptionEntity::getId, Function.identity(), (a, b) -> a));
        return statusCrudService
            .findBySubscriptionIds(byId.keySet())
            .stream()
            .filter(
                status ->
                    releasable(byId.get(status.subscriptionId()), status) ||
                    status.deletionAskedNotDone(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST) ||
                    status.deletionAskedNotDone(FederatedSubscriptionStatus.DeletionKind.REGISTRATION)
            )
            .map(FederatedSubscriptionStatus::subscriptionId)
            .collect(Collectors.toSet());
    }

    /** An audit of the access of a federated subscription, with its ids only. */
    public void audit(
        SubscriptionEntity subscription,
        FederatedSubscriptionStatus status,
        SubscriptionAuditEvent event,
        AuditInfo auditInfo
    ) {
        auditLog(subscription, AuditedAccess.of(subscription, status), event, auditInfo);
    }

    /** An audit of a deletion asked to the agent, with its ids and the Message VPNs where it may delete the broker username. */
    public void audit(SubscriptionEntity subscription, Deletion deletion, SubscriptionAuditEvent event, AuditInfo auditInfo) {
        var warning = deletionWarningOf(subscription);
        auditLog(subscription, warning.present() ? new AuditedDeletion(deletion, warning) : deletion, event, auditInfo);
    }

    private void auditLog(SubscriptionEntity subscription, Object audited, SubscriptionAuditEvent event, AuditInfo auditInfo) {
        auditDomainService.createApiAuditLog(
            ApiAuditLogEntity.builder()
                .actor(auditInfo.actor())
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .apiId(subscription.getApiId())
                .event(event)
                .oldValue(null)
                .newValue(audited)
                .createdAt(TimeProvider.now())
                .properties(Map.of(AuditProperties.APPLICATION, subscription.getApplicationId()))
                .build()
        );
    }

    private static boolean releasable(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        return subscription != null && subscription.getStatus() == SubscriptionEntity.Status.CLOSED && status.closedByProviderAndWatched();
    }

    private DeletionWarning release(SubscriptionEntity subscription, FederatedSubscriptionStatus status, AuditInfo auditInfo) {
        var warning = deletionWarningOf(subscription);
        var released = AuditedAccess.of(subscription, statusCrudService.update(status.release(Date.from(TimeProvider.instantNow()))));
        auditLog(
            subscription,
            warning.present() ? new AuditedRelease(released, warning) : released,
            SubscriptionAuditEvent.SUBSCRIPTION_ACCESS_RELEASED,
            auditInfo
        );
        return warning;
    }

    private DeletionWarning deletionWarningOf(SubscriptionEntity subscription) {
        return deletionWarningDomainService == null ? DeletionWarning.NONE : deletionWarningDomainService.of(subscription);
    }

    /** The audited value of a release that may delete the broker username on Message VPNs. */
    record AuditedRelease(@JsonUnwrapped AuditedAccess access, DeletionWarning deletionWarning) {}

    /** The audited value of a deletion that may delete the broker username on Message VPNs. */
    record AuditedDeletion(@JsonUnwrapped Deletion deletion, DeletionWarning deletionWarning) {}

    /**
     * A deletion as listed to the agent: an access request, or an mTLS registration with its credential, in the provider
     * organization recorded on the subscription.
     */
    public record Deletion(
        FederatedSubscriptionStatus.DeletionKind kind,
        String registrationId,
        String accessRequestId,
        String organizationId,
        String subscriptionId
    ) {
        /** The deletion of an access request. */
        public Deletion(String registrationId, String accessRequestId, String organizationId, String subscriptionId) {
            this(FederatedSubscriptionStatus.DeletionKind.ACCESS_REQUEST, registrationId, accessRequestId, organizationId, subscriptionId);
        }
    }

    public static Deletion deletionOf(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        var access = AuditedAccess.of(subscription, status);
        return new Deletion(access.registrationId(), access.accessRequestId(), access.organizationId(), access.subscriptionId());
    }

    /** What an access audit records: ids only. */
    record AuditedAccess(String subscriptionId, String registrationId, String accessRequestId, String organizationId) {
        static AuditedAccess of(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
            var metadata = Optional.ofNullable(subscription.getMetadata()).orElse(Map.of());
            var accessRequestId = metadata.get(METADATA_ACCESS_REQUEST_ID);
            return new AuditedAccess(
                subscription.getId(),
                metadata.get(METADATA_REGISTRATION_ID),
                accessRequestId != null && !accessRequestId.isBlank() ? accessRequestId : subscription.getId(),
                status.organizationId()
            );
        }
    }
}
