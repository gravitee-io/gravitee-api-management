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
package io.gravitee.repository.mongodb.management.upgrade.upgrader.index.livesessions;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.Index;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiIdCreatedAtIndexUpgraderTest {

    @Test
    void should_define_an_index_on_api_and_creation_date() {
        // When
        Index index = new ApiIdCreatedAtIndexUpgrader().buildIndex();

        // Then
        assertThat(index.getCollection()).isEqualTo("live_sessions");
        assertThat(index.options().getName()).isEqualTo("ai1ca1");

        Document keys = index.toIndexDefinition().getIndexKeys();
        assertThat(keys).containsExactly(
            Map.entry("apiId", 1),
            Map.entry("createdAt", 1)
        );
    }
}
