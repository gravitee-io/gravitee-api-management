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
package io.gravitee.gateway.reactive.handlers.api.processor.pathmapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.gravitee.definition.model.PathMapping;
import io.gravitee.gateway.reactive.handlers.api.processor.AbstractProcessorTest;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
class PathMappingProcessorTest extends AbstractProcessorTest {

    private static final String PATH_INFO = "/path/:id/info";
    private PathMappingProcessor pathMappingProcessor;

    @BeforeEach
    public void beforeEach() {
        lenient().when(mockRequest.pathInfo()).thenReturn(PATH_INFO);
        pathMappingProcessor = PathMappingProcessor.instance();
    }

    @Test
    public void shouldNotAddMappedPathWithEmptyMapping() {
        api.setPathMappings(Map.of());
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        verify(spyCtx, never()).metrics();
    }

    @Test
    public void shouldAddMappedPathWithMapping() {
        api.setPathMappings(Map.of(PATH_INFO, Pattern.compile("/path/.*/info/")));
        pathMappingProcessor.execute(spyCtx).test().assertResult();

        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo(PATH_INFO);
    }

    @Test
    public void shouldAddShortestMappedPathWithTwoMapping() {
        String shorterPath = "/path";
        api.setPathMappings(Map.of(PATH_INFO, Pattern.compile("/path/.*/info/"), shorterPath, Pattern.compile("/path.*")));
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo(shorterPath);
    }

    @Test
    public void shouldNotAddMappedPathWithMappingButEmptyPathInfo() {
        when(mockRequest.pathInfo()).thenReturn("");
        api.setPathMappings(Map.of(PATH_INFO, Pattern.compile("/path/.*/info/")));
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        verify(spyCtx, never()).metrics();
    }

    @Test
    public void shouldBuildPatternWithParenthesesWithoutError() {
        String path = "/Trunks(Pbx)/:id/Export()";
        Pattern pattern = PathMapping.buildPattern(path);
        assertDoesNotThrow(() -> pattern.matcher("/Trunks(Pbx)/123/Export()").matches());
    }

    @Test
    public void shouldBuildPatternWithDotsAndMultipleParams() {
        String path = "/api/:version/user.:id/info";
        Pattern pattern = PathMapping.buildPattern(path);
        // Should match
        assertTrue(pattern.matcher("/api/v1/user.42/info").matches());
        // Should NOT match – because the "." must be literal
        assertFalse(pattern.matcher("/api/v1/userX42/info").matches());
    }

    @Test
    public void shouldBuildPatternWithNestedParamsAndTrailingSlash() {
        String path = "/root/:param1/:param2/";
        Pattern pattern = PathMapping.buildPattern(path);

        assertTrue(pattern.matcher("/root/a/b/").matches());
        assertFalse(pattern.matcher("/root/a/b").matches()); // trailing slash required, as before
    }

    @Test
    public void shouldNotThrowWhenSpecialCharactersPresent() {
        String path = "/weird(path)/file(name):id";
        assertDoesNotThrow(() -> PathMapping.buildPattern(path));
    }

    @Test
    public void shouldNotThrowForExportTrunkLikePath() {
        String path = "/Trunks([^/]*/Pbx.ExportTrunk()/*";
        assertDoesNotThrow(() -> PathMapping.buildPattern(path));
    }

    @Test
    public void shouldSupportExplicitWildcards() {
        String path = "/data/:section/.*";
        Pattern pattern = PathMapping.buildPattern(path);
        assertTrue(pattern.matcher("/data/stats/anything/here").matches());
        assertTrue(pattern.matcher("/data/stats/").matches());
        assertFalse(pattern.matcher("/data/stats").matches()); // missing trailing slash
    }

    @Test
    public void shouldEscapeLiteralDot() {
        String path = "/profile.:id/";
        Pattern pattern = PathMapping.buildPattern(path);
        assertTrue(pattern.matcher("/profile.123/").matches());
        assertFalse(pattern.matcher("/profileA123/").matches());
    }

    @Test
    public void shouldHandleMixedParamsAndWildcards() {
        String path = "/prefix/:foo/.*/:bar";
        Pattern pattern = PathMapping.buildPattern(path);
        assertTrue(pattern.matcher("/prefix/abc/whatever/xyz").matches());
    }

    @Test
    void should_map_item_path_when_only_parameterized_mapping_is_declared() {
        api.setPathMappings(PathMapping.patternsOf(List.of("/charges/:chargeId")));
        when(mockRequest.pathInfo()).thenReturn("/charges/8f3a");
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo("/charges/:chargeId");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/charges", "/charges/" })
    void should_not_map_collection_path_when_only_parameterized_mapping_is_declared(String pathInfo) {
        api.setPathMappings(PathMapping.patternsOf(List.of("/charges/:chargeId")));
        when(mockRequest.pathInfo()).thenReturn(pathInfo);
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        verify(spyCtx, never()).metrics();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/ok", "/ok/" })
    void should_pick_canonical_slash_form_when_both_slash_variants_are_declared(String pathInfo) {
        api.setPathMappings(PathMapping.patternsOf(List.of("/ok", "/ok/")));
        when(mockRequest.pathInfo()).thenReturn(pathInfo);
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo("/ok/");
    }

    @Test
    void should_prefer_longest_literal_prefix_on_equal_param_count() {
        api.setPathMappings(PathMapping.patternsOf(List.of("/a/:x/c", "/a/b/:y")));
        when(mockRequest.pathInfo()).thenReturn("/a/b/c");
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo("/a/b/:y");
    }

    @Test
    void should_prefer_static_path_over_wildcard() {
        api.setPathMappings(PathMapping.patternsOf(List.of("/a/.*", "/a/b")));
        when(mockRequest.pathInfo()).thenReturn("/a/b");
        pathMappingProcessor.execute(spyCtx).test().assertResult();
        assertThat(spyCtx.metrics().getMappedPath()).isEqualTo("/a/b");
    }
}
