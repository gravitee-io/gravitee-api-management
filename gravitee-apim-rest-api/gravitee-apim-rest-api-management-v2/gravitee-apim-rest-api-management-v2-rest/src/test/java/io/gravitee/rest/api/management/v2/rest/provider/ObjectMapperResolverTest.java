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

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.glassfish.jersey.jackson.internal.jackson.jaxrs.json.JacksonJsonProvider;
import org.junit.jupiter.api.Test;

class ObjectMapperResolverTest {

    private static final Map<String, Object> ENTITY = Map.of("a", Map.of("b", 1));
    private static final String INDENTED_ENTITY = String.join(System.lineSeparator(), "{", "  \"a\" : {", "    \"b\" : 1", "  }", "}");

    // JacksonFeature registers a subclass of this provider that inherits its writeTo.
    private final JacksonJsonProvider provider = new JacksonJsonProvider(new ObjectMapperResolver().getContext(Object.class));

    @Test
    void should_keep_two_space_indentation() throws Exception {
        assertThat(write(ENTITY)).isEqualTo(INDENTED_ENTITY);
    }

    @Test
    void should_indent_a_response_the_same_while_another_response_is_being_written() throws Exception {
        PausedResponse paused = new PausedResponse();
        CompletableFuture<String> pausedWrite = CompletableFuture.supplyAsync(() -> {
            try {
                return write(paused);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        assertThat(paused.nested.await(10, TimeUnit.SECONDS)).isTrue();

        String writtenMeanwhile = write(ENTITY);

        paused.resume.countDown();
        pausedWrite.get(10, TimeUnit.SECONDS);
        assertThat(writtenMeanwhile).isEqualTo(INDENTED_ENTITY);
    }

    private String write(Object entity) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        provider.writeTo(
            entity,
            entity.getClass(),
            entity.getClass(),
            new Annotation[0],
            MediaType.APPLICATION_JSON_TYPE,
            new MultivaluedHashMap<>(),
            out
        );
        return out.toString();
    }

    /** Stops while two objects deep until {@code resume} is released. */
    @JsonSerialize(using = PausedResponse.Serializer.class)
    static class PausedResponse {

        final CountDownLatch nested = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);

        static class Serializer extends JsonSerializer<PausedResponse> {

            @Override
            public void serialize(PausedResponse value, JsonGenerator gen, SerializerProvider serializers) throws IOException {
                gen.writeStartObject();
                gen.writeObjectFieldStart("outer");
                value.nested.countDown();
                try {
                    if (!value.resume.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("Test never released the paused response");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
                gen.writeEndObject();
                gen.writeEndObject();
            }
        }
    }
}
