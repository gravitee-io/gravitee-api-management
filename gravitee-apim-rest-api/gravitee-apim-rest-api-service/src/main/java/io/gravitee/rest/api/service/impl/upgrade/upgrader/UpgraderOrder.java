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
package io.gravitee.rest.api.service.impl.upgrade.upgrader;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
public class UpgraderOrder {

    private UpgraderOrder() {}

    public static final int INSTALLATION_KEY_STATUS_UPGRADER = 0;
    public static final int DEFAULT_ENVIRONMENT_UPGRADER = 100;
    public static final int DEFAULT_ORGANIZATION_UPGRADER = 100;
    public static final int ORPHAN_CATEGORY_UPGRADER = 100;
    public static final int DEFAULT_ROLES_UPGRADER = 120;
    public static final int API_PRIMARY_OWNER_REMOVAL_UPGRADER = 140;
    public static final int DEFAULT_METADATA_UPGRADER = 160;
    public static final int PORTAL_NOTIFICATION_CONFIG_ORIGIN_UPGRADER = 190;
    public static final int PORTAL_NOTIFICATION_CONFIG_UPGRADER = 200;
    public static final int GENERIC_NOTIFICATION_CONFIG_UPGRADER = 220;
    public static final int ALERTS_ENVIRONMENT_UPGRADER = 500;
    public static final int APPLICATION_API_KEY_MODE_UPGRADER = 500;
    public static final int COMMAND_ORGANIZATION_UPGRADER = 500;
    public static final int PLANS_DATA_FIX_UPGRADER = 500;
    public static final int API_KEY_SUBSCRIPTIONS_UPGRADER = 501;
    public static final int CLIENT_ID_IN_API_KEY_SUBSCRIPTIONS_UPGRADER = 502;
    public static final int API_LOGGING_CONDITION_UPGRADER = 550;
    public static final int PLANS_FLOWS_DEFINITION_UPGRADER = 550;
    public static final int EVENTS_LATEST_UPGRADER = 600;
    public static final int EXECUTION_MODE_UPGRADER = 610;
    // Before the upgraders that seed portal navigation (711, 712, 727): the items they write name the default portal.
    public static final int DEFAULT_PORTAL_UPGRADER = 699;
    public static final int QUALITY_RULES_SCOPING_UPGRADER = 700;
    public static final int API_V4_CATEGORIES_UPGRADER = 701;
    public static final int API_CATEGORY_ORDER_UPGRADER = 702;
    public static final int INTEGRATION_ROLES_UPGRADER = 702;
    public static final int USER_TOKEN_PERMISSION_UPGRADER = 702;
    public static final int INTEGRATION_PRIMARY_OWNER_UPGRADER = 703;
    public static final int INITIALIZE_SHARED_POLICY_GROUP_UPGRADER = 704;
    public static final int PLAN_API_TYPE_UPGRADER = 705;
    public static final int SHARED_POLICY_GROUP_HRID_UPGRADER = 706;
    public static final int API_HRID_UPGRADER = 707;
    public static final int ADD_ORG_ID_NOTIFICATION_CONFIGS_UPGRADER = 708;
    public static final int APPLICATION_HRID_UPGRADER = 709;
    public static final int PLAN_HRID_UPGRADER = 709;
    public static final int PAGE_HRID_UPGRADER = 710;
    public static final int ENVIRONMENTS_DEFAULT_PORTAL_PAGE_UPGRADER = 711;
    public static final int ENVIRONMENTS_DEFAULT_PORTAL_NAVIGATION_ITEMS_UPGRADER = 712;
    public static final int APPLICATION_CLIENT_CERTIFICATE_MIGRATION_UPGRADER = 713;
    public static final int PORTAL_NAVIGATION_ITEM_ROOT_ID_UPGRADER = 715;
    public static final int TAG_KEY_UPGRADER = 716;
    public static final int TENANT_KEY_UPGRADER = 717;
    public static final int SUBSCRIPTION_FORM_CONSTRAINTS_UPGRADER = 718;
    public static final int ENVIRONMENTS_DEFAULT_PORTAL_UPGRADER = 719;
    public static final int OPENAPI_PORTAL_PAGE_CONTENT_CONFIGURATION_UPGRADER = 720;
    public static final int PORTAL_NAVIGATION_ITEM_DEFAULT_SEGMENT_UPGRADER = 721;
    public static final int CLASSIC_CATEGORIES_MIGRATION_UPGRADER = 722;
    public static final int PORTAL_NAVIGATION_STRUCTURE_UPGRADER = 723;
    public static final int PORTAL_NAVIGATION_ITEM_AUTOMATION_METADATA_UPGRADER = 724;
    public static final int PORTAL_NAVIGATION_ITEM_API_OWNED_REKEY_UPGRADER = 725;
    public static final int PORTAL_NAVIGATION_ITEM_API_OWNED_CONSOLE_MIGRATION_UPGRADER = 726;
    public static final int ENVIRONMENTS_DEFAULT_APIS_FOLDER_UPGRADER = 727;
    // After every portal navigation upgrader, so nothing they write is left behind on a stale portal reference.
    public static final int PORTAL_REFERENCES_UPGRADER = 728;
    // After DEFAULT_PORTAL_UPGRADER, so the default portals it creates are linked too.
    public static final int PORTAL_ACCESS_POINT_UPGRADER = 729;
    public static final int ORGANIZATION_FLOW_TAG_KEY_UPGRADER = 730;
    public static final int CLUSTER_ROLES_UPGRADER = 900;
    public static final int CLUSTER_CROSS_ID_UPGRADER = 901;
    public static final int API_ENDPOINT_WEIGHT_UPGRADER = 560;
    public static final int API_PRODUCT_ROLES_UPGRADER = 950;
    public static final int API_PRODUCT_MEMBER_PERMISSION_UPGRADER = 951;
    public static final int CLUSTER_TYPE_UPGRADER = 952;
    public static final int ASSIGN_DEFAULT_API_PRODUCT_ROLE_TO_GROUPS_UPGRADER = 953;
    public static final int NATIVE_API_LOG_PERMISSION_UPGRADER = 954;
    public static final int OIDC_IDP_DEFAULT_SCOPES_UPGRADER = 709;
    public static final int EDGE_ROLES_UPGRADER = 955;
    public static final int GAMMA_IDENTITY_ROLES_UPGRADER = 956;
    public static final int GAMMA_AUTHZ_ROLES_UPGRADER = 957;
    public static final int AI_CATALOG_ROLES_UPGRADER = 958;
    public static final int KAFKA_EXPLORER_PERMISSION_UPGRADER = 959;
    public static final int EXPLORER_ROLES_UPGRADER = 960;
    public static final int AI_WORKSPACE_ROLES_UPGRADER = 961;
    public static final int EDGE_MANAGER_API_CREATE_PERMISSION_UPGRADER = 962;
    public static final int GAMMA_AUTHZ_SCIM_PERMISSIONS_UPGRADER = 963;
    public static final int GAMMA_AUTHZ_PDP_PERMISSION_UPGRADER = 964;
    public static final int GUARDRAIL_ROLES_UPGRADER = 965;
    public static final int SECRET_PERMISSION_UPGRADER = 966;
    public static final int CREDENTIAL_PERMISSION_UPGRADER = 967;
    public static final int GAMMA_HITL_PERMISSIONS_UPGRADER = 968;
    public static final int GUARDRAIL_STEPS_UPGRADER = 969;
    public static final int LIVE_SESSION_PERMISSION_UPGRADER = 970;
    public static final int ENVIRONMENT_USER_DOCUMENTATION_PERMISSION_UPGRADER = 971;
    public static final int CLIENT_CERTIFICATE_PERMISSION_UPGRADER = 972;
    public static final int API_PUBLISHER_GUARDRAIL_READ_ONLY_UPGRADER = 973;
    public static final int AI_HUB_ROLES_UPGRADER = 974;
}
