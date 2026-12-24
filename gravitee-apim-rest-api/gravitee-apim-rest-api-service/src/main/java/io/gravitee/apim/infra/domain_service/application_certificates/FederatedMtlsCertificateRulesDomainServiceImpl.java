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
package io.gravitee.apim.infra.domain_service.application_certificates;

import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificate;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateFlag;
import io.gravitee.apim.core.application_certificate.model.FederatedMtlsCertificateRules;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.exception.CnReservedException;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.environment.crud_service.EnvironmentCrudService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.model.IntegrationAgentState;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.crud_service.PlanCrudService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.query_service.SubscriptionQueryService;
import io.gravitee.common.util.KeyStoreUtils;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.exceptions.EnvironmentNotFoundException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@CustomLog
@RequiredArgsConstructor
@Service
public class FederatedMtlsCertificateRulesDomainServiceImpl implements FederatedMtlsCertificateRulesDomainService {

    private static final Set<String> FLAGGED_STATUSES = Set.of("PENDING", "ACCEPTED", "PAUSED");

    private final PlanCrudService planCrudService;
    private final SubscriptionQueryService subscriptionQueryService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final CnReservationDomainService cnReservationDomainService;
    private final PermissionDomainService permissionDomainService;
    private final ApplicationCrudService applicationCrudService;
    private final EnvironmentCrudService environmentCrudService;
    private final ApiCrudService apiCrudService;
    private final IntegrationCrudService integrationCrudService;

    @Override
    public Optional<String> checkSubscribe(String planId, String applicationId, AuditInfo caller) {
        var plan = planCrudService.getById(planId);
        if (!isFederatedMtls(plan)) {
            return Optional.empty();
        }
        if (!mtlsSupported(plan)) {
            throw new ValidationDomainException(
                "Subscribing to a federated mTLS plan is refused: " + IntegrationAgentState.MTLS_NOT_SUPPORTED_MESSAGE,
                Map.of("applicationId", applicationId, "planId", planId)
            );
        }
        var certificates = liveCertificates(applicationId);
        var now = TimeProvider.instantNow();
        var violations = new ArrayList<>(FederatedMtlsCertificateRules.subscribeViolations(certificates, now));
        var commonName = FederatedMtlsCertificateRules.sharedCommonName(certificates, now);
        if (violations.isEmpty()) {
            var organizationIds = cnReservationDomainService.organizationOf(plan).stream().toList();
            commonName.flatMap(cn -> reservationViolation(organizationIds, applicationId, cn, caller)).ifPresent(violations::add);
        }
        if (!violations.isEmpty()) {
            var message = "Subscribing to a federated mTLS plan is refused: " + String.join("; ", violations);
            throw new ValidationDomainException(message, Map.of("applicationId", applicationId, "planId", planId));
        }
        return commonName;
    }

    /** False when the plan's integration is known and its agent lacks the mtls capability, connected or not. */
    private boolean mtlsSupported(Plan plan) {
        // An ingested federated plan records its API as its reference only.
        return Optional.ofNullable(plan.getReferenceType() == GenericPlanEntity.ReferenceType.API ? plan.getReferenceId() : null)
            .flatMap(apiCrudService::findById)
            .map(api -> api.getOriginContext() instanceof OriginContext.Integration integration ? integration.integrationId() : null)
            .flatMap(integrationCrudService::findApiIntegrationById)
            .map(integration -> integration.agentStateOrInitial().mtlsSupported())
            .orElse(true);
    }

    @Override
    public Optional<FederatedMtlsCertificateFlag> certificateFlag(String planId, String applicationId) {
        // A read: a subscription whose plan is gone shows no flag rather than failing
        if (!planCrudService.findById(planId).map(this::isFederatedMtls).orElse(false)) {
            return Optional.empty();
        }
        return FederatedMtlsCertificateRules.certificateFlag(
            recordedCommonName(applicationId),
            allCertificates(applicationId),
            TimeProvider.instantNow()
        );
    }

