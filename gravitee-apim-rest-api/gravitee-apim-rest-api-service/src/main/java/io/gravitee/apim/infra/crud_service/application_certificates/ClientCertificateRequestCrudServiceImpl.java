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
package io.gravitee.apim.infra.crud_service.application_certificates;

import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.infra.adapter.ClientCertificateRequestAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

@CustomLog
@Component
public class ClientCertificateRequestCrudServiceImpl implements ClientCertificateRequestCrudService {

    private final ClientCertificateRequestRepository clientCertificateRequestRepository;

    public ClientCertificateRequestCrudServiceImpl(@Lazy ClientCertificateRequestRepository clientCertificateRequestRepository) {
        this.clientCertificateRequestRepository = clientCertificateRequestRepository;
    }

    @Override
    public ClientCertificateRequest create(ClientCertificateRequest request) {
        try {
            log.debug("Create client certificate request for application: {}", request.getApplicationId());
            var created = clientCertificateRequestRepository.create(ClientCertificateRequestAdapter.INSTANCE.toRepo(request));
            return ClientCertificateRequestAdapter.INSTANCE.toDomain(created);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while creating the client certificate request of application " + request.getApplicationId(),
                e
            );
        }
    }

    @Override
    public Optional<ClientCertificateRequest> findById(String id) {
        try {
            log.debug("Find client certificate request: {}", id);
            return clientCertificateRequestRepository.findById(id).map(ClientCertificateRequestAdapter.INSTANCE::toDomain);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException("An error occurred while finding the client certificate request " + id, e);
        }
    }

    @Override
    public Optional<ClientCertificateRequest> findByApplicationId(String applicationId) {
        try {
            log.debug("Find client certificate request of application: {}", applicationId);
            return clientCertificateRequestRepository
                .findByApplicationId(applicationId)
                .map(ClientCertificateRequestAdapter.INSTANCE::toDomain);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while finding the client certificate request of application " + applicationId,
                e
            );
        }
    }

    @Override
    public ClientCertificateRequest update(ClientCertificateRequest request) {
        try {
            log.debug("Update client certificate request of application: {}", request.getApplicationId());
            var updated = clientCertificateRequestRepository.update(ClientCertificateRequestAdapter.INSTANCE.toRepo(request));
            return ClientCertificateRequestAdapter.INSTANCE.toDomain(updated);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while updating the client certificate request of application " + request.getApplicationId(),
                e
            );
        }
    }

    @Override
    public void deleteByApplicationId(String applicationId) {
        try {
            log.debug("Delete client certificate request of application: {}", applicationId);
            clientCertificateRequestRepository.deleteByApplicationId(applicationId);
        } catch (TechnicalException e) {
            throw new TechnicalDomainException(
                "An error occurred while deleting the client certificate request of application " + applicationId,
                e
            );
        }
    }
}
