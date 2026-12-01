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
package io.gravitee.definition.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PathMappingTest {

    @ParameterizedTest
    @CsvSource({ "/charges/8f3a, /charges/:chargeId", "/charges/8f3a/, /charges/:chargeId", "/charges/91bc, /charges/:chargeId" })
    void parameterized_mapping_matches_a_non_empty_segment(String path, String mapping) {
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of(mapping)), path)).contains(mapping);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/charges", "/charges/" })
    void parameterized_mapping_does_not_match_the_path_without_the_parameter(String path) {
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/charges/:chargeId")), path)).isEmpty();
    }

    @Test
    void unmatched_path_has_no_mapping() {
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/charges/:chargeId")), "/other/x")).isEmpty();
    }

    @Test
    void nested_parameters_require_every_segment() {
        var mappings = PathMapping.patternsOf(List.of("/a/:b/:c"));
        assertThat(PathMapping.resolve(mappings, "/a/x/y")).contains("/a/:b/:c");
        assertThat(PathMapping.resolve(mappings, "/a/x")).isEmpty();
        assertThat(PathMapping.resolve(mappings, "/a/x/")).isEmpty();
        assertThat(PathMapping.resolve(mappings, "/a")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/ok", "/ok/" })
    void trailing_slash_duplicate_resolves_to_the_canonical_slash_form(String path) {
        assertThat(resolveInBothInsertionOrders(List.of("/ok", "/ok/"), path)).contains("/ok/");
    }

    @Test
    void equal_param_count_prefers_the_longest_literal_prefix() {
        var mappings = List.of("/a/:x/c", "/a/b/:y");
        assertThat(resolveInBothInsertionOrders(mappings, "/a/b/c")).contains("/a/b/:y");
        assertThat(resolveInBothInsertionOrders(mappings, "/a/b/z")).contains("/a/b/:y");
        assertThat(resolveInBothInsertionOrders(mappings, "/a/z/c")).contains("/a/:x/c");
    }

    @Test
    void static_path_beats_a_wildcard_that_also_matches() {
        assertThat(resolveInBothInsertionOrders(List.of("/a/.*", "/a/b"), "/a/b")).contains("/a/b");
        assertThat(resolveInBothInsertionOrders(List.of("/v1/.*", "/v1/me"), "/v1/me")).contains("/v1/me");
    }

    @Test
    void longer_literal_prefix_still_wins_between_wildcards() {
        assertThat(resolveInBothInsertionOrders(List.of("/a/.*", "/a/b/.*"), "/a/b/c")).contains("/a/b/.*");
    }

    @Test
    void placeholder_keeps_a_literal_suffix_in_the_same_segment() {
        var pattern = PathMapping.buildPattern("/files/:name.json");

        assertThat(pattern.pattern()).isEqualTo("/files/[^/]+\\.json/*");
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/files/:name.json")), "/files/report.json")).contains(
            "/files/:name.json"
        );
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/files/:name.json")), "/files/report.xml")).isEmpty();
    }

    @Test
    void placeholder_may_follow_any_character_and_stops_before_a_dot() {
        assertThat(PathMapping.buildPattern("/v1/item-:id").pattern()).isEqualTo("/v1/item-[^/]+/*");
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/v1/item-:id")), "/v1/item-42")).contains("/v1/item-:id");

        assertThat(PathMapping.buildPattern("/v1/v:version/users").pattern()).isEqualTo("/v1/v[^/]+/users/*");
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/v1/v:version/users")), "/v1/v2/users")).contains(
            "/v1/v:version/users"
        );

        assertThat(PathMapping.buildPattern("/v1/things:batchGet").pattern()).isEqualTo("/v1/things[^/]+/*");
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/v1/things:batchGet")), "/v1/thingsOther")).contains(
            "/v1/things:batchGet"
        );
    }

    @Test
    void placeholder_after_a_dot_still_matches_one_segment() {
        var pattern = PathMapping.buildPattern("/profile.:id/");

        assertThat(pattern.matcher("/profile.123/").matches()).isTrue();
        assertThat(pattern.matcher("/profileA123/").matches()).isFalse();
        assertThat(PathMapping.buildPattern("/echo/:*test/.*").pattern()).isEqualTo("/echo/[^/]+/.*/*");
    }

    @Test
    void fewer_parameters_still_win_over_a_longer_literal_prefix() {
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/charges", "/charges/:chargeId")), "/charges")).contains("/charges");
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/charges", "/charges/:chargeId")), "/charges/8f3a")).contains(
            "/charges/:chargeId"
        );
    }

    @Test
    void resolve_returns_empty_for_null_or_empty_mappings() {
        assertThat(PathMapping.resolve(null, "/charges")).isEmpty();
        assertThat(PathMapping.resolve(Map.of(), "/charges")).isEmpty();
        assertThat(PathMapping.resolve(PathMapping.patternsOf(List.of("/charges")), null)).isEmpty();
    }

    private static Optional<String> resolveInBothInsertionOrders(List<String> templates, String path) {
        var forward = new LinkedHashMap<String, Pattern>();
        templates.forEach(template -> forward.put(template, PathMapping.buildPattern(template)));
        var reverse = new LinkedHashMap<String, Pattern>();
        for (int i = templates.size() - 1; i >= 0; i--) {
            var template = templates.get(i);
            reverse.put(template, PathMapping.buildPattern(template));
        }
        var hashed = new HashMap<String, Pattern>(forward);

        var fromForward = PathMapping.resolve(forward, path);
        assertThat(PathMapping.resolve(reverse, path)).isEqualTo(fromForward);
        assertThat(PathMapping.resolve(hashed, path)).isEqualTo(fromForward);
        return fromForward;
    }
}
