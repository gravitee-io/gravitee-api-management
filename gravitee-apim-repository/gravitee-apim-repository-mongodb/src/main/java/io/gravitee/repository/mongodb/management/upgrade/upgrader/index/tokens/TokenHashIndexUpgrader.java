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

import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.Index;
import io.gravitee.repository.mongodb.management.upgrade.upgrader.index.IndexUpgrader;
import org.springframework.stereotype.Component;

/**
 * Makes a token reachable by the hash of its value in one indexed query, instead of matching the value against the
 * bcrypt hash of every token of the installation.
 * <p>
 * Neither sparse nor partial on purpose: the tokens created before the field existed have no hash, and they are looked
 * up on that very criterion until they are presented once. An index that left them out would turn the lookup of the
 * unmigrated tokens, which every invalid token reaches, into a collection scan.
 *
 * @author GraviteeSource Team
 */
@Component("TokensTokenHashIndexUpgrader")
public class TokenHashIndexUpgrader extends IndexUpgrader {

    @Override
    protected Index buildIndex() {
        return Index.builder()
            .collection("tokens")
            .name("th1")
            .key("tokenHash", ascending())
            .build();
    }
}
