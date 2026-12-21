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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.FederatedSubscriptionStatus;
import java.lang.reflect.Field;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class JdbcFederatedSubscriptionStatusRepositoryTest {

    private final JdbcFederatedSubscriptionStatusRepository repository = new JdbcFederatedSubscriptionStatusRepository("");
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @SneakyThrows
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        Field field = JdbcAbstractRepository.class.getDeclaredField("jdbcTemplate");
        field.setAccessible(true);
        field.set(repository, jdbcTemplate);
        field.setAccessible(false);
    }

    @Test
    @SneakyThrows
    void should_find_nothing_without_deletion_states() {
        assertThat(repository.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of())).isEmpty();

        verifyNoInteractions(jdbcTemplate);
    }

    @Test
    void should_wrap_a_failure_to_find_the_accesses_of_an_integration_by_deletion_state() {
        var failure = new DataAccessResourceFailureException("Database unavailable");
        when(
            jdbcTemplate.query(anyString(), ArgumentMatchers.<RowMapper<FederatedSubscriptionStatus>>any(), any(Object[].class))
        ).thenThrow(failure);

        assertThatThrownBy(() -> repository.findAllByIntegrationIdAndDeletionStateIn("integration-1", List.of("PENDING")))
            .isInstanceOf(TechnicalException.class)
            .hasMessageContaining("integration-1")
            .hasCause(failure);
    }
}
