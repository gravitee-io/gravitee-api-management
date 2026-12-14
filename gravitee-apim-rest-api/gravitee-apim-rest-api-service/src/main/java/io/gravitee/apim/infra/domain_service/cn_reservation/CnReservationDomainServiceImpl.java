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
package io.gravitee.apim.infra.domain_service.cn_reservation;

import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateRules;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.exception.CnReservedException;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.cn_reservation.query_service.EventPortalCnQueryService;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.common.UuidString;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@RequiredArgsConstructor
@Service
public class CnReservationDomainServiceImpl implements CnReservationDomainService {

    /** A take re-reads at most this many times: once after a lost insert, once after removing a lapsed reservation. */
    private static final int MAX_TAKE_ATTEMPTS = 3;

    private final CnReservationCrudService cnReservationCrudService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final PlanCrudService planCrudService;
    private final ApiCrudService apiCrudService;
    private final IntegrationCrudService integrationCrudService;
    private final EventPortalCnQueryService eventPortalCnQueryService;

    @Override
    public Optional<CnReservation> findHeldByAnotherApplication(String organizationId, String applicationId, String commonName) {
        if (organizationId == null || commonName == null) {
            return Optional.empty();
        }
        return cnReservationCrudService
            .findByOrganizationIdAndCommonName(organizationId, commonName)
            .filter(reservation -> !reservation.applicationId().equals(applicationId))
            .filter(this::holds);
    }

    @Override
    public Optional<String> organizationOf(Plan plan) {
        // An ingested federated plan records its API as its reference only.
        return Optional.ofNullable(plan.getReferenceType() == GenericPlanEntity.ReferenceType.API ? plan.getReferenceId() : null)
            .flatMap(apiCrudService::findById)
            .map(api -> api.getOriginContext() instanceof OriginContext.Integration integration ? integration.integrationId() : null)
            .flatMap(integrationCrudService::findApiIntegrationById)
            .map(integration -> integration.agentState())
            .map(IntegrationAgentState::recordedOrganizationId);
    }

    @Override
    public Reserved reserve(String organizationId, String applicationId, String environmentId, String commonName) {
        return take(organizationId, applicationId, environmentId, commonName, true);
    }

    @Override
    public CnReservation reserveHeld(String organizationId, String applicationId, String environmentId, String commonName) {
        return take(organizationId, applicationId, environmentId, commonName, false).reservation();
    }

    private Reserved take(String organizationId, String applicationId, String environmentId, String commonName, boolean sent) {
        if (organizationId == null) {
            throw new ValidationDomainException("No Solace organization is recorded for this integration: the CN cannot be reserved");
        }
        for (int attempt = 0; attempt < MAX_TAKE_ATTEMPTS; attempt++) {
            var existing = cnReservationCrudService.findByOrganizationIdAndCommonName(organizationId, commonName);
            if (existing.isEmpty()) {
                var created = tryCreate(organizationId, applicationId, environmentId, commonName, sent);
                if (created.isPresent()) {
                    return new Reserved(created.get(), true, false);
                }
                continue;
            }
            var reservation = existing.get();
            if (reservation.applicationId().equals(applicationId)) {
                return new Reserved(sent ? keepSent(reservation) : reservation, false, sent && !reservation.sent());
            }
            if (holds(reservation)) {
                throw new CnReservedException(commonName, null);
            }
            cnReservationCrudService.deleteIfUnchanged(reservation.id(), reservation.updatedAt());
        }
        throw new TechnicalDomainException(
            "The CN reservation in organization " + organizationId + " changed during every attempt to take it"
        );
    }

    /** Empty when another take created the reservation first; a failure with no reservation stored is rethrown. */
    private Optional<CnReservation> tryCreate(
        String organizationId,
        String applicationId,
        String environmentId,
        String commonName,
        boolean sent
    ) {
        var now = TimeProvider.now();
        var reservation = CnReservation.builder()
            .id(UuidString.generateRandom())
            .organizationId(organizationId)
            .commonName(commonName)
            .applicationId(applicationId)
            .environmentId(environmentId)
            .latestCertificateExpiry(latestCertificateExpiry(applicationId, commonName, null).orElse(null))
            .sent(sent)
            .createdAt(Date.from(now.toInstant()))
            .updatedAt(Date.from(now.toInstant()))
            .build();
        try {
            return Optional.of(cnReservationCrudService.create(reservation));
        } catch (TechnicalDomainException e) {
            if (cnReservationCrudService.findByOrganizationIdAndCommonName(organizationId, commonName).isEmpty()) {
                throw e;
            }
            return Optional.empty();
        }
    }

