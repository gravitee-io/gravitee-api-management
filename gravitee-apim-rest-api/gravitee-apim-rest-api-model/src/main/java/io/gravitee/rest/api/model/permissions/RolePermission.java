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
package io.gravitee.rest.api.model.permissions;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Schema(enumAsRef = true)
public enum RolePermission {
    API_DEFINITION(RoleScope.API, ApiPermission.DEFINITION),
    API_PLAN(RoleScope.API, ApiPermission.PLAN),
    API_SUBSCRIPTION(RoleScope.API, ApiPermission.SUBSCRIPTION),
    API_MEMBER(RoleScope.API, ApiPermission.MEMBER),
    API_METADATA(RoleScope.API, ApiPermission.METADATA),
    API_ANALYTICS(RoleScope.API, ApiPermission.ANALYTICS),
    API_EVENT(RoleScope.API, ApiPermission.EVENT),
    API_HEALTH(RoleScope.API, ApiPermission.HEALTH),
    API_LOG(RoleScope.API, ApiPermission.LOG),
    API_NATIVE_LOG(RoleScope.API, ApiPermission.NATIVE_LOG),
    API_NATIVE_ANALYTICS(RoleScope.API, ApiPermission.NATIVE_ANALYTICS),
    API_LIVE_SESSION(RoleScope.API, ApiPermission.LIVE_SESSION),
    API_DOCUMENTATION(RoleScope.API, ApiPermission.DOCUMENTATION),
    API_GATEWAY_DEFINITION(RoleScope.API, ApiPermission.GATEWAY_DEFINITION),
    API_AUDIT(RoleScope.API, ApiPermission.AUDIT),
    API_RATING(RoleScope.API, ApiPermission.RATING),
    API_RATING_ANSWER(RoleScope.API, ApiPermission.RATING_ANSWER),
    API_NOTIFICATION(RoleScope.API, ApiPermission.NOTIFICATION),
    API_MESSAGE(RoleScope.API, ApiPermission.MESSAGE),
    API_ALERT(RoleScope.API, ApiPermission.ALERT),
    API_RESPONSE_TEMPLATES(RoleScope.API, ApiPermission.RESPONSE_TEMPLATES),
    API_REVIEWS(RoleScope.API, ApiPermission.REVIEWS),
    API_QUALITY_RULE(RoleScope.API, ApiPermission.QUALITY_RULE),

    APPLICATION_DEFINITION(RoleScope.APPLICATION, ApplicationPermission.DEFINITION),
    APPLICATION_MEMBER(RoleScope.APPLICATION, ApplicationPermission.MEMBER),
    APPLICATION_ANALYTICS(RoleScope.APPLICATION, ApplicationPermission.ANALYTICS),
    APPLICATION_LOG(RoleScope.APPLICATION, ApplicationPermission.LOG),
    APPLICATION_SUBSCRIPTION(RoleScope.APPLICATION, ApplicationPermission.SUBSCRIPTION),
    APPLICATION_NOTIFICATION(RoleScope.APPLICATION, ApplicationPermission.NOTIFICATION),
    APPLICATION_ALERT(RoleScope.APPLICATION, ApiPermission.ALERT),
    APPLICATION_METADATA(RoleScope.APPLICATION, ApiPermission.METADATA),

    GROUP_MEMBER(RoleScope.GROUP, GroupPermission.MEMBER),
    GROUP_INVITATION(RoleScope.GROUP, GroupPermission.INVITATION),

