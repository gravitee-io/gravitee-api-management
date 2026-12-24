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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static io.gravitee.apim.core.integration.model.IntegrationAgentState.AGENT_DOWNGRADED_MESSAGE;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.event.SubscriptionAuditEvent;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.ClosedByProviderAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.FederatedAccessProperties;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.domain_service.LeftoverAccessDomainService.RegistrationUse;
import io.gravitee.apim.core.federated_subscription_status.domain_service.WatchedAccessDomainService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionKind;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessNotificationDomainService;
import io.gravitee.apim.core.integration.domain_service.SelfHostedDeclarationDropDomainService;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.integration.model.IntegrationSubscription;
import io.gravitee.apim.core.integration.model.ProductPlanSetting;
import io.gravitee.apim.core.integration.model.WatchedEntry;
import io.gravitee.apim.core.notification.domain_service.TriggerNotificationDomainService;
import io.gravitee.apim.core.notification.model.hook.FederatedSubscriptionAccessIssueApiHookContext;
import io.gravitee.apim.core.subscription.crud_service.SubscriptionCrudService;
import io.gravitee.apim.core.subscription.domain_service.CloseSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * Applies one status report of an integration's agent: the organization it read, the brokers and plan settings it read, and the
 * access status of the subscriptions it watches. Nothing the agent sends is trusted: a status is applied only to a subscription
 * this integration watches, for the access recorded on it.
 */
@UseCase
@RequiredArgsConstructor
@CustomLog
public class HandleStatusReportUseCase {

    static final int MAX_ITEMS = 100;
    static final int MAX_BROKERS = 10_000;
    static final int MAX_PLAN_SETTINGS = 10_000;
    static final int MAX_OUTCOMES = 1_000;
    static final int MAX_ID_LENGTH = 128;
    static final int MAX_MESSAGE_LENGTH = 500;
    private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private static final IntegrationAgentState.Broker UNRESOLVED_BROKER = new IntegrationAgentState.Broker(
        null,
        null,
        null,
        null,
        null,
        null,
        null
    );
    /** The failure the agent reports when Solace refuses its token (401 or 403). */
    static final String TOKEN_REFUSED = "token-refused";

    static final String TOO_LARGE_MESSAGE = "Status report too large";
    static final String NO_INTEGRATION_MESSAGE = "Status report refused: the agent is not connected to an API integration";
    static final String STOPPED_MESSAGE = "Status sync stopped: %s";
    static final String NOT_SUPPORTED_MESSAGE = "not supported by this agent";
    static final String REJECTED_REASON = "Rejected in Solace";
    static final String REVOKED_REASON = "Revoked in Solace";
    /** A close request younger than this is completed by its own reply: the agent may still be answering it. */
    static final Duration CLOSE_REPLY_BOUND = Duration.ofSeconds(60);

    private final IntegrationCrudService integrationCrudService;
    private final SubscriptionCrudService subscriptionCrudService;
    private final ApiCrudService apiCrudService;
    private final FederatedSubscriptionStatusCrudService statusCrudService;
    private final CloseSubscriptionDomainService closeSubscriptionDomainService;
    private final TriggerNotificationDomainService triggerNotificationDomainService;
    private final ClosedByProviderAccessDomainService closedByProviderAccessDomainService;
    private final FederatedAccessProperties federatedAccessProperties;
    private final CertificateOnlyAccessNotificationDomainService certificateOnlyAccessNotificationDomainService;
    private final LeftoverAccessDomainService leftoverAccessDomainService;
    private final SelfHostedDeclarationDropDomainService selfHostedDeclarationDropDomainService;

