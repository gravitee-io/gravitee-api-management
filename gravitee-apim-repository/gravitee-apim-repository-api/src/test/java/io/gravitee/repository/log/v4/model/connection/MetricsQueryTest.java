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
package io.gravitee.repository.log.v4.model.connection;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetricsQueryTest {

    @ParameterizedTest
    @MethodSource("endpointPrefixes")
    void endpoint_prefixes_follow_the_forms_the_gateway_stores(String endpoint, List<String> expected) {
        assertThat(MetricsQuery.Filter.builder().endpoint(endpoint).build().endpointPrefixes()).containsExactlyElementsOf(expected);
    }

    private static Stream<Arguments> endpointPrefixes() {
        return Stream.of(
            Arguments.of(null, List.of()),
            Arguments.of("", List.of()),
            Arguments.of("   ", List.of("   ")),
            Arguments.of("#x", List.of("#x")),
            Arguments.of("https://host#f", List.of("https://host")),
            Arguments.of("https://host/v2#f", List.of("https://host/v2", "https://host:443/v2")),
            Arguments.of("https://host", List.of("https://host")),
            Arguments.of("https://host/v1", List.of("https://host/v1", "https://host:443/v1")),
            Arguments.of("https://host?x=1", List.of("https://host?x=1", "https://host:443?x=1")),
            Arguments.of("https://host/v1?x=1", List.of("https://host/v1?x=1", "https://host:443/v1?x=1")),
            Arguments.of("https://host:443/v1", List.of("https://host:443/v1", "https://host/v1")),
            Arguments.of("https://host:443", List.of("https://host:443", "https://host/", "https://host?")),
            Arguments.of("http://host:80", List.of("http://host:80", "http://host/", "http://host?")),
            Arguments.of("http://host:443/v1", List.of("http://host:443/v1")),
            Arguments.of("https://host:80/v1", List.of("https://host:80/v1")),
            Arguments.of("https://host:8443/v2", List.of("https://host:8443/v2")),
            Arguments.of("https://host:9999999999/v2", List.of("https://host:9999999999/v2")),
            Arguments.of("https://host:٤٤٣/v1", List.of("https://host:٤٤٣/v1")),
            Arguments.of("https://[::1]", List.of("https://[::1]")),
            Arguments.of("https://[::1]/v2", List.of("https://[::1]/v2", "https://[::1]:443/v2")),
            Arguments.of("https://[::1]:443", List.of("https://[::1]:443", "https://[::1]/", "https://[::1]?")),
            Arguments.of("https://[::1]:443/v2", List.of("https://[::1]:443/v2", "https://[::1]/v2")),
            Arguments.of("https://[::1]:9999999999/v2", List.of("https://[::1]:9999999999/v2")),
            Arguments.of("https://", List.of("https://")),
            Arguments.of("https://[::1", List.of("https://[::1")),
            Arguments.of("https://[::1]:/v2", List.of("https://[::1]:/v2")),
            Arguments.of("https://[::1]:443x", List.of("https://[::1]:443x")),
            Arguments.of("https://:443/v1", List.of("https://:443/v1")),
            Arguments.of("backend*", List.of("backend*"))
        );
    }

    @Test
    void a_default_port_with_nothing_after_it_matches_the_bare_host_exactly() {
        assertThat(exact("https://host:443")).containsExactly("https://host");
        assertThat(exact("http://host:80")).containsExactly("http://host");
        assertThat(exact("https://[::1]:443")).containsExactly("https://[::1]");
        assertThat(exact("https://host:443/v1")).isEmpty();
        assertThat(exact("https://host")).isEmpty();
        assertThat(exact("https://hostother")).isEmpty();
    }

    private static List<String> exact(String endpoint) {
        return MetricsQuery.Filter.builder().endpoint(endpoint).build().endpointMatch().exact();
    }
}
