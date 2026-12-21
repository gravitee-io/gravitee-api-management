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
import io.gravitee.repository.management.api.FederatedSubscriptionStatusRepository;
import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import io.gravitee.repository.mongodb.management.internal.federatedsubscriptionstatus.FederatedSubscriptionStatusMongoRepository;
import io.gravitee.repository.mongodb.management.internal.model.FederatedSubscriptionStatusMongo;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import java.util.Collection;
import java.util.List;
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
public class MongoFederatedSubscriptionStatusRepository implements FederatedSubscriptionStatusRepository {

    private final FederatedSubscriptionStatusMongoRepository internalRepository;
    private final GraviteeMapper mapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Set<FederatedSubscriptionStatus> findAll() throws TechnicalException {
        try {
            return internalRepository.findAll().stream().map(mapper::map).collect(Collectors.toSet());
        } catch (Exception e) {
            throw new TechnicalException("Failed to find all federated subscription statuses", e);
        }
    }

    @Override
    public Optional<FederatedSubscriptionStatus> findById(String id) throws TechnicalException {
        try {
            return internalRepository.findById(id).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find federated subscription status " + id, e);
        }
    }

    @Override
    public FederatedSubscriptionStatus create(FederatedSubscriptionStatus item) throws TechnicalException {
        log.debug("MongoFederatedSubscriptionStatusRepository.create({})", item.getId());
        try {
            return mapper.map(internalRepository.insert(mapper.map(item)));
        } catch (Exception e) {
            throw new TechnicalException("Failed to create federated subscription status " + item.getId(), e);
        }
    }

    /** A conditional replace rather than {@code save()}, which would re-insert a status deleted meanwhile. */
    @Override
    public FederatedSubscriptionStatus update(FederatedSubscriptionStatus item) throws TechnicalException {
        if (item == null) {
            throw new IllegalStateException("Unable to update a null federated subscription status");
        }
        log.debug("MongoFederatedSubscriptionStatusRepository.update({})", item.getId());
        Optional<FederatedSubscriptionStatus> replaced;
        try {
            replaced = Optional.ofNullable(
                mongoTemplate.findAndReplace(
                    Query.query(Criteria.where("_id").is(item.getId())),
                    mapper.map(item),
                    FindAndReplaceOptions.options().returnNew()
                )
            ).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to update federated subscription status " + item.getId(), e);
        }
        return replaced.orElseThrow(() ->
            new IllegalStateException("No federated subscription status found with id [" + item.getId() + "]")
        );
    }

    @Override
    public void delete(String id) throws TechnicalException {
        try {
            internalRepository.deleteById(id);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete federated subscription status " + id, e);
        }
    }

    @Override
    public long countByIntegrationIdAndConsecutiveReadFailuresAtLeast(String integrationId, int failures) throws TechnicalException {
        try {
            return internalRepository.countByIntegrationIdAndConsecutiveReadFailuresGreaterThanEqual(integrationId, failures);
        } catch (Exception e) {
            throw new TechnicalException("Failed to count the failing status reads of integration " + integrationId, e);
        }
    }

    @Override
    public boolean existsByOrganizationIdAndCommonNameAndStatusNot(String organizationId, String commonName, String status)
        throws TechnicalException {
        try {
            return internalRepository.existsByOrganizationIdAndCommonNameAndStatusNot(organizationId, commonName, status);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the statuses of a common name in organization " + organizationId, e);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIds(Collection<String> ids) throws TechnicalException {
        try {
            return internalRepository.findAllById(ids).stream().map(mapper::map).toList();
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the federated subscription statuses of subscriptions " + ids, e);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(
        String integrationId,
        String deletionState
    ) throws TechnicalException {
        try {
            return internalRepository
                .findAllByIntegrationIdAndClosedByProviderNotNullAndDeletionStateNot(integrationId, deletionState)
                .stream()
                .map(mapper::map)
                .toList();
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the accesses closed by the provider of integration " + integrationId, e);
        }
    }

    @Override
    public List<FederatedSubscriptionStatus> findAllByIntegrationIdAndDeletionStateIn(
        String integrationId,
        Collection<String> deletionStates
    ) throws TechnicalException {
        try {
            return internalRepository
                .findAllByIntegrationIdAndDeletionStateIn(integrationId, deletionStates)
                .stream()
                .map(mapper::map)
                .toList();
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the accesses of integration " + integrationId + " by deletion state", e);
        }
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        log.debug("MongoFederatedSubscriptionStatusRepository.deleteByEnvironmentId({})", environmentId);
        try {
            mongoTemplate.remove(Query.query(Criteria.where("environmentId").is(environmentId)), FederatedSubscriptionStatusMongo.class);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete the federated subscription statuses of environment " + environmentId, e);
        }
    }
}
