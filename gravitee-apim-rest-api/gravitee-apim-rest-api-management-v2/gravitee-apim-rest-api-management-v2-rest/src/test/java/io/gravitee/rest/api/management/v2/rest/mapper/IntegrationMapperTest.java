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
package io.gravitee.rest.api.management.v2.rest.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import fixtures.core.model.IntegrationFixture;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationApi.PlanType;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationHealth.Stuck;
import io.gravitee.apim.core.integration.model.IntegrationView;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.integration.model.ProductPlanSetting.Source;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationHealthUnavailableFact;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationUnavailableFact;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurityType;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IntegrationMapperTest {

    @Test
    void should_give_the_plan_types_of_the_products_without_their_own_setting() {
        var settings = Map.of(
            "own",
            new ProductPlanSetting(List.of(PlanType.API_KEY), Source.ATTRIBUTE),
            "default",
            new ProductPlanSetting(List.of(PlanType.OAUTH2, PlanType.MTLS), Source.INTEGRATION_DEFAULT),
            "same-default",
            new ProductPlanSetting(List.of(PlanType.MTLS, PlanType.OAUTH2), Source.INTEGRATION_DEFAULT)
        );

        assertThat(defaultPlanTypesOf(settings)).containsExactly(PlanSecurityType.OAUTH2, PlanSecurityType.MTLS);
    }

    @Test
    void should_give_the_built_in_plan_types_when_the_agent_has_no_default_of_its_own() {
        assertThat(
            defaultPlanTypesOf(Map.of("built-in", new ProductPlanSetting(List.of(PlanType.MTLS, PlanType.OAUTH2), Source.BUILT_IN)))
        ).containsExactly(PlanSecurityType.OAUTH2, PlanSecurityType.MTLS);
    }

    @Test
    void should_give_no_default_plan_types_when_no_product_uses_them() {
        assertThat(defaultPlanTypesOf(null)).isNull();
        assertThat(
            defaultPlanTypesOf(
                Map.of(
                    "own",
                    new ProductPlanSetting(List.of(PlanType.MTLS), Source.ATTRIBUTE),
                    "unreadable",
                    new ProductPlanSetting(List.of(PlanType.MTLS), Source.UNREADABLE),
                    "unknown",
                    new ProductPlanSetting(null, Source.UNKNOWN),
                    "no-plan-types",
                    new ProductPlanSetting(null, Source.INTEGRATION_DEFAULT)
                )
            )
        ).isNull();
    }

    @Test
    void should_name_the_facts_of_an_integration_that_could_not_be_read() {
        var view = new IntegrationView(IntegrationFixture.anApiIntegration(), IntegrationView.AgentStatus.CONNECTED, null, null);
        assertThat(IntegrationMapper.INSTANCE.map(view).getUnavailableFacts()).isNullOrEmpty();

        view.setUnavailableFacts(List.of(IntegrationView.UnavailableFact.values()));

        assertThat(IntegrationMapper.INSTANCE.map(view).getUnavailableFacts()).containsExactly(IntegrationUnavailableFact.values());
    }

    @Test
    void should_leave_out_the_health_facts_that_could_not_be_read() {
        var since = Instant.parse("2026-12-21T12:00:00Z");
        var health = new IntegrationHealth(
            0,
            Stuck.NONE,
            Stuck.NONE,
            Stuck.NONE,
            Stuck.NONE,
            Stuck.NONE,
            Stuck.NONE,
            new Stuck(3, since),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            new Stuck(2, since),
            List.of(IntegrationHealth.UnavailableFact.values())
        );

        var mapped = IntegrationMapper.INSTANCE.map(health);

        assertThat(mapped.getUnavailableFacts()).containsExactly(IntegrationHealthUnavailableFact.values());
        assertThat(mapped.getPlansNotFound()).isNull();
        assertThat(mapped.getAccessesLeftToRemove()).isNull();
        assertThat(mapped.getAccessesToRemoveByHand()).isNull();
        assertThat(mapped.getReservedCns()).isNull();
        assertThat(mapped.getReservedElsewhere()).isNull();
        assertThat(mapped.getExpiredStillLive().getCount()).isEqualTo(3);
        assertThat(mapped.getUnreadAccessRequests().getCount()).isEqualTo(2);
        assertThat(mapped.getUnreadAccessRequests().getOldestSince()).isEqualTo(since.atOffset(ZoneOffset.UTC));
    }

    private static List<PlanSecurityType> defaultPlanTypesOf(Map<String, ProductPlanSetting> settings) {
        var state = new IntegrationAgentState(Set.of("mtls"), false, null, null, settings);
        return IntegrationMapper.INSTANCE.mapAgentState(IntegrationFixture.anApiIntegration().withAgentState(state)).getDefaultPlanTypes();
    }
}
