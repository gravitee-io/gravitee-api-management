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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.entry;

import fixtures.core.model.IntegrationFixture;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class IntegrationAgentStateTest {

    private static final Set<String> UPGRADED = Set.of(IntegrationAgentState.MTLS, IntegrationAgentState.IDENTITY);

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
    void should_treat_a_blank_organization_as_a_failed_read() {
        var state = IntegrationAgentState.initial().connected(UPGRADED, " ").connected(UPGRADED, "org-1");

        assertThat(state.recordedOrganizationId()).isEqualTo("org-1");
        assertThat(state.held()).isFalse();
        assertThat(IntegrationAgentState.initial().connected(UPGRADED, "").organizationUnreadable()).isTrue();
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
        var downgraded = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(Set.of(IntegrationAgentState.MTLS), null);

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
        assertThat(solace.withAgentState(IntegrationAgentState.initial().connected(UPGRADED, "org-1")).agentUpgradeRequired()).isFalse();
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

        // Provider product ids, as the agent sends them in the API metadata at ingest: never the APIM API id
        private static final String PRODUCT_P = "evtapiprod-7qx2l";
        private static final String PRODUCT_Q = "evtapiprod-9mwk4";

        private static final ProductPlanSetting OAUTH2_AND_MTLS = new ProductPlanSetting(
            List.of(IntegrationApi.PlanType.OAUTH2, IntegrationApi.PlanType.MTLS),
            ProductPlanSetting.Source.ATTRIBUTE
        );
        private static final ProductPlanSetting OAUTH2_ONLY = new ProductPlanSetting(
            List.of(IntegrationApi.PlanType.OAUTH2),
            ProductPlanSetting.Source.BUILT_IN
        );
        private static final ProductPlanSetting UNREADABLE = new ProductPlanSetting(List.of(), ProductPlanSetting.Source.UNREADABLE);

        @Test
        void should_change_nothing_when_a_report_carries_no_settings() {
            var state = IntegrationAgentState.initial().withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_AND_MTLS, PRODUCT_Q, OAUTH2_ONLY));

            assertThat(state.withProductPlanSettings(null)).isEqualTo(state);
        }

        @Test
        void should_store_the_reported_setting_per_product() {
            var state = IntegrationAgentState.initial().withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_AND_MTLS));

            assertThat(state.productPlanSettings()).containsExactly(entry(PRODUCT_P, OAUTH2_AND_MTLS));
        }

        @Test
        void should_keep_the_last_plan_types_of_an_unreadable_product_and_drop_the_products_a_report_does_not_name() {
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_AND_MTLS, PRODUCT_Q, OAUTH2_ONLY))
                .withProductPlanSettings(Map.of(PRODUCT_P, UNREADABLE));

            assertThat(state.productPlanSettings()).containsOnly(
                entry(PRODUCT_P, new ProductPlanSetting(OAUTH2_AND_MTLS.planTypes(), ProductPlanSetting.Source.UNREADABLE))
            );
        }

        @Test
        void should_store_an_unreadable_setting_as_reported_for_a_product_without_a_stored_one() {
            var state = IntegrationAgentState.initial().withProductPlanSettings(Map.of(PRODUCT_P, UNREADABLE));

            assertThat(state.productPlanSettings()).containsExactly(entry(PRODUCT_P, UNREADABLE));
        }

        @Test
        void should_replace_the_plan_types_when_a_readable_setting_follows() {
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_AND_MTLS))
                .withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_ONLY));

            assertThat(state.productPlanSettings()).containsExactly(entry(PRODUCT_P, OAUTH2_ONLY));
        }

        @Test
        void should_skip_an_entry_without_product_id_or_setting() {
            var reported = new HashMap<String, ProductPlanSetting>();
            reported.put(null, OAUTH2_ONLY);
            reported.put(PRODUCT_P, null);
            reported.put(PRODUCT_Q, OAUTH2_AND_MTLS);

            var state = new AtomicReference<IntegrationAgentState>();

            assertThatCode(() -> state.set(IntegrationAgentState.initial().withProductPlanSettings(reported))).doesNotThrowAnyException();
            assertThat(state.get().productPlanSettings()).containsOnly(entry(PRODUCT_Q, OAUTH2_AND_MTLS));
        }

        @Test
        void should_keep_the_settings_across_connections() {
            var state = IntegrationAgentState.initial()
                .withProductPlanSettings(Map.of(PRODUCT_P, OAUTH2_AND_MTLS))
                .connected(UPGRADED, "org-1")
                .connected(Set.of(), null);

            assertThat(state.productPlanSettings()).containsExactly(entry(PRODUCT_P, OAUTH2_AND_MTLS));
        }
    }

    @Nested
    class StatusReport {

        private static final IntegrationAgentState.Broker BROKER = new IntegrationAgentState.Broker(
            "ms-1",
            "cs-1",
            "EXISTS",
            "ENABLED",
            "REACHABLE"
        );

        @Test
        void should_resume_a_hold_on_a_matching_organization_read() {
            var held = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(UPGRADED, null);

            var state = held.organizationRead("org-1");

            assertThat(held.held()).isTrue();
            assertThat(state.held()).isFalse();
            assertThat(state.capabilities()).isEqualTo(UPGRADED);
        }

        @Test
        void should_record_the_first_organization_read_and_hold_on_another_one() {
            var first = new IntegrationAgentState(UPGRADED, true, null, null, null).organizationRead("org-1");
            var other = first.organizationRead("org-2");

            assertThat(first.recordedOrganizationId()).isEqualTo("org-1");
            assertThat(other.recordedOrganizationId()).isEqualTo("org-1");
            assertThat(other.organizationMismatch()).isTrue();
        }

        @Test
        void should_keep_the_brokers_when_the_report_carries_none_and_clear_them_on_an_empty_list() {
            var state = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(BROKER)));

            var kept = new AtomicReference<IntegrationAgentState>();
            assertThatCode(() -> kept.set(state.withBrokers(null))).doesNotThrowAnyException();
            assertThat(kept.get().brokers()).containsExactly(entry("product-1", List.of(BROKER)));
            assertThat(state.withBrokers(Map.of()).brokers()).isEmpty();
        }

        @Test
        void should_keep_the_last_broker_of_a_product_reported_without_messaging_service() {
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null);
            var state = IntegrationAgentState.initial()
                .withBrokers(Map.of("product-1", List.of(BROKER)))
                .withBrokers(Map.of("product-1", List.of(noService), "product-2", List.of(noService)));

            assertThat(state.brokers()).containsOnly(entry("product-1", List.of(BROKER)), entry("product-2", List.of(noService)));
        }

        @Test
        void should_keep_one_broker_per_messaging_service_of_a_product_sorted_by_service() {
            var disabled = new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "DISABLED", null);
            var noCloudService = new IntegrationAgentState.Broker("ms-0", null, null, null, null);
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null);
            var reread = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", null);

            var state = IntegrationAgentState.initial().withBrokers(
                Map.of("product-1", Arrays.asList(disabled, BROKER, null, noService, noCloudService, reread))
            );

            assertThat(state.brokers()).containsOnly(entry("product-1", List.of(noCloudService, reread, disabled)));
        }

        @Test
        void should_skip_a_broker_without_product() {
            var reported = new HashMap<String, List<IntegrationAgentState.Broker>>();
            reported.put(null, List.of(BROKER));
            reported.put("product-1", null);

            assertThat(IntegrationAgentState.initial().withBrokers(reported).brokers()).isEmpty();
        }

        @Test
        void should_clear_the_status_sync_failure_on_a_new_connection_of_any_agent() {
            var failed = IntegrationAgentState.initial()
                .connected(UPGRADED, "org-1")
                .withStatusSyncFailure(IntegrationAgentState.WATCH_NOT_DELIVERED_MESSAGE);

            assertThat(failed.statusSyncFailure()).isEqualTo(IntegrationAgentState.WATCH_NOT_DELIVERED_MESSAGE);
            assertThat(failed.connected(UPGRADED, "org-1").statusSyncFailure()).isNull();
            assertThat(failed.connected(Set.of(), null).statusSyncFailure()).isNull();
        }

        @Test
        void should_keep_brokers_and_failure_on_an_organization_read() {
            var state = IntegrationAgentState.initial()
                .connected(UPGRADED, "org-1")
                .withBrokers(Map.of("product-1", List.of(BROKER)))
                .withStatusSyncFailure("failure")
                .organizationRead("org-1");

            assertThat(state.brokers()).containsOnlyKeys("product-1");
            assertThat(state.statusSyncFailure()).isEqualTo("failure");
        }
    }
}
