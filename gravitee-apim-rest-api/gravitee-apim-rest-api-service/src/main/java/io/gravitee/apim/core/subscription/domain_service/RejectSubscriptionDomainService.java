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
package io.gravitee.apim.core.subscription.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.ApiAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApiProductAuditLogEntity;
import io.gravitee.apim.core.audit.model.ApplicationAuditLogEntity;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApiHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApiProductHookContext;
import io.gravitee.apim.core.notification.model.hook.SubscriptionRejectedApplicationHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import jakarta.inject.Inject;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@CustomLog
@DomainService
@RequiredArgsConstructor
public class RejectSubscriptionDomainService {

    private final SubscriptionCrudService subscriptionRepository;
    private final AuditDomainService auditDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final UserCrudService userCrudService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;
    private FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService = new FederatedMtlsWithdrawalUnsupported();

    /** Without it, rejecting a pending federated mTLS subscription is refused. */
    @Inject
    public void setFederatedMtlsWithdrawalDomainService(FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService) {
        this.federatedMtlsWithdrawalDomainService = federatedMtlsWithdrawalDomainService;
    }

    private static final class FederatedMtlsWithdrawalUnsupported implements FederatedMtlsWithdrawalDomainService {

        private static final String UNSUPPORTED = "Rejecting a federated mTLS subscription is not supported";

        @Override
        public Optional<String> withdrawalRefusal(SubscriptionEntity pending) {
            return pending.getFederatedMtlsCommonName() != null ? Optional.of(UNSUPPORTED) : Optional.empty();
        }

        @Override
        public void checkWithdrawalAllowed(SubscriptionEntity pending) {
            withdrawalRefusal(pending).ifPresent(refusal -> {
                throw new IllegalStateException(refusal);
            });
        }

        @Override
        public SubscriptionEntity afterWithdrawal(SubscriptionEntity rejected) {
            return rejected;
        }

        @Override
        public void endHold(SubscriptionEntity subscription) {
            // no reservation is held
        }
    }

    /** Why rejecting this pending subscription is refused now, if it is. */
    public Optional<String> rejectRefusal(SubscriptionEntity pending) {
        return federatedMtlsWithdrawalDomainService.withdrawalRefusal(pending);
    }

    public SubscriptionEntity reject(String subscriptionId, String reason, AuditInfo auditInfo) {
        log.debug("Close subscription {}", subscriptionId);

        final SubscriptionEntity subscriptionEntity = subscriptionRepository.get(subscriptionId);
        return reject(subscriptionEntity, reason, auditInfo);
    }

    public SubscriptionEntity reject(SubscriptionEntity subscriptionEntity, String reason, AuditInfo auditInfo) {
        if (subscriptionEntity == null) {
            throw new IllegalArgumentException("Subscription should not be null");
        }
        federatedMtlsWithdrawalDomainService.checkWithdrawalAllowed(subscriptionEntity);
        var rejectedSubscriptionEntity = subscriptionEntity.rejectBy(auditInfo.actor().userId(), reason);

        subscriptionRepository.update(rejectedSubscriptionEntity);
        rejectedSubscriptionEntity = federatedMtlsWithdrawalDomainService.afterWithdrawal(rejectedSubscriptionEntity);
        triggerNotifications(auditInfo.organizationId(), auditInfo.environmentId(), rejectedSubscriptionEntity);
        createAudit(subscriptionEntity, rejectedSubscriptionEntity, auditInfo);

        return rejectedSubscriptionEntity;
    }

    private void triggerNotifications(String organizationId, String environmentId, SubscriptionEntity rejectedSubscriptionEntity) {
        var additionalRecipients = SubscriberRecipients.of(userCrudService, rejectedSubscriptionEntity);

        var applicationPrimaryOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(
            organizationId,
            rejectedSubscriptionEntity.getApplicationId()
        );

        String referenceId = rejectedSubscriptionEntity.referenceIdOrApiId();
        var referenceType = rejectedSubscriptionEntity.getReferenceType();
        if (referenceId == null) {
            log.warn(
                "Subscription {} of application {} has no API reference: the API is not notified of its rejection",
                rejectedSubscriptionEntity.getId(),
                rejectedSubscriptionEntity.getApplicationId()
            );
        } else if (SubscriptionReferenceType.API_PRODUCT == referenceType) {
            triggerNotificationDomainService.triggerApiProductNotification(
                organizationId,
                environmentId,
                new SubscriptionRejectedApiProductHookContext(
                    referenceId,
                    rejectedSubscriptionEntity.getApplicationId(),
                    rejectedSubscriptionEntity.getPlanId(),
                    rejectedSubscriptionEntity.getId(),
                    applicationPrimaryOwner.id()
                )
            );
        } else {
            triggerNotificationDomainService.triggerApiSubscriptionNotification(
                organizationId,
                environmentId,
                referenceId,
                new SubscriptionRejectedApiHookContext(
                    referenceId,
                    rejectedSubscriptionEntity.getApplicationId(),
                    rejectedSubscriptionEntity.getPlanId(),
                    rejectedSubscriptionEntity.getId(),
                    applicationPrimaryOwner.id()
                )
            );
        }
        triggerNotificationDomainService.triggerApplicationNotification(
            organizationId,
            environmentId,
            new SubscriptionRejectedApplicationHookContext(
                rejectedSubscriptionEntity.getApplicationId(),
                referenceType,
                referenceId,
                rejectedSubscriptionEntity.getPlanId(),
                rejectedSubscriptionEntity.getId(),
                applicationPrimaryOwner.id()
            ),
            additionalRecipients
        );
    }

    private void createAudit(SubscriptionEntity subscriptionEntity, SubscriptionEntity rejectedSubscriptionEntity, AuditInfo auditInfo) {
        String referenceId = subscriptionEntity.referenceIdOrApiId();
        boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT == subscriptionEntity.getReferenceType();
        var createdAt = rejectedSubscriptionEntity.getClosedAt();

        if (referenceId != null && isApiProduct) {
            auditDomainService.createApiProductAuditLog(
                ApiProductAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiProductId(referenceId)
                    .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                    .oldValue(subscriptionEntity)
                    .newValue(rejectedSubscriptionEntity)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        } else if (referenceId != null) {
            auditDomainService.createApiAuditLog(
                ApiAuditLogEntity.builder()
                    .actor(auditInfo.actor())
                    .organizationId(auditInfo.organizationId())
                    .environmentId(auditInfo.environmentId())
                    .apiId(referenceId)
                    .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                    .oldValue(subscriptionEntity)
                    .newValue(rejectedSubscriptionEntity)
                    .createdAt(createdAt)
                    .properties(Collections.singletonMap(AuditProperties.APPLICATION, subscriptionEntity.getApplicationId()))
                    .build()
            );
        }
        auditDomainService.createApplicationAuditLog(
            ApplicationAuditLogEntity.builder()
                .actor(auditInfo.actor())
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .applicationId(subscriptionEntity.getApplicationId())
                .event(SubscriptionAuditEvent.SUBSCRIPTION_UPDATED)
                .oldValue(subscriptionEntity)
                .newValue(rejectedSubscriptionEntity)
                .createdAt(createdAt)
                .properties(referenceAuditProperties(referenceId, isApiProduct))
                .build()
        );
    }

    private static Map<AuditProperties, String> referenceAuditProperties(String referenceId, boolean isApiProduct) {
        if (referenceId == null) {
            return Collections.emptyMap();
        }
        return Collections.singletonMap(isApiProduct ? AuditProperties.API_PRODUCT : AuditProperties.API, referenceId);
    }
}
