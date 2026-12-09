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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonMappingException;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageOpenApiConfiguration;
import jakarta.ws.rs.ext.ReaderInterceptorContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class OneOfDeserializationInterceptorTest {

    private final OneOfDeserializationInterceptor interceptor = new OneOfDeserializationInterceptor();

    @Test
    void should_still_get_a_plain_io_exception_from_a_generated_one_of_deserializer() {
        var objectMapper = new ObjectMapperResolver().getContext(PortalPageOpenApiConfiguration.class);
        // Jersey reads a stream: reading a String would wrap any IOException into a JsonMappingException
        var body = new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));

        var thrown = catchThrowable(() -> objectMapper.readValue(body, PortalPageOpenApiConfiguration.class));

        assertThat(thrown).isInstanceOf(IOException.class);
        assertThat(thrown)
            .as(
                "openapi-generator now reports a oneOf mismatch as a JsonMappingException: delete OneOfDeserializationInterceptor, its registration and this test"
            )
            .isNotInstanceOf(JsonMappingException.class);
        assertThat(thrown)
            .as("openapi-generator changed its oneOf mismatch message: update OneOfDeserializationInterceptor.GENERATED_MISMATCH_PREFIX")
            .hasMessageStartingWith(OneOfDeserializationInterceptor.GENERATED_MISMATCH_PREFIX);
    }

    @Test
    void should_turn_a_generated_one_of_mismatch_into_a_json_mapping_exception() throws IOException {
        var mismatch = new IOException("Failed deserialization for PortalPageOpenApiConfiguration: 2 classes match result, expected 1");
        var context = contextFailingWith(mismatch);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context))
            .isInstanceOf(JsonMappingException.class)
            .hasMessageStartingWith(mismatch.getMessage())
            .hasCause(mismatch);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "Early EOF")
    void should_rethrow_any_other_io_exception_unchanged(String message) throws IOException {
        var readFailure = new IOException(message);
        var context = contextFailingWith(readFailure);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(readFailure);
    }

    @Test
    void should_rethrow_a_json_mapping_exception_carrying_the_generated_message_unchanged() throws IOException {
        // Jackson already wraps a oneOf mismatch inside an array with the field path, which the 400 reports as location
        var alreadyMapped = new JsonMappingException(
            null,
            OneOfDeserializationInterceptor.GENERATED_MISMATCH_PREFIX + "Listener: 0 classes match result, expected 1"
        );
        var context = contextFailingWith(alreadyMapped);

        assertThatThrownBy(() -> interceptor.aroundReadFrom(context)).isSameAs(alreadyMapped);
    }

    private static ReaderInterceptorContext contextFailingWith(IOException readerFailure) throws IOException {
        var context = mock(ReaderInterceptorContext.class);
        when(context.proceed()).thenThrow(readerFailure);
        return context;
    }
}
