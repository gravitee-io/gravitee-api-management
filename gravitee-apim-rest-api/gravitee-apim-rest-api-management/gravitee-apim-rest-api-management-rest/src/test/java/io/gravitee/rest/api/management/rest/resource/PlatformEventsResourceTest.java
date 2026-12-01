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
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import io.gravitee.common.data.domain.Page;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.repository.management.model.Event;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.service.EventService;
import jakarta.ws.rs.core.Response;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PlatformEventsResourceTest extends AbstractResourceTest {

    @Autowired
    private EventService eventService;

    @Override
    protected String contextPath() {
        return "platform/events";
    }

    @BeforeEach
    void init() {
        reset(eventService, apiSearchServiceV4);
    }

    @Test
    void should_not_return_the_payload_of_any_event() {
        var apiEvent = event("api-event", EventType.PUBLISH_API, Event.EventProperties.API_ID.getValue(), "api-id");
        var dictionaryEvent = event(
            "dictionary-event",
            EventType.PUBLISH_DICTIONARY,
            Event.EventProperties.DICTIONARY_ID.getValue(),
            "dictionary-id"
        );
        when(eventService.search(any(), any(), anyMap(), anyLong(), anyLong(), anyInt(), anyInt(), any())).thenReturn(
            new Page<>(List.of(apiEvent, dictionaryEvent), 0, 2, 2)
        );
        var api = new ApiEntity();
        api.setName("api-name");
        api.setApiVersion("1.0");
        when(apiSearchServiceV4.findGenericById(any(), eq("api-id"), eq(false), eq(false), eq(false))).thenReturn(api);

        Response response = envTarget().queryParam("from", 1).queryParam("to", 2).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        List<Map<String, Object>> content = (List<Map<String, Object>>) response.readEntity(Map.class).get("content");
        assertThat(content)
            .hasSize(2)
            .allSatisfy(event -> assertThat(event.get("payload")).isNull());
        assertThat((Map<String, String>) content.get(0).get("properties")).containsEntry("api_name", "api-name");
    }

    private static EventEntity event(String id, EventType type, String property, String value) {
        var event = new EventEntity();
        event.setId(id);
        event.setType(type);
        event.setPayload("{\"secret\":\"value\"}");
        event.setProperties(new HashMap<>(Map.of(property, value)));
        return event;
    }
}
