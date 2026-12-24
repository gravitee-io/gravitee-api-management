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
package io.gravitee.rest.api.management.v2.rest.mapper;

import static io.gravitee.apim.core.integration.use_case.DiscoveryUseCase.Output.State.NEW;
import static io.gravitee.apim.core.integration.use_case.DiscoveryUseCase.Output.State.UPDATE;

import io.gravitee.apim.core.async_job.model.AsyncJob;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus.DeletionState;
import io.gravitee.apim.core.integration.model.CertificateOnlyAccess;
import io.gravitee.apim.core.integration.model.Integration;
import io.gravitee.apim.core.integration.model.IntegrationHealth;
import io.gravitee.apim.core.integration.model.IntegrationView;
import io.gravitee.apim.core.integration.model.ProductPlanSetting.Source;
import io.gravitee.apim.core.integration.use_case.DiscoveryUseCase;
import io.gravitee.apim.core.integration.use_case.UpdateIntegrationUseCase;
import io.gravitee.node.logging.NodeLoggerFactory;
import io.gravitee.rest.api.management.v2.rest.model.AsyncJobStatus;
import io.gravitee.rest.api.management.v2.rest.model.BrokerBasicAuthenticationRead;
import io.gravitee.rest.api.management.v2.rest.model.CreateIntegration;
import io.gravitee.rest.api.management.v2.rest.model.IngestionJob;
import io.gravitee.rest.api.management.v2.rest.model.IngestionPreviewResponse;
import io.gravitee.rest.api.management.v2.rest.model.IngestionPreviewResponseApisInner;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationAccessLeftToRemove;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationAgentState;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationBrokerCertificateOnlyIssue;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationProductCertificateOnlyAccess;
import io.gravitee.rest.api.management.v2.rest.model.IntegrationSelfHostedDeclaration;
import io.gravitee.rest.api.management.v2.rest.model.PlanSecurityType;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ValueMapping;
import org.mapstruct.factory.Mappers;
import org.slf4j.Logger;

/**
 * @author Remi Baptiste (remi.baptiste at graviteesource.com)
 * @author GraviteeSource Team
 */
@Mapper(uses = { ConfigurationSerializationMapper.class, DateMapper.class })
public interface IntegrationMapper {
    Logger log = NodeLoggerFactory.getLogger(IntegrationMapper.class);
    IntegrationMapper INSTANCE = Mappers.getMapper(IntegrationMapper.class);

    default Integration map(CreateIntegration source, String environmentId) {
        return "A2A".equals(source.getProvider())
            ? mapToA2aIntegration(source).withEnvironmentId(environmentId)
            : mapToApiIntegration(source).withEnvironmentId(environmentId);
    }

    Integration.ApiIntegration mapToApiIntegration(CreateIntegration source);

    Integration.A2aIntegration mapToA2aIntegration(CreateIntegration source);

    IngestionJob map(AsyncJob source);

    /** Only the deletions still to do are listed. */
    @ValueMapping(source = MappingConstants.ANY_REMAINING, target = MappingConstants.NULL)
    IntegrationAccessLeftToRemove.StateEnum map(DeletionState source);

    @Mapping(target = "id", expression = "java(source.id())")
    @Mapping(target = "name", expression = "java(source.name())")
    @Mapping(target = "description", expression = "java(source.description())")
    @Mapping(target = "provider", expression = "java(source.provider())")
    @Mapping(target = "groups", expression = "java(List.copyOf(source.groups()))")
    @Mapping(target = "agentState", expression = "java(mapAgentState(source))")
    io.gravitee.rest.api.management.v2.rest.model.Integration map(Integration source);

    default io.gravitee.rest.api.management.v2.rest.model.Integration map(IntegrationView source) {
        return switch (source.getIntegration()) {
            case Integration.A2aIntegration a2aIntegration -> map(source, a2aIntegration);
            default -> map(source, source.getIntegration());
        };
    }

    @Mapping(target = "id", expression = "java(integration.id())")
    @Mapping(target = "name", expression = "java(integration.name())")
    @Mapping(target = "description", expression = "java(integration.description())")
    @Mapping(target = "provider", expression = "java(integration.provider())")
    @Mapping(target = "groups", expression = "java(List.copyOf(integration.groups()))")
    @Mapping(target = "agentState", expression = "java(mapAgentState(source, integration))")
    io.gravitee.rest.api.management.v2.rest.model.Integration map(IntegrationView source, Integration integration);

    @Mapping(target = "id", expression = "java(integration.id())")
    @Mapping(target = "name", expression = "java(integration.name())")
    @Mapping(target = "description", expression = "java(integration.description())")
    @Mapping(target = "provider", expression = "java(integration.provider())")
    @Mapping(target = "groups", expression = "java(List.copyOf(integration.groups()))")
    io.gravitee.rest.api.management.v2.rest.model.Integration map(IntegrationView source, Integration.A2aIntegration integration);

