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
import java.util.Date;

/**
 * Domain service for managing client certificates and syncing mTLS subscriptions.
 *
 * @author GraviteeSource Team
 */
public interface ClientCertificateDomainService {
    /**
     * Creates a new client certificate for the given application and syncs active mTLS subscriptions.
     *
     * @param applicationId the application ID
     * @param certificate the certificate to create (pre-validated and enriched)
     * @return the persisted certificate
     */
    ClientCertificate create(String applicationId, ClientCertificate certificate);

    /**
     * Creates a new client certificate and, when {@code currentCertificateEndsAt} is given, ends the application's
     * current certificate (the most recent active one) on that date: the grace period during which both are accepted.
     * The current certificate is ended first, so an end date it refuses leaves nothing written. Active mTLS
     * subscriptions are synced once, after both writes. Without an end date, or without an active certificate, this is
     * {@link #create(String, ClientCertificate)}.
     *
     * @param applicationId the application ID
     * @param certificate the certificate to create (pre-validated and enriched)
     * @param currentCertificateEndsAt the end date of the current certificate, or null to leave it unchanged
     * @return the persisted certificate
     */
    ClientCertificate create(String applicationId, ClientCertificate certificate, Date currentCertificateEndsAt);

    /**
     * Updates an existing client certificate and syncs active mTLS subscriptions.
     *
     * @param certificateId the certificate ID to update
     * @param certificate the certificate data to apply
     * @return the updated certificate
     */
    ClientCertificate update(String certificateId, ClientCertificate certificate);

    /**
     * Deletes a client certificate and syncs active mTLS subscriptions.
     *
     * @param applicationId the application ID (used for validation and sync)
     * @param certificateId the certificate ID to delete
     */
    void delete(String applicationId, String certificateId);
}
