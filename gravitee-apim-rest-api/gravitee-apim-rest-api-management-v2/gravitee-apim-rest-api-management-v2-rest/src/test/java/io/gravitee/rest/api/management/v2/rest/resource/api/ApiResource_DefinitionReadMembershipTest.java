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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static assertions.MAPIAssertions.assertThat;
import static io.gravitee.common.http.HttpStatusCode.FORBIDDEN_403;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static io.gravitee.rest.api.model.MembershipMemberType.USER;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import fixtures.core.model.EventFixtures;
import fixtures.definition.ApiDefinitionFixtures;
import inmemory.EventQueryServiceInMemory;
import inmemory.InMemoryAlternative;
import io.gravitee.apim.core.api.model.import_definition.ApiDescriptor;
import io.gravitee.apim.core.api.model.import_definition.GraviteeDefinition;
import io.gravitee.apim.core.api.use_case.ExportApiUseCase;
import io.gravitee.apim.core.api.use_case.GetApiDefinitionUseCase;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.v4.ApiAuthorizationService;
import jakarta.inject.Inject;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

public class ApiResource_DefinitionReadMembershipTest extends AbstractNonAdminApiResourceTest {

    private static final String API_GROUP = "api-group";
    private static final String READ_ONLY_ROLE_ID = "read-only-role-id";
    private static final String MANAGING_ROLE_ID = "managing-role-id";
    private static final String EVENT_ID = "event-id";

    @Autowired
    private ApiAuthorizationService apiAuthorizationService;

    @Autowired
    private GetApiDefinitionUseCase getApiDefinitionUseCase;

    @Inject
    private EventQueryServiceInMemory eventQueryService;

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis";
    }

    @BeforeEach
    void givenAnApiOwnedByAGroup() {
        when(apiSearchServiceV4.findGenericById(GraviteeContext.getExecutionContext(), API, false, false, false)).thenReturn(
            ApiEntity.builder().id(API).groups(Set.of(API_GROUP)).build()
        );
        when(getApiDefinitionUseCase.execute(any())).thenReturn(new GetApiDefinitionUseCase.Output(ApiDefinitionFixtures.anApiV4()));
        when(exportApiUseCase.execute(any())).thenReturn(new ExportApiUseCase.Output(aDefinition()));
        eventQueryService.initWith(
            List.of(EventFixtures.anApiEvent(API).toBuilder().id(EVENT_ID).environments(Set.of(ENVIRONMENT)).build())
        );
    }

    @AfterEach
    @Override
    public void tearDown() {
        super.tearDown();
        reset(membershipService, apiAuthorizationService, getApiDefinitionUseCase);
        Stream.of(eventQueryService).forEach(InMemoryAlternative::reset);
    }

    static Stream<Arguments> readOnlyMemberCases() {
        return endpoints().flatMap(endpoint ->
            Stream.of(
                Arguments.of(endpoint, "direct member", Set.of(apiMembership(READ_ONLY_ROLE_ID)), Set.of()),
                Arguments.of(endpoint, "member through the api group", Set.of(), Set.of(groupMembership(READ_ONLY_ROLE_ID)))
            )
        );
    }

    static Stream<Arguments> managingMemberCases() {
        return endpoints().flatMap(endpoint ->
            Stream.of(
                Arguments.of(endpoint, "direct member", Set.of(apiMembership(MANAGING_ROLE_ID)), Set.of()),
                Arguments.of(endpoint, "member through the api group", Set.of(), Set.of(groupMembership(MANAGING_ROLE_ID)))
            )
        );
    }

    private static Stream<String> endpoints() {
        return Stream.of("_export/definition", "deployments/current", "events", "events/" + EVENT_ID);
    }

    @ParameterizedTest(name = "{0} - {1}")
    @MethodSource("readOnlyMemberCases")
    void should_return_403_when_the_member_role_cannot_manage_the_api(
        String endpoint,
        String memberCase,
        Set<MembershipEntity> apiMemberships,
        Set<MembershipEntity> groupMemberships
    ) {
        givenUserMemberships(apiMemberships, groupMemberships);

        var response = rootTarget(API + "/" + endpoint).request().get();

        assertThat(response).hasStatus(FORBIDDEN_403).asError().hasHttpStatus(FORBIDDEN_403);
    }

    @ParameterizedTest(name = "{0} - {1}")
    @MethodSource("managingMemberCases")
    void should_return_200_when_the_member_role_can_manage_the_api(
        String endpoint,
        String memberCase,
        Set<MembershipEntity> apiMemberships,
        Set<MembershipEntity> groupMemberships
    ) {
        givenUserMemberships(apiMemberships, groupMemberships);

        var response = rootTarget(API + "/" + endpoint).request().get();

        assertThat(response).hasStatus(OK_200);
    }

    private void givenUserMemberships(Set<MembershipEntity> apiMemberships, Set<MembershipEntity> groupMemberships) {
        when(membershipService.getMembershipsByMemberAndReference(USER, USER_NAME, MembershipReferenceType.API)).thenReturn(apiMemberships);
        when(membershipService.getMembershipsByMemberAndReference(USER, USER_NAME, MembershipReferenceType.GROUP)).thenReturn(
            groupMemberships
        );
        Stream.concat(apiMemberships.stream(), groupMemberships.stream()).forEach(membership -> {
            var role = RoleEntity.builder().id(membership.getRoleId()).build();
            when(roleService.findById(membership.getRoleId())).thenReturn(role);
            when(apiAuthorizationService.canManageApi(role)).thenReturn(MANAGING_ROLE_ID.equals(membership.getRoleId()));
        });
    }

    private static GraviteeDefinition aDefinition() {
        return GraviteeDefinition.from(
            ApiDescriptor.ApiDescriptorV4.builder().id(API).name("my-api").apiVersion("1.0").type(ApiType.PROXY).build(),
            Set.of(),
            List.of(),
            List.of(),
            List.of(),
            List.of(),
            null,
            null
        );
    }

    private static MembershipEntity apiMembership(String roleId) {
        return membership(API, MembershipReferenceType.API, roleId);
    }

    private static MembershipEntity groupMembership(String roleId) {
        return membership(API_GROUP, MembershipReferenceType.GROUP, roleId);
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
}
