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
package io.gravitee.apim.plugin.gamma.api.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class AmConnectionRepositoryTest {

    private static final AmConnection STORED = new AmConnection(
        "https://am.example",
        "stored-token",
        "am-org",
        "env",
        "domain",
        "domain-hrid",
        "https://gw.example"
    );

    @Test
    void findByOrgWithoutToken_defaults_to_the_stored_connection_without_its_token() {
        AmConnectionRepository repository = new AmConnectionRepository() {
            @Override
            public Optional<AmConnection> findByOrg(String orgId) {
                return Optional.of(STORED);
            }

            @Override
            public boolean hasTokenForOrg(String orgId) {
                return true;
            }

            @Override
            public AmConnection save(String orgId, AmConnection connection) {
                return connection;
            }
        };

        assertThat(repository.findByOrgWithoutToken("ORG")).contains(
            new AmConnection("https://am.example", null, "am-org", "env", "domain", "domain-hrid", "https://gw.example")
        );
    }
}
