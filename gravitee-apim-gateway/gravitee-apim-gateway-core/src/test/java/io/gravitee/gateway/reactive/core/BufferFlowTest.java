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
package io.gravitee.gateway.reactive.core;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.gateway.api.buffer.Buffer;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Maybe;
import io.reactivex.rxjava3.processors.PublishProcessor;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BufferFlowTest {

    BufferFlow cut;

    @Nested
    class ConstructorTest {

        @Test
        void should_init_buffer_flow_without_chunks() {
            cut = new BufferFlow(() -> true);
            assertThat(cut.hasChunks()).isFalse();
        }

        @Test
        void should_init_buffer_flow_with_chunks() {
            cut = new BufferFlow(Flowable.empty(), () -> true);
            assertThat(cut.hasChunks()).isTrue();
        }
    }

    @Nested
    class BodyTest {

        @Test
        void should_return_body_when_streaming_is_false() {
            Buffer buffer = Buffer.buffer();
            cut = new BufferFlow(Flowable.just(buffer), () -> false);
            cut.body().test().assertValue(buffer).assertComplete();
        }

        @Test
        void should_return_emtpy_body_when_streaming_is_true() {
            Buffer buffer = Buffer.buffer();
            cut = new BufferFlow(Flowable.just(buffer), () -> true);
            cut.body().test().assertNoValues().assertComplete();
            cut.chunks().test().assertValue(buffer).assertComplete();
        }

        @Test
        void should_not_set_chunks_when_streaming_is_true() {
            cut = new BufferFlow(() -> true);
            assertThat(cut.hasChunks()).isFalse();
            cut.body(Buffer.buffer());
            assertThat(cut.hasChunks()).isFalse();
        }

        @Test
        void should_set_chunks_when_streaming_is_false() {
            Buffer buffer = Buffer.buffer();
            cut = new BufferFlow(() -> false);
            assertThat(cut.hasChunks()).isFalse();
            cut.body(buffer);
            cut.body().test().assertValue(buffer).assertComplete();
            cut.chunks().test().assertValue(buffer).assertComplete();
        }

        @Test
        void should_not_apply_onBody_and_set_chunks_when_streaming_is_true() {
            cut = new BufferFlow(() -> true);
            assertThat(cut.hasChunks()).isFalse();
            cut
                .onBody(buffer -> Maybe.just(Buffer.buffer()))
                .test()
                .assertComplete();
            assertThat(cut.hasChunks()).isFalse();
        }

        @Test
        void should_apply_onBody_and_set_chunks_when_streaming_is_false() {
            Buffer chunks = Buffer.buffer("init");
            Buffer buffer = Buffer.buffer("mapped");
            cut = new BufferFlow(Flowable.just(chunks), () -> false);
            cut
                .onBody(body -> Maybe.just(buffer))
                .test()
                .assertComplete();
            cut.body().test().assertValue(buffer).assertComplete();
            cut.chunks().test().assertValue(buffer).assertComplete();
        }

        @Test
        void should_return_single_empty_body_when_streaming_is_true() {
            Buffer chunks = Buffer.buffer("init");
            cut = new BufferFlow(Flowable.just(chunks), () -> true);
            cut
                .bodyOrEmpty()
                .test()
                .assertValue(buffer -> buffer.length() == 0);
        }

        @Test
        void should_return_single_body_when_streaming_is_false() {
            Buffer chunks = Buffer.buffer("init");
            cut = new BufferFlow(Flowable.just(chunks), () -> false);
            cut.bodyOrEmpty().test().assertValue(chunks);
        }
    }

    @Nested
    class VersionTest {

        @Test
        void should_keep_the_version_when_the_body_is_only_read() {
            // Given
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            int version = cut.version();

            // When
            cut.body().test().assertComplete();
            cut.bodyOrEmpty().test().assertComplete();
            cut.bodyIgnoringInterceptors().test().assertComplete();
            cut.chunks().test().assertComplete();

            // Then
            assertThat(cut.version()).isEqualTo(version);
        }

        @Test
        void should_change_the_version_when_the_body_is_set() {
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            int version = cut.version();

            cut.body(Buffer.buffer("other"));

            assertThat(cut.version()).isNotEqualTo(version);
        }

        @Test
        void should_change_the_version_when_the_body_is_transformed() {
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            int version = cut.version();

            cut
                .onBody(body -> body)
                .test()
                .assertComplete();

            assertThat(cut.version()).isNotEqualTo(version);
        }

        @Test
        void should_change_the_version_when_the_chunks_are_replaced() {
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            int version = cut.version();

            cut.chunks(Flowable.just(Buffer.buffer("other")));

            assertThat(cut.version()).isNotEqualTo(version);
        }

        @Test
        void should_change_the_version_when_the_chunks_are_transformed() {
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            int version = cut.version();

            cut
                .onChunks(chunks -> chunks)
                .test()
                .assertComplete();

            assertThat(cut.version()).isNotEqualTo(version);
        }

        @Test
        void should_keep_the_version_when_streaming_ignores_the_change() {
            // Given
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> true);
            int version = cut.version();

            // When
            cut.body(Buffer.buffer("other"));
            cut
                .onBody(body -> Maybe.just(Buffer.buffer("other")))
                .test()
                .assertComplete();

            // Then
            assertThat(cut.version()).isEqualTo(version);
        }
    }

    @Nested
    class ObserveChunksTest {

        private final List<String> observed = new ArrayList<>();

        @Test
        void should_show_each_chunk_as_it_flows_without_waiting_for_the_next_one() {
            // Given
            PublishProcessor<Buffer> source = PublishProcessor.create();
            cut = new BufferFlow(source, () -> false);

            // When
            cut.observeChunks(this::observe);
            var reader = cut.chunks().map(Buffer::toString).test();
            source.onNext(Buffer.buffer("chunk-1"));

            // Then
            assertThat(observed).containsExactly("chunk-1");
            reader.assertValues("chunk-1").assertNotComplete();

            source.onNext(Buffer.buffer("chunk-2"));
            source.onComplete();
            assertThat(observed).containsExactly("chunk-1", "chunk-2");
            reader.assertValues("chunk-1", "chunk-2").assertComplete();
        }

        @Test
        void should_not_read_the_body_by_itself() {
            List<String> read = new ArrayList<>();
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")).doOnNext(buffer -> read.add(buffer.toString())), () -> false);

            cut.observeChunks(this::observe);

            assertThat(read).isEmpty();
            assertThat(observed).isEmpty();
            assertThat(cut.cachedBody()).isNull();
        }

        @Test
        void should_show_the_body_before_the_change_that_reads_it() {
            // Given
            cut = new BufferFlow(Flowable.just(Buffer.buffer("chunk-1"), Buffer.buffer("chunk-2")), () -> false);
            cut.observeChunks(this::observe);

            // When
            cut
                .onBody(body -> body.map(buffer -> Buffer.buffer("rewritten")))
                .test()
                .assertComplete();

            // Then
            assertThat(observed).containsExactly("chunk-1", "chunk-2");
            cut.body().map(Buffer::toString).test().assertValue("rewritten");
        }

        @Test
        void should_show_the_chunks_once_when_the_body_is_read_twice() {
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            cut.observeChunks(this::observe);

            cut.body().test().assertComplete();
            cut.chunks().test().assertComplete();

            assertThat(observed).containsExactly("body");
        }

        @Test
        void should_keep_the_version_and_the_registered_interceptors() {
            // Given
            List<String> intercepted = new ArrayList<>();
            cut = new BufferFlow(Flowable.just(Buffer.buffer("body")), () -> false);
            cut.registerBuffersInterceptor(chunks -> chunks.doOnNext(buffer -> intercepted.add(buffer.toString())));
            int version = cut.version();

            // When
            cut.observeChunks(this::observe);

            // Then
            assertThat(cut.version()).isEqualTo(version);
            cut.chunks().test().assertComplete();
            assertThat(intercepted).containsExactly("body");
        }

        @Test
        void should_do_nothing_without_chunks() {
            cut = new BufferFlow(() -> false);

            cut.observeChunks(this::observe);

            assertThat(cut.hasChunks()).isFalse();
        }

        private Flowable<Buffer> observe(final Flowable<Buffer> chunks) {
            return chunks.doOnNext(buffer -> observed.add(buffer.toString()));
        }
    }

    @Nested
    class BodyChangeListenerTest {

        @Test
        void should_notify_listener_on_imperative_body_set() {
            List<Buffer> received = new ArrayList<>();
            cut = new BufferFlow(() -> false);
            cut.registerBodyChangeListener(received::add);

            Buffer buffer = Buffer.buffer("hello");
            cut.body(buffer);

            assertThat(received).singleElement().hasToString("hello");
        }

        @Test
        void should_not_notify_listener_when_streaming() {
            List<Buffer> received = new ArrayList<>();
            cut = new BufferFlow(() -> true);
            cut.registerBodyChangeListener(received::add);

            cut.body(Buffer.buffer("hello"));

            assertThat(received).isEmpty();
        }

        @Test
        void should_notify_listener_when_body_materialized_from_chunks() {
            List<Buffer> received = new ArrayList<>();
            Buffer buffer = Buffer.buffer("data");
            cut = new BufferFlow(Flowable.just(buffer), () -> false);
            cut.registerBodyChangeListener(received::add);

            cut.body().test().assertValue(buffer).assertComplete();

            assertThat(received).singleElement().hasToString("data");
        }

        @Test
        void should_notify_listener_on_onBody_transformation() {
            List<Buffer> received = new ArrayList<>();
            Buffer initial = Buffer.buffer("init");
            Buffer transformed = Buffer.buffer("transformed");
            cut = new BufferFlow(Flowable.just(initial), () -> false);
            cut.registerBodyChangeListener(received::add);

            cut
                .onBody(body -> Maybe.just(transformed))
                .test()
                .assertComplete();

            assertThat(received).singleElement().hasToString("transformed");
        }

        @Test
        void should_notify_multiple_listeners() {
            List<Buffer> received1 = new ArrayList<>();
            List<Buffer> received2 = new ArrayList<>();
            cut = new BufferFlow(() -> false);
            cut.registerBodyChangeListener(received1::add);
            cut.registerBodyChangeListener(received2::add);

            cut.body(Buffer.buffer("hello"));

            assertThat(received1).hasSize(1);
            assertThat(received2).hasSize(1);
        }

        @Test
        void should_not_fail_when_no_listeners_registered() {
            cut = new BufferFlow(() -> false);
            cut.body(Buffer.buffer("hello"));
            // No exception expected
        }
    }
}
