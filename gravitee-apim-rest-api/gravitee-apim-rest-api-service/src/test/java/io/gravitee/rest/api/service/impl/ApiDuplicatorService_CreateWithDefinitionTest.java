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
package io.gravitee.rest.api.service.impl;

import static fixtures.ImageFixtures.NOT_AN_IMAGE;
import static fixtures.ImageFixtures.SVG_IMAGE;
import static fixtures.ImageFixtures.withImages;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_API;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_GROUP;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Charsets;
import com.google.common.io.Resources;
import fixtures.ImageFixtures;
import io.gravitee.definition.model.DefinitionContext;
import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.AccessControlEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.NewGroupEntity;
import io.gravitee.rest.api.model.PageEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateApiMetadataEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.api.UpdateApiEntity;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.ApiIdsCalculatorService;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.ApiService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.HttpClientService;
import io.gravitee.rest.api.service.MediaService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.PlanService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.converter.PlanConverter;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.RoleNotFoundException;
import io.gravitee.rest.api.service.imports.ImportApiJsonNode;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.gravitee.rest.api.service.spring.ServiceConfiguration;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * @author Azize Elamrani (azize.elamrani at graviteesource.com)
 * @author Nicolas Geraud (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiDuplicatorService_CreateWithDefinitionTest {

    private static final String API_ID = "id-api";
    private static final String SOURCE = "source";
    private static final String PO_ROLE_ID = "API_PRIMARY_OWNER";
    private static final String OWNER_ROLE_ID = "API_OWNER";
    private static final String USER_ROLE_ID = "API_USER";

    @InjectMocks
    protected ApiDuplicatorServiceImpl apiDuplicatorService;

    @Spy
    private ObjectMapper objectMapper = (new ServiceConfiguration()).objectMapper();

    @Mock
    private ApiService apiService;

    @Mock
    private ApiConverter apiConverter;

    @Mock
    private PlanConverter planConverter;

    @Mock
    private MembershipService membershipService;

    @Mock
    private PageService pageService;

    @Mock
    private UserService userService;

    @Mock
    private PlanService planService;

    @Mock
    private GroupService groupService;

    @Mock
    private RoleService roleService;

    @Mock
    private ApiMetadataService apiMetadataService;

    @Mock
    private HttpClientService httpClientService;

    @Mock
    private PermissionService permissionService;

    @Mock
    private ImportConfiguration importConfiguration;

    @Mock
    private MediaService mediaService;

    @Mock
    private ApiIdsCalculatorService apiIdsCalculatorService;

    @Mock
    private CategoryMapper categoryMapper;

    @BeforeEach
    public void mockAuthenticatedUser() {
        final Authentication authentication = mock(Authentication.class);
        final UserDetails userDetails = new UserDetails("admin", "PASSWORD", Collections.emptyList());
        when(authentication.getPrincipal()).thenReturn(userDetails);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        GraviteeContext.cleanContext();
    }

    @AfterAll
    public static void cleanSecurityContextHolder() {
        // reset authentication to avoid side effect during test executions.
        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(Authentication authentication) {}
            }
        );
    }

    @Test
    public void shouldCreateImportApiWithMembersAndPages() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+members+pages.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);
        when(userService.findBySource(eq(GraviteeContext.getCurrentOrganization()), anyString(), anyString(), eq(false))).thenReturn(
            new UserEntity()
        );

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        RoleEntity ownerRoleEntity = new RoleEntity();
        ownerRoleEntity.setId(OWNER_ROLE_ID);
        ownerRoleEntity.setScope(RoleScope.API);

        when(roleService.findByIdAndOrganizationId(anyString(), eq(GraviteeContext.getExecutionContext().getOrganizationId()))).thenAnswer(
            invocationOnMock -> {
                if (PO_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(poRoleEntity);
                } else if (OWNER_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(ownerRoleEntity);
                }
                return Optional.empty();
            }
        );

        MemberEntity po = new MemberEntity();
        po.setId("admin");
        po.setReferenceId(API_ID);
        po.setReferenceType(MembershipReferenceType.API);
        po.setRoles(Arrays.asList(poRoleEntity));
        po.setType(MembershipMemberType.USER);
        MemberEntity owner = new MemberEntity();
        owner.setId("user");
        owner.setReferenceId(API_ID);
        owner.setReferenceType(MembershipReferenceType.API);
        owner.setRoles(Arrays.asList(ownerRoleEntity));
        owner.setType(MembershipMemberType.USER);
        when(membershipService.getMembersByReference(eq(GraviteeContext.getExecutionContext()), any(), any())).thenReturn(
            Collections.singleton(po)
        );

        UserEntity admin = new UserEntity();
        admin.setId(po.getId());
        admin.setSource(SOURCE);
        admin.setSourceId("ref-admin");
        UserEntity user = new UserEntity();
        user.setId(owner.getId());
        user.setSource(SOURCE);
        user.setSourceId("ref-user");
        when(userService.findBySource(GraviteeContext.getCurrentOrganization(), user.getSource(), user.getSourceId(), false)).thenReturn(
            user
        );
        MemberEntity memberEntity = new MemberEntity();
        memberEntity.setId(admin.getId());
        memberEntity.setRoles(Collections.singletonList(poRoleEntity));
        when(userService.findBySource(GraviteeContext.getCurrentOrganization(), user.getSource(), user.getSourceId(), false)).thenReturn(
            user
        );
        when(userService.findById(GraviteeContext.getExecutionContext(), memberEntity.getId())).thenReturn(admin);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createOrUpdatePages(
            eq(GraviteeContext.getExecutionContext()),
            argThat(pagesList -> pagesList.size() == 2),
            eq(API_ID)
        );
        verify(membershipService, times(1)).addRoleToMemberOnReference(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.API,
            API_ID,
            MembershipMemberType.USER,
            user.getId(),
            OWNER_ROLE_ID
        );
    }

    @Test
    public void shouldCreateImportApiWithMembers() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+members.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId("ref-admin");
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId("ref-user");
        when(userService.findBySource(GraviteeContext.getCurrentOrganization(), user.getSource(), user.getSourceId(), false)).thenReturn(
            user
        );
        when(userService.findById(GraviteeContext.getExecutionContext(), admin.getId())).thenReturn(admin);

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        RoleEntity ownerRoleEntity = new RoleEntity();
        ownerRoleEntity.setId(OWNER_ROLE_ID);
        ownerRoleEntity.setScope(RoleScope.API);

        when(roleService.findByIdAndOrganizationId(anyString(), eq(GraviteeContext.getExecutionContext().getOrganizationId()))).thenAnswer(
            invocationOnMock -> {
                if (PO_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(poRoleEntity);
                } else if (OWNER_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(ownerRoleEntity);
                }
                return Optional.empty();
            }
        );

        MemberEntity po = new MemberEntity();
        po.setId("admin");
        po.setReferenceId(API_ID);
        po.setReferenceType(MembershipReferenceType.API);
        po.setRoles(Arrays.asList(poRoleEntity));
        po.setType(MembershipMemberType.USER);
        MemberEntity owner = new MemberEntity();
        owner.setId("user");
        owner.setReferenceId(API_ID);
        owner.setReferenceType(MembershipReferenceType.API);
        owner.setType(MembershipMemberType.USER);
        owner.setRoles(Arrays.asList(ownerRoleEntity));
        when(membershipService.getMembersByReference(eq(GraviteeContext.getExecutionContext()), any(), any())).thenReturn(
            Collections.singleton(po)
        );

        MemberEntity memberEntity = new MemberEntity();
        memberEntity.setId(admin.getId());
        memberEntity.setRoles(Collections.singletonList(poRoleEntity));

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(membershipService, times(1)).addRoleToMemberOnReference(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.API,
            API_ID,
            MembershipMemberType.USER,
            user.getId(),
            OWNER_ROLE_ID
        );
        verify(membershipService, never()).transferApiOwnership(eq(GraviteeContext.getExecutionContext()), any(), any(), any());
    }

    @Test
    public void shouldCreateImportApiWithPages() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+pages.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId("ref-admin");
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId("ref-user");

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        GroupEntity knownGroup = new GroupEntity();
        knownGroup.setId("known_group_id");
        knownGroup.setName("known group name");
        when(groupService.findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "known group name")).thenReturn(
            List.of(knownGroup)
        );
        when(groupService.findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "group_id")).thenReturn(List.of());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(groupService, times(1)).findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "known group name");
        verify(groupService, times(1)).findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "group_id");
        verify(pageService, times(1)).createOrUpdatePages(
            eq(GraviteeContext.getExecutionContext()),
            argThat(pagesList -> {
                boolean pageSizeOk = pagesList.size() == 4;
                boolean accessControlOk = true;
                for (PageEntity pageEntity : pagesList) {
                    if (pageEntity.getOrder() == 3) {
                        accessControlOk =
                            accessControlOk && pageEntity.getAccessControls().contains(new AccessControlEntity("known_group_id", "GROUP"));
                    } else if (pageEntity.getOrder() == 4) {
                        // unknown group
                        accessControlOk =
                            accessControlOk && (pageEntity.getAccessControls() == null || pageEntity.getAccessControls().isEmpty());
                    }
                }

                return pageSizeOk && accessControlOk;
            }),
            eq(API_ID)
        );
    }

    @Test
    public void shouldCreateImportApiWithOnlyDefinition() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(API_ID);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCreateImportApiWithOnlyDefinitionWithPrimaryOwner() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+primaryOwner.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(API_ID);

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCreateImportApiWithOnlyDefinitionWithPrimaryOwnerGroup() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+primaryOwnerGroup.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(API_ID);

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        when(
            roleService.findByScopeAndName(eq(RoleScope.API), eq("USER"), eq(GraviteeContext.getExecutionContext().getOrganizationId()))
        ).thenReturn(Optional.of(poRoleEntity));

        when(userService.findBySource(any(), any(), any(), eq(false))).thenReturn(admin);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCreateImportApiWithOnlyNewDefinition() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-new-api.definition.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(API_ID);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCreateImportApiWithOnlyDefinitionEnumLowerCase() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition_enum_lowercase.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
    }

    @Test
    public void shouldCreateImportApiWithPlans() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+plans.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        apiEntity.setGroups(Set.of("my_group_id"));
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(API_ID);

        GroupEntity knownGroup = new GroupEntity();
        knownGroup.setId("my_group_id");
        knownGroup.setName("MY Group");
        when(groupService.findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "My Group")).thenReturn(List.of(knownGroup));

        String plan1newId = "14b9b538-1e83-334d-a96a-ec04a825928e";
        String plan2newId = "237961c1-3675-3168-832a-d67f7df97d99";

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).thenAnswer(invocationOnMock -> {
            // In this case, the ApiIdsCalculator service would have completed the api id
            final ImportApiJsonNode apiJsonNode = invocationOnMock.getArgument(1, ImportApiJsonNode.class);
            apiJsonNode
                .getPlans()
                .stream()
                .filter(plan -> plan.getId().equals("plan-id"))
                .forEach(plan -> plan.setId(plan1newId));
            apiJsonNode
                .getPlans()
                .stream()
                .filter(plan -> plan.getId().equals("plan-id2"))
                .forEach(plan -> plan.setId(plan2newId));
            return apiJsonNode;
        });
        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        // check createWithApiDefinition has been called with newly generated plans IDs in API's definition
        verify(apiService, times(1)).createWithApiDefinition(
            eq(GraviteeContext.getExecutionContext()),
            any(),
            eq("admin"),
            argThat(jsonNode -> {
                JsonNode plansDefinition = jsonNode.path("plans");
                return (
                    plansDefinition.get(0).get("id").asText().equals(plan1newId) &&
                    plansDefinition.get(1).get("id").asText().equals(plan2newId)
                );
            })
        );

        verify(groupService, times(2)).findByName(GraviteeContext.getExecutionContext().getEnvironmentId(), "My Group");

        // check find plans by API has been called once to remove potential pre-existing plans on target API
        verify(planService, times(2)).findByApi(eq(GraviteeContext.getExecutionContext()), any());
        // check planService has been called twice to create 2 plans, with same IDs as API definition
        verify(planService, times(1)).createOrUpdatePlan(
            eq(GraviteeContext.getExecutionContext()),
            argThat(plan -> plan.getId().equals(plan1newId))
        );
        verify(planService, times(1)).createOrUpdatePlan(
            eq(GraviteeContext.getExecutionContext()),
            argThat(plan -> plan.getId().equals(plan2newId) && plan.getExcludedGroups().contains(knownGroup.getId()))
        );
        // check that plan service verifies we are not updated a plan that does not belong to us
        verify(planService, times(1)).anyPlanMismatchWithApi(eq(List.of(plan1newId, plan2newId)), any(String.class));
        verifyNoMoreInteractions(planService);
    }

    @Test
    public void shouldCreateImportApiWithMetadata() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+metadata.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(API_ID);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());

        verify(apiMetadataService, times(2)).update(eq(GraviteeContext.getExecutionContext()), any(UpdateApiMetadataEntity.class));
    }

    @Test
    public void shouldCreateImportApiEvenIfMemberRoleIsInvalid() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+members.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId("ref-admin");
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId("ref-user");
        when(userService.findBySource(GraviteeContext.getCurrentOrganization(), user.getSource(), user.getSourceId(), false)).thenReturn(
            user
        );
        when(userService.findById(GraviteeContext.getExecutionContext(), admin.getId())).thenReturn(admin);

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        RoleEntity ownerRoleEntity = new RoleEntity();
        ownerRoleEntity.setId(OWNER_ROLE_ID);
        ownerRoleEntity.setScope(RoleScope.API);

        when(roleService.findByIdAndOrganizationId(anyString(), eq(GraviteeContext.getExecutionContext().getOrganizationId()))).thenAnswer(
            invocationOnMock -> {
                if (PO_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(poRoleEntity);
                } else if (OWNER_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(ownerRoleEntity);
                }
                return Optional.empty();
            }
        );

        MemberEntity po = new MemberEntity();
        po.setId("admin");
        po.setReferenceId(API_ID);
        po.setReferenceType(MembershipReferenceType.API);
        po.setRoles(Arrays.asList(poRoleEntity));
        po.setType(MembershipMemberType.USER);
        when(membershipService.getMembersByReference(eq(GraviteeContext.getExecutionContext()), any(), any())).thenReturn(
            Collections.singleton(po)
        );

        when(
            membershipService.addRoleToMemberOnReference(
                GraviteeContext.getExecutionContext(),
                MembershipReferenceType.API,
                API_ID,
                MembershipMemberType.USER,
                user.getId(),
                OWNER_ROLE_ID
            )
        ).thenThrow(new RoleNotFoundException("API_OWNER Not found"));

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(membershipService, times(1)).addRoleToMemberOnReference(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.API,
            API_ID,
            MembershipMemberType.USER,
            user.getId(),
            "API_OWNER"
        );
        verify(membershipService, never()).transferApiOwnership(eq(GraviteeContext.getExecutionContext()), any(), any(), any());
    }

    @Test
    public void shouldCreateImportApiWithKubernetesOrigin() throws IOException {
        // For api coming from kubernetes operator, ids are managed by the operator itself and must remain the same to keep consistency.
        String apiId = "a409499e-e447-38fd-a3f0-a7f17bd67226";
        String apiCrossId = "ffffffff-ffff-ffff-ffff-ffffffffffff";
        String planId1 = "3f78a156-952e-3d98-8b04-bb6ec0f5bc72";
        String planCrossId1 = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        String planId2 = "3fde2343-dbb5-385b-8ff7-9fe121b810b9";
        String planCrossId2 = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-new-kubernetes-api.definition.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(apiId);
        apiEntity.setId(apiId);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId(apiId);
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId(apiId);

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        when(categoryMapper.toCategoryId(anyString(), any())).thenReturn(Set.of("existing"));

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(
            eq(GraviteeContext.getExecutionContext()),
            argThat(argument -> {
                // Check ids and crossId has been preserved.
                assertEquals(apiCrossId, argument.getCrossId());

                List<PlanEntity> plans = new ArrayList<>(argument.getPlans());
                final PlanEntity plan1 = plans.get(0);
                assertEquals(planId1, plan1.getId());
                assertEquals(apiId, plan1.getApi());

                final PlanEntity plan2 = plans.get(1);
                assertEquals(planId2, plan2.getId());
                assertEquals(apiId, plan2.getApi());

                assertEquals(argument.getCategories(), Set.of("existing"));

                return true;
            }),
            eq("admin"),
            argThat(argument -> {
                assertEquals(Api.ORIGIN_KUBERNETES, argument.findPath("definition_context").findPath("origin").asText());
                assertEquals(Api.MODE_FULLY_MANAGED, argument.findPath("definition_context").findPath("mode").asText());

                // Check ids and crossId has been preserved.
                assertEquals(apiId, argument.get("id").asText());
                assertEquals(apiCrossId, argument.get("crossId").asText());

                final JsonNode plan1 = argument.findPath("plans").get(0);
                assertEquals(planId1, plan1.get("id").asText());
                assertEquals(planCrossId1, plan1.get("crossId").asText());
                assertEquals(apiId, plan1.get("api").asText());

                final JsonNode plan2 = argument.findPath("plans").get(1);
                assertEquals(planId2, plan2.get("id").asText());
                assertEquals(planCrossId2, plan2.get("crossId").asText());
                assertEquals(apiId, plan2.get("api").asText());

                return true;
            })
        );
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(apiId));
    }

    @Test
    public void shouldImportApiWithoutMembersWrongRoles() throws IOException {
        URL url = Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+members.json");
        String toBeImport = Resources.toString(url, Charsets.UTF_8);
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionContext(new DefinitionContext());
        Api api = new Api();
        api.setId(API_ID);
        apiEntity.setId(API_ID);
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);

        UserEntity admin = new UserEntity();
        admin.setId("admin");
        admin.setSource(SOURCE);
        admin.setSourceId("ref-admin");
        UserEntity user = new UserEntity();
        user.setId("user");
        user.setSource(SOURCE);
        user.setSourceId("ref-user");
        when(userService.findBySource(GraviteeContext.getCurrentOrganization(), user.getSource(), user.getSourceId(), false)).thenReturn(
            user
        );
        when(userService.findById(GraviteeContext.getExecutionContext(), admin.getId())).thenReturn(admin);

        RoleEntity poRoleEntity = new RoleEntity();
        poRoleEntity.setId(PO_ROLE_ID);
        poRoleEntity.setScope(RoleScope.API);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), eq(RoleScope.API))).thenReturn(poRoleEntity);

        RoleEntity ownerRoleEntity = new RoleEntity();
        ownerRoleEntity.setId(OWNER_ROLE_ID);
        ownerRoleEntity.setScope(RoleScope.ENVIRONMENT);

        when(roleService.findByIdAndOrganizationId(anyString(), eq(GraviteeContext.getExecutionContext().getOrganizationId()))).thenAnswer(
            invocationOnMock -> {
                if (PO_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(poRoleEntity);
                } else if (OWNER_ROLE_ID.equals(invocationOnMock.getArgument(0))) {
                    return Optional.of(ownerRoleEntity);
                }
                return Optional.empty();
            }
        );

        MemberEntity po = new MemberEntity();
        po.setId("admin");
        po.setReferenceId(API_ID);
        po.setReferenceType(MembershipReferenceType.API);
        po.setRoles(Arrays.asList(poRoleEntity));
        po.setType(MembershipMemberType.USER);
        MemberEntity owner = new MemberEntity();
        owner.setId("user");
        owner.setReferenceId(API_ID);
        owner.setReferenceType(MembershipReferenceType.API);
        owner.setType(MembershipMemberType.USER);
        owner.setRoles(Arrays.asList(ownerRoleEntity));
        when(membershipService.getMembersByReference(eq(GraviteeContext.getExecutionContext()), any(), any())).thenReturn(
            Collections.singleton(po)
        );

        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());

        RoleEntity apiUserRoleEntity = new RoleEntity();
        apiUserRoleEntity.setId(USER_ROLE_ID);
        apiUserRoleEntity.setScope(RoleScope.API);
        when(
            roleService.findByScopeAndName(eq(RoleScope.API), eq("USER"), eq(GraviteeContext.getExecutionContext().getOrganizationId()))
        ).thenReturn(Optional.of(apiUserRoleEntity));

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), toBeImport);

        verify(apiService, times(1)).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), eq("admin"), any());
        verify(pageService, times(1)).createAsideFolder(eq(GraviteeContext.getExecutionContext()), eq(API_ID));
        verify(membershipService, never()).transferApiOwnership(eq(GraviteeContext.getExecutionContext()), any(), any(), any());
        verify(roleService).findByScopeAndName(
            eq(RoleScope.API),
            eq("USER"),
            eq(GraviteeContext.getExecutionContext().getOrganizationId())
        );
        verify(membershipService, times(2)).addRoleToMemberOnReference(
            eq(GraviteeContext.getExecutionContext()),
            eq(MembershipReferenceType.API),
            eq(API_ID),
            eq(MembershipMemberType.USER),
            eq("user"),
            eq(USER_ROLE_ID)
        );
    }

    @Test
    public void shouldNotFetchUrlWhenEnvironmentCreateDenied() {
        when(permissionService.hasPermission(any(), eq(ENVIRONMENT_API), any(), eq(CREATE))).thenReturn(false);

        assertThrows(ForbiddenAccessException.class, () ->
            apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), "https://example.com/api.json")
        );

        verifyNoInteractions(httpClientService);
    }

    @Test
    public void shouldCreateMissingGroups_whenUserCanCreateGroups() throws IOException {
        mockGroupsAndApiCreation();

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), readGroupsDefinition());

        verify(groupService, times(1)).create(
            eq(GraviteeContext.getExecutionContext()),
            argThat(group -> "unknown group".equals(group.getName()))
        );
        assertThat(capturedCreatedApi().getGroups()).containsExactlyInAnyOrder("known_group_id", "created_group_id");
    }

    @Test
    public void shouldSkipUnknownGroups_whenUserCannotCreateGroups() throws IOException {
        mockGroupsAndApiCreation();
        when(permissionService.hasPermission(any(), eq(ENVIRONMENT_GROUP), any(), eq(CREATE))).thenReturn(false);

        apiDuplicatorService.createWithImportedDefinition(GraviteeContext.getExecutionContext(), readGroupsDefinition());

        verify(groupService, never()).create(any(), any());
        assertThat(capturedCreatedApi().getGroups()).containsExactly("known_group_id");
    }

    private String readGroupsDefinition() throws IOException {
        return Resources.toString(
            Resources.getResource("io/gravitee/rest/api/management/service/import-api.definition+groups.json"),
            Charsets.UTF_8
        );
    }

    private void mockGroupsAndApiCreation() {
        String environmentId = GraviteeContext.getExecutionContext().getEnvironmentId();
        when(groupService.findByName(environmentId, "known group")).thenReturn(List.of(group("known_group_id", "known group")));
        when(groupService.findByName(environmentId, "unknown group")).thenReturn(List.of());
        when(groupService.create(any(), any())).thenAnswer(invocation ->
            group("created_group_id", invocation.getArgument(1, NewGroupEntity.class).getName())
        );

        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setId(API_ID);
        apiEntity.setDefinitionContext(new DefinitionContext());
        when(apiService.createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), any(), any(), any())).thenReturn(apiEntity);
        when(apiIdsCalculatorService.recalculateApiDefinitionIds(any(), any())).then(AdditionalAnswers.returnsSecondArg());
    }

    private static GroupEntity group(String id, String name) {
        GroupEntity group = new GroupEntity();
        group.setId(id);
        group.setName(name);
        return group;
    }

    private UpdateApiEntity capturedCreatedApi() {
        ArgumentCaptor<UpdateApiEntity> captor = ArgumentCaptor.forClass(UpdateApiEntity.class);
        verify(apiService).createWithApiDefinition(eq(GraviteeContext.getExecutionContext()), captor.capture(), any(), any());
        return captor.getValue();
    }

    @Test
    public void should_drop_imported_picture_and_background_that_are_not_raster_images() throws IOException {
        mockGroupsAndApiCreation();

        apiDuplicatorService.createWithImportedDefinition(
            GraviteeContext.getExecutionContext(),
            withImages(readGroupsDefinition(), SVG_IMAGE, NOT_AN_IMAGE)
        );

        assertThat(capturedCreatedApi().getPicture()).isNull();
        assertThat(capturedCreatedApi().getBackground()).isNull();
    }

    @Test
    public void should_drop_an_imported_picture_that_cannot_be_rescaled_and_import_the_rest() throws IOException {
        mockGroupsAndApiCreation();

        apiDuplicatorService.createWithImportedDefinition(
            GraviteeContext.getExecutionContext(),
            withImages(readGroupsDefinition(), ImageFixtures.pngDeclaring(50_000, 50_000), ImageFixtures.greyAndAlphaPng())
        );

        assertThat(capturedCreatedApi().getPicture()).isNull();
        assertThat(capturedCreatedApi().getBackground()).isEqualTo(ImageFixtures.greyAndAlphaPng());
    }

    @Test
    public void should_keep_imported_picture_and_background_that_are_raster_images() throws IOException {
        mockGroupsAndApiCreation();

        apiDuplicatorService.createWithImportedDefinition(
            GraviteeContext.getExecutionContext(),
            withImages(readGroupsDefinition(), ImageFixtures.validPng(), ImageFixtures.validPng())
        );

        assertThat(capturedCreatedApi().getPicture()).isEqualTo(ImageFixtures.validPng());
        assertThat(capturedCreatedApi().getBackground()).isEqualTo(ImageFixtures.validPng());
    }
}
