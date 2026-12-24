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

import io.gravitee.common.utils.TimeProvider;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * What APIM knows about the agent of an API integration, from its last connection.
 *
 * @param capabilities the optional features the agent reported at its last connection, null when it reported none
 * @param identityReported whether the agent has ever reported the {@link #IDENTITY} capability
 * @param recordedOrganizationId the first provider organization an {@link #IDENTITY} agent read for this integration
 * @param lastOrganizationId the organization of the latest read by an {@link #IDENTITY} agent, null when that read failed
 * @param productPlanSettings the plan setting the agent applied per provider product id, null when it reported none
 * @param brokers the brokers the agent read per provider product id, one per messaging service sorted by its id, null when
 *     it reported none
 * @param statusSyncFailure why the status sync of the current connection could not start, null when it started
 * @param heldSince when the integration became {@link #held()}, null while it is not
 * @param couldNotSyncSince when the agent became {@link #downgraded()} or its status sync could not start, null while neither
 * @param selfHostedDeclarations the messaging services an environment admin declared self-hosted, null when none was
 * @param tokenRefused whether Solace refused the agent's token on its last organization read, until a read is accepted
 */
public record IntegrationAgentState(
    Set<String> capabilities,
    boolean identityReported,
    String recordedOrganizationId,
    String lastOrganizationId,
    Map<String, ProductPlanSetting> productPlanSettings,
    Map<String, List<Broker>> brokers,
    String statusSyncFailure,
    Instant heldSince,
    Instant couldNotSyncSince,
    List<SelfHostedDeclaration> selfHostedDeclarations,
    boolean tokenRefused
) {
    public static final String MTLS = "mtls";
    public static final String IDENTITY = "identity";

    public static final String ORGANIZATION_UNREADABLE_MESSAGE =
        "Organization unreadable: give the agent's token read access to the Solace Cloud organization";
    public static final String ORGANIZATION_MISMATCH_MESSAGE = "Organization mismatch: reconnect the agent to %s";
    public static final String AGENT_DOWNGRADED_MESSAGE = "Agent downgraded: upgrade the agent";
    public static final String MTLS_NOT_SUPPORTED_MESSAGE = "the connected agent does not support mTLS: upgrade the agent";

    public static final String WATCH_NOT_DELIVERED_MESSAGE = "Status sync not started: watched list not delivered, reconnect the agent";
    public static final String STATUS_SYNC_NOT_SUPPORTED_MESSAGE = "Status sync not started: not supported by this agent";

    public IntegrationAgentState(
        Set<String> capabilities,
        boolean identityReported,
        String recordedOrganizationId,
        String lastOrganizationId,
        Map<String, ProductPlanSetting> productPlanSettings
    ) {
        this(capabilities, identityReported, recordedOrganizationId, lastOrganizationId, productPlanSettings, null, null);
    }

    public IntegrationAgentState(
        Set<String> capabilities,
        boolean identityReported,
        String recordedOrganizationId,
        String lastOrganizationId,
        Map<String, ProductPlanSetting> productPlanSettings,
        Map<String, List<Broker>> brokers,
        String statusSyncFailure
    ) {
        this(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            brokers,
            statusSyncFailure,
            null,
            null,
            null,
            false
        );
    }

    public static IntegrationAgentState initial() {
        return new IntegrationAgentState(null, false, null, null, null);
    }

    /**
     * One messaging service of a provider product, as the agent last read it. The states are the agent's names, kept as
     * read so that a value added by a newer agent is not lost; both are null when the service has no cloud service id.
     * {@code issueSince} is when the broker entered its certificate-only issue, null while it has none. {@code msgVpnName}
     * is the Message VPN of the service from the agent's last read that returned it, null until one did.
     * {@code basicAuthSource} is where the agent read {@code basicAuth} and {@code basicAuthReadAt} when, by the agent's
     * clock; both are null when nothing was read or the agent does not report them.
     */
    public record Broker(
        String messagingServiceId,
        String cloudServiceId,
        String serviceState,
        String basicAuth,
        String managementPort,
        Instant issueSince,
        String msgVpnName,
        String basicAuthSource,
        Instant basicAuthReadAt
    ) {
        public Broker(
            String messagingServiceId,
            String cloudServiceId,
            String serviceState,
            String basicAuth,
            String managementPort,
            Instant issueSince,
            String msgVpnName
        ) {
            this(messagingServiceId, cloudServiceId, serviceState, basicAuth, managementPort, issueSince, msgVpnName, null, null);
        }

        /** A successful Solace Cloud read found the service. */
        public boolean resolves() {
            return cloudServiceId != null && !cloudServiceId.isBlank() && "EXISTS".equals(serviceState);
        }
    }

    /**
     * An environment admin declared this messaging service self-hosted: Gravitee does not check certificate-only access on it
     * while it does not resolve in Solace Cloud.
     *
     * @param declaredBy the id of the admin who declared it
     * @param acceptance the admin's written acceptance of the self-hosted prerequisite
     * @param droppedAt when a status sync found the service in Solace Cloud and dropped the declaration, null while it holds
     */
    public record SelfHostedDeclaration(
        String messagingServiceId,
        String declaredBy,
        Instant declaredAt,
        String acceptance,
        Instant droppedAt
    ) {
        public boolean holds() {
            return droppedAt == null;
        }
    }

    /**
     * The agent connected with these capabilities and this organization read (null or blank when the read failed).
     * Only an agent reporting {@link #IDENTITY} reads the organization: the first successful read is recorded, and a
     * connection without it keeps the latest read, so reconnecting a downgraded agent never releases a hold.
     */
    public IntegrationAgentState connected(Set<String> newCapabilities, String organizationId) {
        var reportsIdentity = newCapabilities != null && newCapabilities.contains(IDENTITY);
        if (!reportsIdentity) {
            return new IntegrationAgentState(
                newCapabilities,
                identityReported,
                recordedOrganizationId,
                lastOrganizationId,
                productPlanSettings,
                brokers,
                null,
                heldSince,
                couldNotSyncSince,
                selfHostedDeclarations,
                tokenRefused
            );
        }
        return organizationRead(organizationId).withCapabilities(newCapabilities);
    }

    /**
     * An {@link #IDENTITY} agent read the organization (null or blank when the read failed): the same rule as {@link #connected},
     * the capabilities unchanged. A refused token stays reported until a read succeeds.
     */
    public IntegrationAgentState organizationRead(String organizationId) {
        return organizationRead(organizationId, tokenRefused);
    }

    private IntegrationAgentState organizationRead(String organizationId, boolean refusedWhenUnread) {
        var read = organizationId == null || organizationId.isBlank() ? null : organizationId;
        return new IntegrationAgentState(
            capabilities,
            true,
            recordedOrganizationId == null ? read : recordedOrganizationId,
            read,
            productPlanSettings,
            brokers,
            statusSyncFailure,
            heldSince,
            couldNotSyncSince,
            selfHostedDeclarations,
            read == null && refusedWhenUnread
        );
    }

    /** An {@link #IDENTITY} agent read no organization because Solace refused its token. */
    public IntegrationAgentState tokenRefusedOnOrganizationRead() {
        return organizationRead(null, true);
    }

    private IntegrationAgentState withCapabilities(Set<String> newCapabilities) {
        return new IntegrationAgentState(
            newCapabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            brokers,
            null,
            heldSince,
            couldNotSyncSince,
            selfHostedDeclarations,
            tokenRefused
        );
    }

    /**
     * Records the brokers of a report, keyed by the provider's product id. A report without brokers (null) changes nothing.
     * Otherwise the report is the full list: a stored product it does not name stays, with no broker, so that it is still
     * listed and held as unresolved. The brokers of a product are kept one per messaging service, sorted by its id, so that
     * the same read in another order changes nothing; a broker without messaging service id is kept after them, unresolved,
     * and a product reported with none is kept with no broker. An entry without product id is skipped. A broker keeps the time
     * it entered its certificate-only issue while the issue stays the same; a new issue starts now, and no issue clears it.
     * A broker reported without Message VPN name, as after a failed read, keeps the last one.
     */
    public IntegrationAgentState withBrokers(Map<String, List<Broker>> reported) {
        if (reported == null) {
            return this;
        }
        var stored = brokers != null ? brokers : Map.<String, List<Broker>>of();
        var now = TimeProvider.instantNow();
        var result = new HashMap<String, List<Broker>>();
        stored.keySet().forEach(productId -> result.put(productId, List.of()));
        reported.forEach((productId, productBrokers) -> {
            if (productId == null || productBrokers == null) {
                return;
            }
            var previous = previousByService(stored.get(productId));
            var byService = new TreeMap<String, Broker>();
            var withoutService = new ArrayList<Broker>();
            productBrokers
                .stream()
                .filter(Objects::nonNull)
                .forEach(broker -> {
                    if (broker.messagingServiceId() != null) {
                        byService.put(broker.messagingServiceId(), broker);
                    } else {
                        withoutService.add(broker);
                    }
                });
            var merged = new ArrayList<Broker>();
            byService.values().forEach(broker -> merged.add(merge(broker, previous.get(broker.messagingServiceId()), now)));
            withoutService.forEach(broker ->
                merged.add(withStartAndVpnName(broker, issueSince(broker, previous.get(null), now), broker.msgVpnName()))
            );
            result.put(productId, List.copyOf(merged));
        });
        return new IntegrationAgentState(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            result,
            statusSyncFailure,
            heldSince,
            couldNotSyncSince,
            selfHostedDeclarations,
            tokenRefused
        );
    }

    /** The stored brokers by messaging service id, the first one without id under the null key. */
    private static Map<String, Broker> previousByService(List<Broker> last) {
        var previous = new HashMap<String, Broker>();
        if (last != null) {
            last
                .stream()
                .filter(Objects::nonNull)
                .forEach(broker -> previous.putIfAbsent(broker.messagingServiceId(), broker));
        }
        return previous;
    }

    private static Broker merge(Broker broker, Broker previous, Instant now) {
        var msgVpnName = broker.msgVpnName() == null && previous != null ? previous.msgVpnName() : broker.msgVpnName();
        return withStartAndVpnName(broker, issueSince(broker, previous, now), msgVpnName);
    }

    private static Broker withStartAndVpnName(Broker broker, Instant issueSince, String msgVpnName) {
        return new Broker(
            broker.messagingServiceId(),
            broker.cloudServiceId(),
            broker.serviceState(),
            broker.basicAuth(),
            broker.managementPort(),
            issueSince,
            msgVpnName,
            broker.basicAuthSource(),
            broker.basicAuthReadAt()
        );
    }

    private static Instant issueSince(Broker broker, Broker previous, Instant now) {
        var issue = CertificateOnlyAccess.issueOf(broker);
        if (issue == null) {
            return null;
        }
        var keep = previous != null && previous.issueSince() != null && CertificateOnlyAccess.issueOf(previous) == issue;
        return keep ? previous.issueSince() : now;
    }

    public IntegrationAgentState withStatusSyncFailure(String failure) {
        return new IntegrationAgentState(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            brokers,
            failure,
            heldSince,
            couldNotSyncSince,
            selfHostedDeclarations,
            tokenRefused
        );
    }

    /**
     * Records the plan settings of a report, keyed by the provider's product id. A report without settings (null) changes nothing.
     * Otherwise the report is the full list: a product it does not name loses its stored setting, and a named product whose setting
     * is unreadable keeps its last plan types. An entry without product id or setting is skipped.
     */
    public IntegrationAgentState withProductPlanSettings(Map<String, ProductPlanSetting> reported) {
        if (reported == null) {
            return this;
        }
        var stored = productPlanSettings != null ? productPlanSettings : Map.<String, ProductPlanSetting>of();
        var settings = new HashMap<String, ProductPlanSetting>();
        reported.forEach((productId, setting) -> {
            if (productId != null && setting != null) {
                var last = stored.get(productId);
                settings.put(productId, last != null ? last.replacedBy(setting) : setting);
            }
        });
        return new IntegrationAgentState(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            settings,
            brokers,
            statusSyncFailure,
            heldSince,
            couldNotSyncSince,
            selfHostedDeclarations,
            tokenRefused
        );
    }

    /**
     * Dates the current streaks from the state this one replaces: a streak that goes on keeps its start, a new one starts now,
     * and one that ended is cleared.
     */
    public IntegrationAgentState streaksFrom(IntegrationAgentState previous, Instant now) {
        return new IntegrationAgentState(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            brokers,
            statusSyncFailure,
            streakSince(held(), previous.heldSince(), now),
            streakSince(couldNotSync(), previous.couldNotSyncSince(), now),
            selfHostedDeclarations,
            tokenRefused
        );
    }

    private static Instant streakSince(boolean ongoing, Instant previousSince, Instant now) {
        if (!ongoing) {
            return null;
        }
        return previousSince != null ? previousSince : now;
    }

    public boolean couldNotSync() {
        return downgraded() || statusSyncFailure != null;
    }

    public boolean reportsIdentity() {
        return capabilities != null && capabilities.contains(IDENTITY);
    }

    /** mTLS subscriptions rely on recorded identities, so an agent without {@link #IDENTITY} gets none. */
    public boolean mtlsSupported() {
        return reportsIdentity() && capabilities.contains(MTLS);
    }

    /** The brokers the agent last read behind one provider product, empty when it reported none for that product. */
    public List<Broker> brokersOf(String productId) {
        if (brokers == null || productId == null) {
            return List.of();
        }
        var productBrokers = brokers.get(productId);
        return productBrokers != null ? productBrokers : List.of();
    }

    /** The brokers of a product that resolve in Solace Cloud, whether or not their basic authentication could be read. */
    public List<Broker> resolvedBrokersOf(String productId) {
        return brokersOf(productId)
            .stream()
            .filter(broker -> CertificateOnlyAccess.issueOf(broker) != CertificateOnlyAccess.Issue.NOT_RESOLVED)
            .toList();
    }

    /** The stored broker of a messaging service, under any product, empty when no read named it. */
    public Optional<Broker> brokerOf(String messagingServiceId) {
        if (brokers == null || messagingServiceId == null) {
            return Optional.empty();
        }
        return brokers
            .values()
            .stream()
            .flatMap(List::stream)
            .filter(broker -> messagingServiceId.equals(broker.messagingServiceId()))
            .findFirst();
    }

    public Optional<SelfHostedDeclaration> selfHostedDeclaration(String messagingServiceId) {
        return declarations()
            .stream()
            .filter(declaration -> declaration.messagingServiceId().equals(messagingServiceId))
            .findFirst();
    }

    private List<SelfHostedDeclaration> declarations() {
        return selfHostedDeclarations != null ? selfHostedDeclarations : List.of();
    }

    /** Records a declaration, replacing the one of the same messaging service. */
    public IntegrationAgentState withSelfHostedDeclaration(SelfHostedDeclaration declaration) {
        var updated = new ArrayList<>(withoutDeclarationOf(declaration.messagingServiceId()));
        updated.add(declaration);
        return withDeclarations(updated);
    }

    public IntegrationAgentState withoutSelfHostedDeclaration(String messagingServiceId) {
        return withDeclarations(withoutDeclarationOf(messagingServiceId));
    }

    private List<SelfHostedDeclaration> withoutDeclarationOf(String messagingServiceId) {
        return declarations()
            .stream()
            .filter(declaration -> !declaration.messagingServiceId().equals(messagingServiceId))
            .toList();
    }

    private IntegrationAgentState withDeclarations(List<SelfHostedDeclaration> declarations) {
        return new IntegrationAgentState(
            capabilities,
            identityReported,
            recordedOrganizationId,
            lastOrganizationId,
            productPlanSettings,
            brokers,
            statusSyncFailure,
            heldSince,
            couldNotSyncSince,
            List.copyOf(declarations),
            tokenRefused
        );
    }

    /** The declarations that hold while their broker now resolves in Solace Cloud. */
    public List<SelfHostedDeclaration> resolvedSelfHostedDeclarations() {
        return declarations()
            .stream()
            .filter(SelfHostedDeclaration::holds)
            .filter(declaration -> brokerOf(declaration.messagingServiceId()).filter(Broker::resolves).isPresent())
            .toList();
    }

    /** Marks these declarations dropped, keeping them so that the integration state shows the drop. */
    public IntegrationAgentState withSelfHostedDeclarationsDropped(List<SelfHostedDeclaration> dropped, Instant at) {
        if (dropped.isEmpty()) {
            return this;
        }
        return withDeclarations(
            declarations()
                .stream()
                .map(declaration ->
                    dropped.contains(declaration)
                        ? new SelfHostedDeclaration(
                            declaration.messagingServiceId(),
                            declaration.declaredBy(),
                            declaration.declaredAt(),
                            declaration.acceptance(),
                            at
                        )
                        : declaration
                )
                .toList()
        );
    }

    /** Whether the product only lets clients in with a certificate, the brokers declared self-hosted taken into account. */
    public CertificateOnlyAccess certificateOnlyAccess(String product, String productId) {
        var declared = declarations()
            .stream()
            .filter(SelfHostedDeclaration::holds)
            .map(SelfHostedDeclaration::messagingServiceId)
            .collect(Collectors.toSet());
        return CertificateOnlyAccess.of(product, brokersOf(productId), declared);
    }

    public boolean downgraded() {
        return identityReported && !reportsIdentity();
    }

    /** An agent that has never reported {@link #IDENTITY} is not checked. */
    public boolean organizationUnreadable() {
        return identityReported && lastOrganizationId == null;
    }

    public boolean organizationMismatch() {
        return identityReported && lastOrganizationId != null && !Objects.equals(lastOrganizationId, recordedOrganizationId);
    }

    public boolean held() {
        return organizationUnreadable() || organizationMismatch();
    }

    public String holdMessage() {
        if (organizationUnreadable()) {
            return ORGANIZATION_UNREADABLE_MESSAGE;
        }
        if (organizationMismatch()) {
            return ORGANIZATION_MISMATCH_MESSAGE.formatted(recordedOrganizationId);
        }
        return null;
    }
}
