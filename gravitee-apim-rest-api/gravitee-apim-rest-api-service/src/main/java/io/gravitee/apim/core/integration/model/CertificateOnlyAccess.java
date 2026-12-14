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

import java.util.List;
import java.util.Objects;

/**
 * Whether a provider product only lets clients in with a certificate: every broker behind it is a Solace Cloud broker read
 * with basic authentication disabled. Anything else, a broker never read included, leaves it not confirmed: Gravitee never
 * infers a self-hosted broker.
 *
 * @param product the product named in the messages
 * @param issues why each broker is not confirmed, empty when the product is confirmed
 */
public record CertificateOnlyAccess(String product, List<BrokerIssue> issues) {
    static final String EXISTS = "EXISTS";
    static final String DOES_NOT_EXIST = "DOES_NOT_EXIST";
    static final String ENABLED = "ENABLED";
    static final String DISABLED = "DISABLED";

    public enum Issue {
        BASIC_AUTH_ENABLED,
        NOT_READ,
        NOT_RESOLVED,
    }

    /** @param broker the broker named in the message: its Message VPN, else its messaging service id; null when none was read */
    public record BrokerIssue(String broker, Issue issue) {}

    public static CertificateOnlyAccess of(String product, List<IntegrationAgentState.Broker> brokers) {
        if (brokers == null || brokers.isEmpty()) {
            return new CertificateOnlyAccess(product, List.of(new BrokerIssue(null, Issue.NOT_RESOLVED)));
        }
        var issues = brokers
            .stream()
            .map(broker -> {
                var issue = issueOf(broker);
                return issue != null ? new BrokerIssue(broker.messagingServiceId(), issue) : null;
            })
            .filter(Objects::nonNull)
            .toList();
        return new CertificateOnlyAccess(product, issues);
    }

    private static Issue issueOf(IntegrationAgentState.Broker broker) {
        if (broker == null || isBlank(broker.cloudServiceId()) || broker.serviceState() == null) {
            return Issue.NOT_RESOLVED;
        }
        if (DOES_NOT_EXIST.equals(broker.serviceState())) {
            return Issue.NOT_RESOLVED;
        }
        if (!EXISTS.equals(broker.serviceState())) {
            return Issue.NOT_READ;
        }
        if (DISABLED.equals(broker.basicAuth())) {
            return null;
        }
        return ENABLED.equals(broker.basicAuth()) ? Issue.BASIC_AUTH_ENABLED : Issue.NOT_READ;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public boolean confirmed() {
        return issues.isEmpty();
    }

    /** One message per broker that is not confirmed. */
    public List<String> messages() {
        return issues.stream().map(this::message).toList();
    }

    /** Why mTLS is held on the product, empty when it is confirmed. */
    public String holdReason() {
        if (confirmed()) {
            return "";
        }
        return "certificate-only access is not confirmed: " + String.join("; ", messages());
    }

    private String message(BrokerIssue issue) {
        return switch (issue.issue()) {
            case BASIC_AUTH_ENABLED -> "Certificate-only not enforced: basic authentication enabled on Message VPN " + issue.broker();
            case NOT_READ -> "Certificate-only not checked: the basic authentication setting of Message VPN " +
            issue.broker() +
            " could not be read";
            case NOT_RESOLVED -> "Broker of " + product + " could not be resolved";
        };
    }
}
