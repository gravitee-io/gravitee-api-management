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
import io.gravitee.repository.management.api.CnReservationRepository;
import io.gravitee.repository.management.model.CnReservation;
import io.gravitee.repository.mongodb.management.internal.cnreservation.CnReservationMongoRepository;
import io.gravitee.repository.mongodb.management.internal.model.CnReservationMongo;
import io.gravitee.repository.mongodb.management.mapper.GraviteeMapper;
import java.util.Date;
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
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * The unique index on (organizationId, commonNameKey) makes {@link #create(CnReservation)} the atomic take.
 *
 * @author GraviteeSource Team
 */
@CustomLog
@Component
@RequiredArgsConstructor
public class MongoCnReservationRepository implements CnReservationRepository {

    private static final String ID = "_id";
    private static final String LATEST_CERTIFICATE_EXPIRY = "latestCertificateExpiry";
    private static final String UPDATED_AT = "updatedAt";
    private static final String SENT = "sent";
    private static final String APPROVAL_IN_FLIGHT_UNTIL = "approvalInFlightUntil";

    private final CnReservationMongoRepository internalRepository;
    private final GraviteeMapper mapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public Set<CnReservation> findAll() throws TechnicalException {
        log.debug("MongoCnReservationRepository.findAll()");
        try {
            return internalRepository.findAll().stream().map(mapper::map).collect(Collectors.toSet());
        } catch (Exception e) {
            throw new TechnicalException("Failed to find all CN reservations", e);
        }
    }

    @Override
    public Optional<CnReservation> findById(String id) throws TechnicalException {
        log.debug("MongoCnReservationRepository.findById({})", id);
        try {
            return internalRepository.findById(id).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find CN reservation " + id, e);
        }
    }

    @Override
    public CnReservation create(CnReservation item) throws TechnicalException {
        log.debug("MongoCnReservationRepository.create({})", item.getId());
        try {
            return mapper.map(internalRepository.insert(mapper.map(item)));
        } catch (Exception e) {
            throw new TechnicalException("Failed to create CN reservation " + item.getId(), e);
        }
    }

    /** A conditional replace rather than {@code save()}, which would re-insert a reservation deleted meanwhile. */
    @Override
    public CnReservation update(CnReservation item) throws TechnicalException {
        if (item == null) {
            throw new IllegalStateException("Unable to update a null CN reservation");
        }
        log.debug("MongoCnReservationRepository.update({})", item.getId());
        Optional<CnReservation> replaced;
        try {
            replaced = Optional.ofNullable(
                mongoTemplate.findAndReplace(
                    Query.query(Criteria.where(ID).is(item.getId())),
                    mapper.map(item),
                    FindAndReplaceOptions.options().returnNew()
                )
            ).map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to update CN reservation " + item.getId(), e);
        }
        return replaced.orElseThrow(() -> new IllegalStateException("No CN reservation found with id [" + item.getId() + "]"));
    }

    @Override
    public void delete(String id) throws TechnicalException {
        log.debug("MongoCnReservationRepository.delete({})", id);
        try {
            internalRepository.deleteById(id);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete CN reservation " + id, e);
        }
    }

    @Override
    public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) throws TechnicalException {
        log.debug("MongoCnReservationRepository.findByOrganizationIdAndCommonName({}, {})", organizationId, commonName);
        try {
            return internalRepository
                .findByOrganizationIdAndCommonNameKey(organizationId, CnReservation.keyOf(commonName))
                .map(mapper::map);
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the reservation of CN " + commonName + " in organization " + organizationId, e);
        }
    }

    @Override
    public List<CnReservation> findByApplicationId(String applicationId) throws TechnicalException {
        log.debug("MongoCnReservationRepository.findByApplicationId({})", applicationId);
        try {
            return internalRepository.findByApplicationId(applicationId).stream().map(mapper::map).toList();
        } catch (Exception e) {
            throw new TechnicalException("Failed to find the CN reservations of application " + applicationId, e);
        }
    }

    @Override
    public boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) throws TechnicalException {
        log.debug("MongoCnReservationRepository.extendCertificateExpiry({})", id);
        try {
            var query = Query.query(
                Criteria.where(ID)
                    .is(id)
                    .orOperator(
                        Criteria.where(LATEST_CERTIFICATE_EXPIRY).is(null),
                        Criteria.where(LATEST_CERTIFICATE_EXPIRY).lt(certificateExpiry)
                    )
            );
            var update = new Update().set(LATEST_CERTIFICATE_EXPIRY, certificateExpiry).set(UPDATED_AT, updatedAt);
            return mongoTemplate.updateFirst(query, update, CnReservationMongo.class).getModifiedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to extend the certificate expiry of CN reservation " + id, e);
        }
    }

    @Override
    public boolean markSent(String id, Date updatedAt) throws TechnicalException {
        log.debug("MongoCnReservationRepository.markSent({})", id);
        try {
            var query = Query.query(Criteria.where(ID).is(id).and(SENT).is(false));
            var update = new Update().set(SENT, true).set(UPDATED_AT, updatedAt);
            return mongoTemplate.updateFirst(query, update, CnReservationMongo.class).getModifiedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to mark CN reservation " + id + " as sent", e);
        }
    }

    @Override
    public boolean markApprovalInFlight(String id, Date until, Date updatedAt) throws TechnicalException {
        log.debug("MongoCnReservationRepository.markApprovalInFlight({})", id);
        try {
            var query = Query.query(Criteria.where(ID).is(id));
            var update = new Update().set(APPROVAL_IN_FLIGHT_UNTIL, until).set(UPDATED_AT, updatedAt);
            return mongoTemplate.updateFirst(query, update, CnReservationMongo.class).getMatchedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to mark an approval in flight on CN reservation " + id, e);
        }
    }

    @Override
    public boolean clearApprovalInFlight(String id, Date until) throws TechnicalException {
        log.debug("MongoCnReservationRepository.clearApprovalInFlight({})", id);
        try {
            var query = Query.query(Criteria.where(ID).is(id).and(APPROVAL_IN_FLIGHT_UNTIL).is(until));
            var update = new Update().unset(APPROVAL_IN_FLIGHT_UNTIL);
            return mongoTemplate.updateFirst(query, update, CnReservationMongo.class).getModifiedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to clear the approval in flight on CN reservation " + id, e);
        }
    }

    @Override
    public boolean deleteIfUnchanged(String id, Date updatedAt) throws TechnicalException {
        log.debug("MongoCnReservationRepository.deleteIfUnchanged({})", id);
        try {
            var query = Query.query(Criteria.where(ID).is(id).and(UPDATED_AT).is(updatedAt));
            return mongoTemplate.remove(query, CnReservationMongo.class).getDeletedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete CN reservation " + id, e);
        }
    }

    @Override
    public boolean deleteIfUnsent(String id) throws TechnicalException {
        log.debug("MongoCnReservationRepository.deleteIfUnsent({})", id);
        try {
            var query = Query.query(Criteria.where(ID).is(id).and(SENT).is(false));
            return mongoTemplate.remove(query, CnReservationMongo.class).getDeletedCount() > 0;
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete unsent CN reservation " + id, e);
        }
    }

    @Override
    public void deleteByEnvironmentId(String environmentId) throws TechnicalException {
        log.debug("MongoCnReservationRepository.deleteByEnvironmentId({})", environmentId);
        try {
            mongoTemplate.remove(Query.query(Criteria.where("environmentId").is(environmentId)), CnReservationMongo.class);
        } catch (Exception e) {
            throw new TechnicalException("Failed to delete the CN reservations of environment " + environmentId, e);
        }
    }
}
