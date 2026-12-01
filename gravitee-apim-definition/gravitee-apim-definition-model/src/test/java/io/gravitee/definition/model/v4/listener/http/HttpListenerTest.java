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
package io.gravitee.definition.model.v4.listener.http;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.definition.model.PathMapping;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HttpListenerTest {

    @Test
    void setPathMappings_compiles_a_parameter_as_a_non_empty_segment() {
        var listener = new HttpListener();
        listener.setPathMappings(new LinkedHashSet<>(List.of("/charges/:chargeId")));

        assertThat(listener.getPathMappingsPattern().get("/charges/:chargeId").pattern()).contains("[^/]+");
        assertThat(listener.getPathMappingsPattern().get("/charges/:chargeId").matcher("/charges/").matches()).isFalse();
        assertThat(listener.getPathMappingsPattern().get("/charges/:chargeId").matcher("/charges/8f3a/").matches()).isTrue();
    }

    @Test
    void setPathMappings_null_clears_compiled_patterns() {
        var listener = new HttpListener();
        listener.setPathMappings(new LinkedHashSet<>(List.of("/charges/:chargeId")));

        listener.setPathMappings(null);

        assertThat(listener.getPathMappings()).isNull();
        assertThat(listener.getPathMappingsPattern()).isNull();
    }

    @Test
    void builder_compiles_patterns_from_the_templates() {
        var mappings = new LinkedHashSet<>(List.of("/charges/:chargeId"));

        var listener = httpListener(mappings);

        assertThat(listener.getPathMappingsPattern().get("/charges/:chargeId").matcher("/charges/8f3a/").matches()).isTrue();
        assertThat(listener.getPathMappingsPattern().get("/charges/:chargeId").matcher("/charges/").matches()).isFalse();
    }

    @Test
    void builder_keeps_a_pattern_map_supplied_by_the_caller() {
        var patterns = PathMapping.patternsOf(List.of("/keep"));

        var listener = HttpListener.builder()
            .paths(List.of(new Path("/")))
            .pathMappings(new LinkedHashSet<>(List.of("/keep")))
            .pathMappingsPattern(patterns)
            .build();

        assertThat(listener.getPathMappingsPattern()).isSameAs(patterns);
    }

    @Test
    void builder_recompiles_when_the_caller_clears_the_pattern_map() {
        var updated = httpListener(new LinkedHashSet<>(List.of("/charges/:chargeId")))
            .toBuilder()
            .pathMappings(new LinkedHashSet<>(List.of("/customers/:customerId")))
            .pathMappingsPattern(null)
            .build();

        assertThat(updated.getPathMappings()).containsExactly("/customers/:customerId");
        assertThat(updated.getPathMappingsPattern()).containsOnlyKeys("/customers/:customerId");
        assertThat(updated.getPathMappingsPattern().get("/customers/:customerId").matcher("/customers/c1/").matches()).isTrue();
    }

    @Test
    void builder_does_not_throw_when_a_template_cannot_be_compiled() {
        var listener = HttpListener.builder().paths(List.of(new Path("/"))).pathMappings(new LinkedHashSet<>(Set.of("/a/**"))).build();

        assertThat(listener.getPathMappings()).containsExactly("/a/**");
        assertThat(listener.getPathMappingsPattern()).isNull();
    }

    @Test
    void listeners_with_the_same_templates_are_equal() {
        var mappings = List.of("/charges/:chargeId", "/charges");

        assertThat(httpListener(new LinkedHashSet<>(mappings))).isEqualTo(httpListener(new LinkedHashSet<>(mappings)));
    }

    private static HttpListener httpListener(Set<String> mappings) {
        return HttpListener.builder().paths(List.of(new Path("/"))).pathMappings(mappings).build();
    }
}
