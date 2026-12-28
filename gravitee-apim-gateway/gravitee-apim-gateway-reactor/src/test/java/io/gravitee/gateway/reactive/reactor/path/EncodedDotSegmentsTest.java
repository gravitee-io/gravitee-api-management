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
package io.gravitee.gateway.reactive.reactor.path;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EncodedDotSegmentsTest {

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/alpha/..%2fbeta",
            "/alpha/..%2Fbeta",
            "/alpha/%2e%2e%2fbeta",
            "/alpha/%2E%2E%2Fbeta",
            "/alpha/.%2e%2fbeta",
            "/alpha/%2e.%2fbeta",
            "/alpha/.%2fbeta",
            "/alpha/files%2f..",
            "/alpha/files%2f../beta",
            "/alpha/files%2f.",
            "/alpha%2f..%2fbeta",
            "/alpha/a%2fb%2f..%2fc",
            "/alpha/a%2fb/..%2fc",
            "/alpha/files%2f..;v=1/beta",
            "/alpha/files%2f..;v=1%2fbeta",
            "/alpha/..%3bv=1%2fbeta",
            "/alpha/..%3Bv=1%2fbeta",
            "/alpha/%2e%2e%3b%2fbeta",
            "/alpha/files%2f.%3bv=1",
            "..%2fbeta",
        }
    )
    void should_find_a_dot_segment_delimited_by_an_encoded_slash(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/alpha/..%3bv=1/beta",
            "/alpha/..%3Bv=1/beta",
            "/alpha/..%3b/beta",
            "/alpha/..%3bv=1",
            "/alpha/..%3b",
            "/alpha/%2e%2e%3bv=1/beta",
            "/alpha/%2E.%3Bv=1/beta",
            "/alpha/.%3bv=1/beta",
            "/alpha/%2e%3bv=1/beta",
            "/alpha/.%3b",
            "/alpha/..%3bv=1;w=2/beta",
            "/alpha/a%2fb/..%3bv=1/c",
            "..%3bv=1/beta",
        }
    )
    void should_find_a_dot_segment_whose_parameters_open_with_an_encoded_semicolon(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/alpha/files/a%3bv=1/b",
            "/alpha/files/a%3Bv=1",
            "/alpha/files/a..%3bv=1/b",
            "/alpha/files/..a%3bv=1/b",
            "/alpha/files/.hidden%3bv=1",
            "/alpha/files/...%3bv=1/b",
            "/alpha/files/%3bv=1/b",
            "/alpha/files/%3b../b",
            "/alpha/files/..%3av=1/b",
            // Truncated percent sequence, which normalization refuses on its own.
            "/alpha/..%3",
        }
    )
    void should_not_report_any_other_encoded_semicolon(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
        strings = {
            "",
            "/",
            "*",
            "/alpha/echo",
            "/alpha/files/a%2fb",
            "/alpha/files/a%2Fb%2Fc",
            "/alpha/files%2f",
            "/alpha/files%2f%2fb",
            "/alpha/files/a%2f.hidden",
            "/alpha/files/a%2f..b",
            "/alpha/files/a..%2fb",
            "/alpha/files/a.%2fb.json",
            "/alpha/files/...%2fb",
            "/alpha/files/a%2f;v=1",
            "/alpha/files/a%2f%3bv=1",
            "/alpha/files/a%3bv=1%2fb",
            "/alpha/files/..%3av=1%2fb",
            "/alpha/files/a%2fb/c",
            // Truncated percent sequences, which normalization refuses on its own.
            "/alpha/..%2",
            "/alpha/..%",
        }
    )
    void should_not_report_any_other_encoded_slash(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "/alpha/../beta/a%2fb",
            "/alpha/a%2fb/../c",
            "/alpha/a%2fb/%2e%2e/c",
            "/alpha/a%2fb/..",
            "/alpha/a%2fb/./c",
            "/alpha/a%2fb/..;v=1/c",
            "/alpha/a%2fb/.;v=1",
            "/alpha/%2e%2e;v=1/beta",
            "/alpha/..;v=1%3bw=2/beta",
        }
    )
    void should_leave_dot_segments_between_plain_slashes_to_normalization(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "/alpha/..%252fbeta", "/alpha/..%5cbeta", "/alpha/..%253bv=1/beta" })
    void should_decode_once_and_only_split_on_slashes(String path) {
        assertThat(EncodedDotSegments.isPresentIn(path)).isFalse();
    }
}
