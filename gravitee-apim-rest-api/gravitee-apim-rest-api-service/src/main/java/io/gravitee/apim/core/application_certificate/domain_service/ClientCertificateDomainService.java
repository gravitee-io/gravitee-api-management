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
     * Creates a new client certificate and syncs active mTLS subscriptions once, after every write.
     * <p>
     * When {@code currentCertificateEndsAt} is given, every active certificate of the application ends on that date: the
     * grace period during which they are accepted along with the new one. A certificate that already ends earlier keeps
     * its end date. The date is checked before anything is written, and the active certificates are ended before the new
     * one is created, so a creation that fails can be posted again. Without an active certificate the date is ignored.
     *
     * @param applicationId the application ID
     * @param certificate the certificate to create (pre-validated and enriched)
     * @param currentCertificateEndsAt the end date of the active certificates, or null to leave them unchanged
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