    ENVIRONMENT_INSTANCE(RoleScope.ENVIRONMENT, EnvironmentPermission.INSTANCE),
    ENVIRONMENT_GROUP(RoleScope.ENVIRONMENT, EnvironmentPermission.GROUP),
    ENVIRONMENT_TAG(RoleScope.ENVIRONMENT, EnvironmentPermission.TAG),
    ENVIRONMENT_TENANT(RoleScope.ENVIRONMENT, EnvironmentPermission.TENANT),
    ENVIRONMENT_API(RoleScope.ENVIRONMENT, EnvironmentPermission.API),
    ENVIRONMENT_APPLICATION(RoleScope.ENVIRONMENT, EnvironmentPermission.APPLICATION),
    ENVIRONMENT_PLATFORM(RoleScope.ENVIRONMENT, EnvironmentPermission.PLATFORM),
    ENVIRONMENT_AUDIT(RoleScope.ENVIRONMENT, EnvironmentPermission.AUDIT),
    ENVIRONMENT_NOTIFICATION(RoleScope.ENVIRONMENT, EnvironmentPermission.NOTIFICATION),
    ENVIRONMENT_MESSAGE(RoleScope.ENVIRONMENT, EnvironmentPermission.MESSAGE),
    ENVIRONMENT_DICTIONARY(RoleScope.ENVIRONMENT, EnvironmentPermission.DICTIONARY),
    ENVIRONMENT_ALERT(RoleScope.ENVIRONMENT, EnvironmentPermission.ALERT),
    ENVIRONMENT_ENTRYPOINT(RoleScope.ENVIRONMENT, EnvironmentPermission.ENTRYPOINT),
    ENVIRONMENT_SETTINGS(RoleScope.ENVIRONMENT, EnvironmentPermission.SETTINGS),
    ENVIRONMENT_QUALITY_RULE(RoleScope.ENVIRONMENT, EnvironmentPermission.QUALITY_RULE),
    ENVIRONMENT_DASHBOARD(RoleScope.ENVIRONMENT, EnvironmentPermission.DASHBOARD),
    ENVIRONMENT_METADATA(RoleScope.ENVIRONMENT, EnvironmentPermission.METADATA),
    ENVIRONMENT_DOCUMENTATION(RoleScope.ENVIRONMENT, EnvironmentPermission.DOCUMENTATION),
    ENVIRONMENT_CATEGORY(RoleScope.ENVIRONMENT, EnvironmentPermission.CATEGORY),
    ENVIRONMENT_TOP_APIS(RoleScope.ENVIRONMENT, EnvironmentPermission.TOP_APIS),
    ENVIRONMENT_API_HEADER(RoleScope.ENVIRONMENT, EnvironmentPermission.API_HEADER),
    ENVIRONMENT_CLIENT_REGISTRATION_PROVIDER(RoleScope.ENVIRONMENT, EnvironmentPermission.CLIENT_REGISTRATION_PROVIDER),
    ENVIRONMENT_THEME(RoleScope.ENVIRONMENT, EnvironmentPermission.THEME),
    ENVIRONMENT_IDENTITY_PROVIDER_ACTIVATION(RoleScope.ENVIRONMENT, EnvironmentPermission.IDENTITY_PROVIDER_ACTIVATION),
    ENVIRONMENT_INTEGRATION(RoleScope.ENVIRONMENT, EnvironmentPermission.INTEGRATION),
    ENVIRONMENT_SHARED_POLICY_GROUP(RoleScope.ENVIRONMENT, EnvironmentPermission.SHARED_POLICY_GROUP),
    ENVIRONMENT_GUARDRAIL(RoleScope.ENVIRONMENT, EnvironmentPermission.GUARDRAIL),
    ENVIRONMENT_CLUSTER(RoleScope.ENVIRONMENT, EnvironmentPermission.CLUSTER),
    ENVIRONMENT_SECRET(RoleScope.ENVIRONMENT, EnvironmentPermission.SECRET),
    ENVIRONMENT_CREDENTIAL(RoleScope.ENVIRONMENT, EnvironmentPermission.CREDENTIAL),
    ENVIRONMENT_API_PRODUCT(RoleScope.ENVIRONMENT, EnvironmentPermission.API_PRODUCT),
    ENVIRONMENT_AUTHORIZATION(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHORIZATION),
    ENVIRONMENT_PORTAL(RoleScope.ENVIRONMENT, EnvironmentPermission.PORTAL),
    ENVIRONMENT_EDGE_CONFIGURATION(RoleScope.ENVIRONMENT, EnvironmentPermission.EDGE_CONFIGURATION),
    ENVIRONMENT_AM_CONFIGURATION(RoleScope.ENVIRONMENT, EnvironmentPermission.AM_CONFIGURATION),
    ENVIRONMENT_AGENT_IDENTITY(RoleScope.ENVIRONMENT, EnvironmentPermission.AGENT_IDENTITY),
    ENVIRONMENT_AUTHZ_ENTITIES(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_ENTITIES),
    ENVIRONMENT_AUTHZ_POLICIES(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_POLICIES),
    ENVIRONMENT_AUTHZ_PDP(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_PDP),
    ENVIRONMENT_AUTHZ_SCHEMA(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_SCHEMA),
    ENVIRONMENT_AI_CATALOG(RoleScope.ENVIRONMENT, EnvironmentPermission.AI_CATALOG),
    ENVIRONMENT_EXPLORER(RoleScope.ENVIRONMENT, EnvironmentPermission.EXPLORER),
    ENVIRONMENT_AI_WORKSPACE(RoleScope.ENVIRONMENT, EnvironmentPermission.AI_WORKSPACE),
    ENVIRONMENT_AUTHZ_SCIM_CONNECTION(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_SCIM_CONNECTION),
    ENVIRONMENT_AUTHZ_SCIM_SYNC(RoleScope.ENVIRONMENT, EnvironmentPermission.AUTHZ_SCIM_SYNC),
    ENVIRONMENT_HITL_RULES(RoleScope.ENVIRONMENT, EnvironmentPermission.HITL_RULES),
    ENVIRONMENT_HITL_DECISIONS(RoleScope.ENVIRONMENT, EnvironmentPermission.HITL_DECISIONS),
    ENVIRONMENT_HITL_NOTIFICATIONS(RoleScope.ENVIRONMENT, EnvironmentPermission.HITL_NOTIFICATIONS),
    ENVIRONMENT_CLIENT_CERTIFICATE(RoleScope.ENVIRONMENT, EnvironmentPermission.CLIENT_CERTIFICATE),
    ENVIRONMENT_FEDERATED_SUBSCRIPTION(RoleScope.ENVIRONMENT, EnvironmentPermission.FEDERATED_SUBSCRIPTION),
    ENVIRONMENT_AI_HUB(RoleScope.ENVIRONMENT, EnvironmentPermission.AI_HUB),