    public Output execute(Input input) {
        if (input.integrationId() == null) {
            return Output.refused(NO_INTEGRATION_MESSAGE);
        }
        if (tooLarge(input)) {
            return Output.refused(TOO_LARGE_MESSAGE);
        }
        var integration = integrationCrudService.findApiIntegrationById(input.integrationId());
        if (integration.isEmpty()) {
            return Output.refused(NO_INTEGRATION_MESSAGE);
        }
        var reportedAt = TimeProvider.instantNow();
        var before = new AtomicReference<IntegrationAgentState>();
        var state = integrationCrudService
            .updateAgentState(input.integrationId(), stored -> {
                before.set(stored);
                return applyToState(stored, input, reportedAt);
            })
            .orElse(null);
        if (state == null) {
            return Output.refused(NO_INTEGRATION_MESSAGE);
        }
        var stopped = stoppedReason(state);
        if (stopped != null) {
            return Output.refused(STOPPED_MESSAGE.formatted(stopped));
        }
        var auditInfo = new AuditInfo(
            input.agentUser() != null ? input.agentUser().organizationId() : null,
            integration.get().environmentId(),
            new AuditActor(input.agentUser() != null ? input.agentUser().userId() : null, null, null)
        );
        certificateOnlyAccessNotificationDomainService.notifyNewHolds(integration.get(), before.get(), state, auditInfo.organizationId());
        var dropped = Objects.requireNonNullElse(state.selfHostedDeclarations(), List.<IntegrationAgentState.SelfHostedDeclaration>of())
            .stream()
            .filter(declaration -> reportedAt.equals(declaration.droppedAt()))
            .toList();
        selfHostedDeclarationDropDomainService.notifyDropped(input.integrationId(), dropped, auditInfo);
        // Outcomes first: a read that no longer finds what a listed deletion removed comes after the deletion.
        applyOutcomes(integration.get(), input.deletionOutcomes(), auditInfo);
        applyItems(integration.get(), state.recordedOrganizationId(), input.items(), auditInfo);
        return Output.applied(deletionsDue(integration.get()));
    }

    private static boolean tooLarge(Input input) {
        return (
            size(input.items()) > MAX_ITEMS ||
            brokerCount(input.brokers()) > MAX_BROKERS ||
            (input.productPlanSettings() != null && input.productPlanSettings().size() > MAX_PLAN_SETTINGS) ||
            size(input.deletionOutcomes()) > MAX_OUTCOMES ||
            input.droppedSubscriptions() > MAX_OUTCOMES
        );
    }

    private static int size(List<?> list) {
        return list != null ? list.size() : 0;
    }

    private static int brokerCount(Map<String, List<IntegrationAgentState.Broker>> brokers) {
        return brokers != null ? brokers.values().stream().mapToInt(HandleStatusReportUseCase::size).sum() : 0;
    }

    /**
     * The organization read is recorded first, so that a matching read resumes a held integration. Brokers and plan settings are
     * recorded only when the integration is neither held nor downgraded; a self-hosted declaration whose broker these brokers
     * resolve in Solace Cloud is then dropped at {@code reportedAt}.
     */
    private static IntegrationAgentState applyToState(IntegrationAgentState stored, Input input, Instant reportedAt) {
        var state = stored;
        if (stored.reportsIdentity() && input.organization() != null) {
            state = organizationRead(stored, input.organization());
        }
        if (stoppedReason(state) != null) {
            return state;
        }
        var reported = state.withBrokers(validBrokers(input.brokers())).withProductPlanSettings(validSettings(input.productPlanSettings()));
        return reported.withSelfHostedDeclarationsDropped(reported.resolvedSelfHostedDeclarations(), reportedAt);
    }

    private static IntegrationAgentState organizationRead(IntegrationAgentState stored, Organization organization) {
        if (TOKEN_REFUSED.equals(organization.failure())) {
            return stored.tokenRefusedOnOrganizationRead();
        }
        return stored.organizationRead(organization.failure() == null ? organization.id() : null);
    }

    /**
     * A broker whose service id is longer than {@link #MAX_ID_LENGTH}, or holds control characters, is stored unresolved, without
     * its ids, so that its product stays held; a product whose id is longer is not stored. A Message VPN name that is longer, or
     * holds control characters, is stored blank and the broker kept.
     */
    private static Map<String, List<IntegrationAgentState.Broker>> validBrokers(Map<String, List<IntegrationAgentState.Broker>> brokers) {
        if (brokers == null) {
            return null;
        }
        var valid = new HashMap<String, List<IntegrationAgentState.Broker>>();
        brokers.forEach((productId, productBrokers) -> {
            if (validId(productId)) {
                valid.put(productId, validProductBrokers(productBrokers));
            }
        });
        return valid;
    }

