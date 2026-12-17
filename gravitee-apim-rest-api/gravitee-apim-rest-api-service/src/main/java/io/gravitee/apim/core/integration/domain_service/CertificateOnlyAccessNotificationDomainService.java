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
package io.gravitee.apim.core.integration.domain_service;

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.CertificateOnlyAccessHeldApiHookContext;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

@DomainService
@RequiredArgsConstructor
@CustomLog
public class CertificateOnlyAccessNotificationDomainService {

    private final ApiQueryService apiQueryService;
    private final CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;

    /**
     * Tells the API owners of each provider product that this status report put in a held state, or in another one: a product
     * whose brokers the agent never reported before counts as entering it, and a product that leaves the report is held as not
     * resolved. The notice is best-effort: a failure is logged and never stops the report.
     */
    public void notifyNewHolds(
        Integration.ApiIntegration integration,
        IntegrationAgentState before,
        IntegrationAgentState after,
        String organizationId
    ) {
        if (after == null || after.brokers() == null) {
            return;
        }
        var reportedBefore = before != null && before.brokers() != null ? before.brokers().keySet() : Set.<String>of();
        var entered = Stream.concat(reportedBefore.stream(), after.brokers().keySet().stream())
            .distinct()
            .filter(productId -> {
                var held = heldIssues(CertificateOnlyAccess.of(productId, after.brokersOf(productId)));
                return !held.isEmpty() && !held.equals(heldStateOf(before, productId));
            })
            .collect(Collectors.toSet());
        if (entered.isEmpty()) {
            return;
        }
        try {
            apiQueryService
                .search(
                    ApiSearchCriteria.builder().integrationId(integration.id()).build(),
                    null,
                    ApiFieldFilter.builder().pictureExcluded(true).definitionExcluded(true).build()
                )
                .forEach(api ->
                    certificateOnlyAccessDomainService
                        .productIdOf(api)
                        .filter(entered::contains)
                        .ifPresent(productId -> notify(integration, organizationId, api, after.brokersOf(productId)))
                );
        } catch (RuntimeException e) {
            log.warn("Failed to read the APIs of integration {} to tell their owners about held mTLS", integration.id(), e);
        }
    }

    private void notify(
        Integration.ApiIntegration integration,
        String organizationId,
        Api api,
        List<IntegrationAgentState.Broker> brokers
    ) {
        try {
            var access = CertificateOnlyAccess.of(api.getName(), brokers);
            triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
                organizationId,
                integration.environmentId(),
                new CertificateOnlyAccessHeldApiHookContext(api.getId(), access.holdReason(), access.issueKinds())
            );
        } catch (RuntimeException e) {
            log.warn("Failed to tell the owner of API {} that mTLS is held on its product", api.getId(), e);
        }
    }

    /** The issue of each broker not confirmed, without its start or Message VPN name, so that a new name alone notifies nothing. */
    private static List<CertificateOnlyAccess.BrokerIssue> heldStateOf(IntegrationAgentState state, String productId) {
        if (state == null || state.brokers() == null || !state.brokers().containsKey(productId)) {
            return List.of();
        }
        return heldIssues(CertificateOnlyAccess.of(productId, state.brokersOf(productId)));
    }

    private static List<CertificateOnlyAccess.BrokerIssue> heldIssues(CertificateOnlyAccess access) {
        return access
            .issues()
            .stream()
            .map(issue -> new CertificateOnlyAccess.BrokerIssue(issue.broker(), issue.issue()))
            .toList();
    }
}
