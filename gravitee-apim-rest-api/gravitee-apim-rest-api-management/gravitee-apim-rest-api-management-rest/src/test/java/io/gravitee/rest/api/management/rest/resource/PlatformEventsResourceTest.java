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
package io.gravitee.rest.api.management.rest.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import jakarta.ws.rs.core.Response;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PlatformEventsResourceTest extends AbstractResourceTest {

    private static final String PAYLOAD = "{\"id\":\"my-id\"}";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    protected String contextPath() {
        return "platform/events";
    }

    @BeforeEach
    void init() {
        reset(eventService, apiSearchServiceV4);
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void should_not_return_payload_of_event_without_api(EventType type) throws Exception {
        givenEvent(event(type, new HashMap<>()));

        final JsonNode event = searchEvent();

        assertThat(event.get("type").asText()).isEqualTo(type.name());
        assertThat(event.get("payload")).isNull();
    }

    @Test
    void should_not_return_payload_of_event_without_properties() throws Exception {
        givenEvent(event(EventType.PUBLISH_DICTIONARY, null));

        final JsonNode event = searchEvent();

        assertThat(event.get("payload")).isNull();
    }

    @Test
    void should_not_return_payload_of_api_event_and_add_api_details() throws Exception {
        ApiEntity api = new ApiEntity();
        api.setId("api-id");
        api.setName("My API");
        api.setVersion("1.0");
        when(apiSearchServiceV4.findGenericById(any(ExecutionContext.class), eq("api-id"), eq(false), eq(false), eq(false))).thenReturn(
            api
        );
        Map<String, String> properties = new HashMap<>();
        properties.put("api_id", "api-id");
        givenEvent(event(EventType.PUBLISH_API, properties));

        final JsonNode event = searchEvent();

        assertThat(event.get("payload")).isNull();
        assertThat(event.get("properties").get("api_name").asText()).isEqualTo("My API");
        assertThat(event.get("properties").get("api_version").asText()).isEqualTo("1.0");
    }

    private void givenEvent(EventEntity event) {
        when(
            eventService.search(any(ExecutionContext.class), any(), anyMap(), anyLong(), anyLong(), anyInt(), anyInt(), anyList())
        ).thenReturn(new Page<>(List.of(event), 0, 1, 1));
    }

    private JsonNode searchEvent() throws Exception {
        final Response response = envTarget().queryParam("from", 1L).queryParam("to", 2L).request().get();
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        final JsonNode content = objectMapper.readTree(response.readEntity(String.class)).get("content");
        assertThat(content).hasSize(1);
        return content.get(0);
    }

    private static EventEntity event(EventType type, Map<String, String> properties) {
        EventEntity event = new EventEntity();
        event.setId("event-id");
        event.setType(type);
        event.setPayload(PAYLOAD);
        event.setProperties(properties);
        return event;
    }
}
