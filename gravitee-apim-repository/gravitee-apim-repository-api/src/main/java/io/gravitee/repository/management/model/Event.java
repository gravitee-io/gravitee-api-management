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
package io.gravitee.repository.management.model;

import io.gravitee.common.utils.TimeProvider;
import java.io.Serializable;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.ToString;

/**
 * @author Titouan COMPIEGNE (titouan.compiegne at graviteesource.com)
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@EqualsAndHashCode
@ToString
public class Event implements Serializable {

    /**
     * The event ID
     */
    private String id;

    /**
     * The list of ids of the environments the event is attached to. Empty or null means all environments.
     * If specified, the list of organizations related to these environments must be provided for consistency.
     */
    private Set<String> environments;

    /**
     * The list of IDs for the environments associated with the event. An empty or null list indicates that the event applies to all environments.
     */
    private Set<String> organizations;

    /**
     * The event Type
     */
    private EventType type;

    /**
     * The event payload
     */
    private String payload;

    /**
     * The event parent
     */
    private String parentId;

    /**
     * The event properties
     */
    private Map<String, String> properties;

    /**
     * The event creation date
     */
    private Date createdAt;

    /**
     * The event last updated date
     */
    private Date updatedAt;

    /** When the event stops applying; stored by the latest events repository only. */
    private Date expiresAt;

    /** Kept for callers built before {@link #expiresAt}. */
    public Event(
        String id,
        Set<String> environments,
        Set<String> organizations,
        EventType type,
        String payload,
        String parentId,
        Map<String, String> properties,
        Date createdAt,
        Date updatedAt
    ) {
        this(id, environments, organizations, type, payload, parentId, properties, createdAt, updatedAt, null);
    }

    @RequiredArgsConstructor
    @Getter
    public enum EventProperties {
        ID("id"),
        API_ID("api_id"),
        SHARED_POLICY_GROUP_ID("shared_policy_group_id"),
        API_PRODUCT_ID("api_product_id"),
        CLUSTER_ID("cluster_id"),
        DICTIONARY_ID("dictionary_id"),
        ORIGIN("origin"),
        USER("user"),
        DEPLOYMENT_LABEL("deployment_label"),
        DEPLOYMENT_NUMBER("deployment_number"),
        ORGANIZATION_ID("organization_id"),
        API_DEBUG_STATUS("api_debug_status"),
        GATEWAY_ID("gateway_id"),
        AUTHZ_POLICY_ID("authz_policy_id"),
        AUTHZ_ENTITY_ID("authz_entity_id"),
        AUTHZ_PDP_ID("authz_pdp_id"),
        AUTHZ_SCHEMA_ID("authz_schema_id"),
        GENERIC_EVENT_ID("generic_event_id"),
        GENERIC_EVENT_KIND("generic_event_kind"),
        // Not used by this line: 4.13 gateways still send it through the bridge.
        CREDENTIAL_ID("credential_id");

        private final String value;
    }

    public Event updatePayload(String payload) {
        this.payload = payload;
        this.updatedAt = Date.from(TimeProvider.instantNow());
        return this;
    }

    public Event updateProperties(String key, String value) {
        properties.put(key, value);
        this.updatedAt = Date.from(TimeProvider.instantNow());
        return this;
    }
}
