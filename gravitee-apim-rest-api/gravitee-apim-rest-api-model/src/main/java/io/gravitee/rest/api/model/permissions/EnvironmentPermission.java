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

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@Schema(enumAsRef = true)
public enum EnvironmentPermission implements Permission {
    INSTANCE("INSTANCE", 1000),
    GROUP("GROUP", 1200),
    TAG("TAG", 1300),
    TENANT("TENANT", 1400),
    API("API", 1500),
    APPLICATION("APPLICATION", 1700),
    PLATFORM("PLATFORM", 1800),
    AUDIT("AUDIT", 1900),
    NOTIFICATION("NOTIFICATION", 2000),
    MESSAGE("MESSAGE", 2200),
    DICTIONARY("DICTIONARY", 2300),
    ALERT("ALERT", 2400),
    ENTRYPOINT("ENTRYPOINT", 2500),
    SETTINGS("SETTINGS", 2600),
    DASHBOARD("DASHBOARD", 2700),
    QUALITY_RULE("QUALITY_RULE", 2800),
    METADATA("METADATA", 2900),
    DOCUMENTATION("DOCUMENTATION", 3000),
    CATEGORY("CATEGORY", 3100),
    TOP_APIS("TOP_APIS", 3200),
    API_HEADER("API_HEADER", 3300),
    CLIENT_REGISTRATION_PROVIDER("CLIENT_REGISTRATION_PROVIDER", 3500),
    THEME("THEME", 3600),
    IDENTITY_PROVIDER_ACTIVATION("IDENTITY_PROVIDER_ACTIVATION", 3700),
    INTEGRATION("INTEGRATION", 3800),
    SHARED_POLICY_GROUP("SHARED_POLICY_GROUP", 3900),
    CLUSTER("CLUSTER", 4000),
    API_PRODUCT("API_PRODUCT", 4100),
    AUTHORIZATION("AUTHORIZATION", 4200),
    PORTAL("PORTAL", 4300),
    EDGE_CONFIGURATION("EDGE_CONFIGURATION", 4400),
    AM_CONFIGURATION("AM_CONFIGURATION", 4500),
    AGENT_IDENTITY("AGENT_IDENTITY", 4600),
    AUTHZ_ENTITIES("AUTHZ_ENTITIES", 4700),
    AUTHZ_POLICIES("AUTHZ_POLICIES", 4800),
    AUTHZ_PDP("AUTHZ_PDP", 4900),
    AUTHZ_SCHEMA("AUTHZ_SCHEMA", 5000),
    AI_CATALOG("AI_CATALOG", 5100),
    EXPLORER("EXPLORER", 5200),
    AI_WORKSPACE("AI_WORKSPACE", 5300),
    AUTHZ_SCIM_CONNECTION("AUTHZ_SCIM_CONNECTION", 5400),
    AUTHZ_SCIM_SYNC("AUTHZ_SCIM_SYNC", 5500),
    GUARDRAIL("GUARDRAIL", 5600),
    SECRET("SECRET", 5700),
    CREDENTIAL("CREDENTIAL", 5800),
    HITL_RULES("HITL_RULES", 5900),
    HITL_DECISIONS("HITL_DECISIONS", 6000),
    HITL_NOTIFICATIONS("HITL_NOTIFICATIONS", 6100),
    AI_HUB("AI_HUB", 6200),
    CLIENT_CERTIFICATE("CLIENT_CERTIFICATE", 6300),
    FEDERATED_SUBSCRIPTION("FEDERATED_SUBSCRIPTION", 6400);

    String name;
    int mask;

    EnvironmentPermission(String name, int mask) {
        this.name = name;
        this.mask = mask;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public int getMask() {
        return mask;
    }
}