    List<io.gravitee.rest.api.management.v2.rest.model.Integration> map(Set<Integration> source);

    UpdateIntegrationUseCase.Input.UpdateFields map(io.gravitee.rest.api.management.v2.rest.model.UpdateIntegration source);

    AsyncJobStatus map(AsyncJob.Status source);

    io.gravitee.rest.api.management.v2.rest.model.IntegrationHealth map(IntegrationHealth health);

    default IntegrationAgentState mapAgentState(Integration integration) {
        if (!(integration instanceof Integration.ApiIntegration apiIntegration)) {
            return null;
        }
        if (apiIntegration.agentState() == null && !apiIntegration.agentUpgradeRequired()) {
            return null;
        }
        var state = apiIntegration.agentStateOrInitial();
        IntegrationAgentState.HoldReasonEnum holdReason = null;
        if (state.organizationUnreadable()) {
            holdReason = IntegrationAgentState.HoldReasonEnum.ORGANIZATION_UNREADABLE;
        } else if (state.organizationMismatch()) {
            holdReason = IntegrationAgentState.HoldReasonEnum.ORGANIZATION_MISMATCH;
        }
        return new IntegrationAgentState()
            .capabilities(state.capabilities() != null ? state.capabilities().stream().sorted().toList() : null)
            .mtlsSupported(state.mtlsSupported())
            .recordedOrganizationId(state.recordedOrganizationId())
            .held(state.held())
            .holdReason(holdReason)
            .holdMessage(state.holdMessage())
            .agentUpgradeRequired(apiIntegration.agentUpgradeRequired())
            .agentDowngraded(state.downgraded())
            .tokenRefused(state.tokenRefused())
            .statusSyncFailure(state.statusSyncFailure())
            .defaultPlanTypes(defaultPlanTypes(state))
            .certificateOnlyAccess(mapCertificateOnlyAccess(state))
            .selfHostedDeclarations(
                state.selfHostedDeclarations() != null ? state.selfHostedDeclarations().stream().map(this::map).toList() : null
            )
            .selfHostedProductCount(selfHostedProductCount(state))
            .selfHostedDroppedCount(selfHostedDroppedCount(state));
    }

    default IntegrationSelfHostedDeclaration map(
        io.gravitee.apim.core.integration.model.IntegrationAgentState.SelfHostedDeclaration declaration
    ) {
        return new IntegrationSelfHostedDeclaration()
            .messagingServiceId(declaration.messagingServiceId())
            .declaredBy(declaration.declaredBy())
            .declaredAt(declaration.declaredAt() != null ? declaration.declaredAt().atOffset(ZoneOffset.UTC) : null)
            .acceptance(declaration.acceptance())
            .droppedAt(declaration.droppedAt() != null ? declaration.droppedAt().atOffset(ZoneOffset.UTC) : null);
    }

    /** Null when no product uses the default: the agent reports it only through the products that do. */
    private static List<PlanSecurityType> defaultPlanTypes(io.gravitee.apim.core.integration.model.IntegrationAgentState state) {
        if (state.productPlanSettings() == null) {
            return null;
        }
        var planTypes = state
            .productPlanSettings()
            .values()
            .stream()
            .filter(setting -> setting.source() == Source.INTEGRATION_DEFAULT || setting.source() == Source.BUILT_IN)
            .filter(setting -> setting.planTypes() != null)
            .flatMap(setting -> setting.planTypes().stream())
            .map(planType -> PlanSecurityType.valueOf(planType.name()))
            .distinct()
            .sorted()
            .toList();
        return planTypes.isEmpty() ? null : planTypes;
    }

    private static Integer selfHostedDroppedCount(io.gravitee.apim.core.integration.model.IntegrationAgentState state) {
        if (state.selfHostedDeclarations() == null || state.selfHostedDeclarations().isEmpty()) {
            return null;
        }
        return (int) state
            .selfHostedDeclarations()
            .stream()
            .filter(declaration -> !declaration.holds())
            .count();
    }

    private static Integer selfHostedProductCount(io.gravitee.apim.core.integration.model.IntegrationAgentState state) {
        if (state.brokers() == null || state.selfHostedDeclarations() == null || state.selfHostedDeclarations().isEmpty()) {
            return null;
        }
        return (int) state
            .brokers()
            .keySet()
            .stream()
            .filter(productId -> !state.certificateOnlyAccess(productId, productId).selfHosted().isEmpty())
            .count();
    }