    private CnReservation keepSent(CnReservation reservation) {
        var now = Date.from(TimeProvider.instantNow());
        cnReservationCrudService.markSent(reservation.id(), now);
        latestCertificateExpiry(reservation.applicationId(), reservation.commonName(), null).ifPresent(expiry ->
            cnReservationCrudService.extendCertificateExpiry(reservation.id(), expiry, now)
        );
        return cnReservationCrudService
            .findByOrganizationIdAndCommonName(reservation.organizationId(), reservation.commonName())
            .orElse(reservation);
    }

    @Override
    public void endHeld(String organizationId, String applicationId, String commonName) {
        if (organizationId == null) {
            return;
        }
        cnReservationCrudService
            .findByOrganizationIdAndCommonName(organizationId, commonName)
            .filter(reservation -> reservation.applicationId().equals(applicationId))
            .ifPresent(reservation -> cnReservationCrudService.deleteIfUnsent(reservation.id()));
    }

    @Override
    public void recordCertificates(String applicationId, Collection<ClientCertificate> certificates) {
        var written = certificates
            .stream()
            .filter(certificate -> certificate.certificateExpiration() != null)
            .toList();
        if (written.isEmpty()) {
            return;
        }
        var reservations = cnReservationCrudService.findByApplicationId(applicationId);
        var now = Date.from(TimeProvider.instantNow());
        for (var certificate : written) {
            FederatedMtlsCertificateRules.commonName(certificate.subject()).ifPresent(commonName ->
                reservations
                    .stream()
                    .filter(reservation -> CnReservation.collide(reservation.commonName(), commonName))
                    .forEach(reservation ->
                        cnReservationCrudService.extendCertificateExpiry(reservation.id(), certificate.certificateExpiration(), now)
                    )
            );
        }
    }

    @Override
    public boolean holds(CnReservation reservation) {
        if (!reservation.sent()) {
            return true;
        }
        var now = Date.from(TimeProvider.instantNow());
        if (
            latestCertificateExpiry(reservation)
                .filter(expiry -> expiry.after(now))
                .isPresent()
        ) {
            return true;
        }
        if (eventPortalCnQueryService.isShown(reservation.organizationId(), reservation.commonName())) {
            return true;
        }
        return holderHasLiveSubscription(reservation);
    }

    @Override
    public Optional<Date> latestCertificateExpiry(CnReservation reservation) {
        return latestCertificateExpiry(reservation.applicationId(), reservation.commonName(), reservation.latestCertificateExpiry());
    }

    private Optional<Date> latestCertificateExpiry(String applicationId, String commonName, Date kept) {
        var current = clientCertificateCrudService
            .findByApplicationIdAndStatuses(applicationId, ClientCertificateStatus.values())
            .stream()
            .filter(certificate ->
                FederatedMtlsCertificateRules.commonName(certificate.subject())
                    .filter(cn -> CnReservation.collide(cn, commonName))
                    .isPresent()
            )
            .map(ClientCertificate::certificateExpiration);
        return Stream.concat(current, Stream.of(kept)).filter(Objects::nonNull).max(Comparator.naturalOrder());
    }

    @Override
    public boolean holderHasLiveSubscription(CnReservation reservation) {
        var subscriptions = subscriptionQueryService
            .findActiveByApplicationIdAndPlanSecurityTypes(reservation.applicationId(), List.of(PlanSecurityType.MTLS.name()))
            .stream()
            .filter(
                subscription ->
                    subscription.getStatus() == SubscriptionEntity.Status.ACCEPTED ||
                    subscription.getStatus() == SubscriptionEntity.Status.PAUSED
            )
            .filter(subscription -> CnReservation.collide(subscription.getFederatedMtlsCommonName(), reservation.commonName()))
            .toList();
        if (subscriptions.isEmpty()) {
            return false;
        }
        return planCrudService
            .findByIds(subscriptions.stream().map(SubscriptionEntity::getPlanId).distinct().toList())
            .stream()
            .filter(plan -> plan.isFederated() && plan.getFederatedPlanDefinition().isMtls())
            .map(this::organizationOf)
            .flatMap(Optional::stream)
            .anyMatch(reservation.organizationId()::equals);
    }
}