    private static List<IntegrationAgentState.Broker> validProductBrokers(List<IntegrationAgentState.Broker> productBrokers) {
        if (productBrokers == null) {
            return List.of();
        }
        return productBrokers
            .stream()
            .map(broker -> validBroker(broker) ? withValidVpnName(broker) : UNRESOLVED_BROKER)
            .toList();
    }

    private static boolean shortAndPrintable(String name) {
        return name.length() <= MAX_ID_LENGTH && !CONTROL_CHARACTER.matcher(name).find();
    }

    private static boolean validBroker(IntegrationAgentState.Broker broker) {
        return broker != null && optionalId(broker.messagingServiceId()) && optionalId(broker.cloudServiceId());
    }

    private static IntegrationAgentState.Broker withValidVpnName(IntegrationAgentState.Broker broker) {
        var name = broker.msgVpnName();
        if (name == null || shortAndPrintable(name)) {
            return broker;
        }
        return new IntegrationAgentState.Broker(
            broker.messagingServiceId(),
            broker.cloudServiceId(),
            broker.serviceState(),
            broker.basicAuth(),
            broker.managementPort(),
            broker.issueSince(),
            "",
            broker.basicAuthSource(),
            broker.basicAuthReadAt()
        );
    }

    private static Map<String, ProductPlanSetting> validSettings(Map<String, ProductPlanSetting> settings) {
        if (settings == null) {
            return null;
        }
        var valid = new HashMap<String, ProductPlanSetting>();
        settings.forEach((productId, setting) -> {
            if (validId(productId) && setting != null) {
                valid.put(productId, setting);
            }
        });
        return valid;
    }

    private static boolean optionalId(String id) {
        return id == null || shortAndPrintable(id);
    }

    private static String stoppedReason(IntegrationAgentState state) {
        if (state.held()) {
            return state.holdMessage();
        }
        if (state.downgraded()) {
            return AGENT_DOWNGRADED_MESSAGE;
        }
        if (!state.reportsIdentity()) {
            return NOT_SUPPORTED_MESSAGE;
        }
        return null;
    }

    private void applyItems(Integration.ApiIntegration integration, String organizationId, List<Item> items, AuditInfo auditInfo) {
        if (items == null) {
            return;
        }
        var seen = new HashSet<String>();
        var ignored = 0;
        for (var item : items) {
            if (
                item == null ||
                !validId(item.subscriptionId()) ||
                !seen.add(item.subscriptionId()) ||
                !applied(integration, organizationId, item, auditInfo)
            ) {
                ignored++;
            }
        }
        if (ignored > 0) {
            log.warn(
                "Status report of integration {}: {} of {} items refused, invalid, repeated or not of a subscription of this integration",
                integration.id(),
                ignored,
                items.size()
            );
        }
    }

    /** One item that cannot be applied leaves the others of the report applied; it is read again at the next sync. */
    private boolean applied(Integration.ApiIntegration integration, String organizationId, Item item, AuditInfo auditInfo) {
        try {
            return apply(integration, organizationId, item, auditInfo);
        } catch (RuntimeException e) {
            log.warn(
                "Status report of integration {}: the status of subscription {} was not applied",
                integration.id(),
                item.subscriptionId(),
                e
            );
            return false;
        }
    }

    private static boolean validId(String id) {
        return id != null && !id.isBlank() && id.length() <= MAX_ID_LENGTH;
    }

