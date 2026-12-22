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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.common.utils.TimeProvider;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * What a list or a detail of federated subscriptions shows of their provider access: the status last read, and for an mTLS one
 * the application's certificates with its CN.
 */
@UseCase
@CustomLog
@RequiredArgsConstructor
public class GetFederatedSubscriptionAccessUseCase {

    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;
    private final FederatedAccessProperties federatedAccessProperties;

    public Output execute(Input input) {
        var statuses = statusCrudService
            .findBySubscriptionIds(input.subscriptions().stream().map(Subscription::id).toList())
            .stream()
            .collect(Collectors.toMap(FederatedSubscriptionStatus::subscriptionId, Function.identity(), (first, second) -> first));
        // One read per application and CN: a page often holds several subscriptions of the same application.
        var byApplication = new HashMap<Subscription, Optional<List<FederatedMtlsCertificate>>>();
        var certificates = new HashMap<String, List<FederatedMtlsCertificate>>();
        input
            .subscriptions()
            .stream()
            .filter(subscription -> subscription.commonName() != null && subscription.applicationId() != null)
            .forEach(subscription ->
                byApplication
                    .computeIfAbsent(new Subscription(null, subscription.applicationId(), subscription.commonName()), this::certificatesOf)
                    .ifPresent(read -> certificates.put(subscription.id(), read))
            );
        return new Output(statuses, certificates, TimeProvider.instantNow(), federatedAccessProperties.approvalWaitBound());
    }

    /** The certificates of one application that cannot be read are left out: the statuses and the other applications are still shown. */
    private Optional<List<FederatedMtlsCertificate>> certificatesOf(Subscription key) {
        try {
            return Optional.of(federatedMtlsCertificateRulesDomainService.certificatesOf(key.applicationId(), key.commonName()));
        } catch (RuntimeException e) {
            log.warn("Federated subscription access: the certificates of application {} were not read", key.applicationId(), e);
            return Optional.empty();
        }
    }

    /** A subscription to show, with its application and the CN of a federated mTLS one. */
    public record Subscription(String id, String applicationId, String commonName) {}

    public record Input(List<Subscription> subscriptions) {}

    public record Output(
        Map<String, FederatedSubscriptionStatus> statuses,
        Map<String, List<FederatedMtlsCertificate>> certificates,
        Instant readAt,
        Duration approvalWaitBound
    ) {}
}
