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
package io.gravitee.repository.mongodb.management;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import io.gravitee.repository.management.model.ClientCertificateRequest;
import io.gravitee.repository.mongodb.management.internal.clientcertificaterequest.ClientCertificateRequestMongoRepository;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * @author GraviteeSource Team
 */
@CustomLog
@Component
@RequiredArgsConstructor
public class MongoClientCertificateRequestRepository implements ClientCertificateRequestRepository {

    private final ClientCertificateRequestMongoRepository internalRepository;
    private final GraviteeMapper mapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Set<ClientCertificateRequest> findAll() throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.findAll()");
        try {
            return internalRepository.findAll().stream().map(mapper::map).collect(Collectors.toSet());
        } catch (Exception e) {
            throw new TechnicalException("Failed to find all client certificate requests", e);
        }
    }

    @Override
    public Optional<ClientCertificateRequest> findById(String id) throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.findById({})", id);
        try {
            return internalRepository.findById(id).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find client certificate request " + id, e);
        }
    }

    @Override
    public ClientCertificateRequest create(ClientCertificateRequest item) throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.create({})", item.getId());
        try {
            return mapper.map(internalRepository.insert(mapper.map(item)));
        } catch (Exception e) {
            throw new TechnicalException("Failed to create client certificate request " + item.getId(), e);
        }
    }

    /** A conditional replace rather than {@code save()}, which would re-insert a request deleted meanwhile. */
    @Override
    public ClientCertificateRequest update(ClientCertificateRequest item) throws TechnicalException {
        if (item == null) {
            throw new IllegalStateException("Unable to update a null client certificate request");
        }
        log.debug("MongoClientCertificateRequestRepository.update({})", item.getId());
        Optional<ClientCertificateRequest> replaced;
        try {
            replaced = Optional.ofNullable(
                mongoTemplate.findAndReplace(
                    Query.query(Criteria.where("_id").is(item.getId())),
                    mapper.map(item),
                    FindAndReplaceOptions.options().returnNew()
                )
            ).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to update client certificate request " + item.getId(), e);
        }
        return replaced.orElseThrow(() -> new IllegalStateException("No client certificate request found with id [" + item.getId() + "]"));
    }

    @Override
    public void delete(String id) throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.delete({})", id);
        try {
            internalRepository.deleteById(id);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete client certificate request " + id, e);
        }
    }

    @Override
    public Optional<ClientCertificateRequest> findByApplicationId(String applicationId) throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.findByApplicationId({})", applicationId);
        try {
            return internalRepository.findByApplicationId(applicationId).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the client certificate request of application " + applicationId, e);
        }
    }

    @Override
    public void deleteByApplicationId(String applicationId) throws TechnicalException {
        log.debug("MongoClientCertificateRequestRepository.deleteByApplicationId({})", applicationId);
        try {
            internalRepository.deleteByApplicationId(applicationId);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete the client certificate request of application " + applicationId, e);
        }
    }
}
