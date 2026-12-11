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
package io.gravitee.gateway.reactive.handlers.api.v4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LiveSessionRequestFilterTest {

    @ParameterizedTest
    @EnumSource(HttpMethod.class)
    void should_select_every_request_of_a_session_without_filters(final HttpMethod method) {
        // Given
        var filter = filter(Set.of(), Set.of());

        // When
        var selected = filter.selects(method, "/orders/42?expand=lines");

        // Then
        assertThat(selected).isTrue();
    }

    @Test
    void should_select_every_request_of_a_session_filtered_on_statuses_only() {
        // Given
        var filter = LiveSessionRequestFilter.of(new TracingPayload("api-1", false, Set.of(), Set.of(), Set.of(500)));

        // When
        var selected = filter.selects(HttpMethod.GET, "/orders");

        // Then
        assertThat(selected).isTrue();
    }

    @Nested
    class Methods {

        @ParameterizedTest
        @CsvSource({ "GET, true", "POST, true", "DELETE, false", "OPTIONS, false" })
        void should_select_a_request_whose_method_is_one_of_the_methods(final HttpMethod method, final boolean expected) {
            // Given
            var filter = filter(Set.of("GET", "POST"), Set.of());

            // When
            var selected = filter.selects(method, "/orders");

            // Then
            assertThat(selected).isEqualTo(expected);
        }

        @Test
        void should_select_with_other_a_request_whose_method_the_gateway_does_not_name() {
            // Given
            var filter = filter(Set.of("OTHER"), Set.of());

            // When
            var other = filter.selects(HttpMethod.OTHER, "/orders");
            var get = filter.selects(HttpMethod.GET, "/orders");

            // Then
            assertThat(other).isTrue();
            assertThat(get).isFalse();
        }

        @Test
        void should_not_select_a_request_without_method_when_the_methods_restrict() {
            // Given
            var filter = filter(Set.of("GET"), Set.of());

            // When
            var selected = filter.selects(null, "/orders");

            // Then
            assertThat(selected).isFalse();
        }

        @Test
        void should_refuse_a_method_the_contract_does_not_name() {
            // Given
            var payload = new TracingPayload("api-1", false, Set.of("PROPFIND"), Set.of(), Set.of());

            // When
            var thrown = catchThrowable(() -> LiveSessionRequestFilter.of(payload));

            // Then
            assertThat(thrown).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("PROPFIND");
        }
    }

    @Nested
    class Paths {

        @ParameterizedTest
        @CsvSource(
            {
                "/orders, true",
                "/api/orders/42, true",
                "/checkout/confirm, true",
                "/ORDERS, false",
                "/order, false",
                "/customers, false",
                "/customers?from=/orders, true",
                "/%6Frders, true",
            }
        )
        void should_select_a_request_whose_url_contains_one_of_the_paths_as_written(final String uri, final boolean expected) {
            // Given
            var filter = filter(Set.of(), Set.of("/orders", "/checkout"));

            // When
            var selected = filter.selects(HttpMethod.GET, uri);

            // Then
            assertThat(selected).isEqualTo(expected);
        }

        @ParameterizedTest
        @CsvSource(
            delimiter = '|',
            value = {
                "/café | /caf%C3%A9/42 | true",
                "/my orders | /my%20orders | true",
                "/my orders | /my+orders | false",
                "/a+b | /a+b | true",
                "/api/orders | /api/v1/../orders | false",
                "/api/orders | /api/./orders | false",
                "/api/orders | /api//orders | false",
                "/../orders | /%2E%2E/orders | true",
                "%zz | /a%zz | true",
                "/a% | /a% | true",
                "/caf | /caf%C3 | true",
                "/café | /caf%C3%A9 | true",
                "/A | /%４１ | false",
                "/my%20orders | /my%20orders | true",
                "/caf%C3%A9 | /caf%C3%A9 | true",
                "/a%zz | /a%zz | true",
            }
        )
        void should_match_a_path_against_the_url_with_only_its_percent_escapes_decoded(
            final String path,
            final String uri,
            final boolean expected
        ) {
            // Given
            var filter = filter(Set.of(), Set.of(path));

            // When
            var selected = filter.selects(HttpMethod.GET, uri);

            // Then
            assertThat(selected).isEqualTo(expected);
        }

        @Test
        void should_not_trim_a_path() {
            // Given
            var filter = filter(Set.of(), Set.of(" /orders"));

            // When
            var withoutSpace = filter.selects(HttpMethod.GET, "/orders");

            // Then
            assertThat(withoutSpace).isFalse();
        }

        @Test
        void should_not_select_a_request_without_url_when_the_paths_restrict() {
            // Given
            var filter = filter(Set.of(), Set.of("/orders"));

            // When
            var selected = filter.selects(HttpMethod.GET, null);

            // Then
            assertThat(selected).isFalse();
        }
    }

    @Nested
    class MethodsAndPaths {

        @ParameterizedTest
        @CsvSource({ "GET, /orders/42, true", "POST, /orders/42, false", "GET, /customers, false", "POST, /customers, false" })
        void should_select_a_request_only_when_both_its_method_and_its_url_match(
            final HttpMethod method,
            final String uri,
            final boolean expected
        ) {
            // Given
            var filter = filter(Set.of("GET"), Set.of("/orders"));

            // When
            var selected = filter.selects(method, uri);

            // Then
            assertThat(selected).isEqualTo(expected);
        }
    }

    @Nested
    class Statuses {

        @Test
        void should_select_every_status_of_a_session_without_statuses() {
            // Given
            var filter = statusFilter(Set.of());

            // When
            var selected = filter.selectsStatus(503L);

            // Then
            assertThat(selected).isTrue();
            assertThat(filter.hasStatuses()).isFalse();
        }

        @ParameterizedTest
        @CsvSource({ "404, true", "500, true", "200, false", "501, false" })
        void should_select_a_status_listed_in_the_statuses(final long status, final boolean expected) {
            // Given
            var filter = statusFilter(Set.of(404, 500));

            // When
            var selected = filter.selectsStatus(status);

            // Then
            assertThat(selected).isEqualTo(expected);
            assertThat(filter.hasStatuses()).isTrue();
        }

        @Test
        void should_not_select_a_missing_status_when_the_statuses_restrict() {
            // Given
            var filter = statusFilter(Set.of(500));

            // When
            var selected = filter.selectsStatus(null);

            // Then
            assertThat(selected).isFalse();
        }

        private static LiveSessionRequestFilter statusFilter(final Set<Integer> statuses) {
            return LiveSessionRequestFilter.of(new TracingPayload("api-1", false, Set.of(), Set.of(), statuses));
        }
    }

    private static LiveSessionRequestFilter filter(final Set<String> methods, final Set<String> paths) {
        return LiveSessionRequestFilter.of(new TracingPayload("api-1", false, methods, paths, Set.of()));
    }
}
