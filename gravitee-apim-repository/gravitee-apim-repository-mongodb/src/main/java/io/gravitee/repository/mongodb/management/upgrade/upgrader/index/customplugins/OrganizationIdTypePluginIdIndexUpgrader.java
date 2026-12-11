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
package io.gravitee.repository.mongodb.management.upgrade.upgrader.index.customplugins;

import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.Index;
import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.IndexUpgrader;
import org.springframework.stereotype.Component;

/**
 * One plugin per type and plugin id in an organization. The organization prefix also serves the organization listing.
 *
 * @author GraviteeSource Team
 */
@Component("CustomPluginsOrganizationIdTypePluginIdIndexUpgrader")
public class OrganizationIdTypePluginIdIndexUpgrader extends IndexUpgrader {

    @Override
    protected Index buildIndex() {
        return Index.builder()
            .collection("custom_plugins")
            .name("oi1t1pi1_unique")
            .key("organizationId", ascending())
            .key("type", ascending())
            .key("pluginId", ascending())
            .unique(true)
            .build();
    }
}
