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
package io.gravitee.repository.mongodb.management.mapper;

import io.gravitee.node.api.Monitoring;
import io.gravitee.node.api.upgrader.UpgradeRecord;
import io.gravitee.repository.management.model.*;
import io.gravitee.repository.management.model.flow.Flow;
import io.gravitee.repository.management.model.integration.IntegrationAgentState;
import io.gravitee.repository.mongodb.management.internal.model.*;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.mapstruct.*;

/**
 * @author Jeoffrey HAEYAERT (jeoffrey.haeyaert at graviteesource.com)
 * @author GraviteeSource Team
 */
@Mapper
public interface GraviteeMapper {
    // AlertEvent mapping
    AlertEvent map(AlertEventMongo toMap);

    AlertEventMongo map(AlertEvent toMap);

    List<AlertEvent> mapAlertEvents(Collection<AlertEventMongo> toMap);

    // AlertTrigger mapping
    AlertTrigger map(AlertTriggerMongo toMap);

    AlertTriggerMongo map(AlertTrigger toMap);

    // ApiHeader mapping
    ApiHeader map(ApiHeaderMongo toMap);

    ApiHeaderMongo map(ApiHeader toMap);

    // ApiKey mapping
    ApiKey map(ApiKeyMongo toMap);

    ApiKeyMongo map(ApiKey toMap);

    List<ApiKey> mapApiKeys(Collection<ApiKeyMongo> toMap);

    // ApiQualityRule mapping
    @Mapping(target = "api", source = "id.api")
    @Mapping(target = "qualityRule", source = "id.qualityRule")
    ApiQualityRule map(ApiQualityRuleMongo toMap);

    @InheritInverseConfiguration
    ApiQualityRuleMongo map(ApiQualityRule toMap);

    // Api mapping
    Api map(ApiMongo toMap);

    ApiMongo map(Api toMap);

    List<Api> mapApis(Collection<ApiMongo> toMap);

    // Application mapping
    Application map(ApplicationMongo toMap);

    ApplicationMongo map(Application toMap);

    // Audit mapping
    Audit map(AuditMongo toMap);

    AuditMongo map(Audit toMap);

    List<Audit> mapAudits(Collection<AuditMongo> toMap);

    // ApiCategoryOrder mapping
    @Mapping(target = "apiId", source = "id.apiId")
    @Mapping(target = "categoryId", source = "id.categoryId")
    ApiCategoryOrder map(ApiCategoryOrderMongo toMap);

    @InheritInverseConfiguration
    ApiCategoryOrderMongo map(ApiCategoryOrder toMap);

    Set<ApiCategoryOrder> map(Collection<ApiCategoryOrderMongo> toMap);

    // Category mapping
    Category map(CategoryMongo toMap);

    CategoryMongo map(Category toMap);

    // ClientCertificate mapping
    ClientCertificate map(ClientCertificateMongo toMap);

    ClientCertificateMongo map(ClientCertificate toMap);

    // ClientRegistrationProvider mapping
    ClientRegistrationProvider map(ClientRegistrationProviderMongo toMap);

    ClientRegistrationProviderMongo map(ClientRegistrationProvider toMap);

    Set<ClientRegistrationProvider> mapClientRegistrationProviders(Collection<ClientRegistrationProviderMongo> toMap);

    // Command mapping
    Command map(CommandMongo toMap);

    CommandMongo map(Command toMap);

    List<Command> mapCommands(Collection<CommandMongo> toMap);

    // CustomUserField mapping
    @Mapping(target = "key", source = "id.key")
    @Mapping(target = "referenceId", source = "id.referenceId")
    @Mapping(target = "referenceType", source = "id.referenceType")
    CustomUserField map(CustomUserFieldMongo toMap);

    @InheritInverseConfiguration
    CustomUserFieldMongo map(CustomUserField toMap);

    // CustomDomain mapping
    AccessPoint map(AccessPointMongo toMap);

    AccessPointMongo map(AccessPoint toMap);

    // Dashboard mapping
    Dashboard map(DashboardMongo toMap);

    DashboardMongo map(Dashboard toMap);

    Set<Dashboard> mapDashboards(Collection<DashboardMongo> toMap);

    // CustomDashboard mapping
    CustomDashboard map(CustomDashboardMongo toMap);

    CustomDashboardMongo map(CustomDashboard toMap);

    Set<CustomDashboard> mapCustomDashboards(Collection<CustomDashboardMongo> toMap);

    CustomDashboardWidget map(CustomDashboardWidgetMongo toMap);

    CustomDashboardWidgetMongo map(CustomDashboardWidget toMap);

    // GammaDashboard mapping
    GammaDashboard map(GammaDashboardMongo toMap);

    GammaDashboardMongo map(GammaDashboard toMap);