    private boolean apply(Integration.ApiIntegration integration, String organizationId, Item item, AuditInfo auditInfo) {
        var found = subscriptionOf(integration, item.subscriptionId());
        if (found.isEmpty()) {
            return false;
        }
        var subscription = found.get();
        if (!watched(subscription, item)) {
            // The agent reads the list it was last sent: an access no longer watched since then is still read once.
            log.debug(
                "Status report of integration {}: read of subscription {} ignored, its access is no longer watched",
                integration.id(),
                subscription.getId()
            );
            return true;
        }
        var now = TimeProvider.instantNow();
        var stored = statusCrudService.findBySubscriptionId(item.subscriptionId());
        var current = stored
            .orElseGet(() ->
                FederatedSubscriptionStatus.builder()
                    .subscriptionId(item.subscriptionId())
                    .integrationId(integration.id())
                    .environmentId(integration.environmentId())
                    .apiId(subscription.getApiId())
                    .build()
            )
            .toBuilder()
            .organizationId(organizationId)
            .commonName(lowerCase(subscription.getFederatedMtlsCommonName()))
            .build();
        var read = statusOf(item.state());
        if (LeftoverAccessDomainService.isFailedApproval(subscription)) {
            var failedApproval = current
                .toBuilder()
                .organizationId(LeftoverAccessDomainService.organizationOf(subscription, organizationId))
                .build();
            applyToFailedApproval(integration, subscription, stored.isPresent(), failedApproval, read, sanitize(item.message()), now);
            return true;
        }
        if (FederatedSubscriptionMetadata.closedWithAccessLeft(subscription)) {
            applyToClosedWithAccessLeft(subscription, stored.isPresent(), current, read, item, Date.from(now), auditInfo);
            return true;
        }
        if (!(subscription.isAccepted() || subscription.isPaused())) {
            return applyToClosedByProvider(subscription, current, read, sanitize(item.message()), Date.from(now), auditInfo);
        }
        if (read == null) {
            save(stored.isPresent(), current.readFailed(Date.from(now)));
            return true;
        }
        var changed = current.read(read, sanitize(item.message()), Date.from(now));
        var ended = read == FederatedSubscriptionStatus.Status.REJECTED || read == FederatedSubscriptionStatus.Status.REVOKED;
        var identified = identityConfirmed(subscription) || read == FederatedSubscriptionStatus.Status.NOT_FOUND
            ? subscription
            : confirmIdentity(subscription, item, ended);
        if (ended && !FederatedSubscriptionMetadata.has(identified, FederatedSubscriptionMetadata.ENDED_BEFORE_UPGRADE)) {
            save(stored.isPresent(), changed.toBuilder().closedByProvider(read).build());
            closeSubscriptionDomainService.closeByProvider(
                identified.getId(),
                read == FederatedSubscriptionStatus.Status.REJECTED ? REJECTED_REASON : REVOKED_REASON,
                auditInfo
            );
            return true;
        }
        if (appliedToRequestedClose(identified, stored.isPresent(), changed, read, now, auditInfo)) {
            return true;
        }
        if (!changed.needsNotification()) {
            save(stored.isPresent(), changed.notified());
            return true;
        }
        // Marked notified only once the notice is handed over: a notice that fails is sent again at the next read.
        save(stored.isPresent(), changed);
        notifyAccessIssue(identified, changed, item, auditInfo);
        statusCrudService.update(changed.notified());
        return true;
    }

    private static boolean identityConfirmed(SubscriptionEntity subscription) {
        return WatchedAccessDomainService.recordedEntryOf(subscription).filter(WatchedEntry::identityConfirmed).isPresent();
    }

    /**
     * Records the registration the access was found under. An access the provider had already ended is marked in the same write, so
     * that the subscription is never closed for it.
     */
    private SubscriptionEntity confirmIdentity(SubscriptionEntity subscription, Item item, boolean ended) {
        var entries = new HashMap<String, String>();
        entries.put(IntegrationSubscription.METADATA_REGISTRATION_ID, item.registrationId());
        entries.put(IntegrationSubscription.METADATA_IDENTITY_CONFIRMED, "true");
        if (ended) {
            entries.put(FederatedSubscriptionMetadata.ENDED_BEFORE_UPGRADE, "true");
        }
        return subscriptionCrudService.update(
            FederatedSubscriptionMetadata.with(subscriptionCrudService.get(subscription.getId()), entries)
        );
    }

    private boolean appliedToRequestedClose(
        SubscriptionEntity subscription,
        boolean stored,
        FederatedSubscriptionStatus changed,
        FederatedSubscriptionStatus.Status read,
        Instant now,
        AuditInfo auditInfo
    ) {
        var closeRequestedAt = FederatedSubscriptionMetadata.instantOf(subscription, FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT);
        if (closeRequestedAt == null) {
            return false;
        }
        var age = Duration.between(closeRequestedAt, now);
        if (read == FederatedSubscriptionStatus.Status.NOT_FOUND && identityConfirmed(subscription)) {
            // The access is gone: the close happened, its answer was lost or is still on its way.
            save(stored, changed);
            if (age.compareTo(CLOSE_REPLY_BOUND) > 0) {
                closeSubscriptionDomainService.completeRequestedClose(subscription.getId(), auditInfo);
            }
            return true;
        }
        // While the close request is within the window, the agent may still be closing the access the read shows present.
        if (age.compareTo(federatedAccessProperties.closeRequestWindow()) <= 0) {
            save(stored, changed);
            return true;
        }
        endCloseRequest(subscription);
        return false;
    }

