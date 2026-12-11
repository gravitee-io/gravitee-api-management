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

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.Index;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.Test;

class OrganizationIdTypePluginIdIndexUpgraderTest {

    @Test
    void should_define_a_unique_index_on_organization_type_and_plugin_id() {
        Index index = new OrganizationIdTypePluginIdIndexUpgrader().buildIndex();

        assertThat(index.getCollection()).isEqualTo("custom_plugins");
        assertThat(index.options().getName()).isEqualTo("oi1t1pi1_unique");
        assertThat(index.options().isUnique()).isTrue();

        Document keys = index.toIndexDefinition().getIndexKeys();
        assertThat(keys).containsExactly(
            Map.entry("organizationId", 1),
            Map.entry("type", 1),
            Map.entry("pluginId", 1)
        );
    }
}
