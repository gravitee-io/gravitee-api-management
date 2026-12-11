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

import java.util.Date;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * Metadata of a plugin an organization declares to the Management API without installing its code there: the gateway
 * loads the plugin from its own installation, the control plane only needs what the archive describes. One record per
 * type and plugin id within an organization.
 *
 * @author GraviteeSource Team
 */
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Data
@EqualsAndHashCode(of = "id")
public class CustomPlugin {

    private String id;
    private String organizationId;
    private Type type;

    /** The {@code id} of the plugin manifest, as API definitions reference it. */
    private String pluginId;

    private String name;
    private String version;
    private String description;
    private String category;
    private String feature;

    /**
     * Manifest properties, configuration schemas and documentation, serialized: nothing queries them, they are read
     * with the record.
     */
    private String definition;

    /** Data URI. */
    private String icon;

    /** Hex SHA-256 of the uploaded archive. */
    private String checksum;

    private String createdBy;
    private Date createdAt;
    private Date updatedAt;

    public enum Type {
        POLICY,
        RESOURCE,
    }
}