    Set<GammaDashboard> mapGammaDashboards(Collection<GammaDashboardMongo> toMap);

    GammaDashboard.Filter map(GammaDashboardMongo.Filter toMap);

    GammaDashboardMongo.Filter map(GammaDashboard.Filter toMap);

    GammaDashboard.TimeRange map(GammaDashboardMongo.TimeRange toMap);

    GammaDashboardMongo.TimeRange map(GammaDashboard.TimeRange toMap);

    // CustomPlugin mapping
    CustomPlugin map(CustomPluginMongo toMap);

    CustomPluginMongo map(CustomPlugin toMap);

    Set<CustomPlugin> mapCustomPlugins(Collection<CustomPluginMongo> toMap);

    // GammaMetricDefinition mapping
    GammaMetricDefinition map(GammaMetricDefinitionMongo toMap);

    GammaMetricDefinitionMongo map(GammaMetricDefinition toMap);

    Set<GammaMetricDefinition> mapGammaMetricDefinitions(Collection<GammaMetricDefinitionMongo> toMap);

    // PortalCategory mapping
    PortalCategory map(PortalCategoryMongo toMap);

    PortalCategoryMongo map(PortalCategory toMap);

    Set<PortalCategory> mapPortalCategories(Collection<PortalCategoryMongo> toMap);

    // Dictionary mapping
    Dictionary map(DictionaryMongo toMap);

    DictionaryMongo map(Dictionary toMap);

    Set<Dictionary> mapDictionaries(Collection<DictionaryMongo> toMap);

    // Entrypoint mapping
    Entrypoint map(EntrypointMongo toMap);

    EntrypointMongo map(Entrypoint toMap);

    // Environment mapping
    Environment map(EnvironmentMongo toMap);

    EnvironmentMongo map(Environment toMap);

    // Event mapping
    @Mapping(target = "expiresAt", ignore = true)
    Event map(EventMongo toMap);

    EventMongo map(Event toMap);

    List<Event> mapEvents(Collection<EventMongo> toMap);

    Event mapEventLatest(EventLatestMongo toMap);

    default List<Event> mapEventLatests(Collection<EventLatestMongo> toMap) {
        return toMap == null ? null : toMap.stream().map(this::mapEventLatest).toList();
    }

    EventLatestMongo mapEvent(Event toMap);

    // Flow mapping
    Flow map(FlowMongo toMap);

    FlowMongo map(Flow toMap);

    // Group mapping
    Group map(GroupMongo toMap);

    GroupMongo map(Group toMap);

    // IdentityProvider mapping
    IdentityProvider map(IdentityProviderMongo toMap);

    IdentityProviderMongo map(IdentityProvider toMap);

    // Installation mapping
    Installation map(InstallationMongo toMap);

    InstallationMongo map(Installation toMap);

    // Integration mapping
    Integration map(IntegrationMongo integrationMongo);

    IntegrationMongo map(Integration toMap);

    IntegrationMongo.AgentState map(IntegrationAgentState toMap);

    default List<IntegrationMongo.ProductPlanSetting> toProductPlanSettingList(
        Map<String, IntegrationAgentState.ProductPlanSetting> settings
    ) {
        if (settings == null) {
            return null;
        }
        return settings
            .entrySet()
            .stream()
            .map(entry -> {
                var setting = new IntegrationMongo.ProductPlanSetting();
                setting.setProductId(entry.getKey());
                setting.setPlanTypes(entry.getValue().getPlanTypes());
                setting.setSource(entry.getValue().getSource());
                return setting;
            })
            .toList();
    }

    default Map<String, IntegrationAgentState.ProductPlanSetting> toProductPlanSettingMap(
        List<IntegrationMongo.ProductPlanSetting> settings
    ) {
        if (settings == null) {
            return null;
        }
        var map = new HashMap<String, IntegrationAgentState.ProductPlanSetting>();
        settings.forEach(setting ->
            map.put(setting.getProductId(), new IntegrationAgentState.ProductPlanSetting(setting.getPlanTypes(), setting.getSource()))
        );
        return map;
    }

    default List<IntegrationMongo.Broker> toBrokerList(Map<String, List<IntegrationAgentState.Broker>> brokers) {
        if (brokers == null) {
            return null;
        }
        return brokers
            .entrySet()
            .stream()
            .flatMap(entry ->
                entry.getValue().isEmpty() ? Stream.of(noBroker(entry.getKey())) : toBrokers(entry.getKey(), entry.getValue())
            )
            .toList();
    }

    private static IntegrationMongo.Broker noBroker(String productId) {
        var broker = new IntegrationMongo.Broker();
        broker.setProductId(productId);
        broker.setNoBroker(true);
        return broker;
    }

