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
package io.gravitee.apim.core.application_certificate.model;

import java.util.Date;

/**
 * Domain model for client certificate.
 *
 * @author GraviteeSource Team
 */
public record ClientCertificate(
    String id,
    String crossId,
    String applicationId,
    String name,
    Date startsAt,
    Date endsAt,
    Date createdAt,
    Date updatedAt,
    String certificate,
    Date certificateExpiration,
    String subject,
    String issuer,
    String fingerprint,
    String environmentId,
    ClientCertificateStatus status,
    /** Lead day, such as 90, 45, or 30, for which Certificate Expiry was last sent. Null when none has been sent. */
    Integer daysToExpirationOnLastNotification
) {
    /** Callers that predate the expiry marker. A new certificate has not been notified. */
    public ClientCertificate(
        String id,
        String crossId,
        String applicationId,
        String name,
        Date startsAt,
        Date endsAt,
        Date createdAt,
        Date updatedAt,
        String certificate,
        Date certificateExpiration,
        String subject,
        String issuer,
        String fingerprint,
        String environmentId,
        ClientCertificateStatus status
    ) {
        this(
            id,
            crossId,
            applicationId,
            name,
            startsAt,
            endsAt,
            createdAt,
            updatedAt,
            certificate,
            certificateExpiration,
            subject,
            issuer,
            fingerprint,
            environmentId,
            status,
            null
        );
    }

    /** For create: only the fields the caller controls */
    public ClientCertificate(String name, String certificate, Date startsAt, Date endsAt) {
        this(null, null, null, name, startsAt, endsAt, null, null, certificate, null, null, null, null, null, null, null);
    }

    /** For update: only name and date bounds */
    public ClientCertificate(String name, Date startsAt, Date endsAt) {
        this(null, null, null, name, startsAt, endsAt, null, null, null, null, null, null, null, null, null, null);
    }

    /**
     * Copy constructor
     */
    public ClientCertificate(ClientCertificate other) {
        this(
            other.id,
            other.crossId,
            other.applicationId,
            other.name,
            other.startsAt,
            other.endsAt,
            other.createdAt,
            other.updatedAt,
            other.certificate,
            other.certificateExpiration,
            other.subject,
            other.issuer,
            other.fingerprint,
            other.environmentId,
            other.status,
            other.daysToExpirationOnLastNotification
        );
    }

    public ClientCertificate withDaysToExpirationOnLastNotification(Integer daysToExpirationOnLastNotification) {
        return new ClientCertificate(
            id,
            crossId,
            applicationId,
            name,
            startsAt,
            endsAt,
            createdAt,
            updatedAt,
            certificate,
            certificateExpiration,
            subject,
            issuer,
            fingerprint,
            environmentId,
            status,
            daysToExpirationOnLastNotification
        );
    }

    /**
     * Date shown for this certificate: the earlier of the certificate's not-after date and the configured end date.
     */
    public Date notificationExpiry() {
        if (certificateExpiration == null) {
            return endsAt;
        }
        if (endsAt == null || !endsAt.before(certificateExpiration)) {
            return certificateExpiration;
        }
        return endsAt;
    }
}
