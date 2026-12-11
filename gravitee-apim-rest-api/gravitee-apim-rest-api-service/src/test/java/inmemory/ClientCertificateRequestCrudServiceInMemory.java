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
package inmemory;

import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

public class ClientCertificateRequestCrudServiceInMemory
    implements ClientCertificateRequestCrudService, InMemoryAlternative<ClientCertificateRequest> {

    final ArrayList<ClientCertificateRequest> storage = new ArrayList<>();

    /** Refuses a second request for an application, as the unique index and constraint do. */
    @Override
    public ClientCertificateRequest create(ClientCertificateRequest request) {
        if (storage.stream().anyMatch(stored -> stored.getApplicationId().equals(request.getApplicationId()))) {
            throw new TechnicalDomainException("Application " + request.getApplicationId() + " already has a request");
        }
        storage.add(request);
        return request;
    }

    @Override
    public Optional<ClientCertificateRequest> findById(String id) {
        return storage
            .stream()
            .filter(request -> id.equals(request.getId()))
            .findFirst();
    }

    @Override
    public Optional<ClientCertificateRequest> findByApplicationId(String applicationId) {
        return storage
            .stream()
            .filter(request -> applicationId.equals(request.getApplicationId()))
            .findFirst();
    }

    @Override
    public ClientCertificateRequest update(ClientCertificateRequest request) {
        for (int i = 0; i < storage.size(); i++) {
            if (storage.get(i).getId().equals(request.getId())) {
                storage.set(i, request);
                return request;
            }
        }
        throw new TechnicalDomainException("Request " + request.getId() + " not found");
    }

    @Override
    public void deleteByApplicationId(String applicationId) {
        storage.removeIf(request -> applicationId.equals(request.getApplicationId()));
    }

    @Override
    public void initWith(List<ClientCertificateRequest> items) {
        storage.clear();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<ClientCertificateRequest> storage() {
        return Collections.unmodifiableList(storage);
    }
}
