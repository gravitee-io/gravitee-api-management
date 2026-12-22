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
package io.gravitee.repository.management;

import org.junit.platform.suite.api.SelectClasses;
import org.junit.platform.suite.api.Suite;

/**
 * Developer entry point to run the whole repository test battery against a single database from the IDE
 * (see the {@code .run/Repository - *} run configurations). Not picked up by Surefire (its name does not end
 * with {@code Test}), so it never runs during the Maven build; each repository module runs these tests itself.
 *
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@Suite
@SelectClasses(
    {
        AccessPointRepositoryTest.class,
        AlertEventRepositoryTest.class,
        AlertRepositoryTest.class,
        ApiHeaderRepositoryTest.class,
        ApiKeyRepositoryTest.class,
        ApiProductRepositoryTest.class,
        ApiQualityRuleRepositoryTest.class,
        ApiRepositoryTest.class,
        ApplicationRepositoryTest.class,
        AuditRepositoryTest.class,
        CategoryRepositoryTest.class,
        ClientCertificateRepositoryTest.class,
        ClientCertificateRequestRepositoryTest.class,
        CnReservationRepositoryTest.class,
        FederatedSubscriptionStatusRepositoryTest.class,
        ClientRegistrationProviderRepositoryTest.class,
        CommandRepositoryTest.class,
        CustomUserFieldsRepositoryTest.class,
        CustomDashboardRepositoryTest.class,
        DashboardRepositoryTest.class,
        GammaDashboardRepositoryTest.class,
        GammaMetricDefinitionRepositoryTest.class,
        CustomPluginRepositoryTest.class,
        DictionaryRepositoryTest.class,
        EntrypointRepositoryTest.class,
        EnvironmentRepositoryTest.class,
        EventRepositoryTest.class,
        EventRepository_CleanEventsTest.class,
        FlowRepositoryTest.class,
        FlowV4RepositoryTest.class,
        GenericNotificationConfigRepositoryTest.class,
        GroupRepositoryTest.class,
        IdentityProviderActivationRepositoryTest.class,
        IdentityProviderRepositoryTest.class,
        InstallationRepositoryTest.class,
        IntegrationRepositoryTest.class,
        InvitationRepositoryTest.class,
        KafkaPortRangeRepositoryTest.class,
        MediaRepositoryTest.class,
        MembershipRepositoryTest.class,
        MetadataRepositoryTest.class,
        NodeMonitoringRepositoryTest.class,
        NotificationTemplateRepositoryTest.class,
        OrganizationRepositoryTest.class,
        LicenseRepositoryTest.class,
        LiveSessionRepositoryTest.class,
        PageRepository_searchTest.class,
        PageRepositoryTest.class,
        PageRevisionRepositoryTest.class,
        ParameterRepositoryTest.class,
        PlanRepositoryTest.class,
        PortalNotificationConfigRepositoryTest.class,
        PortalNotificationRepositoryTest.class,
        PromotionRepositoryTest.class,
        QualityRuleRepositoryTest.class,
        RatingRepositoryTest.class,
        RoleRepositoryTest.class,
        GuardrailRepositoryTest.class,
        SharedPolicyGroupRepositoryTest.class,
        SubscriptionRepositoryTest.class,
        TagRepositoryTest.class,
        TenantRepositoryTest.class,
        ThemeRepositoryTest.class,
        TicketRepositoryTest.class,
        TokenRepositoryTest.class,
        UserRepositoryTest.class,
        WorkflowRepositoryTest.class,
        ClusterRepositoryTest.class,
    }
)
public class RepositoryTestSuite {}
