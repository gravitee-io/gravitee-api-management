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
package io.gravitee.gateway.handlers.api.processor.pathmapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.PathMapping;
import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.api.Response;
import io.gravitee.gateway.api.context.SimpleExecutionContext;
import io.gravitee.reporter.api.http.Metrics;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PathMappingProcessorTest {

    private Request request;
    private Metrics metrics;
    private ExecutionContext context;

    @BeforeEach
    void setUp() {
        request = mock(Request.class);
        Response response = mock(Response.class);
        metrics = Metrics.on(0).build();
        when(request.metrics()).thenReturn(metrics);
        context = new SimpleExecutionContext(request, response);
    }

    @Test
    void should_map_item_path_when_only_parameterized_mapping_is_declared() {
        when(request.pathInfo()).thenReturn("/charges/8f3a");
        processor(List.of("/charges/:chargeId")).handle(context);
        assertThat(metrics.getMappedPath()).isEqualTo("/charges/:chargeId");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/charges", "/charges/" })
    void should_not_map_collection_path_when_only_parameterized_mapping_is_declared(String pathInfo) {
        when(request.pathInfo()).thenReturn(pathInfo);
        processor(List.of("/charges/:chargeId")).handle(context);
        assertThat(metrics.getMappedPath()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/ok", "/ok/" })
    void should_pick_canonical_slash_form_when_both_slash_variants_are_declared(String pathInfo) {
        when(request.pathInfo()).thenReturn(pathInfo);
        processor(List.of("/ok", "/ok/")).handle(context);
        assertThat(metrics.getMappedPath()).isEqualTo("/ok/");
    }

    @Test
    void should_prefer_longest_literal_prefix_on_equal_param_count() {
        when(request.pathInfo()).thenReturn("/a/b/c");
        processor(List.of("/a/:x/c", "/a/b/:y")).handle(context);
        assertThat(metrics.getMappedPath()).isEqualTo("/a/b/:y");
    }

    @Test
    void should_prefer_static_path_over_wildcard() {
        when(request.pathInfo()).thenReturn("/a/b");
        processor(List.of("/a/.*", "/a/b")).handle(context);
        assertThat(metrics.getMappedPath()).isEqualTo("/a/b");
    }

    private PathMappingProcessor processor(List<String> mappings) {
        var processor = new PathMappingProcessor(PathMapping.patternsOf(mappings));
        processor.handler(ctx -> {});
        return processor;
    }
}
