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

import io.gravitee.gateway.env.RequestPathConfiguration;
import io.gravitee.gateway.env.RequestPathHandling;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The predicate exists so a caller can know, before dispatching, that the gateway will answer 400.
 * It restates a decision {@code DefaultHttpRequestDispatcher.dispatch} makes, with
 * {@code EncodedDotSegments.isPresentIn} answering for the encoded delimiters, and this class is what
 * keeps the two readings from drifting apart — a drift that would fail open, by letting a caller
 * believe a request will be routed when it will not.
 *
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RequestPathRejectionTest {

    private static final String CANONICAL = "/alpha/api/echo";
    private static final String WITH_DOT_SEGMENTS = "/alpha/api/../../beta/api/echo";
    private static final String WITH_ENCODED_DOT_SEGMENTS = "/alpha/api/%2e%2e/%2e%2e/beta/api/echo";
    private static final String MALFORMED_PERCENT = "/alpha/api/%zz";
    private static final String DOT_SEGMENT_AT_ENCODED_SLASH = "/alpha/api/..%2f..%2Fbeta/api/echo";
    private static final String ENCODED_SLASH = "/alpha/api/files/a%2fb";
    private static final String DOT_SEGMENT_WITH_ENCODED_PARAMETERS = "/alpha/api/..%3bv=1/beta";
    private static final String ENCODED_SEMICOLON = "/alpha/api/files/a%3bv=1/b";

    private static RequestPathConfiguration configured(final RequestPathHandling handling) {
        return new RequestPathConfiguration(handling);
    }

    @Nested
    class Under_raw {

        @ParameterizedTest
        @ValueSource(
            strings = {
                CANONICAL,
                WITH_DOT_SEGMENTS,
                WITH_ENCODED_DOT_SEGMENTS,
                MALFORMED_PERCENT,
                DOT_SEGMENT_AT_ENCODED_SLASH,
                DOT_SEGMENT_WITH_ENCODED_PARAMETERS,
            }
        )
        void should_never_reject_since_the_gateway_decides_nothing_about_the_path(final String path) {
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.RAW), path)).isFalse();
        }
    }

    @Nested
    class Under_reject {

        @ParameterizedTest
        @ValueSource(strings = { WITH_DOT_SEGMENTS, WITH_ENCODED_DOT_SEGMENTS, MALFORMED_PERCENT })
        void should_reject_a_path_that_is_not_already_in_its_normalized_form(final String path) {
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.REJECT), path)).isTrue();
        }

        @Test
        void should_let_a_canonical_path_through() {
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.REJECT), CANONICAL)).isFalse();
        }
    }

    @Nested
    class Under_normalize {

        @ParameterizedTest
        @ValueSource(strings = { CANONICAL, WITH_DOT_SEGMENTS, WITH_ENCODED_DOT_SEGMENTS })
        void should_let_through_anything_that_has_a_normalized_form(final String path) {
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.NORMALIZE), path)).isFalse();
        }

        @Test
        void should_still_reject_a_path_that_has_no_normalized_form_at_all() {
            // The one case a caller reading only the mode would miss: there is nothing to resolve,
            // so NORMALIZE has no more to offer than REJECT and the request is refused either way.
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.NORMALIZE), MALFORMED_PERCENT)).isTrue();
        }
    }

    @Nested
    class Encoded_slashes {

        @ParameterizedTest
        @EnumSource(value = RequestPathHandling.class, names = { "REJECT", "NORMALIZE" })
        void should_be_refused_when_decoding_them_forms_a_dot_segment(final RequestPathHandling handling) {
            assertThat(RequestPathRejection.applies(configured(handling), DOT_SEGMENT_AT_ENCODED_SLASH)).isTrue();
        }

        @ParameterizedTest
        @EnumSource(value = RequestPathHandling.class, names = { "REJECT", "NORMALIZE" })
        void should_be_refused_when_the_dot_segment_carries_encoded_path_parameters(final RequestPathHandling handling) {
            assertThat(RequestPathRejection.applies(configured(handling), "/alpha/api/..%3bv=1%2fbeta")).isTrue();
        }

        @ParameterizedTest
        @EnumSource(value = RequestPathHandling.class, names = { "REJECT", "NORMALIZE" })
        void should_be_let_through_otherwise(final RequestPathHandling handling) {
            assertThat(RequestPathRejection.applies(configured(handling), ENCODED_SLASH)).isFalse();
        }
    }

    @Nested
    class Encoded_semicolons {

        @ParameterizedTest
        @EnumSource(value = RequestPathHandling.class, names = { "REJECT", "NORMALIZE" })
        void should_be_refused_when_they_open_the_parameters_of_a_dot_segment(final RequestPathHandling handling) {
            assertThat(RequestPathRejection.applies(configured(handling), DOT_SEGMENT_WITH_ENCODED_PARAMETERS)).isTrue();
        }

        @ParameterizedTest
        @EnumSource(value = RequestPathHandling.class, names = { "REJECT", "NORMALIZE" })
        void should_be_let_through_otherwise(final RequestPathHandling handling) {
            assertThat(RequestPathRejection.applies(configured(handling), ENCODED_SEMICOLON)).isFalse();
        }
    }

    @Nested
    class Dot_segments_carrying_path_parameters {

        @Test
        void should_be_refused_like_any_other_dot_segment() {
            // A servlet container strips the ;params before resolving, so this is a traversal to
            // every receiver that matters — and REJECT exists to refuse traversals.
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.REJECT), "/alpha/api/..;/..;/beta")).isTrue();
        }

        @Test
        void should_be_resolvable_rather_than_refused_under_normalize() {
            assertThat(RequestPathRejection.applies(configured(RequestPathHandling.NORMALIZE), "/alpha/api/..;/..;/beta")).isFalse();
        }
    }
}
// The drift this predicate exists to prevent — between it and the rule applied by
// DefaultHttpRequestDispatcher.dispatch — is guarded by DefaultHttpRequestDispatcherTest, which
// drives the dispatcher itself. Asserting the predicate against RequestPathNormalizer here would
// only restate the predicate's own body.
