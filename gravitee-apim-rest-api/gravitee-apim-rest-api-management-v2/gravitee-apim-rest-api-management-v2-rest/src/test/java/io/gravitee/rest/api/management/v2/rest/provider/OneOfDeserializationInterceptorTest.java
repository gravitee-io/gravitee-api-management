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
package io.gravitee.rest.api.management.v2.rest.provider;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.databind.JsonMappingException;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageOpenApiConfiguration;
import jakarta.ws.rs.ext.ReaderInterceptorContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class OneOfDeserializationInterceptorTest {

    private final OneOfDeserializationInterceptor interceptor = new OneOfDeserializationInterceptor();

    @Test
    void should_still_get_a_plain_io_exception_from_a_generated_one_of_deserializer() {
        var objectMapper = new ObjectMapperResolver().getContext(PortalPageOpenApiConfiguration.class);
        // Jersey reads a stream: reading a String would wrap any IOException into a JsonMappingException
        var body = new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> objectMapper.readValue(body, PortalPageOpenApiConfiguration.class))
            .as(
                "openapi-generator now reports a oneOf mismatch as a JsonMappingException: delete OneOfDeserializationInterceptor, its registration and this test"
            )
            .isInstanceOf(IOException.class)
            .isNotInstanceOf(JsonMappingException.class)
            .hasMessageStartingWith("Failed deserialization for PortalPageOpenApiConfiguration");
    }

    @Test
    void should_turn_an_io_exception_raised_by_the_deserializer_into_a_json_mapping_exception() throws IOException {
        var mismatch = new IOException("Failed deserialization for PortalPageOpenApiConfiguration: 2 classes match result, expected 1");
        var context = contextReading(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)), InputStream::readAllBytes, mismatch);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context))
            .isInstanceOf(JsonMappingException.class)
            .hasMessageStartingWith(mismatch.getMessage())
            .hasCause(mismatch);
    }

    static Stream<Arguments> bodyReads() {
        return Stream.of(
            Arguments.of("read()", (BodyRead) InputStream::read),
            Arguments.of("read(byte[], int, int)", (BodyRead) body -> body.read(new byte[8], 0, 8)),
            Arguments.of("skip(long)", (BodyRead) body -> body.skip(1)),
            Arguments.of("available()", (BodyRead) InputStream::available)
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bodyReads")
    void should_rethrow_an_io_exception_raised_while_reading_the_body_unchanged(String method, BodyRead bodyRead) throws IOException {
        var readFailure = new IOException("Early EOF");
        var context = contextReading(failingBody(readFailure), bodyRead, null);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(readFailure);
    }

    @Test
    void should_rethrow_a_json_processing_exception_unchanged() throws IOException {
        var parseFailure = new JsonParseException(null, "Unexpected character");
        var context = contextReading(
            new ByteArrayInputStream("{".getBytes(StandardCharsets.UTF_8)),
            InputStream::readAllBytes,
            parseFailure
        );

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(parseFailure);
    }

    @FunctionalInterface
    interface BodyRead {
        void on(InputStream body) throws IOException;
    }

    private static InputStream failingBody(IOException failure) {
        return new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                throw failure;
            }

            @Override
            public long skip(long n) throws IOException {
                throw failure;
            }

            @Override
            public int available() throws IOException {
                throw failure;
            }
        };
    }

    /**
     * A context whose reader reads the body the interceptor hands over with {@code bodyRead}, then fails with
     * {@code readerFailure} if any.
     */
    private static ReaderInterceptorContext contextReading(InputStream body, BodyRead bodyRead, IOException readerFailure)
        throws IOException {
        var context = mock(ReaderInterceptorContext.class);
        var currentBody = new AtomicReference<>(body);
        when(context.getInputStream()).thenAnswer(invocation -> currentBody.get());
        doAnswer(invocation -> {
            currentBody.set(invocation.getArgument(0));
            return null;
        })
            .when(context)
            .setInputStream(any());
        when(context.proceed()).thenAnswer(invocation -> {
            bodyRead.on(currentBody.get());
            if (readerFailure != null) {
                throw readerFailure;
            }
            return null;
        });
        return context;
    }
}
