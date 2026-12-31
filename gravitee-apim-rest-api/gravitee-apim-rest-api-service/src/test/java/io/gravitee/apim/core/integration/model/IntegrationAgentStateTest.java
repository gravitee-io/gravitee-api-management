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
import static org.assertj.core.api.Assertions.tuple;

import fixtures.core.model.IntegrationFixture;
import io.gravitee.common.utils.TimeProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
            "DISABLED",
            "REACHABLE",
            null,
            null
        );
        private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

        @BeforeEach
        void fixClock() {
            TimeProvider.overrideClock(Clock.fixed(T0, ZoneOffset.UTC));
        }

        @AfterEach
        void resetClock() {
            TimeProvider.overrideClock(Clock.systemDefaultZone());
        }

        @Test
        void should_resume_a_hold_on_a_matching_organization_read() {
            var held = IntegrationAgentState.initial().connected(UPGRADED, "org-1").connected(UPGRADED, null);

            var state = held.organizationRead("org-1");

            assertThat(held.held()).isTrue();
            assertThat(state.held()).isFalse();
            assertThat(state.capabilities()).isEqualTo(UPGRADED);
        }

        @Test
        void should_report_a_refused_token_until_an_organization_read_is_accepted() {
            var connected = IntegrationAgentState.initial().connected(UPGRADED, "org-1");

            var refused = connected.tokenRefusedOnOrganizationRead();

            assertThat(connected.tokenRefused()).isFalse();
            assertThat(refused.tokenRefused()).isTrue();
            assertThat(refused.organizationUnreadable()).isTrue();
            assertThat(refused.organizationRead(null).tokenRefused()).isTrue();
            assertThat(refused.connected(UPGRADED, null).tokenRefused()).isTrue();
            assertThat(refused.connected(Set.of(), null).tokenRefused()).isTrue();
            assertThat(refused.organizationRead("org-1").tokenRefused()).isFalse();
            assertThat(refused.organizationRead("org-2").tokenRefused()).isFalse();
            assertThat(refused.connected(UPGRADED, "org-1").tokenRefused()).isFalse();
        }

        @Test
        void should_not_report_a_refused_token_on_another_failed_read() {
            var state = IntegrationAgentState.initial().connected(UPGRADED, "org-1").organizationRead(null);

            assertThat(state.organizationUnreadable()).isTrue();
            assertThat(state.tokenRefused()).isFalse();
        }

        @Test
        void should_keep_a_refused_token_through_every_other_change_of_the_state() {
            var refused = IntegrationAgentState.initial().connected(UPGRADED, "org-1").tokenRefusedOnOrganizationRead();

            assertThat(refused.withBrokers(Map.of("product-1", List.of(BROKER))).tokenRefused()).isTrue();
            assertThat(refused.withProductPlanSettings(Map.of()).tokenRefused()).isTrue();
            assertThat(refused.withStatusSyncFailure("failure").tokenRefused()).isTrue();
            assertThat(refused.streaksFrom(refused, Instant.EPOCH).tokenRefused()).isTrue();
            assertThat(refused.withoutSelfHostedDeclaration("ms-1").tokenRefused()).isTrue();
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
        void should_keep_the_brokers_when_the_report_carries_none_and_keep_absent_products_without_broker() {
            var state = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(BROKER)));

            var kept = new AtomicReference<IntegrationAgentState>();
            assertThatCode(() -> kept.set(state.withBrokers(null))).doesNotThrowAnyException();
            assertThat(kept.get().brokers()).containsExactly(entry("product-1", List.of(BROKER)));
            assertThat(state.withBrokers(Map.of()).brokers()).containsExactly(entry("product-1", List.of()));
        }

        @Test
        void should_hold_a_confirmed_product_the_next_report_does_not_name() {
            var state = IntegrationAgentState.initial()
                .withBrokers(Map.of("product-1", List.of(BROKER)))
                .withBrokers(Map.of("product-2", List.of(BROKER)));

            assertThat(state.brokers()).containsOnly(entry("product-1", List.of()), entry("product-2", List.of(BROKER)));
            assertThat(CertificateOnlyAccess.of("product-1", state.brokersOf("product-1")).confirmed()).isFalse();
        }

        @Test
        void should_replace_the_brokers_of_a_product_reported_without_messaging_service() {
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, null, null);
            var state = IntegrationAgentState.initial()
                .withBrokers(Map.of("product-1", List.of(BROKER)))
                .withBrokers(Map.of("product-1", List.of(noService), "product-2", List.of(noService)));

            var unresolved = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, T0, null);
            assertThat(state.brokers()).containsOnly(entry("product-1", List.of(unresolved)), entry("product-2", List.of(unresolved)));
            assertThat(CertificateOnlyAccess.of("product-1", state.brokersOf("product-1")).confirmed()).isFalse();
        }

        @Test
        void should_keep_a_broker_without_messaging_service_after_the_others_and_hold_the_product() {
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, null, null);
            var state = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(noService, BROKER)));

            assertThat(state.brokersOf("product-1")).containsExactly(
                BROKER,
                new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, T0, null)
            );
            assertThat(CertificateOnlyAccess.of("product-1", state.brokersOf("product-1")).confirmed()).isFalse();
        }

        @Test
        void should_keep_the_issue_start_of_a_broker_without_messaging_service_while_its_issue_stays() {
            var enabled = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null);
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, null, null);
            var first = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(enabled, noService)));
            TimeProvider.overrideClock(Clock.fixed(T0.plusSeconds(60), ZoneOffset.UTC));

            var next = first.withBrokers(Map.of("product-1", List.of(enabled, noService)));

            assertThat(next.brokersOf("product-1")).extracting(IntegrationAgentState.Broker::issueSince).containsExactly(T0, T0);
        }

        @Test
        void should_keep_one_broker_per_messaging_service_of_a_product_sorted_by_service_and_the_others_after() {
            var disabled = new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "DISABLED", null, null, null);
            var noCloudService = new IntegrationAgentState.Broker("ms-0", null, null, null, null, null, null);
            var noService = new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, null, null);
            var reread = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", null, null, null);

            var state = IntegrationAgentState.initial().withBrokers(
                Map.of("product-1", Arrays.asList(disabled, BROKER, null, noService, noCloudService, reread))
            );

            assertThat(state.brokers()).containsOnly(
                entry(
                    "product-1",
                    List.of(
                        new IntegrationAgentState.Broker("ms-0", null, null, null, null, T0, null),
                        reread,
                        disabled,
                        new IntegrationAgentState.Broker(null, null, "READ_FAILED", null, null, T0, null)
                    )
                )
            );
        }

        @Test
        void should_start_a_certificate_only_issue_at_its_first_read_and_keep_its_start_while_it_stays_the_same() {
            var enabled = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null);
            var first = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(enabled)));

            TimeProvider.overrideClock(Clock.fixed(T0.plusSeconds(600), ZoneOffset.UTC));
            var second = first.withBrokers(Map.of("product-1", List.of(enabled)));

            assertThat(first.brokersOf("product-1")).extracting(IntegrationAgentState.Broker::issueSince).containsExactly(T0);
            assertThat(second.brokersOf("product-1")).extracting(IntegrationAgentState.Broker::issueSince).containsExactly(T0);
        }

        @Test
        void should_start_the_issue_of_a_broker_stored_without_a_start_at_the_next_report() {
            var storedWithoutStart = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null);
            var stored = new IntegrationAgentState(null, false, null, null, null, Map.of("product-1", List.of(storedWithoutStart)), null);

            TimeProvider.overrideClock(Clock.fixed(T0.plusSeconds(600), ZoneOffset.UTC));
            var next = stored.withBrokers(Map.of("product-1", List.of(storedWithoutStart)));

            assertThat(next.brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::issueSince)
                .containsExactly(T0.plusSeconds(600));
        }

        @Test
        void should_restart_a_changed_certificate_only_issue_and_clear_a_resolved_one() {
            var enabled = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", "REACHABLE", null, null);
            var readFailed = new IntegrationAgentState.Broker("ms-1", "cs-1", "READ_FAILED", null, null, null, null);
            var disabled = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", "REACHABLE", null, null);
            var disabledReportedWithStart = new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "DISABLED", "REACHABLE", T0, null);
            var first = IntegrationAgentState.initial().withBrokers(Map.of("product-1", List.of(enabled)));

            TimeProvider.overrideClock(Clock.fixed(T0.plusSeconds(600), ZoneOffset.UTC));
            var changed = first.withBrokers(Map.of("product-1", List.of(readFailed)));
            var resolved = changed.withBrokers(Map.of("product-1", List.of(disabledReportedWithStart)));

            assertThat(changed.brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::issueSince)
                .containsExactly(T0.plusSeconds(600));
            assertThat(resolved.brokersOf("product-1")).containsExactly(disabled);
        }

        @Test
        void should_store_the_message_vpn_name_of_each_broker_and_take_a_new_one() {
            var first = IntegrationAgentState.initial().withBrokers(
                Map.of("product-1", List.of(new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, "vpn-a")))
            );
            var renamed = first.withBrokers(
                Map.of("product-1", List.of(new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, "vpn-b")))
            );

            assertThat(first.brokersOf("product-1")).extracting(IntegrationAgentState.Broker::msgVpnName).containsExactly("vpn-a");
            assertThat(renamed.brokersOf("product-1")).extracting(IntegrationAgentState.Broker::msgVpnName).containsExactly("vpn-b");
        }

        @Test
        void should_store_where_and_when_the_basic_authentication_of_each_broker_was_read() {
            var readAt = Instant.parse("2026-12-23T10:00:00Z");
            var state = IntegrationAgentState.initial().withBrokers(
                Map.of(
                    "product-1",
                    List.of(
                        new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, "vpn-a", "BROKER", readAt),
                        new IntegrationAgentState.Broker(null, "cs-2", "EXISTS", "ENABLED", null, null, null, "MISSION_CONTROL", readAt)
                    )
                )
            );

            assertThat(state.brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::basicAuthSource, IntegrationAgentState.Broker::basicAuthReadAt)
                .containsExactly(tuple("BROKER", readAt), tuple("MISSION_CONTROL", readAt));
        }

        @Test
        void should_keep_the_last_message_vpn_name_of_a_broker_reported_without_one() {
            var read = IntegrationAgentState.initial().withBrokers(
                Map.of(
                    "product-1",
                    List.of(
                        new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", "ENABLED", null, null, "vpn-a"),
                        new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "ENABLED", null, null, "vpn-b")
                    )
                )
            );

            var readFailed = read.withBrokers(
                Map.of(
                    "product-1",
                    List.of(
                        new IntegrationAgentState.Broker("ms-1", "cs-1", "READ_FAILED", null, null, null, null),
                        new IntegrationAgentState.Broker("ms-3", "cs-3", "READ_FAILED", null, null, null, null)
                    )
                )
            );

            assertThat(readFailed.brokersOf("product-1"))
                .extracting(IntegrationAgentState.Broker::messagingServiceId, IntegrationAgentState.Broker::msgVpnName)
                .containsExactly(tuple("ms-1", "vpn-a"), tuple("ms-3", null));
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

    @Nested
    class Streaks {

        private static final Instant START = Instant.parse("2026-12-21T10:00:00Z");
        private static final Instant LATER = Instant.parse("2026-12-21T12:00:00Z");

        private final IntegrationAgentState running = IntegrationAgentState.initial().connected(UPGRADED, "org-1");

        private static IntegrationAgentState at(Instant now, IntegrationAgentState previous, IntegrationAgentState changed) {
            return changed.streaksFrom(previous, now);
        }

        @Test
        void should_start_the_hold_streak_when_the_integration_becomes_held_and_keep_its_start_while_held() {
            var held = at(START, running, running.organizationRead(null));
            var stillHeld = at(LATER, held, held.organizationRead("org-2"));

            assertThat(running.heldSince()).isNull();
            assertThat(held.heldSince()).isEqualTo(START);
            assertThat(stillHeld.heldSince()).isEqualTo(START);
        }

        @Test
        void should_end_the_hold_streak_when_the_hold_is_released() {
            var held = at(START, running, running.organizationRead(null));

            assertThat(at(LATER, held, held.organizationRead("org-1")).heldSince()).isNull();
        }

        @Test
        void should_start_the_hold_streak_of_a_state_stored_held_without_a_start() {
            var storedHeld = running.organizationRead(null);

            assertThat(at(LATER, storedHeld, storedHeld).heldSince()).isEqualTo(LATER);
        }

        @Test
        void should_start_the_could_not_sync_streak_on_a_downgrade_and_keep_it_while_the_status_sync_fails() {
            var downgraded = at(START, running, running.connected(Set.of(), null));
            var failing = at(LATER, downgraded, downgraded.connected(UPGRADED, "org-1").withStatusSyncFailure("failure"));

            assertThat(downgraded.couldNotSyncSince()).isEqualTo(START);
            assertThat(failing.couldNotSyncSince()).isEqualTo(START);
        }

        @Test
        void should_start_the_could_not_sync_streak_on_a_status_sync_failure_and_end_it_once_the_sync_starts() {
            var failing = at(START, running, running.withStatusSyncFailure("failure"));
            var synced = at(LATER, failing, failing.connected(UPGRADED, "org-1"));

            assertThat(failing.couldNotSyncSince()).isEqualTo(START);
            assertThat(synced.couldNotSyncSince()).isNull();
        }

        @Test
        void should_keep_the_streaks_through_the_other_changes() {
            var held = at(START, running, running.organizationRead(null).withStatusSyncFailure("failure"));
            var changed = held
                .withBrokers(Map.of("product-1", List.of()))
                .withProductPlanSettings(Map.of())
                .withStatusSyncFailure("other failure")
                .withSelfHostedDeclaration(new IntegrationAgentState.SelfHostedDeclaration("ms-1", "admin", START, "accepted", null))
                .organizationRead(null);

            assertThat(changed.heldSince()).isEqualTo(START);
            assertThat(changed.couldNotSyncSince()).isEqualTo(START);
        }
    }

    @Nested
    class SelfHostedDeclarations {

        private static final IntegrationAgentState.SelfHostedDeclaration DECLARATION = new IntegrationAgentState.SelfHostedDeclaration(
            "ms-onprem",
            "admin",
            Instant.parse("2026-12-22T10:00:00Z"),
            "accepted",
            null
        );

        private final IntegrationAgentState declared = new IntegrationAgentState(
            UPGRADED,
            true,
            "org-1",
            "org-1",
            Map.of(),
            Map.of("product-1", List.of(new IntegrationAgentState.Broker("ms-onprem", null, null, null, null, null, null))),
            null
        ).withSelfHostedDeclaration(DECLARATION);

        @Test
        void should_keep_the_declarations_on_every_other_change() {
            assertThat(declared.connected(Set.of(), null).selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.connected(UPGRADED, "org-1").selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.organizationRead("org-2").selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.withBrokers(Map.of("product-2", List.of())).selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.withStatusSyncFailure("failure").selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.withProductPlanSettings(Map.of()).selfHostedDeclarations()).containsExactly(DECLARATION);
            assertThat(declared.streaksFrom(declared, DECLARATION.declaredAt()).selfHostedDeclarations()).containsExactly(DECLARATION);
        }

        @Test
        void should_not_check_a_declared_broker_in_the_certificate_only_access() {
            var access = declared.certificateOnlyAccess("Orders", "product-1");

            assertThat(access.confirmed()).isTrue();
            assertThat(access.selfHosted()).containsExactly("ms-onprem");
            assertThat(
                declared.withoutSelfHostedDeclaration("ms-onprem").certificateOnlyAccess("Orders", "product-1").confirmed()
            ).isFalse();
        }

        @Test
        void should_check_a_dropped_declaration_in_the_certificate_only_access() {
            var dropped = declared.withSelfHostedDeclarationsDropped(List.of(DECLARATION), Instant.parse("2026-12-22T11:00:00Z"));

            var access = dropped.certificateOnlyAccess("Orders", "product-1");

            assertThat(access.confirmed()).isFalse();
            assertThat(access.selfHosted()).isEmpty();
        }

        @Test
        void should_drop_only_the_declaration_whose_broker_resolves() {
            var other = new IntegrationAgentState.SelfHostedDeclaration(
                "ms-other",
                "admin",
                Instant.parse("2026-12-22T10:00:00Z"),
                "accepted",
                null
            );
            var state = declared
                .withBrokers(
                    Map.of(
                        "product-1",
                        List.of(
                            new IntegrationAgentState.Broker("ms-onprem", "cs-1", "EXISTS", null, null, null, null),
                            new IntegrationAgentState.Broker("ms-other", null, null, null, null, null, null)
                        )
                    )
                )
                .withSelfHostedDeclaration(other);

            var dropped = state.withSelfHostedDeclarationsDropped(
                state.resolvedSelfHostedDeclarations(),
                Instant.parse("2026-12-22T11:00:00Z")
            );

            assertThat(dropped.selfHostedDeclaration("ms-onprem")).hasValueSatisfying(declaration ->
                assertThat(declaration.holds()).isFalse()
            );
            assertThat(dropped.selfHostedDeclaration("ms-other")).contains(other);
        }

        @Test
        void should_resolve_a_broker_only_when_solace_cloud_found_its_service() {
            assertThat(new IntegrationAgentState.Broker("ms-1", "cs-1", "EXISTS", null, null, null, null).resolves()).isTrue();
            assertThat(new IntegrationAgentState.Broker("ms-1", null, "EXISTS", null, null, null, null).resolves()).isFalse();
            assertThat(new IntegrationAgentState.Broker("ms-1", " ", "EXISTS", null, null, null, null).resolves()).isFalse();
            assertThat(new IntegrationAgentState.Broker("ms-1", "cs-1", "DOES_NOT_EXIST", null, null, null, null).resolves()).isFalse();
        }

        @Test
        void should_find_a_broker_under_any_product() {
            var state = declared.withBrokers(
                Map.of(
                    "product-1",
                    declared.brokers().get("product-1"),
                    "product-2",
                    List.of(new IntegrationAgentState.Broker("ms-2", "cs-2", "EXISTS", "DISABLED", null, null, null))
                )
            );

            assertThat(state.brokerOf("ms-2")).map(IntegrationAgentState.Broker::cloudServiceId).hasValue("cs-2");
            assertThat(state.brokerOf("ms-onprem")).isPresent();
            assertThat(state.brokerOf("ms-unknown")).isEmpty();
            assertThat(IntegrationAgentState.initial().brokerOf("ms-2")).isEmpty();
        }

        @Test
        void should_keep_the_other_declarations_on_a_withdrawal() {
            var other = new IntegrationAgentState.SelfHostedDeclaration("ms-other", "admin", DECLARATION.declaredAt(), "accepted", null);

            var state = declared.withSelfHostedDeclaration(other).withoutSelfHostedDeclaration("ms-onprem");

            assertThat(state.selfHostedDeclarations()).containsExactly(other);
        }
    }
}