    ORGANIZATION_USERS(RoleScope.ORGANIZATION, OrganizationPermission.USER),
    ORGANIZATION_USERS_TOKEN(RoleScope.ORGANIZATION, OrganizationPermission.USER_TOKEN),
    ORGANIZATION_ROLE(RoleScope.ORGANIZATION, OrganizationPermission.ROLE),
    ORGANIZATION_ENVIRONMENT(RoleScope.ORGANIZATION, OrganizationPermission.ENVIRONMENT),
    ORGANIZATION_CUSTOM_USER_FIELDS(RoleScope.ORGANIZATION, OrganizationPermission.CUSTOM_USER_FIELDS),
    ORGANIZATION_IDENTITY_PROVIDER(RoleScope.ORGANIZATION, OrganizationPermission.IDENTITY_PROVIDER),
    ORGANIZATION_IDENTITY_PROVIDER_ACTIVATION(RoleScope.ORGANIZATION, OrganizationPermission.IDENTITY_PROVIDER_ACTIVATION),
    ORGANIZATION_NOTIFICATION_TEMPLATES(RoleScope.ORGANIZATION, OrganizationPermission.NOTIFICATION_TEMPLATES),
    ORGANIZATION_SETTINGS(RoleScope.ORGANIZATION, OrganizationPermission.SETTINGS),
    ORGANIZATION_INSTALLATION(RoleScope.ORGANIZATION, OrganizationPermission.INSTALLATION),
    ORGANIZATION_TAG(RoleScope.ORGANIZATION, OrganizationPermission.TAG),
    ORGANIZATION_TENANT(RoleScope.ORGANIZATION, OrganizationPermission.TENANT),
    ORGANIZATION_ENTRYPOINT(RoleScope.ORGANIZATION, OrganizationPermission.ENTRYPOINT),
    ORGANIZATION_POLICIES(RoleScope.ORGANIZATION, OrganizationPermission.POLICIES),
    ORGANIZATION_AUDIT(RoleScope.ORGANIZATION, OrganizationPermission.AUDIT),
    ORGANIZATION_LICENSE_MANAGEMENT(RoleScope.ORGANIZATION, OrganizationPermission.LICENSE_MANAGEMENT),

