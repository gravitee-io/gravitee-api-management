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

import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.model.MembershipMemberType.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventQuery;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Response;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ApiDefinitionReadNotAdminTest extends AbstractResourceTest {

    private static final String API = "my-api";
    private static final String EVENT_ID = "event-id";
    private static final String API_GROUP = "api-group";
    private static final String READ_ONLY_ROLE_ID = "read-only-role-id";
    private static final String MANAGER_ROLE_ID = "manager-role-id";

    @Override
    protected String contextPath() {
        return "apis/" + API;
    }

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        resourceConfig.register(NotAdminAuthenticationFilter.class);
    }

    @BeforeEach
    void resetSharedMocks() {
        // The resource mocks are Spring singletons, shared with the test classes run before this one.
        resetMocks();
    }

    @AfterEach
    void cleanUp() {
        resetMocks();
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = { "export", "definition", "events", "events/search", "events/" + EVENT_ID })
    void should_refuse_a_direct_member_whose_role_only_reads_the_api(String path) {
        givenAnApiOwnedByAGroup();
        givenADirectMembership(READ_ONLY_ROLE_ID);

        Response response = get(path);

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        verifyNoInteractions(apiExportService, eventService);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = { "export", "definition", "events", "events/search", "events/" + EVENT_ID })
    void should_refuse_a_group_member_whose_role_only_reads_the_api(String path) {
        givenAnApiOwnedByAGroup();
        givenAGroupMembership(READ_ONLY_ROLE_ID);

        Response response = get(path);

        assertThat(response.getStatus()).isEqualTo(FORBIDDEN_403);
        verifyNoInteractions(apiExportService, eventService);
    }

    @ParameterizedTest(name = "GET {0}")
    @ValueSource(strings = { "export", "definition", "events", "events/search", "events/" + EVENT_ID })
    void should_return_the_definition_to_a_member_who_manages_the_api_through_its_group(String path) {
        givenAnApiOwnedByAGroup();
        givenAGroupMembership(MANAGER_ROLE_ID);
        givenADefinitionAndADeploymentEvent();

        Response response = get(path);

        assertThat(response.getStatus()).isEqualTo(OK_200);
    }

    private Response get(String path) {
        WebTarget target = envTarget().path(path);
        if (path.startsWith("events")) {
            target = target.queryParam("type", EventType.PUBLISH_API.name());
        }
        return target.request().get();
    }

    private void givenAnApiOwnedByAGroup() {
        var api = new ApiEntity();
        api.setId(API);
        api.setName(API);
        api.setVersion("1");
        api.setUpdatedAt(new Date());
        api.setGroups(Set.of(API_GROUP));
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(api);
        doReturn(api).when(apiService).findById(GraviteeContext.getExecutionContext(), API);
    }

    private void givenADefinitionAndADeploymentEvent() {
        when(apiExportService.exportAsJson(any(), eq(API), anyString(), any(String[].class))).thenReturn("{}");
        when(apiExportService.exportAsMaskedJson(any(), eq(API), anyString(), any(String[].class))).thenReturn("{}");
        when(eventService.search(any(), any(EventQuery.class))).thenAnswer(invocation -> List.of(aDeploymentEvent()));
        when(eventService.search(any(), any(), any(), any(), any(), anyInt(), anyInt(), any())).thenAnswer(invocation ->
            new Page<>(List.of(aDeploymentEvent()), 1, 1, 1)
        );
        when(eventService.findById(GraviteeContext.getExecutionContext(), EVENT_ID)).thenAnswer(invocation -> aDeploymentEvent());
    }

    private void givenADirectMembership(String roleId) {
        when(membershipService.getMembershipsByMemberAndReference(USER, USER_NAME, MembershipReferenceType.API)).thenReturn(
            Set.of(membership(API, MembershipReferenceType.API, roleId))
        );
        givenRole(roleId);
    }

    private void givenAGroupMembership(String roleId) {
        when(membershipService.getMembershipsByMemberAndReference(USER, USER_NAME, MembershipReferenceType.GROUP)).thenReturn(
            Set.of(membership(API_GROUP, MembershipReferenceType.GROUP, roleId))
        );
        givenRole(roleId);
    }

    private void givenRole(String roleId) {
        var role = RoleEntity.builder().id(roleId).build();
        when(roleService.findById(roleId)).thenReturn(role);
        when(apiAuthorizationServiceV4.canManageApi(role)).thenReturn(MANAGER_ROLE_ID.equals(roleId));
    }

    private void resetMocks() {
        reset(membershipService, roleService, apiAuthorizationServiceV4, apiSearchServiceV4, apiService, apiExportService, eventService);
    }

    private static MembershipEntity membership(String referenceId, MembershipReferenceType referenceType, String roleId) {
        return MembershipEntity.builder()
            .memberId(USER_NAME)
            .memberType(USER)
            .referenceId(referenceId)
            .referenceType(referenceType)
            .roleId(roleId)
            .build();
    }

    private static EventEntity aDeploymentEvent() {
        var event = new EventEntity();
        event.setId(EVENT_ID);
        event.setType(EventType.PUBLISH_API);
        event.setPayload("{}");
        event.setCreatedAt(new Date());
        event.setEnvironments(Set.of("DEFAULT"));
        Map<String, String> properties = new HashMap<>();
        properties.put("api_id", API);
        event.setProperties(properties);
        return event;
    }
}
