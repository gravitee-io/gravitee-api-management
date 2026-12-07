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
package io.gravitee.repository.noop.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.LiveSessionRepository;
import io.gravitee.repository.management.api.search.LiveSessionCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.noop.AbstractNoOpRepositoryTest;
import java.util.Date;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoOpLiveSessionRepositoryTest extends AbstractNoOpRepositoryTest {

    @Autowired
    private LiveSessionRepository cut;

    @Test
    void should_find_no_live_session_by_id() throws TechnicalException {
        // When
        var found = cut.findById("session-1");

        // Then
        assertThat(found).isEmpty();
    }

    @Test
    void should_find_no_live_session_at_all() throws TechnicalException {
        // When
        var all = cut.findAll();

        // Then
        assertThat(all).isEmpty();
    }

    @Test
    void should_find_no_latest_live_session() throws TechnicalException {
        // When
        var latest = cut.findLatestByApiId("api-1");

        // Then
        assertThat(latest).isEmpty();
    }

    @Test
    void should_list_no_live_session() throws TechnicalException {
        // When
        var page = cut.findByApiId("api-1", new PageableBuilder().pageNumber(0).pageSize(10).build());

        // Then
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void should_search_no_live_session() throws TechnicalException {
        // When
        var page = cut.search(
            LiveSessionCriteria.builder().apiId("api-1").build(),
            new PageableBuilder().pageNumber(0).pageSize(10).build()
        );

        // Then
        assertThat(page.getContent()).isEmpty();
        assertThat(page.getTotalElements()).isZero();
    }

    @Test
    void should_stop_nothing_and_find_nothing_after() throws TechnicalException {
        // When
        var stopped = cut.stop("session-1", new Date(1700000100456L), "user-2");

        // Then
        assertThat(stopped).isFalse();
        assertThat(cut.findById("session-1")).isEmpty();
    }

    @Test
    void should_update_the_name_of_no_live_session() throws TechnicalException {
        // When
        var updated = cut.updateName("session-1", "Renamed");

        // Then
        assertThat(updated).isNull();
    }

    @Test
    void should_delete_by_id_without_error() {
        // When
        var failure = catchThrowable(() -> cut.delete("session-1"));

        // Then
        assertThat(failure).isNull();
    }

    @Test
    void should_delete_by_environment_without_error() {
        // When
        var failure = catchThrowable(() -> cut.deleteByEnvironmentId("env-1"));

        // Then
        assertThat(failure).isNull();
    }

    @Test
    void should_delete_by_api_without_error() {
        // When
        var failure = catchThrowable(() -> cut.deleteByApiId("api-1"));

        // Then
        assertThat(failure).isNull();
    }
}
