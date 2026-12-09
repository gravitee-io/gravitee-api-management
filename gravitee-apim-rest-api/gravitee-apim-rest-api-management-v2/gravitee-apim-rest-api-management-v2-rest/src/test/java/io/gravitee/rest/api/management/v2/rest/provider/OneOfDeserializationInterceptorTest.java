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
import org.junit.jupiter.api.Test;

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
        var context = contextReading(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)), mismatch);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context))
            .isInstanceOf(JsonMappingException.class)
            .hasMessageStartingWith(mismatch.getMessage())
            .hasCause(mismatch);
    }

    @Test
    void should_rethrow_an_io_exception_raised_while_reading_the_body_unchanged() throws IOException {
        var readFailure = new IOException("Early EOF");
        var failingBody = new InputStream() {
            @Override
            public int read() throws IOException {
                throw readFailure;
            }
        };
        var context = contextReading(failingBody, null);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(readFailure);
    }

    @Test
    void should_rethrow_a_json_processing_exception_unchanged() throws IOException {
        var parseFailure = new JsonParseException(null, "Unexpected character");
        var context = contextReading(new ByteArrayInputStream("{".getBytes(StandardCharsets.UTF_8)), parseFailure);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(parseFailure);
    }

    /**
     * A context whose reader consumes the body the interceptor hands over, then fails with {@code readerFailure} if any.
     */
    private static ReaderInterceptorContext contextReading(InputStream body, IOException readerFailure) throws IOException {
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
            currentBody.get().readAllBytes();
            if (readerFailure != null) {
                throw readerFailure;
            }
            return null;
        });
        return context;
    }
}
