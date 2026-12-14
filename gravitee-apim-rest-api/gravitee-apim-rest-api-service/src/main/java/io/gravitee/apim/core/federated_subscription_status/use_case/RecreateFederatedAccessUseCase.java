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

import static io.gravitee.apim.core.integration.model.IntegrationSubscription.METADATA_REGISTRATION_ID;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.metadata.crud_service.MetadataCrudService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.federation.FederatedApi;
import io.gravitee.definition.model.federation.FederatedPlan;
import io.gravitee.definition.model.federation.SubscriptionParameter;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.reactivex.rxjava3.core.Single;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;

/**
 * Recreates in the provider the access of an accepted subscription shown Not found: the subscribe command is sent again, with
 * the CN or client id it was created with. On success the new identity is recorded and the access is shown Unknown until
 * it is read again, which also refuses a second recreation until then; on failure nothing changes.
 */
@UseCase
@RequiredArgsConstructor
public class RecreateFederatedAccessUseCase {

    static final String NOT_RECREATABLE_MESSAGE =
        "Only an accepted subscription shown Not found in Solace, whose access request Solace confirmed, can be recreated";
    static final String CLIENT_ID_CHANGED_MESSAGE =
        "The application's client id is no longer the one the access was created with: recreating it would leave the original access unwatched";
    static final String CLOSE_REQUESTED_MESSAGE = "The subscription is being closed: its access cannot be recreated";
    static final String AGENT_NOT_CONNECTED_MESSAGE = "The agent is not connected: Solace cannot recreate the access now";
    static final String FAILED_MESSAGE = "Solace could not recreate the access: ";
    static final String HELD_MESSAGE = "Recreating the access is held: ";
    private static final String SUBSCRIPTION = "subscription";

    private final SubscriptionCrudService subscriptionCrudService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final ApiCrudService apiCrudService;
    private final PlanCrudService planCrudService;
    private final ApplicationCrudService applicationCrudService;
    private final MetadataCrudService metadataCrudService;
    private final IntegrationCrudService integrationCrudService;
    private final IntegrationAgent integrationAgent;
    private final ClosedByProviderAccessDomainService closedByProviderAccessDomainService;
    private final CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;

    public Output execute(Input input) {
        var subscription = subscriptionCrudService.get(input.subscriptionId());
        var api = apiOf(subscription, input);
        if (FederatedSubscriptionMetadata.has(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT)) {
            throw refused(CLOSE_REQUESTED_MESSAGE, subscription);
        }
        var status = statusCrudService
            .findBySubscriptionId(subscription.getId())
            .filter(stored -> recreatable(subscription, stored))
            .orElseThrow(() -> refused(NOT_RECREATABLE_MESSAGE, subscription));

        var plan = planCrudService.getById(subscription.getPlanId());
        var federatedPlan = plan.getFederatedPlanDefinition();
        if (!(federatedPlan.isOAuth() || federatedPlan.isMtls())) {
            throw refused("Only the access of an OAuth2 or mTLS subscription can be recreated", subscription);
        }
        var integrationId = api.getOriginContext() instanceof OriginContext.Integration integration ? integration.integrationId() : null;
        var integration = integrationCrudService
            .findApiIntegrationById(integrationId)
            .orElseThrow(() -> new IntegrationNotFoundException(integrationId));
        if (federatedPlan.isMtls()) {
            integration.checkFederatedMtlsCloseAllowed();
        } else {
            integration.checkFederatedCloseAllowed();
        }
        requireAgentConnected(integrationId, subscription);
        var parameter = parameterOf(subscription, federatedPlan);
        if (federatedPlan.isMtls()) {
            holdIfCertificateOnlyAccessUnconfirmed(plan, subscription, input.auditInfo());
        }

        var application = applicationCrudService.findById(subscription.getApplicationId(), api.getEnvironmentId());
        var answer = integrationAgent
            .subscribe(
                integrationId,
                api.getApiDefinitionValue() instanceof FederatedApi federatedApi ? federatedApi : null,
                parameter,
                subscription,
                application,
                AcceptSubscriptionDomainService.getProviderRelatedMetadata(
                    metadataCrudService.findByApiId(api.getId()),
                    integration.provider()
                )
            )
            .materialize()
            .blockingGet();
        if (answer.isOnError()) {
            throw refused(FAILED_MESSAGE + HandleStatusReportUseCase.sanitize(answer.getError().getMessage()), subscription);
        }
        var recreated = storeIdentity(subscription, answer.getValue());
        statusCrudService.update(status.recreated(Date.from(TimeProvider.instantNow())));
        closedByProviderAccessDomainService.audit(
            recreated,
            status,
            SubscriptionAuditEvent.SUBSCRIPTION_ACCESS_RECREATED,
            input.auditInfo()
        );
        return new Output(recreated);
    }

