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

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventQuery;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ApiEventsResourceEncryptedPropertiesTest extends AbstractResourceTest {

    private static final String API = "my-api";
    private static final String EVENT_ID = "event-id";
    private static final String DEPLOYMENT_PAYLOAD = """
        {"id":"my-api","definition":"{\\"properties\\":[{\\"key\\":\\"secret\\",\\"value\\":\\"ciphertext\\",\\"encrypted\\":true}]}"}""";

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    void init() {
        var api = new ApiEntity();
        api.setId(API);
        api.setName(API);
        api.setVersion("1");
        when(apiSearchServiceV4.findGenericById(any(), eq(API), eq(false), eq(false), eq(false))).thenReturn(api);
    }

    @AfterEach
    void cleanUp() {
        reset(eventService, apiSearchServiceV4);
    }

    @Nested
    class ListEvents {

        @BeforeEach
        void stubEvents() {
            when(eventService.search(any(), any(EventQuery.class))).thenReturn(List.of(aDeploymentEvent()));
        }

        @Test
        void should_return_the_stored_value_to_a_caller_who_can_update_the_api() {
            assertThat(listEvents()).contains("ciphertext").doesNotContain(ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_return_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            assertThat(listEvents()).doesNotContain("ciphertext").contains(ENCRYPTED_VALUE_MASK);
        }

        private String listEvents() {
            Response response = envTarget(API).path("events").queryParam("type", "PUBLISH_API").request().get();
            assertThat(response.getStatus()).isEqualTo(OK_200);
            return response.readEntity(String.class);
        }
    }

    @Nested
    class SearchEvents {

        @BeforeEach
        void stubEvents() {
            when(eventService.search(any(), any(), any(), any(), any(), anyInt(), anyInt(), any())).thenReturn(
                new Page<>(List.of(aDeploymentEvent()), 1, 1, 1)
            );
        }

        @Test
        void should_return_the_stored_value_to_a_caller_who_can_update_the_api() {
            assertThat(searchEventsWithPayload()).contains("ciphertext").doesNotContain(ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_return_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            assertThat(searchEventsWithPayload()).doesNotContain("ciphertext").contains(ENCRYPTED_VALUE_MASK);
        }

        private String searchEventsWithPayload() {
            Response response = envTarget(API)
                .path("events")
                .path("search")
                .queryParam("type", "PUBLISH_API")
                .queryParam("withPayload", true)
                .request()
                .get();
            assertThat(response.getStatus()).isEqualTo(OK_200);
            return response.readEntity(String.class);
        }
    }

    @Nested
    class ReadEvent {

        @BeforeEach
        void stubEvent() {
            when(eventService.findById(GraviteeContext.getExecutionContext(), EVENT_ID)).thenReturn(aDeploymentEvent());
        }

        @Test
        void should_return_the_stored_value_to_a_caller_who_can_update_the_api() {
            assertThat(readEvent()).contains("ciphertext").doesNotContain(ENCRYPTED_VALUE_MASK);
        }

        @Test
        void should_return_the_mask_to_a_caller_who_can_only_read_the_api() {
            denyUpdate();

            assertThat(readEvent()).doesNotContain("ciphertext").contains(ENCRYPTED_VALUE_MASK);
        }

        private String readEvent() {
            Response response = envTarget(API).path("events").path(EVENT_ID).request().get();
            assertThat(response.getStatus()).isEqualTo(OK_200);
            return response.readEntity(String.class);
        }
    }

    private void denyUpdate() {
        when(
            permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_DEFINITION,
                API,
                RolePermissionAction.UPDATE
            )
        ).thenReturn(false);
    }

    private static EventEntity aDeploymentEvent() {
        var event = new EventEntity();
        event.setId(EVENT_ID);
        event.setType(EventType.PUBLISH_API);
        event.setPayload(DEPLOYMENT_PAYLOAD);
        event.setCreatedAt(new Date());
        event.setEnvironments(Set.of("DEFAULT"));
        Map<String, String> properties = new HashMap<>();
        properties.put("api_id", API);
        event.setProperties(properties);
        return event;
    }
}
