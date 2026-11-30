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
package io.gravitee.repository.jdbc.management;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.management.AbstractManagementRepositoryTest;
import io.gravitee.repository.management.model.LiveSession;
import jakarta.inject.Inject;
import java.sql.Timestamp;
import java.util.Properties;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** The row is written in SQL, since the repository never writes a filter it does not know. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JdbcLiveSessionRepositoryTest extends AbstractManagementRepositoryTest {

    @Inject
    private DataSource dataSource;

    @Inject
    private Properties graviteeProperties;

    @Override
    protected String getTestCasesPath() {
        return null;
    }

    @Test
    void should_read_the_known_filters_when_the_stored_json_has_an_unknown_one() throws Exception {
        // Given
        insertSession("session-1", "{\"methods\":[\"GET\"],\"unknownFilter\":[\"value\"]}");

        // When
        var found = liveSessionRepository.findById("session-1");

        // Then
        assertThat(found).get().extracting(LiveSession::getFilters).isEqualTo(LiveSession.Filters.builder().methods(Set.of("GET")).build());
    }

    private void insertSession(String id, String filters) {
        new JdbcTemplate(dataSource).update(
            "insert into " +
                graviteeProperties.getProperty("management.jdbc.prefix", "") +
                "live_sessions (id, environment_id, api_id, name, created_by, created_at, duration, include_bodies, deployment_id, filters)" +
                " values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            id,
            "DEFAULT",
            "api-1",
            "Payment timeouts",
            "user-1",
            new Timestamp(1700000000123L),
            900000L,
            false,
            "deployment-1",
            filters
        );
    }
}
