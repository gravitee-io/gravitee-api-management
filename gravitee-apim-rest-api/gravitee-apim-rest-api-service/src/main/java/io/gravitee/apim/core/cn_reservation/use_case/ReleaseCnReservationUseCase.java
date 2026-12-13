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
package io.gravitee.apim.core.cn_reservation.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.application.crud_service.ApplicationCrudService;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.audit.model.EnvironmentAuditLogEntity;
import io.gravitee.apim.core.audit.model.event.CnReservationAuditEvent;
import io.gravitee.apim.core.cn_reservation.crud_service.CnReservationCrudService;
import io.gravitee.apim.core.cn_reservation.domain_service.CnReservationDomainService;
import io.gravitee.apim.core.cn_reservation.model.CnReservation;
import io.gravitee.apim.core.cn_reservation.query_service.CnApprovalInFlightQueryService;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.NotFoundDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.common.utils.TimeProvider;
import java.util.Date;
import java.util.List;
import java.util.Map;
import lombok.Builder;
import lombok.RequiredArgsConstructor;

/**
 * "Release CN": an environment admin ends a CN reservation in the integration's Solace organization early. Nothing
 * changes unless the call acknowledges the warning.
 */
@RequiredArgsConstructor
@UseCase
public class ReleaseCnReservationUseCase {

    public static final String WARNING =
        "A certificate with this CN that is still valid will get the broker permissions of the next application that uses this CN.";

    private final IntegrationCrudService integrationCrudService;
    private final CnReservationCrudService cnReservationCrudService;
    private final CnReservationDomainService cnReservationDomainService;
    private final CnApprovalInFlightQueryService cnApprovalInFlightQueryService;
    private final PermissionDomainService permissionDomainService;
    private final ApplicationCrudService applicationCrudService;
    private final AuditDomainService auditDomainService;

    public Output execute(Input input) {
        var auditInfo = input.auditInfo();
        var integration = integrationCrudService
            .findApiIntegrationById(input.integrationId())
            .filter(found -> found.environmentId().equals(auditInfo.environmentId()))
            .orElseThrow(() -> new IntegrationNotFoundException(input.integrationId()));
        if (!permissionDomainService.isAdmin(auditInfo.organizationId(), auditInfo.environmentId(), auditInfo.actor().userId())) {
            throw new NotAllowedDomainException("Only an environment admin can release a CN");
        }
        var agentState = integration.agentState();
        var organizationId = agentState == null ? null : agentState.recordedOrganizationId();
        if (organizationId == null) {
            throw new ValidationDomainException("No Solace organization is recorded for this integration: no CN is reserved through it");
        }
        var reservation = cnReservationCrudService
            .findByOrganizationIdAndCommonName(organizationId, input.commonName())
            .orElseThrow(() ->
                new NotFoundDomainException("No reservation of this CN in the integration's Solace organization", input.commonName())
            );
        checkReleasable(reservation, auditInfo);

        var holderName = applicationCrudService
            .findByIds(List.of(reservation.applicationId()), reservation.environmentId())
            .stream()
            .findFirst()
            .map(application -> application.getName())
            .orElse(null);
        var latestCertificateExpiry = cnReservationDomainService.latestCertificateExpiry(reservation).orElse(null);
        var output = Output.builder()
            .commonName(reservation.commonName())
            .holderId(reservation.applicationId())
            .holderName(holderName)
            .latestCertificateExpiry(latestCertificateExpiry)
            .warning(WARNING);
        if (!input.acknowledged()) {
            return output.released(false).build();
        }
        if (!cnReservationCrudService.deleteIfUnchanged(reservation.id(), reservation.updatedAt())) {
            throw new ValidationDomainException("The reservation of this CN changed meanwhile: read the warning again before releasing it");
        }
        auditDomainService.createEnvironmentAuditLog(
            EnvironmentAuditLogEntity.builder()
                .organizationId(auditInfo.organizationId())
                .environmentId(auditInfo.environmentId())
                .actor(auditInfo.actor())
                .event(CnReservationAuditEvent.CN_RESERVATION_RELEASED)
                .properties(Map.of(AuditProperties.APPLICATION, reservation.applicationId()))
                .createdAt(TimeProvider.now())
                .newValue(
                    new Release(
                        reservation.organizationId(),
                        reservation.commonName(),
                        reservation.applicationId(),
                        latestCertificateExpiry,
                        true
                    )
                )
                .build()
        );
        return output.released(true).build();
    }

    private void checkReleasable(CnReservation reservation, AuditInfo auditInfo) {
        if (!reservation.sent()) {
            throw new ValidationDomainException(
                "This CN is reserved by a held approval, which sent nothing to Solace: it ends when the approval is sent, rejected or closed"
            );
        }
        if (!reservation.environmentId().equals(auditInfo.environmentId())) {
            throw new ValidationDomainException(
                "This CN is reserved by an application of another environment: an admin of that environment can release it"
            );
        }
        if (cnReservationDomainService.holderHasLiveSubscription(reservation)) {
            throw new ValidationDomainException(
                "The holder has an accepted or paused federated mTLS subscription with this CN in this Solace organization: close it first"
            );
        }
        if (cnApprovalInFlightQueryService.isInFlight(reservation.organizationId(), reservation.commonName())) {
            throw new ValidationDomainException("An approval for this CN is in flight: release it once the agent answered");
        }
    }

    /** What the audit entry records about the release, the acknowledgement included. */
    public record Release(
        String organizationId,
        String commonName,
        String applicationId,
        Date latestCertificateExpiry,
        boolean acknowledged
    ) {}

    @Builder
    public record Input(String integrationId, String commonName, boolean acknowledged, AuditInfo auditInfo) {}

    @Builder
    public record Output(
        boolean released,
        String commonName,
        String holderId,
        String holderName,
        Date latestCertificateExpiry,
        String warning
    ) {}
}
