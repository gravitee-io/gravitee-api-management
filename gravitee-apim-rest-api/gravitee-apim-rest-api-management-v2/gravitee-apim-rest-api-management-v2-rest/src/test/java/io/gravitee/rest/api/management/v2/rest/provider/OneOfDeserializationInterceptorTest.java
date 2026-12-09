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

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.rest.api.management.v2.rest.model.PortalPageOpenApiConfiguration;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class OneOfDeserializationInterceptorTest {

    @Test
    void should_still_get_a_plain_io_exception_from_a_generated_one_of_deserializer() {
        var objectMapper = new ObjectMapper();
        // Jersey reads a stream: reading a String would wrap any IOException into a JsonMappingException
        var body = new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> objectMapper.readValue(body, PortalPageOpenApiConfiguration.class))
            .as(
                "openapi-generator now reports a oneOf mismatch as a JsonMappingException: delete OneOfDeserializationInterceptor, its registration and this test"
            )
            .isInstanceOf(IOException.class)
            .isNotInstanceOf(JsonMappingException.class);
    }
}
