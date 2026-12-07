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
package io.gravitee.repository.mongodb.management.upgrade.upgrader.index.tokens;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.Index;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TokenHashIndexUpgraderTest {

    @Test
    void should_define_an_index_on_the_token_hash() {
        // When
        Index index = new TokenHashIndexUpgrader().buildIndex();

        // Then
        assertThat(index.getCollection()).isEqualTo("tokens");
        assertThat(index.options().getName()).isEqualTo("th1");

        Document keys = index.toIndexDefinition().getIndexKeys();
        assertThat(keys).containsExactly(Map.entry("tokenHash", 1));
    }

    @Test
    void should_index_the_tokens_that_have_no_hash_too() {
        // Those are looked up on that very criterion until they are presented once: an index that left them out would
        // turn the lookup every invalid token reaches into a collection scan.
        Document options = new TokenHashIndexUpgrader()
            .buildIndex()
            .toIndexDefinition()
            .getIndexOptions();

        assertThat(options).doesNotContainKeys("sparse", "partialFilterExpression");
        assertThat(options).doesNotContainEntry("unique", true);
    }
}
