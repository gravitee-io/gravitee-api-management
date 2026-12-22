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
import static org.assertj.core.api.Assertions.tuple;

import io.gravitee.apim.core.integration.model.CertificateOnlyAccess.BrokerIssue;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess.Issue;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CertificateOnlyAccessTest {

    private static IntegrationAgentState.Broker broker(String serviceId, String cloudServiceId, String serviceState, String basicAuth) {
        return new IntegrationAgentState.Broker(serviceId, cloudServiceId, serviceState, basicAuth, "REACHABLE", null, null);
    }

    @Test
    void should_confirm_a_product_whose_every_broker_is_a_solace_cloud_broker_with_basic_auth_disabled() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(broker("ms-1", "cloud-1", "EXISTS", "DISABLED"), broker("ms-2", "cloud-2", "EXISTS", "DISABLED"))
        );

        assertThat(access.confirmed()).isTrue();
        assertThat(access.holdReason()).isEmpty();
    }

    @Test
    void should_not_confirm_a_product_when_one_broker_of_several_has_basic_auth_enabled() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(broker("ms-1", "cloud-1", "EXISTS", "DISABLED"), broker("ms-2", "cloud-2", "EXISTS", "ENABLED"))
        );

        assertThat(access.issues()).containsExactly(new BrokerIssue("ms-2", Issue.BASIC_AUTH_ENABLED));
        assertThat(access.holdReason()).isEqualTo(
            "certificate-only access is not confirmed: Certificate-only not enforced: basic authentication enabled on Message VPN ms-2"
        );
    }

    @Test
    void should_list_each_kind_of_issue_once_in_declaration_order() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(
                broker("ms-1", null, null, null),
                broker("ms-2", "cloud-2", "EXISTS", "ENABLED"),
                broker("ms-3", "cloud-3", "EXISTS", "ENABLED"),
                broker("ms-4", "cloud-4", "EXISTS", null)
            )
        );

        assertThat(access.issueKinds()).isEqualTo("BASIC_AUTH_ENABLED,NOT_READ,NOT_RESOLVED");
    }

    @Test
    void should_list_no_kind_of_issue_for_a_confirmed_product() {
        var access = CertificateOnlyAccess.of("Orders", List.of(broker("ms-1", "cloud-1", "EXISTS", "DISABLED")));

        assertThat(access.issueKinds()).isEmpty();
    }

    @Test
    void should_not_confirm_a_product_without_any_broker_read() {
        var access = CertificateOnlyAccess.of("Orders", List.of());

        assertThat(access.issues()).containsExactly(new BrokerIssue(null, Issue.NOT_RESOLVED));
        assertThat(access.messages()).containsExactly("Broker of Orders could not be resolved");
    }

    @Test
    void should_not_confirm_a_product_whose_brokers_are_unknown() {
        assertThat(CertificateOnlyAccess.of("Orders", null).issues()).containsExactly(new BrokerIssue(null, Issue.NOT_RESOLVED));
    }

    @ParameterizedTest
    @CsvSource(
        nullValues = "null",
        value = {
            // no Solace Cloud service id: never inferred self-hosted
            "null, null, null, NOT_RESOLVED",
            "'  ', EXISTS, DISABLED, NOT_RESOLVED",
            "cloud-1, null, null, NOT_RESOLVED",
            "cloud-1, DOES_NOT_EXIST, null, NOT_RESOLVED",
            "cloud-1, READ_FAILED, null, NOT_READ",
            "cloud-1, UNKNOWN, DISABLED, NOT_READ",
            "cloud-1, SOMETHING_NEW, DISABLED, NOT_READ",
            "cloud-1, EXISTS, ENABLED, BASIC_AUTH_ENABLED",
            "cloud-1, EXISTS, READ_FAILED, NOT_READ",
            "cloud-1, EXISTS, UNKNOWN, NOT_READ",
            "cloud-1, EXISTS, null, NOT_READ",
            "cloud-1, EXISTS, SOMETHING_NEW, NOT_READ",
        }
    )
    void should_not_confirm_a_broker_unless_read_with_basic_auth_disabled(
        String cloudServiceId,
        String serviceState,
        String basicAuth,
        Issue expected
    ) {
        var access = CertificateOnlyAccess.of("Orders", List.of(broker("ms-1", cloudServiceId, serviceState, basicAuth)));

        assertThat(access.confirmed()).isFalse();
        assertThat(access.issues()).containsExactly(new BrokerIssue("ms-1", expected));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = { "null", "''", "'  '" })
    void should_not_confirm_a_broker_without_messaging_service_id(String messagingServiceId) {
        var access = CertificateOnlyAccess.of("Orders", List.of(broker(messagingServiceId, "cloud-1", "EXISTS", "DISABLED")));

        assertThat(access.confirmed()).isFalse();
        assertThat(access.issues()).extracting(BrokerIssue::issue).containsExactly(Issue.NOT_RESOLVED);
    }

    @Test
    void should_say_per_broker_why_certificate_only_access_is_not_confirmed() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(
                broker("ms-1", "cloud-1", "EXISTS", "ENABLED"),
                broker("ms-2", "cloud-2", "READ_FAILED", null),
                broker("ms-3", null, null, null)
            )
        );

        assertThat(access.messages()).containsExactly(
            "Certificate-only not enforced: basic authentication enabled on Message VPN ms-1",
            "Certificate-only not checked: the basic authentication setting of Message VPN ms-2 could not be read",
            "Broker of Orders could not be resolved"
        );
    }

    @Test
    void should_name_each_broker_by_its_message_vpn_when_the_agent_read_it() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(
                new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, "vpn-orders"),
                new IntegrationAgentState.Broker("ms-2", "cloud-2", "READ_FAILED", null, null, null, "vpn-billing")
            )
        );

        assertThat(access.issues()).containsExactly(
            new BrokerIssue("ms-1", Issue.BASIC_AUTH_ENABLED, null, "vpn-orders"),
            new BrokerIssue("ms-2", Issue.NOT_READ, null, "vpn-billing")
        );
        assertThat(access.holdReason()).isEqualTo(
            "certificate-only access is not confirmed: " +
                "Certificate-only not enforced: basic authentication enabled on Message VPN vpn-orders; " +
                "Certificate-only not checked: the basic authentication setting of Message VPN vpn-billing could not be read"
        );
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = { "null", "''", "'  '" })
    void should_name_a_broker_by_its_messaging_service_when_no_message_vpn_was_read(String msgVpnName) {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(new IntegrationAgentState.Broker("ms-1", "cloud-1", "EXISTS", "ENABLED", "REACHABLE", null, msgVpnName))
        );

        assertThat(access.messages()).containsExactly("Certificate-only not enforced: basic authentication enabled on Message VPN ms-1");
    }

    @Test
    void should_not_check_a_declared_self_hosted_broker_that_does_not_resolve_but_still_check_the_others() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(
                broker("ms-onprem", null, null, null),
                broker("ms-gone", "cloud-gone", "DOES_NOT_EXIST", null),
                broker("ms-cloud", "cloud-1", "EXISTS", "ENABLED")
            ),
            Set.of("ms-onprem", "ms-gone")
        );

        assertThat(access.issues())
            .extracting(BrokerIssue::broker, BrokerIssue::issue)
            .containsExactly(tuple("ms-cloud", Issue.BASIC_AUTH_ENABLED));
        assertThat(access.selfHosted()).containsExactly("ms-onprem", "ms-gone");
        assertThat(access.allBrokersChecked()).isFalse();
    }

    @Test
    void should_confirm_a_product_whose_only_unchecked_broker_is_declared_self_hosted() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(broker("ms-onprem", null, null, null), broker("ms-cloud", "cloud-1", "EXISTS", "DISABLED")),
            Set.of("ms-onprem")
        );

        assertThat(access.confirmed()).isTrue();
        assertThat(access.allBrokersChecked()).isFalse();
    }

    @Test
    void should_check_a_declared_broker_that_resolves() {
        var access = CertificateOnlyAccess.of("Orders", List.of(broker("ms-1", "cloud-1", "EXISTS", "ENABLED")), Set.of("ms-1"));

        assertThat(access.issues()).extracting(BrokerIssue::issue).containsExactly(Issue.BASIC_AUTH_ENABLED);
        assertThat(access.selfHosted()).isEmpty();
        assertThat(access.allBrokersChecked()).isTrue();
    }

    @Test
    void should_check_a_declared_broker_whose_read_failed() {
        var access = CertificateOnlyAccess.of("Orders", List.of(broker("ms-1", "cloud-1", "READ_FAILED", null)), Set.of("ms-1"));

        assertThat(access.issues()).extracting(BrokerIssue::issue).containsExactly(Issue.NOT_READ);
        assertThat(access.selfHosted()).isEmpty();
    }

    @Test
    void should_hold_an_undeclared_unresolved_broker_next_to_a_declared_one() {
        var access = CertificateOnlyAccess.of(
            "Orders",
            List.of(broker("ms-onprem", null, null, null), broker("ms-other", null, null, null)),
            Set.of("ms-onprem")
        );

        assertThat(access.issues())
            .extracting(BrokerIssue::broker, BrokerIssue::issue)
            .containsExactly(tuple("ms-other", Issue.NOT_RESOLVED));
        assertThat(access.confirmed()).isFalse();
    }
}
