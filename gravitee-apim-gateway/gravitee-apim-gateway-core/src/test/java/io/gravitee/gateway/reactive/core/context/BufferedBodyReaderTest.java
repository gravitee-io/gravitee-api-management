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
package io.gravitee.gateway.reactive.core.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.api.buffer.Buffer;
import io.gravitee.gateway.reactive.api.context.http.HttpRequest;
import io.gravitee.gateway.reactive.api.context.http.HttpResponse;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Maybe;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BufferedBodyReaderTest {

    @Nested
    class CachedBody {

        @Test
        void should_return_null_and_leave_the_chunks_streaming_when_nothing_is_buffered() {
            // Given
            AbstractRequest request = requestWithChunks("chunk-1", "chunk-2");
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);

            // When
            Maybe<Buffer> cachedBody = reader.cachedBody();

            // Then
            assertThat(cachedBody).isNull();
            request.chunks().map(Buffer::toString).test().assertValues("chunk-1", "chunk-2").assertComplete();
        }

        @Test
        void should_return_the_buffered_body_after_body_is_read() {
            // Given
            AbstractRequest request = requestWithChunks("chunk-1", "chunk-2");
            request.body().test().assertComplete();

            // When
            Maybe<Buffer> cachedBody = BufferedBodyReader.forRequest(request).cachedBody();

            // Then
            assertThat(cachedBody).isNotNull();
            cachedBody.map(Buffer::toString).test().assertValue("chunk-1chunk-2");
        }

        @Test
        void should_return_an_empty_maybe_distinct_from_null_when_an_empty_body_is_buffered() {
            // Given
            AbstractRequest request = new AbstractRequest() {};
            request.body().test().assertNoValues().assertComplete();

            // When
            Maybe<Buffer> cachedBody = BufferedBodyReader.forRequest(request).cachedBody();

            // Then
            assertThat(cachedBody).isNotNull();
            cachedBody.test().assertNoValues().assertComplete();
        }

        @Test
        void should_return_the_rewritten_body_after_on_body_rewrites_it() {
            // Given
            AbstractRequest request = requestWithChunks("original");
            request
                .onBody(body -> body.map(buffer -> Buffer.buffer("rewritten")))
                .test()
                .assertComplete();

            // When
            Maybe<Buffer> cachedBody = BufferedBodyReader.forRequest(request).cachedBody();

            // Then
            assertThat(cachedBody).isNotNull();
            cachedBody.map(Buffer::toString).test().assertValue("rewritten");
        }

        @Test
        void should_return_null_after_chunks_replace_the_flow() {
            // Given
            AbstractRequest request = requestWithChunks("original");
            request.body().test().assertComplete();
            request.chunks(Flowable.just(Buffer.buffer("replaced")));

            // When
            Maybe<Buffer> cachedBody = BufferedBodyReader.forRequest(request).cachedBody();

            // Then
            assertThat(cachedBody).isNull();
        }

        @Test
        void should_return_the_same_body_when_read_twice() {
            // Given
            AbstractRequest request = requestWithChunks("body");
            request.body().test().assertComplete();
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);

            // When
            Maybe<Buffer> first = reader.cachedBody();
            Maybe<Buffer> second = reader.cachedBody();

            // Then
            first.map(Buffer::toString).test().assertValue("body");
            assertThat(second).isNotNull();
            second.map(Buffer::toString).test().assertValue("body");
            request.body().map(Buffer::toString).test().assertValue("body");
        }

        @Test
        void should_return_the_buffered_body_of_a_response() {
            // Given
            AbstractResponse response = new AbstractResponse() {};
            response.chunks(Flowable.just(Buffer.buffer("response")));
            response.body().test().assertComplete();

            // When
            Maybe<Buffer> cachedBody = BufferedBodyReader.forResponse(response).cachedBody();

            // Then
            assertThat(cachedBody).isNotNull();
            cachedBody.map(Buffer::toString).test().assertValue("response");
        }
    }

    @Nested
    class BodyIgnoringInterceptors {

        @Test
        void should_buffer_the_body_and_cache_it() {
            // Given
            AbstractRequest request = requestWithChunks("chunk-1", "chunk-2");
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);

            // When
            reader.bodyIgnoringInterceptors().map(Buffer::toString).test().assertValue("chunk-1chunk-2");

            // Then
            reader.cachedBody().map(Buffer::toString).test().assertValue("chunk-1chunk-2");
        }

        @Test
        void should_leave_a_registered_interceptor_in_place() {
            // Given
            AbstractRequest request = requestWithChunks("original");
            List<String> intercepted = new ArrayList<>();
            request.registerBuffersInterceptor(chunks -> chunks.doOnNext(buffer -> intercepted.add(buffer.toString())));
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);

            // When
            reader.bodyIgnoringInterceptors().test().assertComplete();

            // Then
            assertThat(intercepted).isEmpty();
            request
                .onBody(body -> body.map(buffer -> Buffer.buffer("rewritten")))
                .test()
                .assertComplete();
            assertThat(intercepted).containsExactly("rewritten");
        }
    }

    @Nested
    class Follow {

        @Test
        void should_tell_a_change_of_the_body_from_a_read() {
            // Given
            AbstractRequest request = requestWithChunks("original");
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);
            int version = reader.version();

            // When
            request.body().test().assertComplete();
            int versionAfterRead = reader.version();
            request.body(Buffer.buffer("rewritten"));

            // Then
            assertThat(versionAfterRead).isEqualTo(version);
            assertThat(reader.version()).isNotEqualTo(version);
        }

        @Test
        void should_show_the_chunks_when_the_body_flows() {
            // Given
            AbstractRequest request = requestWithChunks("chunk-1", "chunk-2");
            BufferedBodyReader reader = BufferedBodyReader.forRequest(request);
            List<String> observed = new ArrayList<>();

            // When
            reader.observeChunks(chunks -> chunks.doOnNext(buffer -> observed.add(buffer.toString())));

            // Then
            assertThat(reader.hasChunks()).isTrue();
            assertThat(observed).isEmpty();
            request.chunks().test().assertComplete();
            assertThat(observed).containsExactly("chunk-1", "chunk-2");
        }

        @Test
        void should_tell_that_there_is_nothing_to_observe() {
            assertThat(BufferedBodyReader.forRequest(new AbstractRequest() {}).hasChunks()).isFalse();
        }
    }

    @Nested
    class Factories {

        @Test
        void should_return_null_for_a_request_that_is_not_an_abstract_request() {
            assertThat(BufferedBodyReader.forRequest(mock(HttpRequest.class))).isNull();
        }

        @Test
        void should_return_null_for_a_response_that_is_not_an_abstract_response() {
            assertThat(BufferedBodyReader.forResponse(mock(HttpResponse.class))).isNull();
        }
    }

    private static AbstractRequest requestWithChunks(final String... chunks) {
        AbstractRequest request = new AbstractRequest() {};
        request.chunks(Flowable.fromArray(chunks).map(Buffer::buffer));
        return request;
    }
}