    INTEGRATION_DEFINITION(RoleScope.INTEGRATION, IntegrationPermission.DEFINITION),
    INTEGRATION_MEMBER(RoleScope.INTEGRATION, IntegrationPermission.MEMBER),

    CLUSTER_ANALYTICS(RoleScope.CLUSTER, ClusterPermission.ANALYTICS),
    CLUSTER_CONFIGURATION(RoleScope.CLUSTER, ClusterPermission.CONFIGURATION),
    CLUSTER_DEFINITION(RoleScope.CLUSTER, ClusterPermission.DEFINITION),
    CLUSTER_MEMBER(RoleScope.CLUSTER, ClusterPermission.MEMBER),

    API_PRODUCT_DEFINITION(RoleScope.API_PRODUCT, ApiProductPermission.DEFINITION),
    API_PRODUCT_PLAN(RoleScope.API_PRODUCT, ApiProductPermission.PLAN),
    API_PRODUCT_SUBSCRIPTION(RoleScope.API_PRODUCT, ApiProductPermission.SUBSCRIPTION),
    API_PRODUCT_NOTIFICATION(RoleScope.API_PRODUCT, ApiProductPermission.NOTIFICATION),
    API_PRODUCT_MEMBER(RoleScope.API_PRODUCT, ApiProductPermission.MEMBER),

    AI_CATALOG_DEFINITION(RoleScope.AI_CATALOG, AiCatalogPermission.DEFINITION),
    AI_CATALOG_MEMBER(RoleScope.AI_CATALOG, AiCatalogPermission.MEMBER),

    EXPLORER_CONFIGURATION(RoleScope.EXPLORER, ExplorerPermission.CONFIGURATION),
    EXPLORER_MEMBER(RoleScope.EXPLORER, ExplorerPermission.MEMBER),

    AI_WORKSPACE_DEFINITION(RoleScope.AI_WORKSPACE, AiWorkspacePermission.DEFINITION),
    AI_WORKSPACE_PLAN(RoleScope.AI_WORKSPACE, AiWorkspacePermission.PLAN),
    AI_WORKSPACE_USER(RoleScope.AI_WORKSPACE, AiWorkspacePermission.USER),
    AI_WORKSPACE_MEMBER(RoleScope.AI_WORKSPACE, AiWorkspacePermission.MEMBER),

    AI_HUB_DEFINITION(RoleScope.AI_HUB, AiHubPermission.DEFINITION),
    AI_HUB_MEMBER(RoleScope.AI_HUB, AiHubPermission.MEMBER),
    AI_HUB_MODEL(RoleScope.AI_HUB, AiHubPermission.MODEL),
    AI_HUB_ROUTING(RoleScope.AI_HUB, AiHubPermission.ROUTING),
    AI_HUB_SYSTEM_MODEL(RoleScope.AI_HUB, AiHubPermission.SYSTEM_MODEL),
    AI_HUB_TOOL(RoleScope.AI_HUB, AiHubPermission.TOOL),
    AI_HUB_ACCESS(RoleScope.AI_HUB, AiHubPermission.ACCESS),
    AI_HUB_ACCESS_KEY(RoleScope.AI_HUB, AiHubPermission.ACCESS_KEY),
    AI_HUB_BUDGET(RoleScope.AI_HUB, AiHubPermission.BUDGET),
    AI_HUB_BUDGET_GRANT(RoleScope.AI_HUB, AiHubPermission.BUDGET_GRANT),
    AI_HUB_GUARDIAN(RoleScope.AI_HUB, AiHubPermission.GUARDIAN),
    AI_HUB_OBSERVABILITY(RoleScope.AI_HUB, AiHubPermission.OBSERVABILITY);

    final RoleScope scope;
    final Permission permission;
}
