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
package io.gravitee.apim.core.integration.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import fixtures.core.model.IntegrationFixture;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class IntegrationAgentStateTest {

    private static final Set<String> UPGRADED = Set.of(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);

    @Nested
    class OrganizationCheck {

        @Test
        void should_record_the_first_organization_read_by_an_identity_agent() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1");

            assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
            assertThat(state.identityReported()).isTrue();
            assertThat(state.held()).isFalse();
        }

        @Test
        void should_hold_and_record_nothing_when_the_first_read_fails() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, null);

            assertThat(state.recordedOrganizationId()).isNull();
            assertThat(state.organizationUnreadable()).isTrue();
            assertThat(state.held()).isTrue();
            assertThat(state.holdMessage()).isEqualTo(
                "Organization unreadable: give the agent's token read access to the Solace Cloud organization"
            );
        }

        @Test
        void should_hold_on_another_organization_and_keep_the_recorded_one() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(UPGRADED, "org-2");

            assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
            assertThat(state.organizationMismatch()).isTrue();
            assertThat(state.held()).isTrue();
            assertThat(state.holdMessage()).isEqualTo("Organization mismatch: reconnect the agent to org-1");
        }

        @Test
        void should_resume_at_the_first_matching_read() {
            var state = IntegrationAgentState.initial()
                .connected(UPGRADED, "org-1")
                .connected(UPGRADED, "org-2")
                .connected(UPGRADED, null)
                .connected(UPGRADED, "org-1");

            assertThat(state.held()).isFalse();
            assertThat(state.holdMessage()).isNull();
        }

        @Test
        void should_record_only_an_organization_read_by_an_identity_agent() {
            var state = IntegrationAgentState.initial().connected(Set.of(), "org-0").connected(UPGRADED, "org-1");

            assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
            assertThat(state.held()).isFalse();
        }

        @Test
        void should_not_check_an_agent_that_never_reported_identity() {
            var state = IntegrationAgentState.initial().connected(null, null);

            assertThat(state.held()).isFalse();
            assertThat(state.identityReported()).isFalse();
            assertThat(state.recordedOrganizationId()).isNull();
        }
    }

    @Nested
    class Versions {

        @Test
        void should_be_downgraded_when_an_agent_that_reported_identity_connects_without_it() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(null, null);

            assertThat(state.downgraded()).isTrue();
            assertThat(state.mtlsSupported()).isFalse();
            assertThat(state.held()).isFalse();
            assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
        }

        @Test
        void should_stay_held_when_a_held_agent_reconnects_without_identity() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(UPGRADED, "org-2").connected(null, null);

            assertThat(state.downgraded()).isTrue();
            assertThat(state.held()).isTrue();
            assertThat(state.holdMessage()).isEqualTo("Organization mismatch: reconnect the agent to org-1");
        }

        @Test
        void should_not_support_mtls_without_identity() {
            var neverUpgraded = IntegrationAgentState.initial().connected(Set.of(IntegrationAgentState.MTLS), null);
            var downgraded = IntegrationAgentState.initial()
                .connected(UPGRADED, "org-1")
                .connected(Set.of(IntegrationAgentState.MTLS), null);

            assertThat(neverUpgraded.mtlsSupported()).isFalse();
            assertThat(downgraded.mtlsSupported()).isFalse();
        }

        @Test
        void should_not_be_downgraded_when_identity_is_reported_again() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(null, null).connected(UPGRADED, "org-1");

            assertThat(state.downgraded()).isFalse();
            assertThat(state.mtlsSupported()).isTrue();
        }

        @Test
        void should_require_an_agent_upgrade_on_a_solace_integration_until_identity_is_reported() {
            var solace = solaceIntegration(null);

            assertThat(solace.agentUpgradeRequired()).isTrue();
            assertThat(solace.withAgentState(IntegrationAgentState.initial().connected(Set.of(), "org-1")).agentUpgradeRequired()).isTrue();
            assertThat(
                solace.withAgentState(IntegrationAgentState.initial().connected(UPGRADED, "org-1")).agentUpgradeRequired()
            ).isFalse();
        }

        @Test
        void should_never_require_an_agent_upgrade_on_another_provider() {
            assertThat(IntegrationFixture.anApiIntegration().agentUpgradeRequired()).isFalse();
        }

        @Test
        void should_keep_the_agent_state_when_the_integration_is_updated() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1");

            var updated = solaceIntegration(state).update("new name", "new description", Set.of("group"));

            assertThat(updated.agentState()).isEqualTo(state);
        }
    }

    private static Integration.ApiIntegration solaceIntegration(IntegrationAgentState state) {
        var base = IntegrationFixture.anApiIntegration();
        return new Integration.ApiIntegration(
            base.id(),
            base.name(),
            base.description(),
            "solace",
            base.environmentId(),
            base.createdAt(),
            base.updatedAt(),
            base.groups(),
            state
        );
    }

    @Nested
    class ProductPlanSettings {

        private static final ProductPlanSetting OAUTH2_AND_MTLS = new ProductPlanSetting(
            List.of(IntegrationApi.PlanType.OAUTH2, IntegrationApi.PlanType.MTLS),
            ProductPlanSetting.Source.ATTRIBUTE
        );

        @Test
        void should_keep_the_state_when_no_setting_is_reported() {
            var state = IntegrationAgentState.initial().withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS));

            assertThat(state.withProductPlanSettings(null)).isEqualTo(state);
        }

        @Test
        void should_store_the_reported_setting_per_product() {
            var state = IntegrationAgentState.initial().withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS));

            assertThat(state.productPlanSettings()).containsExactly(entry("product-1", OAUTH2_AND_MTLS));
        }

        @Test
        void should_keep_the_last_plan_types_when_the_setting_becomes_unreadable() {
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS))
                .withProductPlanSettings(Map.of("product-1", new ProductPlanSetting(List.of(), ProductPlanSetting.Source.UNREADABLE)));

            assertThat(state.productPlanSettings()).containsExactly(
                entry("product-1", new ProductPlanSetting(OAUTH2_AND_MTLS.planTypes(), ProductPlanSetting.Source.UNREADABLE))
            );
        }

        @Test
        void should_replace_the_plan_types_when_a_readable_setting_follows() {
            var oauth2Only = new ProductPlanSetting(List.of(IntegrationApi.PlanType.OAUTH2), ProductPlanSetting.Source.BUILT_IN);
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS))
                .withProductPlanSettings(Map.of("product-1", oauth2Only));

            assertThat(state.productPlanSettings()).containsExactly(entry("product-1", oauth2Only));
        }

        @Test
        void should_keep_the_products_a_report_does_not_name() {
            var oauth2Only = new ProductPlanSetting(List.of(IntegrationApi.PlanType.OAUTH2), ProductPlanSetting.Source.BUILT_IN);
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS))
                .withProductPlanSettings(Map.of("product-2", oauth2Only));

            assertThat(state.productPlanSettings()).containsOnly(entry("product-1", OAUTH2_AND_MTLS), entry("product-2", oauth2Only));
        }

        @Test
        void should_keep_the_settings_across_connections() {
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of("product-1", OAUTH2_AND_MTLS))
                .connected(UPGRADED, "org-1")
                .connected(Set.of(), null);

            assertThat(state.productPlanSettings()).containsExactly(entry("product-1", OAUTH2_AND_MTLS));
        }
    }
}