    @Override
    public Optional<FederatedMtlsCertificateFlag> subscriptionCertificateFlag(
        String subscriptionId,
        String status,
        String planId,
        String applicationId,
        Runnable onUnavailable
    ) {
        if (status == null || !FLAGGED_STATUSES.contains(status)) {
            return Optional.empty();
        }
        try {
            return certificateFlag(planId, applicationId);
        } catch (RuntimeException e) {
            log.warn("Unable to compute the certificate flag of subscription {}: {}", subscriptionId, e.getClass().getSimpleName());
            onUnavailable.run();
            return Optional.empty();
        }
    }

    @Override
    public boolean hasValidCertificate(String applicationId) {
        return FederatedMtlsCertificateRules.certificateFlag(
            recordedCommonName(applicationId),
            allCertificates(applicationId),
            TimeProvider.instantNow()
        )
            .map(flag -> flag.type() != FederatedMtlsCertificateFlag.Type.NO_VALID_CERTIFICATE)
            .orElse(true);
    }

    /**
     * The CN recorded on the application's federated mTLS subscriptions, {@code null} when none records one yet.
     */
    private String recordedCommonName(String applicationId) {
        return recordedCommonName(federatedMtlsSubscriptions(applicationId)).orElse(null);
    }

    private static Optional<String> recordedCommonName(List<SubscriptionEntity> subscriptions) {
        return subscriptions.stream().map(SubscriptionEntity::getFederatedMtlsCommonName).filter(Objects::nonNull).findFirst();
    }

    @Override
    public List<FederatedMtlsCertificate> certificatesOf(String applicationId, String commonName) {
        var now = TimeProvider.instantNow();
        // The stored status can lag behind the certificate's dates: an ended certificate can still be stored as active.
        return liveCertificates(applicationId)
            .stream()
            .filter(
                certificate ->
                    ClientCertificateStatus.computeStatus(certificate.startsAt(), certificate.endsAt(), now) !=
                    ClientCertificateStatus.REVOKED
            )
            .filter(certificate ->
                FederatedMtlsCertificateRules.commonName(certificate.subject())
                    .filter(cn -> FederatedMtlsCertificateRules.sameCommonName(cn, commonName))
                    .isPresent()
            )
            .map(FederatedMtlsCertificateRulesDomainServiceImpl::shown)
            .toList();
    }

    /** The X.509 validity is read from the certificate; an unreadable one shows only the expiry stored with it. */
    private static FederatedMtlsCertificate shown(ClientCertificate certificate) {
        try {
            var x509 = (X509Certificate) KeyStoreUtils.loadPemCertificates(certificate.certificate())[0];
            return new FederatedMtlsCertificate(certificate.subject(), certificate.issuer(), x509.getNotBefore(), x509.getNotAfter());
        } catch (Exception e) {
            log.debug(
                "Certificate {} of application {} not readable: {}",
                certificate.id(),
                certificate.applicationId(),
                e.getClass().getSimpleName()
            );
            return new FederatedMtlsCertificate(certificate.subject(), certificate.issuer(), null, certificate.certificateExpiration());
        }
    }