    /**
     * A subscription closed in Gravitee only or with an old agent stays watched until its access is read missing. An access found
     * in any state but ended is flagged and audited once, and the API owner is notified once.
     */
    private void applyToClosedWithAccessLeft(
        SubscriptionEntity subscription,
        boolean stored,
        FederatedSubscriptionStatus current,
        FederatedSubscriptionStatus.Status read,
        Item item,
        Date now,
        AuditInfo auditInfo
    ) {
        if (read == null) {
            save(stored, current.readFailed(now));
            return;
        }
        var changed = current.read(read, sanitize(item.message()), now);
        switch (read) {
            case REJECTED, REVOKED -> save(stored, changed.toBuilder().liveAccessOnClosedSince(null).build());
            case NOT_FOUND -> {
                save(stored, changed.toBuilder().liveAccessOnClosedSince(null).build());
                subscriptionCrudService.update(
                    FederatedSubscriptionMetadata.with(
                        subscriptionCrudService.get(subscription.getId()),
                        Map.of(FederatedSubscriptionMetadata.ACCESS_CONFIRMED_GONE, "true")
                    )
                );
            }
            case GRANTED, APPROVED, PENDING_APPROVAL, ERROR -> {
                var live = changed;
                if (current.liveAccessOnClosedSince() == null) {
                    // A notice sent before the close does not count
                    live = changed.toBuilder().liveAccessOnClosedSince(now).notifiedStatus(null).build();
                    save(stored, live);
                    closedByProviderAccessDomainService.audit(
                        subscription,
                        live,
                        SubscriptionAuditEvent.SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED,
                        auditInfo
                    );
                } else {
                    save(stored, live);
                }
                if (live.notifiedStatus() == null) {
                    // Marked notified only once the notice is handed over: a notice that fails is sent again at the next read.
                    notifyAccessIssue(subscription, live, item, auditInfo);
                    statusCrudService.update(live.toBuilder().notifiedStatus(read).build());
                }
            }
        }
    }

    /**
     * A subscription the provider closed stays watched until it is released: an access read live or approved again is flagged and
     * audited once, and an access read missing ends the watch, nothing being left to delete. Nobody is notified.
     */
    private boolean applyToClosedByProvider(
        SubscriptionEntity subscription,
        FederatedSubscriptionStatus current,
        FederatedSubscriptionStatus.Status read,
        String message,
        Date now,
        AuditInfo auditInfo
    ) {
        if (read == null) {
            updateUnlessReleased(current.readFailed(now));
            return true;
        }
        var changed = current.read(read, message, now);
        switch (read) {
            case GRANTED, APPROVED -> {
                if (current.liveAccessOnClosedSince() == null) {
                    updateUnlessReleased(changed.toBuilder().liveAccessOnClosedSince(now).build()).ifPresent(live ->
                        closedByProviderAccessDomainService.audit(
                            subscription,
                            live,
                            SubscriptionAuditEvent.SUBSCRIPTION_LIVE_ACCESS_ON_CLOSED,
                            auditInfo
                        )
                    );
                    return true;
                }
            }
            case REJECTED, REVOKED -> changed = changed.toBuilder().liveAccessOnClosedSince(null).build();
            case NOT_FOUND -> changed = changed
                .toBuilder()
                .liveAccessOnClosedSince(null)
                .deletionState(FederatedSubscriptionStatus.DeletionState.DONE)
                .build();
            case PENDING_APPROVAL, ERROR -> {
                // Kept as read: the access is neither live nor gone.
            }
        }
        updateUnlessReleased(changed);
        return true;
    }

