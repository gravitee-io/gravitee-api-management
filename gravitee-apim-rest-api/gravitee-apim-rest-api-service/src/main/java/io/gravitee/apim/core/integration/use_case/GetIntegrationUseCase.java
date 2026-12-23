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
package io.gravitee.apim.core.integration.use_case;

import static io.gravitee.apim.core.exception.NotAllowedDomainException.noLicenseForFederation;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.application.model.ApplicationClientId;
import io.gravitee.apim.core.application.query_service.ApplicationQueryService;
import io.gravitee.apim.core.async_job.query_service.AsyncJobQueryService;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.integration.crud_service.IntegrationCrudService;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationView;
import io.gravitee.apim.core.integration.model.MtlsRegistrationPrefix;
import io.gravitee.apim.core.integration.service_provider.IntegrationAgent;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.membership.domain_service.IntegrationPrimaryOwnerDomainService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import lombok.Builder;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@UseCase
@RequiredArgsConstructor
public class GetIntegrationUseCase {

    private final IntegrationCrudService integrationCrudService;
    private final AsyncJobQueryService asyncJobQueryService;
    private final LicenseDomainService licenseDomainService;
    private final IntegrationAgent integrationAgent;
    private final IntegrationPrimaryOwnerDomainService integrationPrimaryOwnerDomainService;
    private final ApplicationQueryService applicationQueryService;
    private final FederatedSubscriptionStatusCrudService federatedSubscriptionStatusCrudService;

    public Output execute(Input input) {
        var integrationId = input.integrationId();

        if (!licenseDomainService.isFederationFeatureAllowed(input.organizationId())) {
            throw noLicenseForFederation();
        }

        var integration = integrationCrudService
            .findByIdAndEnvironment(integrationId, input.environmentId())
            .orElseThrow(() -> new IntegrationNotFoundException(integrationId));
        var primaryOwner = integrationPrimaryOwnerDomainService
            .getIntegrationPrimaryOwner(input.organizationId(), integration.id())
            .map(po -> new IntegrationView.PrimaryOwner(po.id(), po.email(), po.displayName()))
            .onErrorComplete()
            .blockingGet();

        return switch (integration) {
            case Integration.ApiIntegration apiIntegration -> {
                var agentStatus = integrationAgent
                    .getAgentStatusFor(integrationId)
                    .map(status -> IntegrationView.AgentStatus.valueOf(status.name()))
                    .blockingGet();

                var pendingJob = asyncJobQueryService.findPendingJobFor(integrationId);

                var view = new IntegrationView(apiIntegration, agentStatus, pendingJob.orElse(null), primaryOwner);
                var unavailable = new ArrayList<IntegrationView.UnavailableFact>();
                try {
                    view.setStatusSyncError(federatedSubscriptionStatusCrudService.hasStatusSyncError(integrationId));
                } catch (RuntimeException e) {
                    log.warn("Unable to read the status sync error of integration {}", integrationId, e);
                    unavailable.add(IntegrationView.UnavailableFact.STATUS_SYNC_ERROR);
                }
                if (input.withReservedPrefixClientIds() && apiIntegration.hasMtlsRegistrations()) {
                    try {
                        var reserved = applicationQueryService.findByClientIdPrefix(
                            input.environmentId(),
                            MtlsRegistrationPrefix.RESERVED_PREFIX
                        );
                        view.setReservedPrefixClientIds(input.applicationVisibility().readableAmong(reserved));
                        view.setReservedPrefixClientIdCount(reserved.size());
                    } catch (RuntimeException e) {
                        log.warn("Unable to read the reserved prefix client ids for integration {}", integrationId, e);
                        unavailable.add(IntegrationView.UnavailableFact.RESERVED_PREFIX_CLIENT_IDS);
                    }
                }
                if (!unavailable.isEmpty()) {
                    view.setUnavailableFacts(unavailable);
                }
                yield new Output(view);
            }
            case Integration.A2aIntegration a2aIntegration -> new Output(new IntegrationView(a2aIntegration, primaryOwner));
        };
    }

    /**
     * @param withReservedPrefixClientIds scans the environment's applications for the reserved client id prefix: only the read that
     *                                    shows the integration needs it, not an existence check.
     * @param applicationVisibility which of the scanned applications the caller may see listed. The count covers them all.
     */
    @Builder
    public record Input(
        String integrationId,
        String organizationId,
        String environmentId,
        boolean withReservedPrefixClientIds,
        ApplicationVisibility applicationVisibility
    ) {
        public Input(String integrationId, String organizationId, String environmentId) {
            this(integrationId, organizationId, environmentId, false, ApplicationVisibility.NONE);
        }
    }

    /**
     * The applications a caller may see listed: none, all of them, or only the ones they can read, looked up on first use.
     */
    public sealed interface ApplicationVisibility {
        ApplicationVisibility NONE = new None();
        ApplicationVisibility ALL = new All();

        static ApplicationVisibility only(Supplier<Set<String>> readableApplicationIds) {
            return new Only(readableApplicationIds);
        }

        /**
         * @return the applications the caller may see listed, {@code null} when the caller may see none listed
         */
        List<ApplicationClientId> readableAmong(List<ApplicationClientId> applications);

        record None() implements ApplicationVisibility {
            @Override
            public List<ApplicationClientId> readableAmong(List<ApplicationClientId> applications) {
                return null;
            }
        }

        record All() implements ApplicationVisibility {
            @Override
            public List<ApplicationClientId> readableAmong(List<ApplicationClientId> applications) {
                return applications;
            }
        }

        record Only(Supplier<Set<String>> readableApplicationIds) implements ApplicationVisibility {
            @Override
            public List<ApplicationClientId> readableAmong(List<ApplicationClientId> applications) {
                if (applications.isEmpty()) {
                    return applications;
                }
                var readable = readableApplicationIds.get();
                return applications
                    .stream()
                    .filter(application -> readable.contains(application.applicationId()))
                    .toList();
            }
        }
    }

    public record Output(IntegrationView integration) {}
}
