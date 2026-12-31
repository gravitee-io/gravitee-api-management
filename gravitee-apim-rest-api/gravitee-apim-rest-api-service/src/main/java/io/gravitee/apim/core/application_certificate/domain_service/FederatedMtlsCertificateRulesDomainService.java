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
package io.gravitee.apim.core.application_certificate.domain_service;

import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.audit.model.AuditInfo;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Applies {@link io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateRules} to an application,
 * with the CN reservations of its Solace organizations.
 */
public interface FederatedMtlsCertificateRulesDomainService {
    /**
     * Refuses a subscription to a federated mTLS plan when the application's certificates break a rule, or when their
     * CN is reserved by another application.
     *
     * The CN must be free in the Solace organization of the plan's integration; the application holding it is named only
     * when the caller can see that application.
     *
     * @param caller who subscribes; null names no other application
     * @return the application's CN, to record on the subscription; empty for any plan but a federated mTLS one
     * @throws io.gravitee.apim.core.exception.ValidationDomainException naming the broken rules and the CNs found
     */
    Optional<String> checkSubscribe(String planId, String applicationId, AuditInfo caller);

    /**
     * The certificate flag of a subscription of the application to the plan, empty for any plan but a federated mTLS
     * one. Once the application's federated mTLS subscriptions record a CN, only certificates with that CN count.
     */
    Optional<FederatedMtlsCertificateFlag> certificateFlag(String planId, String applicationId);

    /**
     * The certificate flag shown on a single subscription read, to the API owner and the application owner alike;
     * subscription lists do not carry it. Empty unless the subscription is pending, accepted or paused. The flag is advisory, so a failure computing it leaves
     * the subscription readable and returns empty.
     *
     * @param status the subscription status name
     */
    default Optional<FederatedMtlsCertificateFlag> subscriptionCertificateFlag(
        String subscriptionId,
        String status,
        String planId,
        String applicationId
    ) {
        return subscriptionCertificateFlag(subscriptionId, status, planId, applicationId, () -> {});
    }

    /**
     * Same, for a caller that says when the flag is unknown.
     *
     * @param onUnavailable run when computing the flag failed: the empty result then does not mean there is no flag
     */
    Optional<FederatedMtlsCertificateFlag> subscriptionCertificateFlag(
        String subscriptionId,
        String status,
        String planId,
        String applicationId,
        Runnable onUnavailable
    );

    /**
     * Whether one of the application's certificates is within its X.509 validity, counting only certificates with the
     * recorded CN once one is recorded. When none is, the broker refuses the application, so nothing is sent to
     * Solace for it at approval.
     */
    boolean hasValidCertificate(String applicationId);

    /** The application's certificates with this CN that are active or scheduled in Gravitee, as a federated mTLS subscription shows them. */
    List<FederatedMtlsCertificate> certificatesOf(String applicationId, String commonName);

    /** Keeps the X.509 expiry of written certificates on the application's CN reservations with the same CN. */
    void recordCertificates(String applicationId, Collection<ClientCertificate> written);

    /**
     * The warning for the deletion of this certificate while another one with the same CN stays active: the broker only
     * sees the CN, so it still accepts the deleted one. Empty when the application has no pending, accepted or paused
     * federated mTLS subscription, or when the warning cannot be computed: it is advisory and never blocks a deletion.
     */
    Optional<String> deletionWarning(ClientCertificate deleted);

    /**
     * Rules broken by a certificate write, empty when the application has no pending, accepted or paused
     * federated mTLS subscription. The application's CN is the one recorded on those subscriptions.
     *
     * @param before the application's certificates before the write
     * @param after the application's certificates after the write, written ones included
     * @param created the certificates the write creates
     * @param redated the certificates the write re-dates
     */
    List<String> writeViolations(
        String applicationId,
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> created,
        Collection<ClientCertificate> redated
    );
}