    /**
     * A failed approval stays watched until its subscribe can create nothing more and a read finds nothing it left: an access
     * request read is listed for deletion, then the application's mTLS registration with its credential, unless a pending,
     * accepted or paused federated mTLS subscription of the application may use it, or a closed one may still hold an access
     * there. A listed access request deletion waits for its outcome, so a deleted access is audited. The watch ends once the
     * registration is deleted, skipped by the agent, held by an accepted or paused subscription, or kept for a closed one: the
     * orphan registrations take it over then, and a deletion not done is dropped. Nobody is notified.
     */
    private void applyToFailedApproval(
        Integration.ApiIntegration integration,
        SubscriptionEntity subscription,
        boolean stored,
        FederatedSubscriptionStatus current,
        FederatedSubscriptionStatus.Status read,
        String message,
        Instant now
    ) {
        var date = Date.from(now);
        if (read == null) {
            save(stored, current.readFailed(date));
            return;
        }
        var changed = current.read(read, message, date);
        if (read != FederatedSubscriptionStatus.Status.NOT_FOUND) {
            save(stored, askedOnce(changed, DeletionKind.ACCESS_REQUEST, date));
            return;
        }
        if (changed.deletionAwaitsOutcome(DeletionKind.ACCESS_REQUEST)) {
            save(stored, changed);
            return;
        }
        // Skipped: the agent keeps the registration, as it holds access requests or is in another organization.
        var registrationLeft = changed.deletionDone(DeletionKind.REGISTRATION) || changed.deletionSkipped(DeletionKind.REGISTRATION);
        var use = registrationLeft ? RegistrationUse.NONE : leftoverAccessDomainService.registrationUse(subscription.getApplicationId());
        var keptForClosed =
            !registrationLeft &&
            use == RegistrationUse.NONE &&
            leftoverAccessDomainService.registrationKeptForClosed(integration, subscription);
        if (!registrationLeft && use == RegistrationUse.NONE && !keptForClosed) {
            save(stored, askedOnce(changed, DeletionKind.REGISTRATION, date));
            return;
        }
        // A registration that only a pending subscription uses may still hold this approval's credential: still watched.
        if (
            (registrationLeft || keptForClosed || use == RegistrationUse.HELD) &&
            leftoverAccessDomainService.subscribeOver(subscription, now)
        ) {
            save(stored, changed.watchEnded(date));
            leftoverAccessDomainService.endWatch(subscription);
            return;
        }
        save(stored, changed);
    }

    private static FederatedSubscriptionStatus askedOnce(FederatedSubscriptionStatus status, DeletionKind kind, Date now) {
        return status.deletionAskedNotDone(kind) ? status : status.deletionAsked(kind, now);
    }

    /** An API owner may release the access while the report is applied: a released access is no longer watched, so the read is dropped. */
    private Optional<FederatedSubscriptionStatus> updateUnlessReleased(FederatedSubscriptionStatus changed) {
        var latest = statusCrudService.findBySubscriptionId(changed.subscriptionId());
        if (latest.isPresent() && latest.get().releasedAt() != null) {
            return Optional.empty();
        }
        return Optional.of(statusCrudService.update(changed));
    }

    /**
     * The agent's answers to listed deletions, applied only to a listed deletion of this integration that matches field by field.
     */
    private void applyOutcomes(Integration.ApiIntegration integration, List<DeletionOutcome> outcomes, AuditInfo auditInfo) {
        if (outcomes == null) {
            return;
        }
        var now = Date.from(TimeProvider.instantNow());
        var ignored = 0;
        for (var outcome : outcomes) {
            if (!applyOutcome(integration, outcome, now, auditInfo)) {
                ignored++;
            }
        }
        if (ignored > 0) {
            log.warn("Status report of integration {}: {} of {} deletion outcomes ignored", integration.id(), ignored, outcomes.size());
        }
    }

