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

import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.federated_subscription_status.use_case.GetFederatedSubscriptionAccessUseCase;
import io.gravitee.rest.api.management.v2.rest.model.FederatedAccessStatus;
import io.gravitee.rest.api.management.v2.rest.model.Subscription;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionFederatedAccess;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionFederatedCertificate;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionStatus;
import io.gravitee.rest.api.management.v2.rest.model.SubscriptionUnavailableFact;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;

/** Sets on a subscription what it shows of its federated access. */
public final class FederatedSubscriptionAccessMapper {

    private FederatedSubscriptionAccessMapper() {}

    public static void fill(Subscription subscription, GetFederatedSubscriptionAccessUseCase.Output output) {
        var status = output.statuses().get(subscription.getId());
        if (showsAccess(status)) {
            subscription.setProviderAccess(access(status, output.readAt(), output.approvalWaitBound()));
        } else if (subscription.getStatus() == SubscriptionStatus.ACCEPTED && subscription.getFederatedMtlsCommonName() != null) {
            // An accepted mTLS access with nothing read yet
            subscription.setProviderAccess(new SubscriptionFederatedAccess().status(FederatedAccessStatus.UNKNOWN));
        }
        var certificates = output.certificates().get(subscription.getId());
        if (certificates != null) {
            subscription.setFederatedCertificates(certificates.stream().map(FederatedSubscriptionAccessMapper::certificate).toList());
        } else {
            certificatesUnavailable(subscription);
        }
    }

    /** Says that nothing of the federated access could be read. */
    public static void unavailable(Subscription subscription) {
        subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.PROVIDER_ACCESS);
        certificatesUnavailable(subscription);
    }

    /** Only an mTLS subscription has certificates to show. */
    private static void certificatesUnavailable(Subscription subscription) {
        if (subscription.getFederatedMtlsCommonName() != null) {
            subscription.addUnavailableFactsItem(SubscriptionUnavailableFact.FEDERATED_CERTIFICATES);
        }
    }

    static SubscriptionFederatedAccess access(FederatedSubscriptionStatus status, Instant now, Duration approvalWaitBound) {
        var lastKnown = status.status() != null ? FederatedAccessStatus.fromValue(status.status().name()) : null;
        return new SubscriptionFederatedAccess()
            .status(status.unknown() ? FederatedAccessStatus.UNKNOWN : lastKnown)
            .lastKnownStatus(lastKnown)
            .message(status.message())
            .statusSince(dateTime(status.statusSince()))
            .lastReadAt(dateTime(status.lastReadAt()))
            .unreadableSince(dateTime(status.unreadableSince()))
            .approvalOverdue(status.approvalOverdue(now, approvalWaitBound))
            .closedBySolace(
                status.closedByProvider() != null
                    ? SubscriptionFederatedAccess.ClosedBySolaceEnum.fromValue(status.closedByProvider().name())
                    : null
            )
            .liveAccessOnClosedSince(dateTime(status.liveAccessOnClosedSince()))
            .releasedAt(dateTime(status.releasedAt()))
            .deletionState(deletionState(status))
            .deletionLastOutcome(
                status.deletionLastOutcome() != null && !registrationDeletion(status)
                    ? SubscriptionFederatedAccess.DeletionLastOutcomeEnum.fromValue(status.deletionLastOutcome().name())
                    : null
            );
    }

    /** Whether there is an access to show: one read, or one with a deletion. A registration deletion alone shows none. */
    private static boolean showsAccess(FederatedSubscriptionStatus status) {
        return status != null && (status.status() != null || !registrationDeletion(status));
    }

    /**
     * The deletion of the access. An access released, or read gone after the provider closed it, carries the registration deletion
     * only once its own deletion is done; how it ended, deleted by the agent or read gone, is no longer known.
     */
    private static SubscriptionFederatedAccess.DeletionStateEnum deletionState(FederatedSubscriptionStatus status) {
        if (registrationDeletion(status)) {
            return status.releasedAt() != null || status.closedByProvider() != null
                ? SubscriptionFederatedAccess.DeletionStateEnum.DONE
                : null;
        }
        return status.deletionState() != null
            ? SubscriptionFederatedAccess.DeletionStateEnum.fromValue(status.deletionState().name())
            : null;
    }

    /** The deletion shown is the access's: the deletion of the application's registration is not. */
    private static boolean registrationDeletion(FederatedSubscriptionStatus status) {
        return status.deletionKind() == FederatedSubscriptionStatus.DeletionKind.REGISTRATION;
    }

    static SubscriptionFederatedCertificate certificate(FederatedMtlsCertificate certificate) {
        return new SubscriptionFederatedCertificate()
            .subject(certificate.subject())
            .issuer(certificate.issuer())
            .notBefore(dateTime(certificate.notBefore()))
            .notAfter(dateTime(certificate.notAfter()));
    }

    private static OffsetDateTime dateTime(Date date) {
        return date != null ? date.toInstant().atOffset(ZoneOffset.UTC) : null;
    }
}
