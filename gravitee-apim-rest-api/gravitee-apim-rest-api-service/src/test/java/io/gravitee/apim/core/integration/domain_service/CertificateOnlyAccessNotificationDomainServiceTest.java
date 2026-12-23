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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import fixtures.core.model.IntegrationFixture;
import fixtures.core.model.PlanFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiFieldFilter;
import io.gravitee.apim.core.api.model.ApiSearchCriteria;
import io.gravitee.apim.core.api.model.Sortable;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.ApiHookContext;
import io.gravitee.apim.core.notification.model.hook.CertificateOnlyAccessHeldApiHookContext;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.context.OriginContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CertificateOnlyAccessNotificationDomainServiceTest {

    private static final String INTEGRATION_ID = "integration-1";
    private static final String ORGANIZATION_ID = "organization-1";
    private static final IntegrationAgentState.Broker ENABLED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "EXISTS",
        "ENABLED",
        "REACHABLE",
        null,
        null
    );
    private static final IntegrationAgentState.Broker READ_FAILED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "READ_FAILED",
        null,
        null,
        null,
        null
    );
    private static final IntegrationAgentState.Broker DISABLED = new IntegrationAgentState.Broker(
        "ms-1",
        "cloud-1",
        "EXISTS",
        "DISABLED",
        "REACHABLE",
        null,
        null
    );

    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final TriggerNotificationDomainServiceInMemory notifications = new TriggerNotificationDomainServiceInMemory();
    private final Integration.ApiIntegration integration = IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID);

    private final CertificateOnlyAccessNotificationDomainService service = service(
        new ApiQueryServiceInMemory(apiCrudService),
        notifications
    );

    @BeforeEach
    void setUp() {
        apiCrudService.initWith(
            List.of(
                api("api-1", "Orders", INTEGRATION_ID),
                api("api-2", "Payments", INTEGRATION_ID),
                api("api-3", "Elsewhere", "integration-2")
            )
        );
        planCrudService.initWith(
            List.of(
                federatedPlan("plan-1", "api-1", "product-1", "mtls", PlanStatus.PUBLISHED),
                federatedPlan("plan-2", "api-2", "product-2", "mtls", PlanStatus.PUBLISHED),
                federatedPlan("plan-3", "api-3", "product-1", "mtls", PlanStatus.PUBLISHED)
            )
        );
    }

    @AfterEach
    void tearDown() {
        apiCrudService.reset();
        planCrudService.reset();
        notifications.reset();
    }

    @Test
    void should_notify_the_owners_of_the_apis_of_a_product_entering_a_held_state() {
        service.notifyNewHolds(
            integration,
            state(Map.of("product-1", List.of(DISABLED))),
            state(Map.of("product-1", List.of(ENABLED), "product-2", List.of(DISABLED))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new CertificateOnlyAccessHeldApiHookContext(
                "api-1",
                "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-1",
                "BASIC_AUTH_ENABLED"
            )
        );
    }

    @Test
    void should_notify_a_product_the_agent_reports_held_for_the_first_time() {
        service.notifyNewHolds(integration, IntegrationAgentState.initial(), state(Map.of("product-2", List.of(ENABLED))), ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    @Test
    void should_notify_again_only_when_the_held_state_changes() {
        var enabled = state(Map.of("product-1", List.of(ENABLED)));

        service.notifyNewHolds(integration, enabled, state(Map.of("product-1", List.of(ENABLED))), ORGANIZATION_ID);
        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();

        service.notifyNewHolds(integration, enabled, state(Map.of("product-1", List.of(READ_FAILED))), ORGANIZATION_ID);
        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-1");
    }

    @Test
    void should_not_notify_a_product_whose_only_unresolved_broker_is_declared_self_hosted() {
        var unresolved = new IntegrationAgentState.Broker("ms-onprem", null, null, null, null, null, null);
        var held = state(Map.of("product-1", List.of(unresolved)));
        var declared = held.withSelfHostedDeclaration(
            new IntegrationAgentState.SelfHostedDeclaration("ms-onprem", "admin", Instant.parse("2026-12-22T10:00:00Z"), "accepted", null)
        );

        service.notifyNewHolds(integration, IntegrationAgentState.initial(), declared, ORGANIZATION_ID);
        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();

        service.notifyNewHolds(integration, declared, held, ORGANIZATION_ID);
        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-1");
    }

    @Test
    void should_leave_a_declared_self_hosted_broker_out_of_the_notice_of_a_held_product() {
        var named = new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-orders");
        var unresolved = new IntegrationAgentState.Broker("ms-onprem", null, null, null, null, null, null);
        var declared = state(Map.of("product-1", List.of(named, unresolved))).withSelfHostedDeclaration(
            new IntegrationAgentState.SelfHostedDeclaration("ms-onprem", "admin", Instant.parse("2026-12-22T10:00:00Z"), "accepted", null)
        );

        service.notifyNewHolds(integration, IntegrationAgentState.initial(), declared, ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new CertificateOnlyAccessHeldApiHookContext(
                "api-1",
                "certificate-only access is not confirmed: " +
                    "Certificate-only not enforced: basic authentication enabled on Message VPN vpn-orders",
                "BASIC_AUTH_ENABLED"
            )
        );
    }

    @Test
    void should_name_the_broker_by_its_message_vpn_in_the_notice() {
        var named = new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-orders");

        service.notifyNewHolds(integration, IntegrationAgentState.initial(), state(Map.of("product-1", List.of(named))), ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new CertificateOnlyAccessHeldApiHookContext(
                "api-1",
                "certificate-only access is not confirmed: " +
                    "Certificate-only not enforced: basic authentication enabled on Message VPN vpn-orders",
                "BASIC_AUTH_ENABLED"
            )
        );
    }

    @Test
    void should_notify_nothing_when_only_the_message_vpn_name_of_a_held_broker_arrives() {
        var named = new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-orders");

        service.notifyNewHolds(
            integration,
            state(Map.of("product-1", List.of(ENABLED))),
            state(Map.of("product-1", List.of(named))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
    }

    @Test
    void should_notify_nothing_when_the_report_carries_no_broker_or_confirms_them() {
        var enabled = state(Map.of("product-1", List.of(ENABLED)));

        service.notifyNewHolds(integration, enabled, IntegrationAgentState.initial(), ORGANIZATION_ID);
        service.notifyNewHolds(integration, enabled, state(Map.of("product-1", List.of(DISABLED))), ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
    }

    @Test
    void should_notify_a_confirmed_product_that_leaves_the_report() {
        var before = state(Map.of("product-1", List.of(DISABLED), "product-2", List.of(DISABLED)));

        service.notifyNewHolds(integration, before, before.withBrokers(Map.of("product-1", List.of(DISABLED))), ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).containsExactly(
            new CertificateOnlyAccessHeldApiHookContext(
                "api-2",
                "certificate-only access is not confirmed: Broker of Payments could not be resolved",
                "NOT_RESOLVED"
            )
        );
    }

    @Test
    void should_notify_nothing_when_a_product_still_unresolved_leaves_the_report() {
        var unresolved = new IntegrationAgentState.Broker("ms-1", "cloud-1", "DOES_NOT_EXIST", null, null, null, null);

        var before = state(Map.of("product-1", List.of(DISABLED), "product-2", List.of(unresolved)));

        service.notifyNewHolds(integration, before, before.withBrokers(Map.of("product-1", List.of(DISABLED))), ORGANIZATION_ID);

        assertThat(notifications.getPrimaryOwnerNotifications()).isEmpty();
    }

    @Test
    void should_notify_only_the_apis_with_a_federated_mtls_plan_that_is_not_closed() {
        planCrudService.reset();
        planCrudService.initWith(
            List.of(
                federatedPlan("oauth2-plan", "api-1", "product-1", "oauth2", PlanStatus.PUBLISHED),
                federatedPlan("closed-mtls-plan", "api-1", "product-1", "mtls", PlanStatus.CLOSED),
                federatedPlan("plan-2", "api-2", "product-2", "mtls", PlanStatus.PUBLISHED)
            )
        );

        service.notifyNewHolds(
            integration,
            IntegrationAgentState.initial(),
            state(Map.of("product-1", List.of(ENABLED), "product-2", List.of(ENABLED))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    @Test
    void should_notify_in_the_organization_and_environment_of_the_integration() {
        var recipients = new ArrayList<String>();
        var recording = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context) {
                recipients.add(organizationId + "/" + environmentId + "/" + context.getReferenceId());
            }
        };

        service(new ApiQueryServiceInMemory(apiCrudService), recording).notifyNewHolds(
            integration,
            IntegrationAgentState.initial(),
            state(Map.of("product-1", List.of(ENABLED))),
            ORGANIZATION_ID
        );

        assertThat(recipients).containsExactly(ORGANIZATION_ID + "/" + integration.environmentId() + "/api-1");
    }

    @Test
    void should_notify_a_product_first_reported_with_a_broker_without_solace_cloud_id() {
        var withoutCloudId = new IntegrationAgentState.Broker("ms-2", null, null, null, null, null, null);

        service.notifyNewHolds(
            integration,
            state(Map.of("product-1", List.of(DISABLED))),
            state(Map.of("product-1", List.of(DISABLED), "product-2", List.of(withoutCloudId))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    @Test
    void should_notify_a_product_first_reported_with_a_broker_without_any_id() {
        var withoutId = new IntegrationAgentState.Broker(null, null, null, null, null, null, null);

        service.notifyNewHolds(
            integration,
            IntegrationAgentState.initial(),
            state(Map.of("product-2", List.of(withoutId))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    @Test
    void should_apply_the_report_when_the_apis_cannot_be_read() {
        var failingSearch = new ApiQueryServiceInMemory(apiCrudService) {
            @Override
            public Stream<Api> search(ApiSearchCriteria apiCriteria, Sortable sortable, ApiFieldFilter apiFieldFilter) {
                throw new IllegalStateException("storage error");
            }
        };
        var withFailingSearch = service(failingSearch, notifications);

        assertThatCode(() ->
            withFailingSearch.notifyNewHolds(
                integration,
                IntegrationAgentState.initial(),
                state(Map.of("product-1", List.of(ENABLED))),
                ORGANIZATION_ID
            )
        ).doesNotThrowAnyException();
    }

    @Test
    void should_notify_the_other_apis_when_one_notice_fails() {
        var failingForOrders = new TriggerNotificationDomainServiceInMemory() {
            @Override
            public void triggerApiNotificationToPrimaryOwner(String organizationId, String environmentId, ApiHookContext context) {
                if ("api-1".equals(context.getReferenceId())) {
                    throw new IllegalStateException("no primary owner");
                }
                super.triggerApiNotificationToPrimaryOwner(organizationId, environmentId, context);
            }
        };
        var withFailingNotice = service(new ApiQueryServiceInMemory(apiCrudService), failingForOrders);

        withFailingNotice.notifyNewHolds(
            integration,
            IntegrationAgentState.initial(),
            state(Map.of("product-1", List.of(ENABLED), "product-2", List.of(ENABLED))),
            ORGANIZATION_ID
        );

        assertThat(failingForOrders.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    @Test
    void should_notify_the_other_apis_when_the_product_of_one_cannot_be_read() {
        var failingForOrders = new PlanCrudServiceInMemory() {
            @Override
            public Collection<Plan> findByApiId(String apiId) {
                if ("api-1".equals(apiId)) {
                    throw new IllegalStateException("storage error");
                }
                return planCrudService.findByApiId(apiId);
            }
        };
        var withFailingPlans = new CertificateOnlyAccessNotificationDomainService(
            new ApiQueryServiceInMemory(apiCrudService),
            new CertificateOnlyAccessDomainService(failingForOrders, apiCrudService, new IntegrationCrudServiceInMemory()),
            notifications
        );

        withFailingPlans.notifyNewHolds(
            integration,
            IntegrationAgentState.initial(),
            state(Map.of("product-1", List.of(ENABLED), "product-2", List.of(ENABLED))),
            ORGANIZATION_ID
        );

        assertThat(notifications.getPrimaryOwnerNotifications()).extracting(ApiHookContext::getReferenceId).containsExactly("api-2");
    }

    private CertificateOnlyAccessNotificationDomainService service(
        ApiQueryService apiQueryService,
        TriggerNotificationDomainService triggerNotificationDomainService
    ) {
        return new CertificateOnlyAccessNotificationDomainService(
            apiQueryService,
            new CertificateOnlyAccessDomainService(planCrudService, apiCrudService, new IntegrationCrudServiceInMemory()),
            triggerNotificationDomainService
        );
    }

    private static IntegrationAgentState state(Map<String, List<IntegrationAgentState.Broker>> brokers) {
        return IntegrationAgentState.initial().withBrokers(brokers);
    }

    private static Api api(String id, String name, String integrationId) {
        return Api.builder().id(id).name(name).originContext(new OriginContext.Integration(integrationId)).build();
    }

    private static Plan federatedPlan(String id, String apiId, String productId, String securityType, PlanStatus status) {
        var definition = fixtures.definition.PlanFixtures.aFederatedPlan()
            .toBuilder()
            .id(id)
            .stableId(productId)
            .status(status)
            .security(PlanSecurity.builder().type(securityType).build())
            .build();
        return PlanFixtures.aFederatedPlan().toBuilder().id(id).apiId(apiId).referenceId(apiId).federatedPlanDefinition(definition).build();
    }
}