    private boolean applyOutcome(Integration.ApiIntegration integration, DeletionOutcome outcome, Date now, AuditInfo auditInfo) {
        if (outcome == null || outcome.result() == null || !validId(outcome.subscriptionId())) {
            return false;
        }
        var listed = statusCrudService
            .findBySubscriptionId(outcome.subscriptionId())
            .filter(status -> integration.id().equals(status.integrationId()))
            .filter(status -> status.deletionState() == FederatedSubscriptionStatus.DeletionState.LISTED);
        if (listed.isEmpty()) {
            return false;
        }
        SubscriptionEntity subscription;
        try {
            subscription = subscriptionCrudService.get(outcome.subscriptionId());
        } catch (SubscriptionNotFoundException e) {
            return false;
        }
        var leftover = LeftoverAccessDomainService.deletionOf(subscription, listed.get());
        var expected = leftover.orElseGet(() -> ClosedByProviderAccessDomainService.deletionOf(subscription, listed.get()));
        if (!expected.equals(outcome.deletion())) {
            return false;
        }
        var answered = statusCrudService.update(listed.get().deletionAnswered(outcome.result(), now));
        if (outcome.result() != FederatedSubscriptionStatus.DeletionOutcome.DELETED) {
            return true;
        }
        if (leftover.isPresent()) {
            closedByProviderAccessDomainService.audit(
                subscription,
                expected,
                SubscriptionAuditEvent.SUBSCRIPTION_ACCESS_DELETED,
                auditInfo
            );
        } else {
            closedByProviderAccessDomainService.audit(
                subscription,
                answered,
                SubscriptionAuditEvent.SUBSCRIPTION_ACCESS_DELETED,
                auditInfo
            );
        }
        return true;
    }

    private boolean deletionsDue(Integration.ApiIntegration integration) {
        var now = TimeProvider.instantNow();
        var released = statusCrudService
            .findClosedByProviderNotDeleted(integration.id())
            .stream()
            .anyMatch(status -> status.deletionDue(now) && status.deletionKind() != DeletionKind.REGISTRATION);
        return released || !leftoverAccessDomainService.dueDeletions(integration, now).isEmpty();
    }

    private void save(boolean stored, FederatedSubscriptionStatus status) {
        if (stored) {
            statusCrudService.update(status);
        } else {
            statusCrudService.create(status);
        }
    }

    private static String lowerCase(String commonName) {
        return commonName != null ? commonName.toLowerCase(Locale.ROOT) : null;
    }

    /**
     * A close request older than the window while the access is still read present: the close did not happen. Removed only when
     * no new request replaced it meanwhile; the subscription stays as it was and nobody is notified.
     */
    private void endCloseRequest(SubscriptionEntity read) {
        FederatedSubscriptionMetadata.withoutUnchanged(
            read,
            subscriptionCrudService.get(read.getId()),
            FederatedSubscriptionMetadata.CLOSE_REQUESTED_AT
        ).ifPresent(subscriptionCrudService::update);
    }

    private void notifyAccessIssue(SubscriptionEntity subscription, FederatedSubscriptionStatus status, Item item, AuditInfo auditInfo) {
        triggerNotificationDomainService.triggerApiNotificationToPrimaryOwner(
            auditInfo.organizationId(),
            auditInfo.environmentId(),
            new FederatedSubscriptionAccessIssueApiHookContext(
                subscription.getApiId(),
                subscription.getApplicationId(),
                subscription.getPlanId(),
                subscription.getId(),
                status.status().name(),
                status.message(),
                item.registrationId(),
                item.accessRequestId()
            )
        );
    }

    /** The subscription of one of the integration's APIs, in its environment. */
    private Optional<SubscriptionEntity> subscriptionOf(Integration.ApiIntegration integration, String subscriptionId) {
        SubscriptionEntity subscription;
        try {
            subscription = subscriptionCrudService.get(subscriptionId);
        } catch (SubscriptionNotFoundException e) {
            return Optional.empty();
        }
        if (!integration.environmentId().equals(subscription.getEnvironmentId())) {
            return Optional.empty();
        }
        var ofIntegration = apiCrudService
            .findById(subscription.getApiId())
            .flatMap(FederatedSubscriptionsClosureDomainService::integrationIdOf)
            .filter(integration.id()::equals)
            .isPresent();
        return ofIntegration ? Optional.of(subscription) : Optional.empty();
    }