    private static Stream<IntegrationMongo.Broker> toBrokers(String productId, List<IntegrationAgentState.Broker> brokers) {
        return brokers
            .stream()
            .map(stored -> {
                var broker = new IntegrationMongo.Broker();
                broker.setProductId(productId);
                broker.setMessagingServiceId(stored.getMessagingServiceId());
                broker.setCloudServiceId(stored.getCloudServiceId());
                broker.setServiceState(stored.getServiceState());
                broker.setBasicAuth(stored.getBasicAuth());
                broker.setManagementPort(stored.getManagementPort());
                broker.setIssueSince(stored.getIssueSince());
                broker.setMsgVpnName(stored.getMsgVpnName());
                broker.setBasicAuthSource(stored.getBasicAuthSource());
                broker.setBasicAuthReadAt(stored.getBasicAuthReadAt());
                return broker;
            });
    }

    default Map<String, List<IntegrationAgentState.Broker>> toBrokerMap(List<IntegrationMongo.Broker> brokers) {
        if (brokers == null) {
            return null;
        }
        var map = new HashMap<String, List<IntegrationAgentState.Broker>>();
        brokers.forEach(broker -> {
            var productBrokers = map.computeIfAbsent(broker.getProductId(), productId -> new ArrayList<>());
            if (Boolean.TRUE.equals(broker.getNoBroker())) {
                return;
            }
            productBrokers.add(
                new IntegrationAgentState.Broker(
                    broker.getMessagingServiceId(),
                    broker.getCloudServiceId(),
                    broker.getServiceState(),
                    broker.getBasicAuth(),
                    broker.getManagementPort(),
                    broker.getIssueSince(),
                    broker.getMsgVpnName(),
                    broker.getBasicAuthSource(),
                    broker.getBasicAuthReadAt()
                )
            );
        });
        return map;
    }

    // Invitation mapping
    Invitation map(InvitationMongo toMap);

    InvitationMongo map(Invitation toMap);

    // AsyncJob mapping
    AsyncJob map(AsyncJobMongo source);
    AsyncJobMongo map(AsyncJob source);

    // License mapping
    @Mapping(target = "referenceId", source = "id.referenceId")
    @Mapping(target = "referenceType", source = "id.referenceType")
    License map(LicenseMongo toMap);

    @InheritInverseConfiguration
    LicenseMongo map(License toMap);

    List<License> mapLicenses(Collection<LicenseMongo> toMap);

    // NodeMonitoring mapping
    Monitoring map(MonitoringMongo toMap);

    MonitoringMongo map(Monitoring toMap);

    // NotificationTemplate mapping
    NotificationTemplate map(NotificationTemplateMongo toMap);

    NotificationTemplateMongo map(NotificationTemplate toMap);

    Set<NotificationTemplate> mapNotificationTemplates(Collection<NotificationTemplateMongo> toMap);

    // Organization mapping
    Organization map(OrganizationMongo toMap);

    OrganizationMongo map(Organization toMap);

    // Page mapping
    @Mapping(target = "visibility", source = "visibility", defaultValue = "PUBLIC")
    Page map(PageMongo toMap);

    @Mapping(target = "visibility", source = "visibility", defaultValue = "PUBLIC")
    PageMongo map(Page toMap);

    @InheritConfiguration
    List<Page> mapPages(Collection<PageMongo> toMap);

    // PageRevision mapping
    @Mapping(target = "pageId", source = "id.pageId")
    @Mapping(target = "revision", source = "id.revision")
    PageRevision map(PageRevisionMongo toMap);

    @InheritInverseConfiguration
    PageRevisionMongo map(PageRevision toMap);

    // Plan mapping
    Plan map(PlanMongo toMap);

    PlanMongo map(Plan toMap);

    // Portal mapping
    Portal map(PortalMongo toMap);
    PortalMongo map(Portal toMap);
    List<Portal> mapPortals(Collection<PortalMongo> toMap);

    // Portal listing mapping
    PortalListing map(PortalListingMongo toMap);
    PortalListingMongo map(PortalListing toMap);

    // Portal menu links mapping
    PortalMenuLink map(PortalMenuLinkMongo toMap);
    PortalMenuLinkMongo map(PortalMenuLink toMap);
    List<PortalMenuLink> mapPortalMenuLinks(Collection<PortalMenuLinkMongo> toMap);

    // PortalNotification mapping
    PortalNotification map(PortalNotificationMongo toMap);

    PortalNotificationMongo map(PortalNotification toMap);

    // Promotion mapping
    Promotion map(PromotionMongo toMap);

    PromotionMongo map(Promotion toMap);

    List<Promotion> mapPromotions(Collection<PromotionMongo> toMap);

    // QualityRule mapping
    QualityRule map(QualityRuleMongo toMap);

    QualityRuleMongo map(QualityRule toMap);

