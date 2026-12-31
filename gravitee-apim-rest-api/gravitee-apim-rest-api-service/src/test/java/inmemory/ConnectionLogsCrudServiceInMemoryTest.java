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
package inmemory;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.rest.api.model.analytics.SearchLogsFilters;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.v4.log.connection.BaseConnectionLog;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ConnectionLogsCrudServiceInMemoryTest {

    @Test
    void should_keep_calls_whose_backend_uri_starts_with_the_prefix_as_typed() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(
            List.of(
                log("match", "https://backend.example.com/v1?x=1"),
                log("exact", "https://backend.example.com"),
                log("other", "https://other.example.com/v1"),
                log("extra", "https://backend.example.com/extra"),
                log("absent", null)
            )
        );

        var matches = storage.searchApiConnectionLogs(
            new ExecutionContext("org", "env"),
            Set.of("api-1"),
            SearchLogsFilters.builder().endpoint("https://backend.example.com").build(),
            new PageableImpl(1, 10),
            List.of(DefinitionVersion.V4)
        );

        assertThat(matches.logs()).extracting(BaseConnectionLog::getRequestId).containsExactlyInAnyOrder("match", "exact", "extra");
    }

    @Test
    void should_not_rewrite_an_endpoint_prefix() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(List.of(log("stored", "https://backend.example.com/v1")));

        assertThat(requestIds(storage, "backend.example.com")).isEmpty();
        assertThat(requestIds(storage, "https://backend*")).isEmpty();
        assertThat(requestIds(storage, "https://backend.example.com")).containsExactly("stored");
    }

    @Test
    void should_match_a_call_stored_with_the_default_port() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(
            List.of(
                log("plain", "https://other.example.com/v2/x"),
                log("routed", "https://other.example.com:443/v2/x"),
                log("other-port", "https://other.example.com:8443/v2/x")
            )
        );

        assertThat(requestIds(storage, "https://other.example.com/v2")).containsExactlyInAnyOrder("plain", "routed");
        assertThat(requestIds(storage, "https://other.example.com:443/v2")).containsExactlyInAnyOrder("plain", "routed");
        assertThat(requestIds(storage, "https://host?x=1")).isEmpty();

        storage.initWithConnectionLogs(List.of(log("queried", "https://host:443?x=1")));
        assertThat(requestIds(storage, "https://host?x=1")).containsExactly("queried");
    }

    @Test
    void should_match_static_calls_when_the_copied_prefix_is_only_the_default_port() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(
            List.of(
                log("path", "https://host/v1"),
                log("query", "https://host?x=1"),
                log("routed", "https://host:443/v1"),
                log("bare", "https://host"),
                log("other-host", "https://hostother/v1")
            )
        );

        assertThat(requestIds(storage, "https://host:443")).containsExactlyInAnyOrder("path", "query", "routed", "bare");
    }

    @Test
    void should_match_nothing_when_the_prefix_is_only_a_fragment_or_whitespace() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(List.of(log("one", "https://host/v1"), log("two", null)));

        assertThat(requestIds(storage, "#x")).isEmpty();
        assertThat(requestIds(storage, "   ")).isEmpty();
        assertThat(requestIds(storage, "")).containsExactlyInAnyOrder("one", "two");
    }

    @Test
    void should_keep_a_call_whose_host_is_one_of_the_dimension_values() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(
            List.of(
                BaseConnectionLog.builder()
                    .apiId("api-1")
                    .requestId("match")
                    .timestamp("2024-01-02T00:00:00.000Z")
                    .host("api.example.com")
                    .build(),
                BaseConnectionLog.builder()
                    .apiId("api-1")
                    .requestId("other")
                    .timestamp("2024-01-02T00:00:00.000Z")
                    .host("other.example.com")
                    .build()
            )
        );

        var matches = storage.searchApiConnectionLogs(
            new ExecutionContext("org", "env"),
            Set.of("api-1"),
            SearchLogsFilters.builder()
                .dimensions(
                    List.of(
                        new SearchLogsFilters.DimensionCondition(
                            "HOST",
                            SearchLogsFilters.DimensionCondition.Operator.IN,
                            List.of("api.example.com")
                        )
                    )
                )
                .build(),
            new PageableImpl(1, 10),
            List.of(DefinitionVersion.V4)
        );

        assertThat(matches.logs()).extracting(BaseConnectionLog::getRequestId).containsExactly("match");
    }

    @Test
    void should_drop_every_call_for_a_dimension_the_row_does_not_store() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(List.of(log("one", "https://backend.example.com")));

        var matches = storage.searchApiConnectionLogs(
            new ExecutionContext("org", "env"),
            Set.of("api-1"),
            SearchLogsFilters.builder()
                .dimensions(
                    List.of(
                        new SearchLogsFilters.DimensionCondition(
                            "CONSUMER_IP",
                            SearchLogsFilters.DimensionCondition.Operator.EQ,
                            List.of("10.0.0.8")
                        )
                    )
                )
                .build(),
            new PageableImpl(1, 10),
            List.of(DefinitionVersion.V4)
        );

        assertThat(matches.logs()).isEmpty();
    }

    @Test
    void should_keep_every_call_when_no_endpoint_prefix_is_set() {
        var storage = new ConnectionLogsCrudServiceInMemory();
        storage.initWithConnectionLogs(List.of(log("one", null), log("two", "https://backend.example.com")));

        assertThat(requestIds(storage, null)).containsExactlyInAnyOrder("one", "two");
    }

    private static List<String> requestIds(ConnectionLogsCrudServiceInMemory storage, String endpoint) {
        return storage
            .searchApiConnectionLogs(
                new ExecutionContext("org", "env"),
                Set.of("api-1"),
                SearchLogsFilters.builder().endpoint(endpoint).build(),
                new PageableImpl(1, 10),
                List.of(DefinitionVersion.V4)
            )
            .logs()
            .stream()
            .map(BaseConnectionLog::getRequestId)
            .toList();
    }

    private static BaseConnectionLog log(String requestId, String endpoint) {
        return BaseConnectionLog.builder()
            .apiId("api-1")
            .requestId(requestId)
            .timestamp("2024-01-02T00:00:00.000Z")
            .endpoint(endpoint)
            .build();
    }
}