    /** Held only once every check of the recreation passed: a refusal says what to fix now, a hold waits for the brokers. */
    private void holdIfCertificateOnlyAccessUnconfirmed(Plan plan, SubscriptionEntity subscription, AuditInfo auditInfo) {
        var reason = certificateOnlyAccessDomainService.holdReason(plan);
        if (reason.isEmpty()) {
            return;
        }
        subscriptionCrudService.update(
            FederatedSubscriptionMetadata.held(
                subscriptionCrudService.get(subscription.getId()),
                reason.get(),
                AcceptSubscriptionDomainService.userIdOf(auditInfo)
            )
        );
        throw new FederatedMtlsApprovalHeldException(HELD_MESSAGE, reason.get(), subscription.getId());
    }

    /** The API of the subscription, in the environment of the request: a subscription of another API or environment is not found. */
    private Api apiOf(SubscriptionEntity subscription, Input input) {
        if (subscription.getReferenceType() != SubscriptionReferenceType.API || !input.apiId().equals(subscription.getReferenceId())) {
            throw new SubscriptionNotFoundException(input.subscriptionId());
        }
        var api = apiCrudService.get(subscription.getReferenceId());
        if (!Objects.equals(api.getEnvironmentId(), input.auditInfo().environmentId())) {
            throw new SubscriptionNotFoundException(input.subscriptionId());
        }
        return api;
    }

    private void requireAgentConnected(String integrationId, SubscriptionEntity subscription) {
        // An unknown reading is not a refusal: the subscribe command's own time-out decides.
        var agentStatus = integrationAgent
            .getAgentStatusFor(integrationId)
            .timeout(IntegrationAgent.STATUS_READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS, Single.just(IntegrationAgent.Status.CONNECTED))
            .blockingGet();
        if (agentStatus != IntegrationAgent.Status.CONNECTED) {
            throw refused(AGENT_NOT_CONNECTED_MESSAGE, subscription);
        }
    }

    private static SubscriptionParameter parameterOf(SubscriptionEntity subscription, FederatedPlan federatedPlan) {
        if (federatedPlan.isMtls()) {
            if (subscription.getFederatedMtlsCommonName() == null) {
                throw refused(NOT_RECREATABLE_MESSAGE, subscription);
            }
            return SubscriptionParameter.mtls(subscription.getFederatedMtlsCommonName(), federatedPlan);
        }
        // The client id sent is the registration recorded on the subscription, or another access would be created
        if (!subscription.getMetadata().get(METADATA_REGISTRATION_ID).equals(subscription.getClientId())) {
            throw refused(CLIENT_ID_CHANGED_MESSAGE, subscription);
        }
        return SubscriptionParameter.oAuth(subscription.getClientId(), federatedPlan);
    }

    private static boolean recreatable(SubscriptionEntity subscription, FederatedSubscriptionStatus status) {
        return (
            subscription.getStatus() == SubscriptionEntity.Status.ACCEPTED &&
            status.status() == FederatedSubscriptionStatus.Status.NOT_FOUND &&
            !status.unknown() &&
            WatchedAccessDomainService.recordedEntryOf(subscription).isPresent()
        );
    }

    /**
     * The agent's answer is merged into the stored metadata: the subscription values and the marks only APIM writes stay,
     * except the hold marks, and a new identity replaces the recorded one. An answer without identity keeps the recorded one.
     */
    private SubscriptionEntity storeIdentity(SubscriptionEntity subscription, IntegrationSubscription integrationSubscription) {
        var current = subscriptionCrudService.get(subscription.getId());
        var metadata = new HashMap<String, String>(Optional.ofNullable(current.getMetadata()).orElse(Map.of()));
        metadata.keySet().removeAll(FederatedSubscriptionMetadata.HOLD_KEYS);
        var answer = Optional.ofNullable(integrationSubscription.metadataWithIdentity()).orElse(Map.of());
        if (answer.containsKey(METADATA_REGISTRATION_ID)) {
            metadata.keySet().removeAll(IntegrationSubscription.IDENTITY_METADATA_KEYS);
        }
        answer.forEach((key, value) -> {
            if (!FederatedSubscriptionMetadata.MARK_KEYS.contains(key)) {
                metadata.put(key, value);
            }
        });
        return subscriptionCrudService.update(current.toBuilder().metadata(metadata).updatedAt(TimeProvider.now()).build());
    }

    private static ValidationDomainException refused(String message, SubscriptionEntity subscription) {
        return new ValidationDomainException(message, Map.of(SUBSCRIPTION, subscription.getId()));
    }

    public record Input(String apiId, String subscriptionId, AuditInfo auditInfo) {}

    public record Output(SubscriptionEntity subscription) {}
}
