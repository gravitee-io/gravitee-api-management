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
package io.gravitee.apim.core.subscription.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.FederatedAccessRequest;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.core.subscription.query_service.SolaceNotFoundQueryService;
import io.gravitee.apim.core.subscription.service_provider.FederatedSubscribeLeftoverWatch;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;

/**
 * Closes a federated subscription in Gravitee only, when the provider cannot confirm a close: the agent is offline,
 * downgraded or held, or the provider no longer has the access. Nothing changes until the caller acknowledges that the
 * access may remain in the provider.
 */
@UseCase
@RequiredArgsConstructor
public class CloseInGraviteeOnlyUseCase {

    static final String WARNING = CloseSubscriptionDomainService.CLOSED_IN_GRAVITEE_ONLY_WARNING;
    static final String NOT_FOUND_WARNING = "Solace reports this access as not found";
    static final String CONFIRMED_CLOSE_POSSIBLE =
        "Closing in Gravitee only is refused: the provider can confirm the close, close the subscription instead";

    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;
    private final SolaceNotFoundQueryService solaceNotFoundQueryService;
    private final CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final FederatedSubscribeLeftoverWatch federatedSubscribeLeftoverWatch;

    public Output execute(Input input) {
        var subscription = subscriptionCrudService.get(input.subscriptionId());
        if (
            subscription.getReferenceType() != SubscriptionReferenceType.API ||
            !input.apiId().equals(subscription.getReferenceId()) ||
            !Objects.equals(apiCrudService.get(input.apiId()).getEnvironmentId(), input.auditInfo().environmentId())
        ) {
            throw new SubscriptionNotFoundException(input.subscriptionId());
        }
        if (
            subscription.getStatus() != SubscriptionEntity.Status.ACCEPTED && subscription.getStatus() != SubscriptionEntity.Status.PAUSED
        ) {
            throw refused(subscription, "Closing in Gravitee only is refused: the subscription is not accepted or paused");
        }
        var integrationId = FederatedSubscriptionsClosureDomainService.integrationIdOf(apiCrudService.get(input.apiId())).orElseThrow(() ->
            refused(subscription, "Closing in Gravitee only is refused: the API is not federated")
        );
        boolean unconfirmable = federatedSubscriptionsClosureDomainService.closeBlocker(subscription, integrationId).isPresent();
        boolean notFound = !unconfirmable && solaceNotFoundQueryService.isNotFound(subscription);
        if (!unconfirmable && !notFound) {
            throw refused(subscription, CONFIRMED_CLOSE_POSSIBLE);
        }
        var accessRequests = List.of(FederatedAccessRequest.of(subscription));
        var warning = notFound ? NOT_FOUND_WARNING : WARNING;
        if (!input.acknowledged()) {
            return new Output(false, warning, accessRequests, subscription);
        }
        var closed = closeSubscriptionDomainService.closeInGraviteeOnly(subscription, accessRequests, input.auditInfo());
        federatedSubscribeLeftoverWatch.watchClosedInGraviteeOnly(closed);
        return new Output(true, warning, accessRequests, closed);
    }

    private static ValidationDomainException refused(SubscriptionEntity subscription, String message) {
        return new ValidationDomainException(message, Map.of("subscriptionId", subscription.getId()));
    }

    public record Input(String apiId, String subscriptionId, boolean acknowledged, AuditInfo auditInfo) {}

    public record Output(boolean closed, String warning, List<FederatedAccessRequest> accessRequests, SubscriptionEntity subscription) {}
}