    private static List<IntegrationProductCertificateOnlyAccess> mapCertificateOnlyAccess(
        io.gravitee.apim.core.integration.model.IntegrationAgentState state
    ) {
        if (state.brokers() == null) {
            return null;
        }
        return state
            .brokers()
            .keySet()
            .stream()
            .sorted()
            .map(productId -> {
                var access = state.certificateOnlyAccess(productId, productId);
                var notCheckedOnAllBrokers = access.allBrokersChecked() ? null : CertificateOnlyAccess.NOT_CHECKED_ON_ALL_BROKERS_MESSAGE;
                return new IntegrationProductCertificateOnlyAccess()
                    .productId(productId)
                    .confirmed(access.confirmed())
                    .notCheckedOnAllBrokers(notCheckedOnAllBrokers)
                    .brokers(mapBrokerIssues(access))
                    .brokerReads(mapBrokerReads(state.resolvedBrokersOf(productId)));
            })
            .toList();
    }

    /** One entry per broker of the product that is not confirmed. */
    static List<IntegrationBrokerCertificateOnlyIssue> mapBrokerIssues(CertificateOnlyAccess access) {
        return access
            .issues()
            .stream()
            .map(issue ->
                new IntegrationBrokerCertificateOnlyIssue()
                    .messagingServiceId(issue.broker())
                    .msgVpnName(issue.msgVpnName())
                    .issue(IntegrationBrokerCertificateOnlyIssue.IssueEnum.fromValue(issue.issue().name()))
                    .message(access.message(issue))
                    .since(issue.since() != null ? issue.since().atOffset(ZoneOffset.UTC) : null)
            )
            .toList();
    }

    /** The last basic authentication read of each broker; a value this version does not know is left out. */
    static List<BrokerBasicAuthenticationRead> mapBrokerReads(
        List<io.gravitee.apim.core.integration.model.IntegrationAgentState.Broker> brokers
    ) {
        return brokers
            .stream()
            .map(broker -> {
                var fromMissionControl = "MISSION_CONTROL".equals(broker.basicAuthSource());
                return new BrokerBasicAuthenticationRead()
                    .messagingServiceId(broker.messagingServiceId())
                    .msgVpnName(broker.msgVpnName() == null || broker.msgVpnName().isBlank() ? null : broker.msgVpnName())
                    .basicAuthentication(
                        switch (broker.basicAuth()) {
                            case "ENABLED" -> BrokerBasicAuthenticationRead.BasicAuthenticationEnum.ENABLED;
                            case "DISABLED" -> BrokerBasicAuthenticationRead.BasicAuthenticationEnum.DISABLED;
                            case null, default -> null;
                        }
                    )
                    .source(
                        switch (broker.basicAuthSource()) {
                            case "BROKER" -> BrokerBasicAuthenticationRead.SourceEnum.BROKER;
                            case "MISSION_CONTROL" -> BrokerBasicAuthenticationRead.SourceEnum.MISSION_CONTROL;
                            case null, default -> null;
                        }
                    )
                    .message(fromMissionControl ? "Mission Control value, can be several hours behind the broker" : null)
                    .readAt(broker.basicAuthReadAt() != null ? broker.basicAuthReadAt().atOffset(ZoneOffset.UTC) : null);
            })
            .toList();
    }

    default IntegrationAgentState mapAgentState(IntegrationView view, Integration integration) {
        var agentState = mapAgentState(integration);
        if (agentState == null) {
            return null;
        }
        if (view.getDeclarantNames() != null) {
            agentState
                .getSelfHostedDeclarations()
                .forEach(declaration -> declaration.setDeclaredByName(view.getDeclarantNames().get(declaration.getDeclaredBy())));
        }
        return agentState.statusSyncError(view.getStatusSyncError());
    }

    static IngestionPreviewResponse mapper(DiscoveryUseCase.Output preview) {
        return new IngestionPreviewResponse()
            .totalCount(preview.apis().size())
            .newCount(
                preview
                    .apis()
                    .stream()
                    .filter(api -> api.state() == NEW)
                    .count()
            )
            .updateCount(
                preview
                    .apis()
                    .stream()
                    .filter(api -> api.state() == UPDATE)
                    .count()
            )
            .apis(
                preview
                    .apis()
                    .stream()
                    .map(a ->
                        new IngestionPreviewResponseApisInner()
                            .id(a.id())
                            .name(a.name())
                            .version(a.version())
                            .state(
                                switch (a.state()) {
                                    case NEW -> IngestionPreviewResponseApisInner.StateEnum.NEW;
                                    case UPDATE -> IngestionPreviewResponseApisInner.StateEnum.UPDATE;
                                }
                            )
                    )
                    .toList()
            )
            .isPartiallyDiscovered(preview.isPartialDiscovery());
    }
}
