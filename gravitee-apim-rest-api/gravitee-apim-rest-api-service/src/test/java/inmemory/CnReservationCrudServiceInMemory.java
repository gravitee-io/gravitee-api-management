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

import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

public class CnReservationCrudServiceInMemory implements CnReservationCrudService, InMemoryAlternative<CnReservation> {

    final ArrayList<CnReservation> storage = new ArrayList<>();

    @Override
    public Optional<CnReservation> findByOrganizationIdAndCommonName(String organizationId, String commonName) {
        return storage
            .stream()
            .filter(reservation -> reservation.organizationId().equals(organizationId))
            .filter(reservation -> CnReservation.collide(reservation.commonName(), commonName))
            .findFirst();
    }

    @Override
    public List<CnReservation> findByApplicationId(String applicationId) {
        return storage
            .stream()
            .filter(reservation -> reservation.applicationId().equals(applicationId))
            .toList();
    }

    /** Refuses a second reservation of an organization and CN, ignoring case, as the unique index and constraint do. */
    @Override
    public CnReservation create(CnReservation reservation) {
        if (findByOrganizationIdAndCommonName(reservation.organizationId(), reservation.commonName()).isPresent()) {
            throw new TechnicalDomainException(
                "CN " + reservation.commonName() + " is already reserved in " + reservation.organizationId()
            );
        }
        storage.add(reservation);
        return reservation;
    }

    @Override
    public boolean extendCertificateExpiry(String id, Date certificateExpiry, Date updatedAt) {
        return replace(
            id,
            reservation -> reservation.latestCertificateExpiry() == null || reservation.latestCertificateExpiry().before(certificateExpiry),
            reservation -> reservation.toBuilder().latestCertificateExpiry(certificateExpiry).updatedAt(updatedAt).build()
        );
    }

    @Override
    public boolean markSent(String id, Date updatedAt) {
        return replace(
            id,
            reservation -> !reservation.sent(),
            reservation -> reservation.toBuilder().sent(true).updatedAt(updatedAt).build()
        );
    }

    @Override
    public boolean markApprovalInFlight(String id, Date until, Date updatedAt) {
        return replace(
            id,
            reservation -> true,
            reservation -> reservation.toBuilder().approvalInFlightUntil(until).updatedAt(updatedAt).build()
        );
    }

    @Override
    public boolean clearApprovalInFlight(String id, Date until) {
        return replace(
            id,
            reservation -> Objects.equals(reservation.approvalInFlightUntil(), until),
            reservation -> reservation.toBuilder().approvalInFlightUntil(null).build()
        );
    }

    @Override
    public boolean deleteIfUnchanged(String id, Date updatedAt) {
        return storage.removeIf(reservation -> reservation.id().equals(id) && Objects.equals(reservation.updatedAt(), updatedAt));
    }

    @Override
    public boolean deleteIfUnsent(String id) {
        return storage.removeIf(reservation -> reservation.id().equals(id) && !reservation.sent());
    }

    private boolean replace(String id, Predicate<CnReservation> condition, UnaryOperator<CnReservation> change) {
        for (int i = 0; i < storage.size(); i++) {
            var reservation = storage.get(i);
            if (reservation.id().equals(id) && condition.test(reservation)) {
                storage.set(i, change.apply(reservation));
                return true;
            }
        }
        return false;
    }

    @Override
    public void initWith(List<CnReservation> items) {
        storage.clear();
        storage.addAll(items);
    }

    @Override
    public void reset() {
        storage.clear();
    }

    @Override
    public List<CnReservation> storage() {
        return Collections.unmodifiableList(storage);
    }
}
