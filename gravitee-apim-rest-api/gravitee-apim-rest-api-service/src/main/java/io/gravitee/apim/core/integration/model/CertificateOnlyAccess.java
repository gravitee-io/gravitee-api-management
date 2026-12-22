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

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Whether a provider product only lets clients in with a certificate: every broker behind it is a Solace Cloud broker read
 * with basic authentication disabled. Anything else, a broker never read included, leaves it not confirmed: Gravitee never
 * infers a self-hosted broker. A broker an environment admin declared self-hosted is not checked while it does not resolve.
 *
 * @param product the product named in the messages
 * @param issues why each broker is not confirmed, empty when the product is confirmed
 * @param selfHosted the messaging service ids of the brokers not checked because they are declared self-hosted
 */
public record CertificateOnlyAccess(String product, List<BrokerIssue> issues, List<String> selfHosted) {
    static final String EXISTS = "EXISTS";
    static final String DOES_NOT_EXIST = "DOES_NOT_EXIST";
    static final String ENABLED = "ENABLED";
    static final String DISABLED = "DISABLED";

    public static final String NOT_CHECKED_ON_ALL_BROKERS_MESSAGE = "Gravitee does not check certificate-only access on all brokers";

    public enum Issue {
        BASIC_AUTH_ENABLED,
        NOT_READ,
        NOT_RESOLVED,
    }

    /**
     * @param broker the messaging service id of the broker, null when none was read
     * @param since when the broker entered this issue, null when not recorded
     * @param msgVpnName the Message VPN of the broker, null when no read returned it
     */
    public record BrokerIssue(String broker, Issue issue, Instant since, String msgVpnName) {
        public BrokerIssue(String broker, Issue issue) {
            this(broker, issue, null, null);
        }

        /** The broker as the messages name it: its Message VPN, else its messaging service id. */
        public String name() {
            return msgVpnName != null && !msgVpnName.isBlank() ? msgVpnName : broker;
        }
    }

    public CertificateOnlyAccess(String product, List<BrokerIssue> issues) {
        this(product, issues, List.of());
    }

    public static CertificateOnlyAccess of(String product, List<IntegrationAgentState.Broker> brokers) {
        return of(product, brokers, Set.of());
    }

    /** A broker of {@code declared} that does not resolve is listed as self-hosted rather than as an issue. */
    public static CertificateOnlyAccess of(String product, List<IntegrationAgentState.Broker> brokers, Set<String> declared) {
        if (brokers == null || brokers.isEmpty()) {
            return new CertificateOnlyAccess(product, List.of(new BrokerIssue(null, Issue.NOT_RESOLVED)));
        }
        var issues = new ArrayList<BrokerIssue>();
        var selfHosted = new ArrayList<String>();
        brokers.forEach(broker -> {
            var issue = issueOf(broker);
            if (issue == Issue.NOT_RESOLVED && isDeclared(broker, declared)) {
                selfHosted.add(broker.messagingServiceId());
            } else if (issue != null) {
                issues.add(new BrokerIssue(broker.messagingServiceId(), issue, broker.issueSince(), broker.msgVpnName()));
            }
        });
        return new CertificateOnlyAccess(product, List.copyOf(issues), List.copyOf(selfHosted));
    }

    private static boolean isDeclared(IntegrationAgentState.Broker broker, Set<String> declared) {
        return broker != null && broker.messagingServiceId() != null && declared.contains(broker.messagingServiceId());
    }

    /** Why this broker is not confirmed, null when it is. */
    public static Issue issueOf(IntegrationAgentState.Broker broker) {
        if (
            broker == null ||
            isBlank(broker.messagingServiceId()) ||
            isBlank(broker.cloudServiceId()) ||
            unresolvedState(broker.serviceState())
        ) {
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

    private static boolean unresolvedState(String serviceState) {
        return serviceState == null || DOES_NOT_EXIST.equals(serviceState);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public boolean confirmed() {
        return issues.isEmpty();
    }

    /** Whether Gravitee checks every broker of the product: none is unresolved or declared self-hosted. */
    public boolean allBrokersChecked() {
        return selfHosted.isEmpty() && issues.stream().noneMatch(issue -> issue.issue() == Issue.NOT_RESOLVED);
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

    /** The kinds of issue that hold the product, each once, in declaration order and comma-separated. */
    public String issueKinds() {
        return issues.stream().map(BrokerIssue::issue).distinct().sorted().map(Issue::name).collect(Collectors.joining(","));
    }

    public String message(BrokerIssue issue) {
        return switch (issue.issue()) {
            case BASIC_AUTH_ENABLED -> "Certificate-only not enforced: basic authentication enabled on Message VPN " + issue.name();
            case NOT_READ -> "Certificate-only not checked: the basic authentication setting of Message VPN " +
            issue.name() +
            " could not be read";
            case NOT_RESOLVED -> "Broker of " + product + " could not be resolved";
        };
    }
}
