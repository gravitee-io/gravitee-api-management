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
     * resolved. Only an API with a federated mTLS plan that is not closed is told, since no other plan is held. The notice is
     * best-effort: a failure is logged and never stops the report.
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
        var productsToNotify = Stream.concat(reportedProducts(before).stream(), after.brokers().keySet().stream())
            .distinct()
            .filter(productId -> isNewHold(before, after, productId))
            .collect(Collectors.toSet());
        if (productsToNotify.isEmpty()) {
            return;
        }
        try {
            apiQueryService
                .search(
                    ApiSearchCriteria.builder().integrationId(integration.id()).build(),
                    null,
                    ApiFieldFilter.builder().pictureExcluded(true).definitionExcluded(true).build()
                )
                .forEach(api -> notifyIfHeld(integration, organizationId, api, after, productsToNotify));
        } catch (RuntimeException e) {
            log.warn("Failed to read the APIs of integration {} to tell their owners about held mTLS", integration.id(), e);
        }
    }

    private void notifyIfHeld(
        Integration.ApiIntegration integration,
        String organizationId,
        Api api,
        IntegrationAgentState after,
        Set<String> productsToNotify
    ) {
        try {
            certificateOnlyAccessDomainService
                .openFederatedMtlsProductsOf(api)
                .stream()
                .filter(productsToNotify::contains)
                .forEach(productId -> {
                    var access = CertificateOnlyAccess.of(api.getName(), after.brokersOf(productId));
                    triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
                        organizationId,
                        integration.environmentId(),
                        new CertificateOnlyAccessHeldApiHookContext(api.getId(), access.holdReason(), access.issueKinds())
                    );
                });
        } catch (RuntimeException e) {
            log.warn("Failed to tell the owner of API {} that mTLS is held on its product", api.getId(), e);
        }
    }

    /**
     * Whether the product is held after this report, in another state than before. The issues are compared without their start
     * or Message VPN name, so that a new name alone notifies nothing. A product that left the report has no broker left to
     * name, so only its issue kinds are compared: one already held as not resolved is not notified again.
     */
    private static boolean isNewHold(IntegrationAgentState before, IntegrationAgentState after, String productId) {
        var held = heldIssues(CertificateOnlyAccess.of(productId, after.brokersOf(productId)));
        if (held.isEmpty()) {
            return false;
        }
        var heldBefore = reportedProducts(before).contains(productId)
            ? heldIssues(CertificateOnlyAccess.of(productId, before.brokersOf(productId)))
            : List.<CertificateOnlyAccess.BrokerIssue>of();
        if (after.brokersOf(productId).isEmpty()) {
            return !issueKinds(held).equals(issueKinds(heldBefore));
        }
        return !held.equals(heldBefore);
    }

    private static Set<String> reportedProducts(IntegrationAgentState state) {
        return state != null && state.brokers() != null ? state.brokers().keySet() : Set.of();
    }

    private static List<CertificateOnlyAccess.BrokerIssue> heldIssues(CertificateOnlyAccess access) {
        return access
            .issues()
            .stream()
            .map(issue -> new CertificateOnlyAccess.BrokerIssue(issue.broker(), issue.issue()))
            .toList();
    }

    private static Set<CertificateOnlyAccess.Issue> issueKinds(List<CertificateOnlyAccess.BrokerIssue> issues) {
        return issues.stream().map(CertificateOnlyAccess.BrokerIssue::issue).collect(Collectors.toSet());
    }
}