    private List<ClientCertificate> allCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(applicationId, ClientCertificateStatus.values());
    }

    @Override
    public void recordCertificates(String applicationId, Collection<ClientCertificate> written) {
        cnReservationDomainService.recordCertificates(applicationId, written);
    }

    @Override
    public Optional<String> deletionWarning(ClientCertificate deleted) {
        try {
            if (federatedMtlsSubscriptions(deleted.applicationId()).isEmpty()) {
                return Optional.empty();
            }
            return FederatedMtlsCertificateRules.deletionWarning(
                deleted,
                liveCertificates(deleted.applicationId()),
                TimeProvider.instantNow()
            );
        } catch (RuntimeException e) {
            log.warn("Unable to compute the deletion warning of certificate {}: {}", deleted.id(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @Override
    public List<String> writeViolations(
        String applicationId,
        Collection<ClientCertificate> before,
        Collection<ClientCertificate> after,
        Collection<ClientCertificate> created,
        Collection<ClientCertificate> redated
    ) {
        var subscriptions = federatedMtlsSubscriptions(applicationId);
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        var applicationCommonName = applicationCommonName(applicationId, subscriptions);
        var organizationIds = organizationsOf(subscriptions);
        var violations = new ArrayList<>(
            FederatedMtlsCertificateRules.writeViolations(applicationCommonName, before, after, created, redated, TimeProvider.instantNow())
        );
        // A reservation never refuses the application its own CN; any other CN is already refused when the
        // application's CN is known.
        Stream.concat(created.stream(), redated.stream())
            .map(certificate -> FederatedMtlsCertificateRules.commonName(certificate.subject()))
            .flatMap(Optional::stream)
            .filter(cn -> !FederatedMtlsCertificateRules.sameCommonName(cn, applicationCommonName))
            .distinct()
            .map(cn -> reservationViolation(organizationIds, applicationId, cn, null))
            .flatMap(Optional::stream)
            .forEach(violations::add);
        return violations;
    }

    /**
     * The CN recorded on the application's federated mTLS subscriptions when they were created. A subscription
     * without one falls back to the CN shared by the active and scheduled certificates.
     */
    private String applicationCommonName(String applicationId, List<SubscriptionEntity> subscriptions) {
        return recordedCommonName(subscriptions)
            .or(() -> FederatedMtlsCertificateRules.sharedCommonName(liveCertificates(applicationId), TimeProvider.instantNow()))
            .orElse(null);
    }

    private List<String> organizationsOf(List<SubscriptionEntity> subscriptions) {
        return planCrudService
            .findByIds(subscriptions.stream().map(SubscriptionEntity::getPlanId).distinct().toList())
            .stream()
            .map(cnReservationDomainService::organizationOf)
            .flatMap(Optional::stream)
            .distinct()
            .toList();
    }

    private Optional<String> reservationViolation(
        Collection<String> organizationIds,
        String applicationId,
        String commonName,
        AuditInfo caller
    ) {
        return organizationIds
            .stream()
            .map(organizationId -> cnReservationDomainService.findHeldByAnotherApplication(organizationId, applicationId, commonName))
            .flatMap(Optional::stream)
            .findFirst()
            .map(reservation -> CnReservedException.message(commonName, visibleHolderName(reservation, caller)));
    }

    /** The holder's name, only for a caller of the holder's organization who can read that application. */
    private String visibleHolderName(CnReservation reservation, AuditInfo caller) {
        if (caller == null || caller.actor() == null || caller.actor().userId() == null) {
            return null;
        }
        if (!environmentBelongsTo(reservation.environmentId(), caller.organizationId())) {
            return null;
        }
        var userId = caller.actor().userId();
        var canSee =
            permissionDomainService.isAdmin(caller.organizationId(), reservation.environmentId(), userId) ||
            permissionDomainService.hasPermission(
                caller.organizationId(),
                userId,
                RolePermission.APPLICATION_DEFINITION,
                reservation.applicationId(),
                RolePermissionAction.READ
            );
        if (!canSee) {
            return null;
        }
        return applicationCrudService
            .findByIds(List.of(reservation.applicationId()), reservation.environmentId())
            .stream()
            .findFirst()
            .map(application -> application.getName())
            .orElse(null);
    }

    private boolean environmentBelongsTo(String environmentId, String organizationId) {
        try {
            return environmentCrudService.get(environmentId).getOrganizationId().equals(organizationId);
        } catch (EnvironmentNotFoundException e) {
            return false;
        }
    }

    private List<ClientCertificate> liveCertificates(String applicationId) {
        return clientCertificateCrudService.findByApplicationIdAndStatuses(
            applicationId,
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END,
            ClientCertificateStatus.SCHEDULED
        );
    }

    private List<SubscriptionEntity> federatedMtlsSubscriptions(String applicationId) {
        var subscriptions = subscriptionQueryService.findActiveByApplicationIdAndPlanSecurityTypes(
            applicationId,
            List.of(PlanSecurityType.MTLS.name())
        );
        if (subscriptions.isEmpty()) {
            return List.of();
        }
        var federatedMtlsPlanIds = planCrudService
            .findByIds(subscriptions.stream().map(SubscriptionEntity::getPlanId).distinct().toList())
            .stream()
            .filter(this::isFederatedMtls)
            .map(Plan::getId)
            .toList();
        return subscriptions
            .stream()
            .filter(subscription -> federatedMtlsPlanIds.contains(subscription.getPlanId()))
            .toList();
    }

    private boolean isFederatedMtls(Plan plan) {
        return plan.isFederated() && plan.getFederatedPlanDefinition().isMtls();
    }
}