    // Subscription mapping
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "generalConditionsContentPageId", source = "generalConditionsContentRevision.pageId")
    @Mapping(target = "generalConditionsContentRevision", source = "generalConditionsContentRevision.revision")
    Subscription map(SubscriptionMongo toMap);

    @InheritInverseConfiguration
    @Mapping(target = "activeKeyHash", ignore = true)
    SubscriptionMongo map(Subscription toMap);

    @InheritConfiguration
    List<Subscription> mapSubscriptions(Collection<SubscriptionMongo> toMap);

    // Tag mapping
    Tag map(TagMongo toMap);

    TagMongo map(Tag toMap);

    // Tenant mapping
    Tenant map(TenantMongo toMap);

    TenantMongo map(Tenant toMap);

    // Theme mapping
    Theme map(ThemeMongo toMap);

    ThemeMongo map(Theme toMap);

    // Ticket mapping
    Ticket map(TicketMongo toMap);

    TicketMongo map(Ticket toMap);

    List<Ticket> mapTickets(Collection<TicketMongo> toMap);

    // Token mapping
    Token map(TokenMongo toMap);

    TokenMongo map(Token toMap);

    // UpgradeRecord mapping
    UpgradeRecord map(UpgradeRecordMongo toMap);

    UpgradeRecordMongo map(UpgradeRecord toMap);

    // User mapping
    User map(UserMongo toMap);

    UserMongo map(User toMap);

    List<User> mapUserList(Collection<UserMongo> toMap);

    Set<User> mapUsers(Collection<UserMongo> toMap);

    // Workflow mapping
    Workflow map(WorkflowMongo toMap);

    WorkflowMongo map(Workflow toMap);

    List<Integration> mapIntegrationsList(Collection<IntegrationMongo> toMap);

    // Guardrail mapping
    GuardrailMongo map(Guardrail item);
    Guardrail map(GuardrailMongo item);

    // SharedPolicyGroup mapping
    SharedPolicyGroupMongo map(SharedPolicyGroup item);
    SharedPolicyGroup map(SharedPolicyGroupMongo item);

    // SharedPolicyGroupHistory mapping
    SharedPolicyGroupHistoryMongo mapHistory(SharedPolicyGroup item);
    SharedPolicyGroup mapHistory(SharedPolicyGroupHistoryMongo item);

    // Scoring mapping
    ScoringReport map(ScoringReportMongo source);
    List<ScoringReport> map(List<ScoringReportMongo> source);

    ScoringReportMongo map(ScoringReport source);
    ScoringRuleset map(ScoringRulesetMongo source);
    ScoringRulesetMongo map(ScoringRuleset source);

    ScoringFunction map(ScoringFunctionMongo source);
    ScoringFunctionMongo map(ScoringFunction source);

    Cluster map(ClusterMongo source);
    ClusterMongo map(Cluster source);

    // KafkaPortRange mapping
    KafkaPortRange map(KafkaPortRangeMongo source);
    KafkaPortRangeMongo map(KafkaPortRange source);

    // PortalNavigationItem mapping
    PortalNavigationItem map(PortalNavigationItemMongo toMap);
    PortalNavigationItemMongo map(PortalNavigationItem toMap);

    // PortalPageContent mapping
    PortalPageContent map(PortalPageContentMongo toMap);
    PortalPageContentMongo map(PortalPageContent toMap);

    // ApiProduct mapping
    ApiProduct map(ApiProductMongo toMap);
    ApiProductMongo map(ApiProduct toMap);

    // AiWorkspaceComponent mapping
    AiWorkspaceComponent map(AiWorkspaceComponentMongo toMap);
    AiWorkspaceComponentMongo map(AiWorkspaceComponent toMap);

    Secret map(SecretMongo toMap);
    SecretMongo map(Secret toMap);

    OrganizationKey map(OrganizationKeyMongo toMap);
    OrganizationKeyMongo map(OrganizationKey toMap);

    Credential map(CredentialMongo toMap);
    CredentialMongo map(Credential toMap);

    LiveSession map(LiveSessionMongo toMap);
    LiveSessionMongo map(LiveSession toMap);

    ClientCertificateRequest map(ClientCertificateRequestMongo toMap);
    ClientCertificateRequestMongo map(ClientCertificateRequest toMap);

    CnReservation map(CnReservationMongo toMap);
    CnReservationMongo map(CnReservation toMap);

    FederatedSubscriptionStatus map(FederatedSubscriptionStatusMongo toMap);
    FederatedSubscriptionStatusMongo map(FederatedSubscriptionStatus toMap);

    // SubscriptionForm mapping
    SubscriptionForm map(SubscriptionFormMongo toMap);
    SubscriptionFormMongo map(SubscriptionForm toMap);
}