    /** Whether the access read is the one watched on the subscription now. */
    private boolean watched(SubscriptionEntity subscription, Item item) {
        if (LeftoverAccessDomainService.isFailedApproval(subscription)) {
            return LeftoverAccessDomainService.readsFailedApproval(subscription, item.accessRequestId());
        }
        var watched = WatchedAccessDomainService.watchedEntryOf(subscription);
        if (
            watched
                .or(() -> WatchedAccessDomainService.recordedEntryOf(subscription))
                .filter(entry -> readsAccess(entry, item))
                .isEmpty()
        ) {
            return false;
        }
        return (
            watched.isPresent() ||
            (subscription.getStatus() == SubscriptionEntity.Status.CLOSED &&
                statusCrudService
                    .findBySubscriptionId(subscription.getId())
                    .filter(FederatedSubscriptionStatus::closedByProviderAndWatched)
                    .isPresent())
        );
    }

    private static boolean readsAccess(WatchedEntry entry, Item item) {
        return WatchedAccessDomainService.readsRecordedAccess(entry, item.registrationId(), item.accessRequestId());
    }

    /** Null for a read that failed or that the agent could not interpret. */
    private static FederatedSubscriptionStatus.Status statusOf(ProviderState state) {
        if (state == null) {
            return null;
        }
        return switch (state) {
            case LIVE -> FederatedSubscriptionStatus.Status.GRANTED;
            case APPROVED -> FederatedSubscriptionStatus.Status.APPROVED;
            case PENDING_APPROVAL -> FederatedSubscriptionStatus.Status.PENDING_APPROVAL;
            case ERROR -> FederatedSubscriptionStatus.Status.ERROR;
            case NOT_FOUND -> FederatedSubscriptionStatus.Status.NOT_FOUND;
            case REJECTED -> FederatedSubscriptionStatus.Status.REJECTED;
            case REVOKED -> FederatedSubscriptionStatus.Status.REVOKED;
            case READ_FAILED, UNKNOWN -> null;
        };
    }

    /** The provider's text, without control characters and at most {@link #MAX_MESSAGE_LENGTH} characters. */
    static String sanitize(String message) {
        if (message == null) {
            return null;
        }
        var cleaned = message.replaceAll("\\p{Cntrl}", "");
        return cleaned.length() > MAX_MESSAGE_LENGTH ? cleaned.substring(0, MAX_MESSAGE_LENGTH) : cleaned;
    }

    public enum ProviderState {
        PENDING_APPROVAL,
        APPROVED,
        LIVE,
        ERROR,
        REJECTED,
        REVOKED,
        NOT_FOUND,
        READ_FAILED,
        UNKNOWN,
    }

    public record Organization(String id, String failure) {}

    public record Item(String subscriptionId, String registrationId, String accessRequestId, ProviderState state, String message) {}

    /**
     * @param organization the organization read of the report, null when it carries none
     * @param brokers the brokers read per provider product id, null when the report carries none
     * @param productPlanSettings the plan settings per provider product id, null when the report carries none
     * @param deletionOutcomes the agent's answers to the deletions listed to it, null when the report carries none
     * @param droppedSubscriptions how many dropped subscription ids the report carries
     * @param agentUser the user of the agent's token
     */
    public record Input(
        String integrationId,
        Organization organization,
        List<Item> items,
        Map<String, List<IntegrationAgentState.Broker>> brokers,
        Map<String, ProductPlanSetting> productPlanSettings,
        List<DeletionOutcome> deletionOutcomes,
        int droppedSubscriptions,
        AgentUser agentUser
    ) {}

    /** The organization and user of the agent's token, who the audits of a report name. */
    public record AgentUser(String organizationId, String userId) {}

    /**
     * @param deletion the deletion the agent answers, as listed to it
     * @param result null for a result APIM does not know
     */
    public record DeletionOutcome(
        ClosedByProviderAccessDomainService.Deletion deletion,
        FederatedSubscriptionStatus.DeletionOutcome result
    ) {
        String subscriptionId() {
            return deletion != null ? deletion.subscriptionId() : null;
        }
    }

    /**
     * @param refusal why the report was refused, null when it was applied
     * @param deletionsDue whether released accesses of the integration are to be listed to the agent for deletion
     */
    public record Output(String refusal, boolean deletionsDue) {
        static Output applied(boolean deletionsDue) {
            return new Output(null, deletionsDue);
        }

        static Output refused(String refusal) {
            return new Output(Objects.requireNonNull(refusal), false);
        }
    }
}
