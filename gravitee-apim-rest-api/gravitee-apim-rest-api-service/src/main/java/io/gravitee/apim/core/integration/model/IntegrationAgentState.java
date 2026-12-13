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
package io.gravitee.apim.core.integration.model;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What APIM knows about the agent of an API integration, from its last connection.
 *
 * @param capabilities the optional features the agent reported at its last connection, null when it reported none
 * @param identityReported whether the agent has ever reported the {@link #IDENTITY} capability
 * @param recordedOrganizationId the first provider organization an {@link #IDENTITY} agent read for this integration
 * @param lastOrganizationId the organization of the latest read by an {@link #IDENTITY} agent, null when that read failed
 * @param productPlanSettings the plan setting the agent applied per provider product id, null when it reported none
 */
public record IntegrationAgentState(
    Set<String> capabilities,
    boolean identityReported,
    String recordedOrganizationId,
    String lastOrganizationId,
    Map<String, ProductPlanSetting> productPlanSettings
) {
    public static final String MTLS = "mtls";
    public static final String IDENTITY = "identity";

    public static final String ORGANIZATION_UNREADABLE_MESSAGE =
        "Organization unreadable: give the agent's token read access to the Solace Cloud organization";
    public static final String ORGANIZATION_MISMATCH_MESSAGE = "Organization mismatch: reconnect the agent to %s";
    public static final String AGENT_DOWNGRADED_MESSAGE = "Agent downgraded: upgrade the agent";
    public static final String MTLS_NOT_SUPPORTED_MESSAGE = "the connected agent does not support mTLS: upgrade the agent";

    public static IntegrationAgentState initial() {
        return new IntegrationAgentState(null, false, null, null, null);
    }

    /**
     * The agent connected with these capabilities and this organization read (null or blank when the read failed).
     * Only an agent reporting {@link #IDENTITY} reads the organization: the first successful read is recorded, and a
     * connection without it keeps the latest read, so reconnecting a downgraded agent never releases a hold.
     */
    public IntegrationAgentState connected(Set<String> newCapabilities, String organizationId) {
        var reportsIdentity = newCapabilities != null && newCapabilities.contains(IDENTITY);
        if (!reportsIdentity) {
            return new IntegrationAgentState(
                newCapabilities,
                identityReported,
                recordedOrganizationId,
                lastOrganizationId,
                productPlanSettings
            );
        }
        var read = organizationId == null || organizationId.isBlank() ? null : organizationId;
        return new IntegrationAgentState(
            newCapabilities,
            true,
            recordedOrganizationId == null ? read : recordedOrganizationId,
            read,
            productPlanSettings
        );
    }

    /**
     * Records the plan settings of a report, keyed by the provider's product id. A report without settings (null) changes nothing.
     * Otherwise the report is the full list: a product it does not name loses its stored setting, and a named product whose setting
     * is unreadable keeps its last plan types. An entry without product id or setting is skipped.
     */
    public IntegrationAgentState withProductPlanSettings(Map<String, ProductPlanSetting> reported) {
        if (reported == null) {
            return this;
        }
        var stored = productPlanSettings != null ? productPlanSettings : Map.<String, ProductPlanSetting>of();
        var settings = new HashMap<String, ProductPlanSetting>();
        reported.forEach((productId, setting) -> {
            if (productId != null && setting != null) {
                var last = stored.get(productId);
                settings.put(productId, last != null ? last.replacedBy(setting) : setting);
            }
        });
        return new IntegrationAgentState(capabilities, identityReported, recordedOrganizationId, lastOrganizationId, settings);
    }

    public boolean reportsIdentity() {
        return capabilities != null && capabilities.contains(IDENTITY);
    }

    /** mTLS subscriptions rely on recorded identities, so an agent without {@link #IDENTITY} gets none. */
    public boolean mtlsSupported() {
        return reportsIdentity() && capabilities.contains(MTLS);
    }

    public boolean downgraded() {
        return identityReported && !reportsIdentity();
    }

    /** An agent that has never reported {@link #IDENTITY} is not checked. */
    public boolean organizationUnreadable() {
        return identityReported && lastOrganizationId == null;
    }

    public boolean organizationMismatch() {
        return identityReported && lastOrganizationId != null && !Objects.equals(lastOrganizationId, recordedOrganizationId);
    }

    public boolean held() {
        return organizationUnreadable() || organizationMismatch();
    }

    public String holdMessage() {
        if (organizationUnreadable()) {
            return ORGANIZATION_UNREADABLE_MESSAGE;
        }
        if (organizationMismatch()) {
            return ORGANIZATION_MISMATCH_MESSAGE.formatted(recordedOrganizationId);
        }
        return null;
    }
}
