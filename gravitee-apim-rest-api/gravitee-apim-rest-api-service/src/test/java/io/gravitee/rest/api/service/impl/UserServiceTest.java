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

import static io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService.DEFAULT_PORTAL_URL;
import static io.gravitee.repository.management.model.User.AuditEvent.PASSWORD_CHANGED;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.RESET_PASSWORD;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.USER_REGISTRATION;
import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER;
import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER;
import static java.util.Optional.empty;
import static java.util.Optional.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.invokeMethod;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.invitation.exception.InvitationCanceledException;
import io.gravitee.apim.core.user.domain_service.AssignUserDefaultRolesDomainService;
import io.gravitee.apim.core.user.domain_service.UserLimitDomainService;
import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.common.data.domain.MetadataPage;
import io.gravitee.common.util.Maps;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.ClusterRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.*;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.InvitationReferenceType;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.audit.AuditEntity;
import io.gravitee.rest.api.model.configuration.identity.GroupMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.RoleMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.SocialIdentityProviderEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.cockpit.command.handler.TargetTokenCommandHandler;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.converter.UserConverter;
import io.gravitee.rest.api.service.exceptions.*;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.notification.PortalHook;
import io.gravitee.rest.api.service.search.SearchEngineService;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.Base64;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * @author Azize Elamrani (azize dot elamrani at gmail dot com)
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class UserServiceTest {

    private static final String USER_SOURCE = "usersource";
    private static final String USER_NAME = "tuser";
    private static final String EMAIL = "user@gravitee.io";
    private static final String FIRST_NAME = "The";
    private static final String LAST_NAME = "User";
    private static final String PASSWORD = "gh2gyf8!zjfnz";
    private static final String JWT_SECRET = "VERYSECURE";

    private static final String ORGANIZATION = "organization#Id";
    private static final String ENVIRONMENT = "environment#Id";
    private static final Set<UserRoleEntity> ROLES = Collections.singleton(new UserRoleEntity());

    private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext(ORGANIZATION, ENVIRONMENT);
    private static final ExecutionContext ORGANIZATION_CONTEXT = new ExecutionContext(ORGANIZATION);

    static {
        UserRoleEntity r = ROLES.iterator().next();
        r.setScope(RoleScope.ENVIRONMENT);
        r.setName("USER");
    }

    @InjectMocks
    private UserServiceImpl userService = new UserServiceImpl();

    @Mock
    private UserLimitDomainService userLimitDomainService;

    @Mock
    private UserAccessGuard userAccessGuard;

    @Mock
    private PasswordValidator passwordValidator;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ApplicationService applicationService;

    @Mock
    private RoleService roleService;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private IntegrationRepository integrationRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private AssignUserDefaultRolesDomainService assignUserDefaultRolesDomainService;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private ConfigurableEnvironment environment;

    @Mock
    private NewExternalUserEntity newUser;

    @Mock
    private UpdateUserEntity updateUser;

    @Mock
    private User user;

    @Mock
    private Date date;

    @Mock
    private AuditService auditService;

    @Mock
    private NotifierService notifierService;

    @Mock
    private EmailService emailService;

    @Mock
    private ParameterService mockParameterService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private InvitationService invitationService;

    @Mock
    private PortalNotificationService portalNotificationService;

    @Mock
    private PortalNotificationConfigService portalNotificationConfigService;

    @Mock
    private GenericNotificationConfigService genericNotificationConfigService;

    @Mock
    private GroupService groupService;

    @Mock
    private SocialIdentityProviderEntity identityProvider;

    @Mock
    private OrganizationService organizationService;

    @Mock
    private TokenService tokenService;

    @Mock
    private UserMetadataService userMetadataService;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private UserConverter userConverter;

    @Mock
    private InstallationAccessQueryService installationAccessQueryService;

    @BeforeEach
    public void setup() {
        when(userConverter.toUser(any(NewExternalUserEntity.class))).thenCallRealMethod();
        when(userConverter.toUserEntity(any(User.class), any())).thenCallRealMethod();
    }

    @Test
    public void shouldFindByUsername() throws TechnicalException {
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(userRepository.findBySource(USER_SOURCE, USER_NAME, ORGANIZATION)).thenReturn(of(user));

        final UserEntity userEntity = userService.findBySource(ORGANIZATION, USER_SOURCE, USER_NAME, false);

        assertEquals(USER_NAME, userEntity.getId());
        assertEquals(FIRST_NAME, userEntity.getFirstname());
        assertEquals(LAST_NAME, userEntity.getLastname());
        assertEquals(EMAIL, userEntity.getEmail());
        assertEquals(PASSWORD, userEntity.getPassword());
        assertNull(userEntity.getRoles());
    }

    @Test
    public void shouldFindByUsernameThrowsError() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(userRepository.findBySource(USER_SOURCE, USER_NAME, ORGANIZATION)).thenThrow(new TechnicalException("user not found"));

            final UserEntity userEntity = userService.findBySource(ORGANIZATION, USER_SOURCE, USER_NAME, false);
        });
    }

    @Test
    public void shouldFindByEmail() throws TechnicalException {
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(userRepository.findByEmail(EMAIL, ORGANIZATION)).thenReturn(List.of(user));

        final List<UserEntity> optUserEntity = userService.findByEmail(EXECUTION_CONTEXT, EMAIL);

        UserEntity userEntity = optUserEntity.getFirst();
        assertNotNull(userEntity);

        assertEquals(USER_NAME, userEntity.getId());
        assertEquals(FIRST_NAME, userEntity.getFirstname());
        assertEquals(LAST_NAME, userEntity.getLastname());
        assertEquals(EMAIL, userEntity.getEmail());
        assertNull(userEntity.getPassword());
        assertNull(userEntity.getRoles());
    }

    @Test
    public void shouldFindByIdWithRoles() throws TechnicalException {
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));
        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);

        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);

        final UserEntity userEntity = userService.findByIdWithRoles(EXECUTION_CONTEXT, USER_NAME);

        assertEquals(USER_NAME, userEntity.getId());
        assertEquals(FIRST_NAME, userEntity.getFirstname());
        assertEquals(LAST_NAME, userEntity.getLastname());
        assertEquals(EMAIL, userEntity.getEmail());
        assertNull(userEntity.getPassword());
    }

    @Test
    public void shouldFindById() throws TechnicalException {
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        final UserEntity userEntity = userService.findById(EXECUTION_CONTEXT, USER_NAME);

        assertEquals(USER_NAME, userEntity.getId());
        assertEquals(FIRST_NAME, userEntity.getFirstname());
        assertEquals(LAST_NAME, userEntity.getLastname());
        assertEquals(EMAIL, userEntity.getEmail());
        assertNull(userEntity.getPassword());
        assertNull(userEntity.getRoles());
    }

    @Test
    public void shouldNotFindByIdBecauseNotInCurrentOrganization() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(user.getOrganizationId()).thenReturn("ANOTHER_ORGANIZATION");
            when(userRepository.findById(USER_NAME)).thenReturn(of(user));

            userService.findById(EXECUTION_CONTEXT, USER_NAME);
        });
    }

    @Test
    public void shouldNotFindByUsernameBecauseNotExists() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(userRepository.findBySource(USER_SOURCE, USER_NAME, ORGANIZATION)).thenReturn(Optional.empty());

            userService.findBySource(ORGANIZATION, USER_SOURCE, USER_NAME, false);
        });
    }

    @Test
    public void shouldNotFindByUsernameBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(userRepository.findBySource(USER_SOURCE, USER_NAME, ORGANIZATION)).thenThrow(TechnicalException.class);

            userService.findBySource(ORGANIZATION, USER_SOURCE, USER_NAME, false);
        });
    }

    @Test
    public void shouldComputeRolesToAddToUserFromRoleMapping() throws IOException {
        List<RoleMappingEntity> roleMappingEntities = getRoleMappingEntities();
        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token_body.json"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token_body.json"), Charset.defaultCharset());

        RoleEntity orgAdminRole = mockRoleEntity(RoleScope.ORGANIZATION, "ADMIN");
        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "ADMIN", ORGANIZATION)).thenReturn(Optional.of(orgAdminRole));

        RoleEntity orgUserRole = mockRoleEntity(RoleScope.ORGANIZATION, "USER");
        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "USER", ORGANIZATION)).thenReturn(Optional.of(orgUserRole));

        RoleEntity envUserRole = mockRoleEntity(RoleScope.ENVIRONMENT, "USER");
        when(roleService.findByScopeAndName(RoleScope.ENVIRONMENT, "USER", ORGANIZATION)).thenReturn(Optional.of(envUserRole));

        Set<RoleEntity> roleEntitiesForOrganization = userService.computeOrganizationRoles(
            EXECUTION_CONTEXT,
            roleMappingEntities,
            USER_NAME,
            userInfo,
            accessToken,
            idToken
        );

        Map<String, Set<RoleEntity>> roleEntitiesForEnvironments = userService.computeEnvironmentRoles(
            EXECUTION_CONTEXT,
            roleMappingEntities,
            USER_NAME,
            userInfo,
            accessToken,
            idToken
        );

        assertEquals(2, roleEntitiesForOrganization.size());
        assertTrue(roleEntitiesForOrganization.contains(orgAdminRole));
        assertTrue(roleEntitiesForOrganization.contains(orgUserRole));

        assertEquals(1, roleEntitiesForEnvironments.size());
        assertEquals(1, roleEntitiesForEnvironments.get(ENVIRONMENT).size());
        assertTrue(roleEntitiesForEnvironments.get(ENVIRONMENT).contains(envUserRole));
    }

    @Test
    public void setDefaultRolesIfRoleMappingIsNotMatching() throws IOException {
        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token_body.json"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token_body.json"), Charset.defaultCharset());

        RoleMappingEntity role1 = new RoleMappingEntity();
        role1.setCondition("{#jsonPath(#profile, '$.identity_provider_id') == 'idp_4'}");
        role1.setOrganizations(Collections.singletonList("ADMIN"));

        RoleMappingEntity role2 = new RoleMappingEntity();
        role2.setCondition("{#jsonPath(#profile, '$.identity_provider_id') == 'idp_6'}");
        role2.setEnvironments(Collections.singletonMap(ENVIRONMENT, Collections.singletonList("USER")));

        RoleMappingEntity role3 = new RoleMappingEntity();
        role3.setCondition("{#jsonPath(#profile, '$.job_id') == 'API_BREAKER'}");
        role3.setOrganizations(Collections.singletonList("USER"));
        role3.setEnvironments(Collections.singletonMap(ENVIRONMENT, Collections.singletonList("USER")));
        final List<RoleMappingEntity> rolesMapping = Arrays.asList(role1, role2, role3);

        RoleEntity orgAdminRole = mockRoleEntity(RoleScope.ORGANIZATION, "ADMIN");
        when(roleService.findDefaultRoleByScopes(EXECUTION_CONTEXT.getOrganizationId(), RoleScope.ORGANIZATION)).thenReturn(
            List.of(orgAdminRole)
        );

        RoleEntity envUserRole = mockRoleEntity(RoleScope.ENVIRONMENT, "USER");
        when(roleService.findDefaultRoleByScopes(EXECUTION_CONTEXT.getOrganizationId(), RoleScope.ENVIRONMENT)).thenReturn(
            List.of(envUserRole)
        );

        Set<RoleEntity> roleEntitiesForOrganization = userService.computeOrganizationRoles(
            EXECUTION_CONTEXT,
            rolesMapping,
            USER_NAME,
            userInfo,
            accessToken,
            idToken
        );

        Map<String, Set<RoleEntity>> roleEntitiesForEnvironments = userService.computeEnvironmentRoles(
            EXECUTION_CONTEXT,
            rolesMapping,
            USER_NAME,
            userInfo,
            accessToken,
            idToken
        );

        assertEquals(1, roleEntitiesForOrganization.size());
        assertTrue(roleEntitiesForOrganization.contains(orgAdminRole));

        assertEquals(1, roleEntitiesForEnvironments.size());
        assertEquals(1, roleEntitiesForEnvironments.get(ENVIRONMENT).size());
        assertTrue(roleEntitiesForEnvironments.get(ENVIRONMENT).contains(envUserRole));
    }

    @Test
    public void shouldCreate() throws TechnicalException {
        innerShouldCreate(null);
    }

    @Test
    public void shouldCreateWithCustomFields() throws TechnicalException {
        Map<String, Object> customFields = Maps.<String, Object>builder().put("md1", "value1").put("md2", "value2").build();
        innerShouldCreate(customFields);
    }

    @Test
    public void shouldNotCreateNormalUserBadEmail() throws TechnicalException {
        assertThrows(EmailFormatInvalidException.class, () -> {
            final NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
            newPreRegisterUserEntity.setService(false);
            newPreRegisterUserEntity.setEmail("bad./.email");

            userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);
        });
    }

    @Test
    public void shouldNotCreateNormalUserBecauseAlreadyExists() throws TechnicalException {
        assertThrows(InvalidUserException.class, () -> {
            final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
            when(newPreRegisterUserEntity.isService()).thenReturn(false);
            when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
            when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
            doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
            when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

            when(userRepository.findBySource("gravitee", EMAIL, ORGANIZATION)).thenReturn(Optional.of(new User()));

            userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

            verify(newPreRegisterUserEntity, times(1)).setSourceId(EMAIL);
        });
    }

    @Test
    public void shouldCreateNormalUser() throws TechnicalException {
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(false);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(
            environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
        ).thenReturn(1000);
        when(userRepository.findBySource("gravitee", EMAIL, ORGANIZATION)).thenReturn(empty());

        // Mock create(NewExternalUserEntity newExternalUserEntity, boolean addDefaultRole, boolean autoRegistrationEnabled)
        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        // Come back to our method

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(newPreRegisterUserEntity, times(1)).setSourceId(EMAIL);
        verify(emailService, times(1)).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
        verify(notifierService, times(1)).trigger(eq(EXECUTION_CONTEXT), eq(PortalHook.USER_CREATED), any());
        verify(assignUserDefaultRolesDomainService, times(1)).assignDefaultRoles(eq(EXECUTION_CONTEXT), eq(USER_NAME));
    }

    @Test
    public void shouldNotCreateServiceUserBadEmail() throws TechnicalException {
        assertThrows(EmailFormatInvalidException.class, () -> {
            final NewPreRegisterUserEntity newPreRegisterUserEntity = new NewPreRegisterUserEntity();
            newPreRegisterUserEntity.setService(true);
            newPreRegisterUserEntity.setEmail("bad./.email");

            userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);
        });
    }

    @Test
    public void shouldCreateServiceUserWithEmail() throws TechnicalException {
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(LAST_NAME);
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        // Mock create(NewExternalUserEntity newExternalUserEntity, boolean addDefaultRole, boolean autoRegistrationEnabled)
        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        // Come back to our method

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(newPreRegisterUserEntity, times(1)).setSourceId(LAST_NAME);
        verify(emailService, never()).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
        verify(notifierService, never()).trigger(eq(EXECUTION_CONTEXT), any(), any());
    }

    @Test
    public void shouldCreateServiceUserWithoutEmail() throws TechnicalException {
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(LAST_NAME);
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        // Mock create(NewExternalUserEntity newExternalUserEntity, boolean addDefaultRole, boolean autoRegistrationEnabled)
        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(null);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        // Come back to our method

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(newPreRegisterUserEntity, times(1)).setSourceId(LAST_NAME);
        verify(emailService, never()).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
        verify(notifierService, never()).trigger(eq(EXECUTION_CONTEXT), any(), any());
    }

    @Test
    public void should_refuse_a_user_beyond_the_license_user_limit() throws TechnicalException {
        givenUserToCreate(USER_SOURCE);
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(ORGANIZATION);

        assertThrows(UserLimitReachedException.class, () -> userService.create(EXECUTION_CONTEXT, newUser, false));
        verify(userRepository, never()).create(any(User.class));
    }

    @Test
    public void should_not_hold_a_cloud_token_user_to_the_license_user_limit() throws TechnicalException {
        givenUserToCreate(TargetTokenCommandHandler.CLOUD_TOKEN_SOURCE);
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(any());

        userService.create(EXECUTION_CONTEXT, newUser, false);

        verify(userRepository).create(any(User.class));
        verify(userLimitDomainService, never()).ensureCanCreate(any());
    }

    @Test
    public void should_not_hold_a_gravitee_service_account_to_the_license_user_limit() throws TechnicalException {
        givenUserToCreate("gravitee");
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(any());
        final NewPreRegisterUserEntity serviceAccount = new NewPreRegisterUserEntity();
        serviceAccount.setService(true);
        serviceAccount.setLastname(LAST_NAME);
        serviceAccount.setSource("gravitee");
        serviceAccount.setSourceId(USER_NAME);

        userService.create(EXECUTION_CONTEXT, serviceAccount, false);

        verify(userRepository).create(any(User.class));
        verify(userLimitDomainService, never()).ensureCanCreate(any());
    }

    @Test
    public void should_hold_a_service_account_of_an_identity_provider_to_the_license_user_limit() throws TechnicalException {
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(ORGANIZATION);
        final NewPreRegisterUserEntity serviceAccount = new NewPreRegisterUserEntity();
        serviceAccount.setService(true);
        serviceAccount.setLastname(LAST_NAME);
        serviceAccount.setSource(USER_SOURCE);
        serviceAccount.setSourceId(USER_NAME);

        assertThrows(UserLimitReachedException.class, () -> userService.create(EXECUTION_CONTEXT, serviceAccount, false));
        verify(userRepository, never()).create(any(User.class));
    }

    @Test
    public void should_refuse_turning_a_service_account_into_a_person_beyond_the_license_user_limit() throws TechnicalException {
        var serviceAccount = User.builder()
            .id(USER_NAME)
            .organizationId(ORGANIZATION)
            .source("gravitee")
            .status(UserStatus.ACTIVE)
            .isServiceAccount(true)
            .build();
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(serviceAccount));
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(ORGANIZATION);

        assertThrows(UserLimitReachedException.class, () -> userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, false));
        verify(userRepository, never()).update(any(User.class));
    }

    @Test
    public void should_not_hold_an_archived_service_account_to_the_license_user_limit() throws TechnicalException {
        var archived = User.builder()
            .id(USER_NAME)
            .organizationId(ORGANIZATION)
            .source("gravitee")
            .status(UserStatus.ARCHIVED)
            .isServiceAccount(true)
            .build();
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(archived));

        userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, false);

        verify(userLimitDomainService, never()).ensureCanCreate(any());
        verify(userRepository).update(any(User.class));
    }

    @Test
    public void should_turn_a_person_into_a_service_account_at_the_license_user_limit() throws TechnicalException {
        var person = User.builder().id(USER_NAME).organizationId(ORGANIZATION).source(USER_SOURCE).status(UserStatus.ACTIVE).build();
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(person));
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(any());

        userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, true);

        verify(userRepository).update(argThat(user -> Boolean.TRUE.equals(user.getIsServiceAccount())));
    }

    private void givenUserToCreate(String source) throws TechnicalException {
        when(newUser.getSource()).thenReturn(source);
        when(newUser.getSourceId()).thenReturn(USER_NAME);
        when(newUser.getLastname()).thenReturn(LAST_NAME);
        when(userRepository.findBySource(any(), any(), any())).thenReturn(Optional.empty());
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(userRepository.create(any(User.class))).thenReturn(user);
        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();
    }

    protected void innerShouldCreate(Map<String, Object> customFields) throws TechnicalException {
        if (customFields != null) {
            when(newUser.getCustomFields()).thenReturn(customFields);
        }

        when(newUser.getEmail()).thenReturn(EMAIL);
        when(newUser.getFirstname()).thenReturn(FIRST_NAME);
        when(newUser.getLastname()).thenReturn(LAST_NAME);
        when(newUser.getSource()).thenReturn(USER_SOURCE);
        when(newUser.getSourceId()).thenReturn(USER_NAME);

        when(userRepository.findBySource(USER_SOURCE, USER_NAME, ORGANIZATION)).thenReturn(Optional.empty());

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(Arrays.asList(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(Arrays.asList(roleOrg)));

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        if (customFields != null) {
            when(userMetadataService.create(eq(EXECUTION_CONTEXT), any())).thenAnswer(x -> convertNewUserMetadataEntity(x.getArgument(1)));
        }

        final UserEntity createdUserEntity = userService.create(EXECUTION_CONTEXT, newUser, false);

        verify(userRepository).create(
            argThat(
                userToCreate ->
                    USER_NAME.equals(userToCreate.getSourceId()) &&
                    USER_SOURCE.equals(userToCreate.getSource()) &&
                    EMAIL.equals(userToCreate.getEmail()) &&
                    FIRST_NAME.equals(userToCreate.getFirstname()) &&
                    LAST_NAME.equals(userToCreate.getLastname()) &&
                    userToCreate.getCreatedAt() != null &&
                    userToCreate.getUpdatedAt() != null &&
                    userToCreate.getCreatedAt().equals(userToCreate.getUpdatedAt())
            )
        );

        assertEquals(USER_NAME, createdUserEntity.getId());
        assertEquals(FIRST_NAME, createdUserEntity.getFirstname());
        assertEquals(LAST_NAME, createdUserEntity.getLastname());
        assertEquals(EMAIL, createdUserEntity.getEmail());
        assertNull(createdUserEntity.getPassword());
        assertEquals(ROLES, createdUserEntity.getRoles());
        assertEquals(date, createdUserEntity.getCreatedAt());
        assertEquals(date, createdUserEntity.getUpdatedAt());

        if (customFields != null) {
            verify(userMetadataService, times(2)).create(eq(EXECUTION_CONTEXT), any());
            assertFalse(createdUserEntity.getCustomFields().isEmpty());

            assertEquals(customFields.size(), createdUserEntity.getCustomFields().size());
            assertTrue(createdUserEntity.getCustomFields().keySet().containsAll(customFields.keySet()));
            assertTrue(createdUserEntity.getCustomFields().values().containsAll(customFields.values()));
        } else {
            assertTrue(createdUserEntity.getCustomFields() == null || createdUserEntity.getCustomFields().isEmpty());
        }
    }

    private UserMetadataEntity convertNewUserMetadataEntity(NewUserMetadataEntity entity) {
        UserMetadataEntity metadata = new UserMetadataEntity();
        metadata.setFormat(entity.getFormat());
        metadata.setKey(entity.getName());
        metadata.setName(entity.getName());
        metadata.setValue(entity.getValue());
        metadata.setUserId(entity.getUserId());
        return metadata;
    }

    @Test
    public void shouldUpdateUser() throws TechnicalException {
        final String USER_ID = "myuserid";
        final String USER_EMAIL = "my.user@acme.fr";
        final String GIO_SOURCE = "gravitee";

        User user = new User();
        user.setId(USER_ID);
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setSource(GIO_SOURCE);
        user.setSourceId(USER_EMAIL);
        user.setOrganizationId(ORGANIZATION);

        when(userRepository.update(any(User.class))).thenAnswer(
            new Answer<User>() {
                @Override
                public User answer(InvocationOnMock invocation) throws Throwable {
                    Object[] args = invocation.getArguments();
                    return (User) args[0];
                }
            }
        );

        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.findBySource(GIO_SOURCE, USER_EMAIL, ORGANIZATION)).thenReturn(Optional.empty());

        when(updateUser.getEmail()).thenReturn(USER_EMAIL);
        String UPDATED_LAST_NAME = LAST_NAME + "updated";
        String UPDATED_FIRST_NAME = FIRST_NAME + "updated";
        when(updateUser.getFirstname()).thenReturn(UPDATED_FIRST_NAME);
        when(updateUser.getLastname()).thenReturn(UPDATED_LAST_NAME);
        userService.update(EXECUTION_CONTEXT, user.getId(), updateUser);

        verify(userRepository).update(
            argThat(
                userToUpdate ->
                    USER_ID.equals(userToUpdate.getId()) &&
                    GIO_SOURCE.equals(userToUpdate.getSource()) &&
                    USER_EMAIL.equals(userToUpdate.getEmail()) &&
                    USER_EMAIL.equals(userToUpdate.getSourceId()) && // update of sourceId authorized for gravitee source
                    UPDATED_FIRST_NAME.equals(userToUpdate.getFirstname()) &&
                    UPDATED_LAST_NAME.equals(userToUpdate.getLastname())
            )
        );
    }

    @Test
    public void shouldUpdateUser_butNotEmail() throws TechnicalException {
        final String USER_ID = "myuserid";
        final String USER_EMAIL = "my.user@acme.fr";
        final String SOURCE = "gravitee-no-email-update";

        User user = new User();
        user.setId(USER_ID);
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setSource(SOURCE);
        user.setSourceId(USER_ID);
        user.setOrganizationId(ORGANIZATION);

        when(userRepository.update(any(User.class))).thenAnswer(
            new Answer<User>() {
                @Override
                public User answer(InvocationOnMock invocation) throws Throwable {
                    Object[] args = invocation.getArguments();
                    return (User) args[0];
                }
            }
        );

        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        when(updateUser.getEmail()).thenReturn(USER_EMAIL);
        String UPDATED_LAST_NAME = LAST_NAME + "updated";
        String UPDATED_FIRST_NAME = FIRST_NAME + "updated";
        when(updateUser.getFirstname()).thenReturn(UPDATED_FIRST_NAME);
        when(updateUser.getLastname()).thenReturn(UPDATED_LAST_NAME);
        userService.update(EXECUTION_CONTEXT, user.getId(), updateUser);

        verify(userRepository).update(
            argThat(
                userToUpdate ->
                    USER_ID.equals(userToUpdate.getId()) &&
                    SOURCE.equals(userToUpdate.getSource()) &&
                    USER_EMAIL.equals(userToUpdate.getEmail()) &&
                    USER_ID.equals(userToUpdate.getSourceId()) && //sourceId shouldn't be updated in this case
                    UPDATED_FIRST_NAME.equals(userToUpdate.getFirstname()) &&
                    UPDATED_LAST_NAME.equals(userToUpdate.getLastname())
            )
        );
    }

    @Test
    public void shouldRemovePictureWhenEmptyPictureProvided() throws TechnicalException {
        final String USER_ID = "myuserid";

        User user = new User();
        user.setId(USER_ID);
        user.setSource("gravitee");
        user.setSourceId("my.user@acme.fr");
        user.setOrganizationId(ORGANIZATION);
        user.setPicture("data:image/png;base64,EXISTING");

        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(updateUser.getPicture()).thenReturn("");

        userService.update(EXECUTION_CONTEXT, USER_ID, updateUser);

        // An empty picture is an explicit "Use default" request: the stored picture must be cleared.
        verify(userRepository).update(argThat(userToUpdate -> userToUpdate.getPicture() == null));
    }

    @Test
    public void shouldKeepExistingPictureWhenNoPictureProvided() throws TechnicalException {
        final String USER_ID = "myuserid";

        User user = new User();
        user.setId(USER_ID);
        user.setSource("gravitee");
        user.setSourceId("my.user@acme.fr");
        user.setOrganizationId(ORGANIZATION);
        user.setPicture("data:image/png;base64,EXISTING");

        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(updateUser.getPicture()).thenReturn(null);

        userService.update(EXECUTION_CONTEXT, USER_ID, updateUser);

        // A null picture means "leave unchanged": the existing picture must be preserved.
        verify(userRepository).update(argThat(userToUpdate -> "data:image/png;base64,EXISTING".equals(userToUpdate.getPicture())));
    }

    @Test
    public void shouldUpdatePictureWhenNonEmptyPictureProvided() throws TechnicalException {
        final String USER_ID = "myuserid";

        User user = new User();
        user.setId(USER_ID);
        user.setSource("gravitee");
        user.setSourceId("my.user@acme.fr");
        user.setOrganizationId(ORGANIZATION);
        user.setPicture("data:image/png;base64,OLD");

        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(updateUser.getPicture()).thenReturn("data:image/png;base64,NEW");

        userService.update(EXECUTION_CONTEXT, USER_ID, updateUser);

        verify(userRepository).update(argThat(userToUpdate -> "data:image/png;base64,NEW".equals(userToUpdate.getPicture())));
    }

    @Test
    public void shouldNotUpdateUser_EmailAlreadyInUse() throws TechnicalException {
        assertThrows(InvalidUserException.class, () -> {
            final String USER_ID = "myuserid";
            final String USER_EMAIL = "my.user@acme.fr";
            final String GIO_SOURCE = "gravitee";

            User user = new User();
            user.setId(USER_ID);
            user.setEmail(EMAIL);
            user.setFirstname(FIRST_NAME);
            user.setLastname(LAST_NAME);
            user.setSource(GIO_SOURCE);
            user.setSourceId(USER_EMAIL);
            user.setOrganizationId(ORGANIZATION);

            when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
            when(userRepository.findBySource(GIO_SOURCE, USER_EMAIL, ORGANIZATION)).thenReturn(Optional.of(new User()));

            when(updateUser.getEmail()).thenReturn(USER_EMAIL);
            String UPDATED_LAST_NAME = LAST_NAME + "updated";
            String UPDATED_FIRST_NAME = FIRST_NAME + "updated";
            when(updateUser.getFirstname()).thenReturn(UPDATED_FIRST_NAME);
            when(updateUser.getLastname()).thenReturn(UPDATED_LAST_NAME);
            userService.update(EXECUTION_CONTEXT, user.getId(), updateUser);

            verify(userRepository, never()).update(any());
        });
    }

    @Test
    public void shouldNotCreateBecauseOrganizationDoesNotExist() throws TechnicalException {
        assertThrows(OrganizationNotFoundException.class, () -> {
            when(organizationService.findById(ORGANIZATION)).thenThrow(OrganizationNotFoundException.class);

            userService.create(EXECUTION_CONTEXT, newUser, false);

            verify(userRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateBecauseExists() throws TechnicalException {
        assertThrows(InvalidUserException.class, () -> {
            when(userRepository.findBySource(nullable(String.class), nullable(String.class), nullable(String.class))).thenReturn(
                of(new User())
            );

            userService.create(EXECUTION_CONTEXT, newUser, false);

            verify(userRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotCreateBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(userRepository.create(any(User.class))).thenThrow(TechnicalException.class);

            userService.create(EXECUTION_CONTEXT, newUser, false);

            verify(userRepository, never()).create(any());
        });
    }

    @Test
    public void shouldNotConnectBecauseNotExists() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(userRepository.findById(USER_NAME)).thenReturn(Optional.empty());

            userService.connect(EXECUTION_CONTEXT, USER_NAME);

            verify(userRepository, never()).create(any());
        });
    }

    @Test
    void should_refuse_to_connect_a_user_who_may_not_act() throws TechnicalException {
        doThrow(new UserNotActiveException(USER_NAME)).when(userAccessGuard).assertCanAct(USER_NAME);

        assertThrows(UserNotActiveException.class, () -> userService.connect(EXECUTION_CONTEXT, USER_NAME));
        verify(userRepository, never()).update(any());
    }

    @Test
    void should_refuse_to_connect_a_user_suspended_since_its_access_was_checked() throws TechnicalException {
        when(user.getStatus()).thenReturn(UserStatus.SUSPENDED);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        assertThrows(UserNotActiveException.class, () -> userService.connect(EXECUTION_CONTEXT, USER_NAME));
        verify(userRepository, never()).update(any());
        verify(applicationService, never()).create(any(), any(), any());
    }

    @Test
    void should_create_default_application_in_every_environment_on_first_login() throws TechnicalException {
        setField(userService, "defaultApplicationCreationPolicy", new DefaultApplicationCreationPolicy(true, mockParameterService));
        givenFirstLoginInEnvironments("envId1", "envId2", "envId3");

        userService.connect(EXECUTION_CONTEXT, USER_NAME);

        ArgumentCaptor<ExecutionContext> contexts = ArgumentCaptor.forClass(ExecutionContext.class);
        verify(applicationService, times(3)).create(contexts.capture(), any(), eq(USER_NAME));
        assertThat(contexts.getAllValues()).extracting(ExecutionContext::getEnvironmentId).containsExactly("envId1", "envId2", "envId3");
    }

    @Test
    void should_create_no_default_application_and_look_up_no_environment_when_the_installation_disables_it() throws TechnicalException {
        setField(userService, "defaultApplicationCreationPolicy", new DefaultApplicationCreationPolicy(false, mockParameterService));
        when(user.getLastConnectionAt()).thenReturn(null);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        userService.connect(EXECUTION_CONTEXT, USER_NAME);

        verify(environmentService, never()).findByUser(any(), any());
        verify(applicationService, never()).create(any(), any(), any());
    }

    @Test
    void should_create_default_application_only_in_environments_whose_setting_is_on() throws TechnicalException {
        setField(userService, "defaultApplicationCreationPolicy", new DefaultApplicationCreationPolicy(true, mockParameterService));
        givenFirstLoginInEnvironments("envId1", "envId2");
        when(
            mockParameterService.findAll(
                any(ExecutionContext.class),
                eq(Key.APPLICATION_DEFAULT_APPLICATION_ENABLED),
                any(Function.class),
                eq("envId1"),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(List.of(false));

        userService.connect(EXECUTION_CONTEXT, USER_NAME);

        ArgumentCaptor<ExecutionContext> contexts = ArgumentCaptor.forClass(ExecutionContext.class);
        verify(applicationService).create(contexts.capture(), any(), eq(USER_NAME));
        assertThat(contexts.getValue().getEnvironmentId()).isEqualTo("envId2");
    }

    @Test
    void should_leave_applications_untouched_for_a_returning_user() throws TechnicalException {
        setField(userService, "defaultApplicationCreationPolicy", new DefaultApplicationCreationPolicy(true, mockParameterService));
        when(user.getLastConnectionAt()).thenReturn(new Date());
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        userService.connect(EXECUTION_CONTEXT, USER_NAME);

        verifyNoInteractions(applicationService);
    }

    private void givenFirstLoginInEnvironments(String... environmentIds) throws TechnicalException {
        when(user.getLastConnectionAt()).thenReturn(null);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));
        List<EnvironmentEntity> environments = Arrays.stream(environmentIds)
            .map(environmentId -> {
                EnvironmentEntity environmentEntity = new EnvironmentEntity();
                environmentEntity.setId(environmentId);
                return environmentEntity;
            })
            .toList();
        when(environmentService.findByUser(eq(ORGANIZATION), any())).thenReturn(environments);
        givenNoEnvironmentSavedTheDefaultApplicationSetting();
    }

    private void givenNoEnvironmentSavedTheDefaultApplicationSetting() {
        when(
            mockParameterService.findAll(
                any(ExecutionContext.class),
                eq(Key.APPLICATION_DEFAULT_APPLICATION_ENABLED),
                any(Function.class),
                anyString(),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(List.of(Boolean.valueOf(Key.APPLICATION_DEFAULT_APPLICATION_ENABLED.defaultValue())));
    }

    @Test
    public void shouldNotCreateUserIfRegistrationIsDisabled() {
        assertThrows(UserRegistrationUnavailableException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);

            RegisterUserEntity userEntity = new RegisterUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100));

            userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void createNewRegistrationUserThatIsNotCreatedYet() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(
                mockParameterService.findAsBoolean(
                    EXECUTION_CONTEXT,
                    Key.PORTAL_USERCREATION_ENABLED,
                    ENVIRONMENT,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
            when(passwordValidator.validate(anyString())).thenReturn(true);

            RegisterUserEntity userEntity = new RegisterUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100));
            userEntity.setPassword(PASSWORD);

            userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void createNewRegistrationUserWithResetPasswordAction() throws TechnicalException {
        assertThrows(UserStateConflictException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);

            RegisterUserEntity userEntity = new RegisterUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100, RESET_PASSWORD.name()));
            userEntity.setPassword(PASSWORD);

            userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);
        });
    }

    @ParameterizedTest
    @EnumSource(
        value = JWTHelper.ACTION.class,
        names = { "USER_REGISTRATION", "GROUP_INVITATION", "APPLICATION_INVITATION", "USER_CREATION" }
    )
    public void should_finalize_registration_for_each_registration_action(JWTHelper.ACTION action) throws TechnicalException {
        when(
            mockParameterService.findAsBoolean(
                EXECUTION_CONTEXT,
                Key.PORTAL_USERCREATION_ENABLED,
                ENVIRONMENT,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(passwordValidator.validate(anyString())).thenReturn(true);
        InvitationEntity invitation = new InvitationEntity();
        invitation.setEmail(EMAIL);
        invitation.setReferenceType(InvitationReferenceType.GROUP);
        invitation.setReferenceId("group-id");
        when(invitationService.findAll()).thenReturn(List.of(invitation));

        User user = new User();
        user.setId("CUSTOM_LONG_ID");
        user.setEmail(EMAIL);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenReturn(user);

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100, action.name()));
        userEntity.setPassword(PASSWORD);

        userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);

        verify(userRepository).update(argThat(updated -> "CUSTOM_LONG_ID".equals(updated.getId())));
    }

    @Test
    public void should_refuse_to_finalize_the_registration_of_a_suspended_user() throws TechnicalException {
        when(
            mockParameterService.findAsBoolean(
                EXECUTION_CONTEXT,
                Key.PORTAL_USERCREATION_ENABLED,
                ENVIRONMENT,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(passwordValidator.validate(anyString())).thenReturn(true);
        User user = new User();
        user.setId(USER_NAME);
        user.setEmail(EMAIL);
        user.setOrganizationId(ORGANIZATION);
        user.setStatus(UserStatus.SUSPENDED);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100, USER_REGISTRATION.name()));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserStateConflictException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "UNKNOWN_ACTION", "RESET_PASSWORD" })
    public void should_refuse_to_finalize_registration_without_a_registration_action(String action) throws TechnicalException {
        stubJwtSettings();

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createUserActionJWT(action));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserStateConflictException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).create(any());
        verify(userRepository, never()).update(any());
    }

    @Test
    public void should_refuse_to_finalize_registration_with_a_session_token() throws TechnicalException {
        stubJwtSettings();

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createSessionJWT());
        userEntity.setPassword(PASSWORD);

        assertThrows(TechnicalManagementException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).create(any());
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "USER_REGISTRATION", "USER_CREATION" })
    public void should_refuse_to_finalize_a_registration_token_without_subject(String action) throws TechnicalException {
        stubJwtSettings();
        when(
            mockParameterService.findAsBoolean(
                EXECUTION_CONTEXT,
                Key.PORTAL_USERCREATION_ENABLED,
                ENVIRONMENT,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);
        when(passwordValidator.validate(anyString())).thenReturn(true);

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createUserActionJWTWithoutSubject(action, EMAIL));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserStateConflictException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).create(any());
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "GROUP_INVITATION", "APPLICATION_INVITATION" })
    public void should_refuse_to_finalize_an_invitation_token_without_subject_nor_email(String action) throws TechnicalException {
        stubJwtSettings();
        when(passwordValidator.validate(anyString())).thenReturn(true);

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createUserActionJWTWithoutSubject(action, null));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserStateConflictException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).create(any());
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "GROUP_INVITATION", "APPLICATION_INVITATION" })
    public void should_refuse_to_finalize_an_invitation_without_pending_invitation(String action) throws TechnicalException {
        stubJwtSettings();
        when(passwordValidator.validate(anyString())).thenReturn(true);
        when(invitationService.findAll()).thenReturn(List.of());

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createUserActionJWTWithoutSubject(action, EMAIL));
        userEntity.setPassword(PASSWORD);

        assertThrows(InvitationCanceledException.class, () -> userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).create(any());
        verify(userRepository, never()).update(any());
    }

    @Test
    public void should_create_the_user_of_a_group_invitation_and_add_the_group_membership() throws TechnicalException {
        InvitationEntity invitation = pendingInvitation("group-invitation", InvitationReferenceType.GROUP, "group-id");
        invitation.setApiRole("API_ROLE");
        invitation.setApplicationRole("APP_ROLE");

        var created = finalizeInvitationWithoutSubject("GROUP_INVITATION", invitation);

        verify(invitationService).addMember(ORGANIZATION_CONTEXT, "GROUP", "group-id", created.getId(), "API_ROLE", "APP_ROLE");
        verify(invitationService).delete("group-invitation", "group-id");
    }

    @Test
    public void should_create_the_user_of_an_application_invitation_in_the_environment_of_the_application() throws TechnicalException {
        InvitationEntity invitation = pendingInvitation("application-invitation", InvitationReferenceType.APPLICATION, "application-id");
        invitation.setApplicationRole("APP_ROLE");
        stubApplicationInEnvironment("application-id", "application-environment");
        stubApplicationRole("APP_ROLE");

        var created = finalizeInvitationWithoutSubject("APPLICATION_INVITATION", invitation);

        verifyApplicationMembership(created, "application-id", "application-environment", "APP_ROLE");
        verify(invitationService, never()).addMember(any(), any(), any(), any(), any(), any());
        verify(invitationService).delete("application-invitation", "application-id");
    }

    @Test
    public void should_accept_both_the_group_and_the_application_invitations_of_the_user() throws TechnicalException {
        InvitationEntity groupInvitation = pendingInvitation("group-invitation", InvitationReferenceType.GROUP, "group-id");
        InvitationEntity applicationInvitation = pendingInvitation(
            "application-invitation",
            InvitationReferenceType.APPLICATION,
            "application-id"
        );
        applicationInvitation.setApplicationRole("APP_ROLE");
        stubApplicationInEnvironment("application-id", "application-environment");
        stubApplicationRole("APP_ROLE");

        var created = finalizeInvitationWithoutSubject("GROUP_INVITATION", groupInvitation, applicationInvitation);

        verify(invitationService).addMember(ORGANIZATION_CONTEXT, "GROUP", "group-id", created.getId(), null, null);
        verifyApplicationMembership(created, "application-id", "application-environment", "APP_ROLE");
        verify(invitationService).delete("group-invitation", "group-id");
        verify(invitationService).delete("application-invitation", "application-id");
    }

    @Test
    public void should_not_create_the_user_when_the_invited_application_does_not_exist() throws TechnicalException {
        InvitationEntity invitation = pendingInvitation("application-invitation", InvitationReferenceType.APPLICATION, "application-id");
        invitation.setApplicationRole("APP_ROLE");
        when(applicationRepository.findById("application-id")).thenReturn(empty());

        assertThrows(ApplicationNotFoundException.class, () -> finalizeInvitationWithoutSubject("APPLICATION_INVITATION", invitation));
        verify(userRepository, never()).create(any());
        verify(invitationService, never()).delete(any(), any());
    }

    @Test
    public void should_not_create_the_user_when_the_invited_application_role_does_not_exist() throws TechnicalException {
        InvitationEntity invitation = pendingInvitation("application-invitation", InvitationReferenceType.APPLICATION, "application-id");
        invitation.setApplicationRole("UNKNOWN_ROLE");
        stubApplicationInEnvironment("application-id", "application-environment");
        when(roleService.findByScopeAndName(RoleScope.APPLICATION, "UNKNOWN_ROLE", ORGANIZATION)).thenReturn(empty());

        assertThrows(RoleNotFoundException.class, () -> finalizeInvitationWithoutSubject("APPLICATION_INVITATION", invitation));
        verify(userRepository, never()).create(any());
        verify(invitationService, never()).delete(any(), any());
    }

    private InvitationEntity pendingInvitation(String id, InvitationReferenceType referenceType, String referenceId) {
        InvitationEntity invitation = new InvitationEntity();
        invitation.setId(id);
        invitation.setEmail(EMAIL);
        invitation.setReferenceType(referenceType);
        invitation.setReferenceId(referenceId);
        return invitation;
    }

    private void stubApplicationInEnvironment(String applicationId, String environmentId) throws TechnicalException {
        var application = new io.gravitee.repository.management.model.Application();
        application.setId(applicationId);
        application.setEnvironmentId(environmentId);
        when(applicationRepository.findById(applicationId)).thenReturn(Optional.of(application));
    }

    private void stubApplicationRole(String roleName) {
        when(roleService.findByScopeAndName(RoleScope.APPLICATION, roleName, ORGANIZATION)).thenReturn(Optional.of(new RoleEntity()));
    }

    private void verifyApplicationMembership(User user, String applicationId, String environmentId, String roleName) {
        verify(membershipService).addRoleToMemberOnReference(
            argThat(context -> ORGANIZATION.equals(context.getOrganizationId()) && environmentId.equals(context.getEnvironmentId())),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.APPLICATION, applicationId)),
            eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
            eq(new MembershipService.MembershipRole(RoleScope.APPLICATION, roleName))
        );
    }

    /** Finalizes with an organization-only context, as the Management endpoint does. */
    private User finalizeInvitationWithoutSubject(String action, InvitationEntity... invitations) throws TechnicalException {
        stubJwtSettings();
        when(passwordValidator.validate(anyString())).thenReturn(true);
        when(invitationService.findAll()).thenReturn(List.of(invitations));
        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        when(userRepository.findBySource("gravitee", EMAIL, ORGANIZATION)).thenReturn(empty());
        when(userRepository.create(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(userConverter.toUser(any(UserEntity.class))).thenCallRealMethod();
        when(userRepository.update(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createUserActionJWTWithoutSubject(action, EMAIL));
        userEntity.setPassword(PASSWORD);
        userEntity.setFirstname(FIRST_NAME);
        userEntity.setLastname(LAST_NAME);

        userService.finalizeRegistration(ORGANIZATION_CONTEXT, userEntity);

        ArgumentCaptor<User> created = ArgumentCaptor.forClass(User.class);
        verify(userRepository).create(created.capture());
        assertThat(created.getValue().getEmail()).isEqualTo(EMAIL);
        verify(userRepository).update(argThat(updated -> created.getValue().getId().equals(updated.getId())));
        return created.getValue();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "USER_REGISTRATION", "GROUP_INVITATION", "APPLICATION_INVITATION", "USER_CREATION", "UNKNOWN_ACTION" })
    public void should_refuse_to_reset_password_without_the_reset_password_action(String action) throws TechnicalException {
        stubJwtSettings();

        ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
        userEntity.setToken(createUserActionJWT(action));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserStateConflictException.class, () -> userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = { "ARCHIVED", "PENDING", "REJECTED", "SUSPENDED" })
    public void should_refuse_to_finalize_the_password_reset_of_a_user_who_is_not_active(UserStatus status) throws TechnicalException {
        stubJwtSettings();
        User notActiveUser = new User();
        notActiveUser.setId(USER_NAME);
        notActiveUser.setOrganizationId(ORGANIZATION);
        notActiveUser.setSource("gravitee");
        notActiveUser.setStatus(status);
        when(userRepository.findById(USER_NAME)).thenReturn(of(notActiveUser));

        ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
        userEntity.setToken(createUserActionJWT("RESET_PASSWORD"));
        userEntity.setPassword(PASSWORD);

        assertThrows(UserNotActiveException.class, () -> userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = { "ARCHIVED", "PENDING", "REJECTED", "SUSPENDED" })
    public void should_refuse_to_reset_the_password_of_a_user_who_is_not_active(UserStatus status) throws TechnicalException {
        User notActiveUser = new User();
        notActiveUser.setId(USER_NAME);
        notActiveUser.setOrganizationId(ORGANIZATION);
        notActiveUser.setSource("gravitee");
        notActiveUser.setSourceId(EMAIL);
        notActiveUser.setStatus(status);
        when(userRepository.findById(USER_NAME)).thenReturn(of(notActiveUser));

        assertThrows(UserNotActiveException.class, () -> userService.resetPassword(EXECUTION_CONTEXT, USER_NAME));
        verify(emailService, never()).sendAsyncEmailNotification(any(), any());
    }

    @Test
    public void should_refuse_to_reset_password_with_a_session_token() throws TechnicalException {
        stubJwtSettings();

        ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
        userEntity.setToken(createSessionJWT());
        userEntity.setPassword(PASSWORD);

        assertThrows(TechnicalManagementException.class, () -> userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity));
        verify(userRepository, never()).update(any());
    }

    @Test
    public void should_issue_registration_tokens_of_the_user_action_type() {
        stubJwtSettings();
        when(
            environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
        ).thenReturn(DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER);
        UserEntity user = new UserEntity();
        user.setId(USER_NAME);
        user.setEmail(EMAIL);

        Map<String, Object> params = userService.getTokenRegistrationParams(
            EXECUTION_CONTEXT,
            user,
            "/#!/registration/confirm/",
            USER_REGISTRATION,
            "https://portal.example.com/registration"
        );

        DecodedJWT token = JWT.decode((String) params.get(NotificationParamsBuilder.PARAM_TOKEN));
        assertEquals(JWTHelper.TokenType.USER_ACTION, token.getClaim(JWTHelper.Claims.TOKEN_TYPE).asString());
        assertEquals(USER_REGISTRATION.name(), token.getClaim(JWTHelper.Claims.ACTION).asString());
    }

    @Test
    public void changePassword() throws TechnicalException {
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(passwordValidator.validate(anyString())).thenReturn(true);

        User user = new User();
        user.setId("CUSTOM_LONG_ID");
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setOrganizationId(ORGANIZATION);
        user.setStatus(UserStatus.ACTIVE);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));
        when(userRepository.update(any())).thenAnswer(returnsFirstArg());

        ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
        userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100, RESET_PASSWORD.name()));
        userEntity.setPassword(PASSWORD);

        userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity);

        verify(auditService).createOrganizationAuditLog(
            eq(EXECUTION_CONTEXT),
            argThat(auditLogData -> auditLogData.getEvent().equals(PASSWORD_CHANGED))
        );
    }

    @Test
    public void changePassword_invalidPwd() throws TechnicalException {
        assertThrows(PasswordFormatInvalidException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);

            User user = new User();
            user.setId("CUSTOM_LONG_ID");
            user.setEmail(EMAIL);
            user.setFirstname(FIRST_NAME);
            user.setLastname(LAST_NAME);
            user.setOrganizationId(ORGANIZATION);
            user.setStatus(UserStatus.ACTIVE);
            when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));

            ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100, RESET_PASSWORD.name()));
            userEntity.setPassword(PASSWORD);

            userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void changePassword_withInvalidAction() throws TechnicalException {
        assertThrows(UserStateConflictException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);

            ResetPasswordUserEntity userEntity = new ResetPasswordUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100));
            userEntity.setPassword(PASSWORD);

            userService.finalizeResetPassword(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void createAlreadyPreRegisteredUser_invalidPassword() throws TechnicalException {
        assertThrows(PasswordFormatInvalidException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
            when(
                mockParameterService.findAsBoolean(
                    EXECUTION_CONTEXT,
                    Key.PORTAL_USERCREATION_ENABLED,
                    ENVIRONMENT,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);

            RegisterUserEntity userEntity = new RegisterUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100));
            userEntity.setPassword(PASSWORD);

            userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void createAlreadyPreRegisteredUser() throws TechnicalException {
        when(
            mockParameterService.findAsBoolean(
                EXECUTION_CONTEXT,
                Key.PORTAL_USERCREATION_ENABLED,
                ENVIRONMENT,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(passwordValidator.validate(anyString())).thenReturn(true);

        User user = new User();
        user.setId("CUSTOM_LONG_ID");
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenReturn(user);

        RegisterUserEntity userEntity = new RegisterUserEntity();
        userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 + 100));
        userEntity.setPassword(PASSWORD);

        userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);

        verify(userRepository).update(
            argThat(
                userToCreate ->
                    "CUSTOM_LONG_ID".equals(userToCreate.getId()) &&
                    EMAIL.equals(userToCreate.getEmail()) &&
                    FIRST_NAME.equals(userToCreate.getFirstname()) &&
                    LAST_NAME.equals(userToCreate.getLastname())
            )
        );
    }

    @Test
    public void shouldValidateJWTokenAndFail() throws TechnicalException {
        assertThrows(UserRegistrationUnavailableException.class, () -> {
            when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);

            RegisterUserEntity userEntity = new RegisterUserEntity();
            userEntity.setToken(createJWT(System.currentTimeMillis() / 1000 - 100));
            userEntity.setPassword(PASSWORD);

            verify(userRepository, never()).findBySource(USER_SOURCE, USER_NAME, ORGANIZATION);

            userService.finalizeRegistration(EXECUTION_CONTEXT, userEntity);
        });
    }

    @Test
    public void shouldResetPassword() throws TechnicalException {
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(
            environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
        ).thenReturn(1000);
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getSource()).thenReturn("gravitee");
        when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(user.getSourceId()).thenReturn(EMAIL);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        when(
            auditService.search(eq(EXECUTION_CONTEXT), argThat(arg -> arg.getEvents().contains(User.AuditEvent.PASSWORD_RESET.name())))
        ).thenReturn(mock(MetadataPage.class));

        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(final Authentication authentication) {}
            }
        );

        userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);

        verify(user, never()).setPassword(null);
        verify(userRepository, never()).update(user);
        verify(emailService).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
    }

    @Test
    public void shouldResetPassword_auditEventNotMatch() throws TechnicalException {
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(
            environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
        ).thenReturn(1000);
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getSource()).thenReturn("gravitee");
        when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
        when(user.getSourceId()).thenReturn(EMAIL);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        MetadataPage mdPage = mock(MetadataPage.class);
        AuditEntity entity1 = new AuditEntity();
        entity1.setProperties(Collections.singletonMap("USER", "unknown"));
        when(mdPage.getContent()).thenReturn(Arrays.asList(entity1));
        when(
            auditService.search(eq(EXECUTION_CONTEXT), argThat(arg -> arg.getEvents().contains(User.AuditEvent.PASSWORD_RESET.name())))
        ).thenReturn(mdPage);

        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(final Authentication authentication) {}
            }
        );

        userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);

        verify(user, never()).setPassword(null);
        verify(userRepository, never()).update(user);
        verify(emailService).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
    }

    @Test
    public void shouldNotResetPassword_AlreadyReset() throws TechnicalException {
        assertThrows(PasswordAlreadyResetException.class, () -> {
            when(user.getId()).thenReturn(USER_NAME);
            when(user.getSource()).thenReturn("gravitee");
            when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
            when(user.getOrganizationId()).thenReturn(ORGANIZATION);
            when(userRepository.findById(USER_NAME)).thenReturn(of(user));

            MetadataPage mdPage = mock(MetadataPage.class);
            AuditEntity entity1 = new AuditEntity();
            entity1.setProperties(Collections.singletonMap("USER", USER_NAME));
            when(mdPage.getContent()).thenReturn(Arrays.asList(entity1));
            when(
                auditService.search(eq(EXECUTION_CONTEXT), argThat(arg -> arg.getEvents().contains(User.AuditEvent.PASSWORD_RESET.name())))
            ).thenReturn(mdPage);

            SecurityContextHolder.setContext(
                new SecurityContext() {
                    @Override
                    public Authentication getAuthentication() {
                        return null;
                    }

                    @Override
                    public void setAuthentication(final Authentication authentication) {}
                }
            );

            userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);

            verify(user, never()).setPassword(null);
            verify(userRepository, never()).update(user);
            verify(emailService, never()).sendAsyncEmailNotification(eq(EXECUTION_CONTEXT), any());
        });
    }

    @Test
    public void shouldNotResetPasswordCauseUserNotFound() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(userRepository.findById(USER_NAME)).thenReturn(empty());
            userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);
        });
    }

    @Test
    public void shouldFailWhileResettingPassword() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(userRepository.findBySource(any(), any(), any())).thenReturn(Optional.empty());
            userService.resetPasswordFromSourceId(EXECUTION_CONTEXT, "my@email.com", "HTTP://MY-RESET-PAGE");
        });
    }

    @Test
    public void shouldFailWhileResettingPasswordWhenUserFoundIsNotActive() throws TechnicalException {
        assertThrows(UserNotActiveException.class, () -> {
            User user = new User();
            user.setId(USER_NAME);
            user.setSource("gravitee");
            user.setStatus(UserStatus.ARCHIVED);
            when(userRepository.findBySource(any(), any(), any())).thenReturn(Optional.of(user));

            userService.resetPasswordFromSourceId(EXECUTION_CONTEXT, "my@email.com", "HTTP://MY-RESET-PAGE");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "deleted-userId", "deleted-userId-my@email.com" })
    public void should_refuse_to_reset_the_password_of_a_deleted_user(String sourceId) throws TechnicalException {
        assertThrows(UserNotActiveException.class, () ->
            userService.resetPasswordFromSourceId(EXECUTION_CONTEXT, sourceId, "HTTP://MY-RESET-PAGE")
        );
        verify(userRepository, never()).findBySource(any(), any(), any());
    }

    @Test
    public void shouldFailWhileResettingPasswordWhenUserFoundIsNotInternallyManaged() throws TechnicalException {
        assertThrows(UserNotInternallyManagedException.class, () -> {
            User user = new User();
            user.setId(USER_NAME);
            user.setSource("not gravitee");
            user.setStatus(UserStatus.ACTIVE);
            user.setOrganizationId(ORGANIZATION);
            when(userRepository.findBySource(any(), any(), any())).thenReturn(Optional.of(user));
            when(userRepository.findById(any())).thenReturn(Optional.of(user));

            userService.resetPasswordFromSourceId(EXECUTION_CONTEXT, "my@email.com", "HTTP://MY-RESET-PAGE");
        });
    }

    private static User activeGraviteeUser() {
        User user = new User();
        user.setId(USER_NAME);
        user.setSource("gravitee");
        user.setStatus(UserStatus.ACTIVE);
        return user;
    }

    @Test
    public void shouldNotBlockPasswordResetOnRedirectUrlNotMatchingWhitelist() throws TechnicalException {
        setField(userService, "portalWhitelist", List.of());
        when(installationAccessQueryService.getPortalUrls(ENVIRONMENT)).thenReturn(List.of());
        when(userRepository.findBySource(any(), any(), any())).thenReturn(Optional.of(activeGraviteeUser()));

        // proceeds past the redirect URL and fails at the (unstubbed) user lookup inside doResetPassword,
        // proving the mismatched URL itself is no longer rejected
        assertThrows(UserNotFoundException.class, () ->
            userService.resetPasswordFromSourceId(EXECUTION_CONTEXT, "my@email.com", "https://attacker.example.com/reset")
        );
    }

    @Test
    public void shouldNotBlockRegistrationOnRedirectUrlNotMatchingWhitelist() throws TechnicalException {
        setField(userService, "portalWhitelist", List.of());
        NewExternalUserEntity newExternalUserEntity = mock(NewExternalUserEntity.class);

        // proceeds past the redirect URL and fails because registration is disabled by default in this test setup,
        // proving the mismatched URL itself is no longer rejected
        assertThrows(UserRegistrationUnavailableException.class, () ->
            userService.register(EXECUTION_CONTEXT, newExternalUserEntity, "https://attacker.example.com/confirm")
        );

        verifyNoInteractions(emailService);
        verifyNoInteractions(installationAccessQueryService);
    }

    @Test
    public void shouldUseRedirectUrlWhenItMatchesConfiguredWhitelist() {
        setField(userService, "portalWhitelist", List.of("https://portal.example.com"));

        String sanitizedUrl = invokeMethod(userService, "sanitizePortalRedirectUrl", EXECUTION_CONTEXT, "https://portal.example.com/reset");

        assertEquals("https://portal.example.com/reset", sanitizedUrl);
        verify(installationAccessQueryService, never()).getPortalUrls(any());
    }

    @Test
    public void shouldDropRedirectUrlWhenItDoesNotMatchConfiguredWhitelist() {
        setField(userService, "portalWhitelist", List.of("https://portal.example.com"));

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            EXECUTION_CONTEXT,
            "https://attacker.example.com/reset"
        );

        assertNull(sanitizedUrl);
    }

    @Test
    public void shouldDropRedirectUrlWhenItHasNoConnectionHost() {
        setField(userService, "portalWhitelist", List.of("https://portal.example.com"));

        String sanitizedUrl = invokeMethod(userService, "sanitizePortalRedirectUrl", EXECUTION_CONTEXT, "/reset");

        assertNull(sanitizedUrl);
    }

    @Test
    public void shouldDropRedirectUrlWhenWhitelistIsEmptyAndNoPortalUrlIsResolvable() {
        setField(userService, "portalWhitelist", List.of());
        when(installationAccessQueryService.getPortalUrls(ENVIRONMENT)).thenReturn(List.of());

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            EXECUTION_CONTEXT,
            "https://attacker.example.com/reset"
        );

        assertNull(sanitizedUrl);
    }

    @Test
    public void shouldDropRedirectUrlWhenExecutionContextHasNoEnvironment() {
        setField(userService, "portalWhitelist", List.of());
        ExecutionContext organizationOnlyContext = new ExecutionContext(ORGANIZATION);

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            organizationOnlyContext,
            "https://attacker.example.com/reset"
        );

        assertNull(sanitizedUrl);
        verify(installationAccessQueryService, never()).getPortalUrls(any());
    }

    @Test
    public void shouldDropRedirectUrlWhenFallbackPortalUrlIsStillTheDefaultSentinel() {
        setField(userService, "portalWhitelist", List.of());
        when(installationAccessQueryService.getPortalUrls(ENVIRONMENT)).thenReturn(List.of(DEFAULT_PORTAL_URL));

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            EXECUTION_CONTEXT,
            "https://attacker.example.com/reset"
        );

        assertNull(sanitizedUrl);
    }

    @Test
    public void shouldUseRedirectUrlWhenItMatchesFallbackPortalUrlOnNestedPath() {
        setField(userService, "portalWhitelist", List.of());
        when(installationAccessQueryService.getPortalUrls(ENVIRONMENT)).thenReturn(List.of("https://portal.example.com"));

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            EXECUTION_CONTEXT,
            "https://portal.example.com/some/nested/path/reset"
        );

        assertEquals("https://portal.example.com/some/nested/path/reset", sanitizedUrl);
    }

    @Test
    public void shouldUseRedirectUrlWhenItMatchesNonFirstFallbackPortalUrl() {
        setField(userService, "portalWhitelist", List.of());
        when(installationAccessQueryService.getPortalUrls(ENVIRONMENT)).thenReturn(
            List.of("https://portal-one.example.com", "https://portal-two.example.com")
        );

        String sanitizedUrl = invokeMethod(
            userService,
            "sanitizePortalRedirectUrl",
            EXECUTION_CONTEXT,
            "https://portal-two.example.com/reset"
        );

        assertEquals("https://portal-two.example.com/reset", sanitizedUrl);
    }

    @Test
    public void shouldNotResetPasswordCauseUserNotInternallyManaged() throws TechnicalException {
        assertThrows(UserNotInternallyManagedException.class, () -> {
            when(user.getSource()).thenReturn("external");
            when(user.getOrganizationId()).thenReturn(ORGANIZATION);
            when(userRepository.findById(USER_NAME)).thenReturn(of(user));

            userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);
        });
    }

    @Test
    public void shouldNotResetPasswordCauseServiceAccountNotManageable() throws TechnicalException {
        assertThrows(ServiceAccountNotManageableException.class, () -> {
            when(userRepository.findById(USER_NAME)).thenReturn(of(user));
            when(user.getOrganizationId()).thenReturn(ORGANIZATION);
            when(user.getSource()).thenReturn("gravitee");
            when(user.getSourceId()).thenReturn("lastname");
            when(user.getLastname()).thenReturn("lastname");
            when(user.getOrganizationId()).thenReturn(ORGANIZATION);
            when(user.getIsServiceAccount()).thenReturn(true);
            when(userRepository.findById(USER_NAME)).thenReturn(of(user));

            userService.resetPassword(EXECUTION_CONTEXT, USER_NAME);
        });
    }

    @Test
    public void shouldNotResetPasswordOnServiceAccountWithNullSourceId() throws TechnicalException {
        // legacy/corrupted service account persisted with a null sourceId (see APIM-14832): must not NPE,
        // and the isServiceAccount flag alone must still block the reset - a null sourceId must not be
        // waved through as "not a service account"
        when(user.getId()).thenReturn(USER_NAME);
        when(user.getSource()).thenReturn("gravitee");
        when(user.getSourceId()).thenReturn(null);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(user.getIsServiceAccount()).thenReturn(true);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        assertThrows(ServiceAccountNotManageableException.class, () -> userService.resetPassword(EXECUTION_CONTEXT, USER_NAME));
    }

    @Test
    public void shouldNotResetPasswordOnServiceAccountWithMismatchedSourceId() throws TechnicalException {
        when(user.getSource()).thenReturn("gravitee");
        when(user.getSourceId()).thenReturn("sa-billing");
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(user.getIsServiceAccount()).thenReturn(true);
        when(userRepository.findById(USER_NAME)).thenReturn(of(user));

        assertThrows(ServiceAccountNotManageableException.class, () -> userService.resetPassword(EXECUTION_CONTEXT, USER_NAME));
    }

    private String createJWT(long expirationSeconds, String action) {
        Algorithm algorithm = Algorithm.HMAC256(JWT_SECRET);

        Date issueAt = new Date();
        Instant expireAt = issueAt.toInstant().plus(Duration.ofSeconds(expirationSeconds));

        return JWT.create()
            .withIssuer(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER))
            .withIssuedAt(issueAt)
            .withExpiresAt(Date.from(expireAt))
            .withSubject(USER_NAME)
            .withClaim(JWTHelper.Claims.EMAIL, EMAIL)
            .withClaim(JWTHelper.Claims.FIRSTNAME, FIRST_NAME)
            .withClaim(JWTHelper.Claims.LASTNAME, LAST_NAME)
            .withClaim(JWTHelper.Claims.ACTION, action)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION)
            .sign(algorithm);
        /*
        HashMap<String, Object> claims = new HashMap<>();
        claims.put(JWTHelper.Claims.SUBJECT, USER_NAME);
        claims.put(JWTHelper.Claims.EMAIL, EMAIL);
        claims.put(JWTHelper.Claims.FIRSTNAME, FIRST_NAME);
        claims.put(JWTHelper.Claims.LASTNAME, LAST_NAME);
        claims.put(JWTHelper.Claims.ACTION, USER_REGISTRATION);
        claims.put("exp", expirationSeconds);
        return new JWTSigner(JWT_SECRET).sign(claims);
         */
    }

    private String createJWT(long expirationSeconds) {
        return createJWT(expirationSeconds, USER_REGISTRATION.name());
    }

    private void stubJwtSettings() {
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER)).thenReturn(DEFAULT_JWT_ISSUER);
    }

    private String createUserActionJWT(String action) {
        var builder = JWT.create()
            .withIssuer(DEFAULT_JWT_ISSUER)
            .withExpiresAt(Date.from(Instant.now().plusSeconds(600)))
            .withSubject(USER_NAME)
            .withClaim(JWTHelper.Claims.EMAIL, EMAIL)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION);
        if (action != null) {
            builder.withClaim(JWTHelper.Claims.ACTION, action);
        }
        return builder.sign(Algorithm.HMAC256(JWT_SECRET));
    }

    private String createUserActionJWTWithoutSubject(String action, String email) {
        var builder = JWT.create()
            .withIssuer(DEFAULT_JWT_ISSUER)
            .withExpiresAt(Date.from(Instant.now().plusSeconds(600)))
            .withClaim(JWTHelper.Claims.ACTION, action)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION);
        if (email != null) {
            builder.withClaim(JWTHelper.Claims.EMAIL, email);
        }
        return builder.sign(Algorithm.HMAC256(JWT_SECRET));
    }

    private String createSessionJWT() {
        return JWT.create()
            .withIssuer(DEFAULT_JWT_ISSUER)
            .withExpiresAt(Date.from(Instant.now().plusSeconds(600)))
            .withSubject(USER_NAME)
            .withClaim(JWTHelper.Claims.EMAIL, EMAIL)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
            .sign(Algorithm.HMAC256(JWT_SECRET));
    }

    @Test
    public void shouldUpdateUser_UpdateFields_And_CreateFields() throws Exception {
        final String USER_ID = "userid";
        User user = new User();
        user.setId(USER_ID);
        user.setSourceId("sourceId");
        Date updatedAt = new Date(1234567890L);
        user.setUpdatedAt(updatedAt);
        user.setFirstname("john");
        user.setLastname("doe");
        user.setEmail("john.doe@mail.domain");

        when(userRepository.findById(USER_ID)).thenReturn(of(user));

        UpdateUserEntity toUpdate = new UpdateUserEntity();
        toUpdate.setEmail(user.getEmail());
        toUpdate.setFirstname(user.getFirstname());
        toUpdate.setLastname(user.getLastname());
        toUpdate.setCustomFields(
            Maps.<String, Object>builder().put("fieldToUpdate", "valueUpdated").put("fieldToCreate", "newValue").build()
        );

        UserMetadataEntity existingField = new UserMetadataEntity();
        existingField.setValue("value1");
        existingField.setUserId(USER_ID);
        existingField.setFormat(MetadataFormat.STRING);
        existingField.setName("fieldToUpdate");
        existingField.setKey("fieldToUpdate");

        when(userMetadataService.findAllByUserId(USER_ID)).thenReturn(Arrays.asList(existingField));

        userService.update(EXECUTION_CONTEXT, USER_ID, toUpdate);

        verify(userMetadataService).update(
            eq(EXECUTION_CONTEXT),
            argThat(
                entity ->
                    entity.getKey().equals(existingField.getKey()) &&
                    entity.getName().equals(existingField.getName()) &&
                    entity.getUserId().equals(existingField.getUserId()) &&
                    entity.getValue().equals(toUpdate.getCustomFields().get(existingField.getKey()))
            )
        );

        verify(userMetadataService).create(
            eq(EXECUTION_CONTEXT),
            argThat(
                entity ->
                    entity.getName().equals("fieldToCreate") &&
                    entity.getUserId().equals(existingField.getUserId()) &&
                    entity.getValue().equals(toUpdate.getCustomFields().get("fieldToCreate"))
            )
        );
    }

    @Test
    public void shouldNotDeleteIfAPIPO() throws TechnicalException {
        User user = new User();
        user.setId(USER_NAME);
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));

        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                USER_NAME,
                MembershipReferenceType.API,
                apiPoRole.getId()
            )
        ).thenReturn(Set.of(new MembershipEntity()));

        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                USER_NAME,
                MembershipReferenceType.APPLICATION,
                appPoRole.getId()
            )
        ).thenReturn(Set.of());

        try {
            userService.delete(EXECUTION_CONTEXT, USER_NAME);
            fail("should throw StillPrimaryOwnerException");
        } catch (StillPrimaryOwnerException e) {
            //success
            assertThat(e.getParameters()).doesNotContainKeys("apiProductCount", "integrationCount", "clusterCount");
            verify(membershipService, never()).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, USER_NAME);
            verify(userRepository, never()).update(any());
            verify(searchEngineService, never()).delete(eq(EXECUTION_CONTEXT), any());
        }
    }

    @ParameterizedTest
    @CsvSource(
        { "API_PRODUCT, API_PRODUCT, apiProductCount", "INTEGRATION, INTEGRATION, integrationCount", "CLUSTER, CLUSTER, clusterCount" }
    )
    public void should_not_delete_the_primary_owner_of_another_resource(
        RoleScope scope,
        MembershipReferenceType referenceType,
        String countParameter
    ) throws TechnicalException {
        User user = new User();
        user.setId(USER_NAME);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));
        when(roleService.findPrimaryOwnerRoleByOrganization(eq(ORGANIZATION), any())).thenAnswer(invocation -> {
            RoleEntity role = new RoleEntity();
            role.setId("po-" + invocation.getArgument(1));
            return role;
        });
        givenPrimaryOwnerOf(scope, referenceType, "resource-id");
        givenResourceExists(referenceType, "resource-id", true);

        StillPrimaryOwnerException exception = assertThrows(StillPrimaryOwnerException.class, () ->
            userService.delete(EXECUTION_CONTEXT, USER_NAME)
        );

        assertThat(exception.getParameters()).containsEntry(countParameter, "1");
        assertThat(exception.getMessage()).contains("It is also primary owner of");
        verify(membershipService, never()).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, USER_NAME);
        verify(userRepository, never()).update(any());
    }

    @ParameterizedTest
    @CsvSource({ "API_PRODUCT, API_PRODUCT", "INTEGRATION, INTEGRATION", "CLUSTER, CLUSTER" })
    public void should_delete_the_former_primary_owner_of_a_deleted_resource(RoleScope scope, MembershipReferenceType referenceType)
        throws TechnicalException {
        User user = new User();
        user.setId(USER_NAME);
        user.setOrganizationId(ORGANIZATION);
        user.setSourceId("sourceId");
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));
        when(roleService.findPrimaryOwnerRoleByOrganization(eq(ORGANIZATION), any())).thenAnswer(invocation -> {
            RoleEntity role = new RoleEntity();
            role.setId("po-" + invocation.getArgument(1));
            return role;
        });
        givenPrimaryOwnerOf(scope, referenceType, "deleted-resource-id");
        givenResourceExists(referenceType, "deleted-resource-id", false);

        userService.delete(EXECUTION_CONTEXT, USER_NAME);

        verify(membershipService).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, USER_NAME);
        verify(userRepository).update(argThat(u -> UserStatus.ARCHIVED.equals(u.getStatus())));
    }

    @ParameterizedTest
    @CsvSource({ "API_PRODUCT, API_PRODUCT", "INTEGRATION, INTEGRATION", "CLUSTER, CLUSTER" })
    public void should_flag_the_primary_owner_of_another_resource_in_the_user_list(RoleScope scope, MembershipReferenceType referenceType)
        throws TechnicalException {
        User user = new User();
        user.setId(USER_NAME);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.search(any(), any())).thenReturn(new io.gravitee.common.data.domain.Page<>(List.of(user), 0, 1, 1));
        when(roleService.findPrimaryOwnerRoleByOrganization(eq(ORGANIZATION), any())).thenAnswer(invocation -> {
            RoleEntity role = new RoleEntity();
            role.setId("po-" + invocation.getArgument(1));
            return role;
        });
        givenPrimaryOwnerOf(scope, referenceType, "resource-id");
        givenResourceExists(referenceType, "resource-id", true);

        var page = userService.search(
            EXECUTION_CONTEXT,
            new io.gravitee.repository.management.api.search.UserCriteria.Builder().build(),
            new io.gravitee.rest.api.model.common.PageableImpl(1, 10)
        );

        assertThat(page.getContent())
            .singleElement()
            .satisfies(listed -> assertThat(listed.isPrimaryOwner()).isTrue());
    }

    private void givenPrimaryOwnerOf(RoleScope scope, MembershipReferenceType referenceType, String referenceId) {
        MembershipEntity membership = new MembershipEntity();
        membership.setReferenceType(referenceType);
        membership.setReferenceId(referenceId);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(MembershipMemberType.USER, USER_NAME, referenceType, "po-" + scope)
        ).thenReturn(Set.of(membership));
    }

    private void givenResourceExists(MembershipReferenceType referenceType, String referenceId, boolean exists) throws TechnicalException {
        switch (referenceType) {
            case API_PRODUCT -> when(apiProductsRepository.findById(referenceId)).thenReturn(
                exists ? Optional.of(new io.gravitee.repository.management.model.ApiProduct()) : Optional.empty()
            );
            case INTEGRATION -> when(integrationRepository.findByIntegrationId(referenceId)).thenReturn(
                exists ? Optional.of(new io.gravitee.repository.management.model.Integration()) : Optional.empty()
            );
            case CLUSTER -> when(clusterRepository.findById(referenceId)).thenReturn(
                exists ? Optional.of(new io.gravitee.repository.management.model.Cluster()) : Optional.empty()
            );
            default -> throw new IllegalArgumentException(referenceType.name());
        }
    }

    @Test
    public void shouldNotDeleteIfApplicationPO() throws TechnicalException {
        User user = new User();
        user.setId(USER_NAME);
        user.setEmail(EMAIL);
        user.setFirstname(FIRST_NAME);
        user.setLastname(LAST_NAME);
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(USER_NAME)).thenReturn(Optional.of(user));

        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                USER_NAME,
                MembershipReferenceType.API,
                apiPoRole.getId()
            )
        ).thenReturn(Set.of());

        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                USER_NAME,
                MembershipReferenceType.APPLICATION,
                appPoRole.getId()
            )
        ).thenReturn(Set.of((new MembershipEntity())));

        try {
            userService.delete(EXECUTION_CONTEXT, USER_NAME);
            fail("should throw StillPrimaryOwnerException");
        } catch (StillPrimaryOwnerException e) {
            //success
            verify(membershipService, never()).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, USER_NAME);
            verify(userRepository, never()).update(any());
            verify(searchEngineService, never()).delete(eq(EXECUTION_CONTEXT), any());
        }
    }

    @Test
    public void shouldDeleteUnanonymize() throws TechnicalException {
        String userId = "userId";
        String sourceId = "sourceId";
        String firstName = "first";
        String lastName = "last";
        String email = "email";

        User user = new User();
        user.setId(userId);
        user.setSourceId(sourceId);
        Date updatedAt = new Date(1234567890L);
        user.setUpdatedAt(updatedAt);
        user.setFirstname(firstName);
        user.setLastname(lastName);
        user.setEmail(email);
        user.setPassword("encoded-password");
        user.setOrganizationId(ORGANIZATION);
        when(userRepository.findById(userId)).thenReturn(of(user));

        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                userId,
                MembershipReferenceType.API,
                apiPoRole.getId()
            )
        ).thenReturn(Set.of());

        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                userId,
                MembershipReferenceType.APPLICATION,
                appPoRole.getId()
            )
        ).thenReturn(Set.of());

        userService.delete(EXECUTION_CONTEXT, userId);

        verify(membershipService, times(1)).getMembershipsByMemberAndReferenceAndRole(
            MembershipMemberType.USER,
            userId,
            MembershipReferenceType.API,
            apiPoRole.getId()
        );
        verify(membershipService, times(1)).getMembershipsByMemberAndReferenceAndRole(
            MembershipMemberType.USER,
            userId,
            MembershipReferenceType.APPLICATION,
            appPoRole.getId()
        );

        verify(membershipService, times(1)).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, userId);
        verify(userRepository, times(1)).update(
            argThat(
                (ArgumentMatcher<User>) u ->
                    (userId.equals(u.getId()) &&
                        UserStatus.ARCHIVED.equals(u.getStatus()) &&
                        ("deleted-" + userId + "-" + sourceId).equals(u.getSourceId()) &&
                        !updatedAt.equals(u.getUpdatedAt()) &&
                        firstName.equals(u.getFirstname()) &&
                        lastName.equals(u.getLastname()) &&
                        email.equals(u.getEmail()) &&
                        u.getPassword() == null)
            )
        );
        verify(searchEngineService, times(1)).delete(eq(EXECUTION_CONTEXT), any());
        verify(portalNotificationService, times(1)).deleteAll(user.getId());
        verify(portalNotificationConfigService, times(1)).deleteByUser(user.getId());
        verify(genericNotificationConfigService, times(1)).deleteByUser(eq(user));
        verify(tokenService, times(1)).revokeByUser(EXECUTION_CONTEXT, userId);
        // Once the change is saved, or a read in between caches the old state again.
        var inOrder = inOrder(userRepository, userAccessGuard);
        inOrder.verify(userRepository).update(any(User.class));
        inOrder.verify(userAccessGuard).invalidate(ORGANIZATION, userId);
    }

    @Test
    public void shouldDeleteAnonymize() throws TechnicalException {
        setField(userService, "anonymizeOnDelete", true);

        String userId = "userId";
        String sourceId = "jane.doe@example.com";
        String organizationId = ORGANIZATION;
        String firstName = "first";
        String lastName = "last";
        String email = "email";

        User user = new User();
        user.setId(userId);
        user.setOrganizationId(organizationId);
        user.setSourceId(sourceId);
        Date updatedAt = new Date(1234567890L);
        user.setUpdatedAt(updatedAt);
        user.setFirstname(firstName);
        user.setLastname(lastName);
        user.setEmail(email);
        user.setPicture("picture");
        when(userRepository.findById(userId)).thenReturn(of(user));

        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                userId,
                MembershipReferenceType.API,
                apiPoRole.getId()
            )
        ).thenReturn(Set.of());

        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);
        when(
            membershipService.getMembershipsByMemberAndReferenceAndRole(
                MembershipMemberType.USER,
                userId,
                MembershipReferenceType.APPLICATION,
                appPoRole.getId()
            )
        ).thenReturn(Set.of());

        userService.delete(EXECUTION_CONTEXT, userId);

        verify(membershipService, times(1)).getMembershipsByMemberAndReferenceAndRole(
            MembershipMemberType.USER,
            userId,
            MembershipReferenceType.API,
            apiPoRole.getId()
        );
        verify(membershipService, times(1)).getMembershipsByMemberAndReferenceAndRole(
            MembershipMemberType.USER,
            userId,
            MembershipReferenceType.APPLICATION,
            appPoRole.getId()
        );

        verify(membershipService, times(1)).removeMemberMemberships(EXECUTION_CONTEXT, MembershipMemberType.USER, userId);
        verify(userRepository, times(1)).update(
            argThat(
                (ArgumentMatcher<User>) u ->
                    (userId.equals(u.getId()) &&
                        organizationId.equals(u.getOrganizationId()) &&
                        UserStatus.ARCHIVED.equals(u.getStatus()) &&
                        ("deleted-" + userId).equals(u.getSourceId()) &&
                        !updatedAt.equals(u.getUpdatedAt()) &&
                        "Unknown".equals(u.getFirstname()) &&
                        u.getLastname().isEmpty() &&
                        u.getEmail() == null &&
                        u.getPicture() == null)
            )
        );
        verify(searchEngineService, times(1)).delete(eq(EXECUTION_CONTEXT), any());
        verify(portalNotificationService, times(1)).deleteAll(user.getId());
        verify(portalNotificationConfigService, times(1)).deleteByUser(user.getId());
        verify(genericNotificationConfigService, times(1)).deleteByUser(eq(user));
        verify(tokenService, times(1)).revokeByUser(EXECUTION_CONTEXT, userId);
        // Once the change is saved, or a read in between caches the old state again.
        var inOrder = inOrder(userRepository, userAccessGuard);
        inOrder.verify(userRepository).update(any(User.class));
        inOrder.verify(userAccessGuard).invalidate(ORGANIZATION, userId);
    }

    @Test
    public void should_audit_the_deletion_of_a_user_without_its_password() throws TechnicalException {
        String userId = "userId";
        User user = new User();
        user.setId(userId);
        user.setOrganizationId(ORGANIZATION);
        user.setSourceId("sourceId");
        user.setStatus(UserStatus.ACTIVE);
        user.setPassword("encoded-password");
        when(userRepository.findById(userId)).thenReturn(of(user));
        RoleEntity poRole = new RoleEntity();
        poRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(eq(ORGANIZATION), any())).thenReturn(poRole);
        when(membershipService.getMembershipsByMemberAndReferenceAndRole(any(), any(), any(), any())).thenReturn(Set.of());

        userService.delete(EXECUTION_CONTEXT, userId);

        ArgumentCaptor<AuditService.AuditLogData> audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createOrganizationAuditLog(eq(EXECUTION_CONTEXT), audit.capture());
        assertThat(audit.getValue().getEvent()).isEqualTo(User.AuditEvent.USER_DELETED);
        assertThat(audit.getValue().getProperties()).containsEntry(Audit.AuditProperties.USER, userId);
        assertThat(audit.getValue().getOldValue()).isInstanceOfSatisfying(User.class, old -> {
            assertThat(old.getStatus()).isEqualTo(UserStatus.ACTIVE);
            assertThat(old.getSourceId()).isEqualTo("sourceId");
            assertThat(old.getPassword()).isNull();
        });
        assertThat(audit.getValue().getNewValue()).isInstanceOfSatisfying(User.class, deleted -> {
            assertThat(deleted.getStatus()).isEqualTo(UserStatus.ARCHIVED);
            assertThat(deleted.getPassword()).isNull();
        });
    }

    @Test
    public void should_keep_the_personal_data_of_an_anonymised_user_out_of_the_audit() throws TechnicalException {
        setField(userService, "anonymizeOnDelete", true);
        String userId = "userId";
        User user = new User();
        user.setId(userId);
        user.setOrganizationId(ORGANIZATION);
        user.setSourceId("sourceId");
        user.setEmail("email");
        user.setFirstname("first");
        user.setLastname("last");
        when(userRepository.findById(userId)).thenReturn(of(user));
        RoleEntity poRole = new RoleEntity();
        poRole.setId("po-role");
        when(roleService.findPrimaryOwnerRoleByOrganization(eq(ORGANIZATION), any())).thenReturn(poRole);
        when(membershipService.getMembershipsByMemberAndReferenceAndRole(any(), any(), any(), any())).thenReturn(Set.of());

        userService.delete(EXECUTION_CONTEXT, userId);

        ArgumentCaptor<AuditService.AuditLogData> audit = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createOrganizationAuditLog(eq(EXECUTION_CONTEXT), audit.capture());
        assertThat(audit.getValue().getOldValue()).isNull();
        assertThat(audit.getValue().getNewValue()).isInstanceOfSatisfying(User.class, deleted -> {
            assertThat(deleted.getEmail()).isNull();
            assertThat(deleted.getFirstname()).isEqualTo("Unknown");
            assertThat(deleted.getLastname()).isEmpty();
            assertThat(deleted.getSourceId()).isEqualTo("deleted-" + userId);
        });
    }

    @Test
    public void shouldThrowEmailRequiredExceptionWhenMissingMailInUserInfo() throws IOException {
        assertThrows(EmailRequiredException.class, () -> {
            reset(identityProvider);

            Map<String, String> wrongUserProfileMapping = new HashMap<>();
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.EMAIL, "theEmail");
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.ID, "theEmail");
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.SUB, "sub");
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.FIRSTNAME, "given_name");
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.LASTNAME, "family_name");
            wrongUserProfileMapping.put(SocialIdentityProviderEntity.UserProfile.PICTURE, "picture");
            when(identityProvider.getUserProfileMapping()).thenReturn(wrongUserProfileMapping);
            when(identityProvider.isEmailRequired()).thenReturn(Boolean.TRUE);

            String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
            String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
            String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
            userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        });
    }

    @Test
    public void shouldReturnDefaultGroupsMappingWhenSpelEvaluationExceptionOccurs() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService);
        mockDefaultEnvironment();

        GroupMappingEntity condition1 = new GroupMappingEntity();
        condition1.setCondition("Some Soup");
        condition1.setGroups(Arrays.asList("Example group", "soft user"));

        GroupMappingEntity condition2 = new GroupMappingEntity();
        condition2.setCondition("{#jsonPath(#profile, '$.identity_provider_id') == 'idp_6'}");
        condition2.setGroups(Collections.singletonList("Others"));

        GroupMappingEntity condition3 = new GroupMappingEntity();
        condition3.setCondition("{#jsonPath(#profile, '$.job_id') != 'API_BREAKER'}");
        condition3.setGroups(Collections.singletonList("Api consumer"));

        when(identityProvider.getGroupMappings()).thenReturn(Arrays.asList(condition1, condition2, condition3));
        when(userRepository.create(any())).thenReturn(mockUser());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        verify(groupService, times(1)).findById(EXECUTION_CONTEXT, "Api consumer");

        verify(groupService, never()).findById(EXECUTION_CONTEXT, "Others");
        verify(groupService, never()).findById(EXECUTION_CONTEXT, "Example group");
        verify(groupService, never()).findById(EXECUTION_CONTEXT, "soft user");
    }

    @Test
    public void shouldRefreshExistingUser() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);

        mockDefaultEnvironment();

        User user = mockUser();

        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(user)).thenReturn(user);

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        verify(userRepository, times(1)).update(refEq(user));
    }

    @Test
    public void should_write_nothing_when_a_suspended_user_logs_in_with_an_identity_provider() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();
        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        doThrow(new UserNotActiveException(user.getId())).when(userAccessGuard).assertCanAct(user.getId());
        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());

        assertThrows(UserNotActiveException.class, () ->
            userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null)
        );

        verify(userRepository, never()).update(any(User.class));
        verify(userRepository, never()).create(any(User.class));
        verifyNoInteractions(membershipService);
    }

    @Test
    public void shouldPersistWhitelistedClaimsOnLogin() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Arrays.asList("custom_id_token", "service_id", "email"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertNotNull(user.getIdpClaims());
        // claim only present in the id_token
        assertEquals("foobar", user.getIdpClaims().get("custom_id_token"));
        // claim only present in the userinfo
        assertEquals("585252525", user.getIdpClaims().get("service_id"));
        // claim present in both id_token and userinfo: the id_token value wins
        assertEquals("john.doe@mycompany.com", user.getIdpClaims().get("email"));
    }

    @Test
    public void shouldPurgePersistedClaimsWhenWhitelistCleared() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        user.setIdpClaims(Map.of("org_id", "org-42"));
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.emptyList());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        // Nothing whitelisted means nothing retained, so an administrator who clears the whitelist to stop capturing a
        // sensitive claim also gets the already-captured value removed (APIM-14840)
        assertNull(user.getIdpClaims());
        // Production mutates the instance the findById stub returns, so asserting on it only proves the setter ran.
        // The second write is what proves the cleared value reached the repository: one from the profile refresh, one here.
        verify(userRepository, times(2)).update(any(User.class));
    }

    @Test
    public void shouldPurgePersistedClaimsWhenWhitelistNotConfigured() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        user.setIdpClaims(Map.of("org_id", "org-42"));
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        // Stubbed explicitly: an unstubbed List-returning mock yields an empty list, which is the other branch
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(null);

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertNull(user.getIdpClaims());
        verify(userRepository, times(2)).update(any(User.class));
    }

    @Test
    public void shouldNotUpdateUserWhenTheWhitelistedClaimsAreUnchanged() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("service_id"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        // The steady state the write guard exists for: a stable whitelist and an unchanged token on re-login. The first
        // login writes the claims, the second must not write them again.
        assertEquals(Map.of("service_id", "585252525"), user.getIdpClaims());
        verify(userRepository, times(3)).update(any(User.class));
    }

    @Test
    public void shouldJsonSerializeANonScalarWhitelistedClaim() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("groups"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        // Array and object claims are stored as their JSON form rather than a Java toString (APIM-13951)
        assertEquals("[\"platform-admin\",\"api-reviewer\"]", user.getIdpClaims().get("groups"));
    }

    @Test
    public void shouldNotFailTheLoginWhenTheClaimsCannotBePersisted() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("service_id"));
        // The profile refresh writes first and must succeed; the claims write is the one that fails
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg()).thenThrow(new TechnicalException("boom"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        // A claims failure is reported but swallowed: it must never stop a user logging in
        UserEntity connectedUser = userService.createOrUpdateUserFromSocialIdentityProvider(
            EXECUTION_CONTEXT,
            identityProvider,
            userInfo,
            accessToken,
            idToken
        );

        assertNotNull(connectedUser);
        verify(userRepository, times(2)).update(any(User.class));
    }

    @Test
    public void shouldNotUpdateUserWhenThereAreNoClaimsToPurge() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        // The common case is no whitelist and no stored claims: purging must not cost an extra write on every login,
        // so the only update is the one the profile refresh already performs
        verify(userRepository, times(1)).update(any(User.class));
    }

    @Test
    public void shouldPersistClaimFromAccessTokenSource() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        // 'custom_access_token' is present only in the access_token fixture — exercises the middle of the source chain
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("custom_access_token"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertNotNull(user.getIdpClaims());
        assertEquals("foobar", user.getIdpClaims().get("custom_access_token"));
    }

    @Test
    public void should_prefer_the_id_token_value_when_a_claim_is_in_both_tokens() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("org_id"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        // The lookup order is id_token, then access_token, then userinfo. The shared JWT fixtures carry no claim whose
        // value differs between the two tokens, and only a differing value can tell the first two apart, so the tokens
        // are built here rather than by editing fixtures other tests assert on.
        String idToken = unsignedJwt("{\"sub\":\"janedoe@example.com\",\"org_id\":\"from-id-token\"}");
        String accessToken = unsignedJwt("{\"sub\":\"janedoe@example.com\",\"org_id\":\"from-access-token\"}");

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertNotNull(user.getIdpClaims());
        assertEquals("from-id-token", user.getIdpClaims().get("org_id"));
    }

    @Test
    public void should_prefer_the_access_token_value_over_userinfo_when_there_is_no_id_token() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("org_id"));

        // The lower rung of the same ladder: with no id_token, access_token must beat userinfo. The shared fixtures
        // cannot express this — shouldPersistClaimFromAccessTokenSource whitelists a claim absent from userinfo, so it
        // would pass just as well if userinfo were consulted first — hence a userinfo body carrying the same claim.
        String userInfo =
            "{\"sub\":\"janedoe@example.com\",\"email\":\"janedoe@example.com\",\"given_name\":\"Jane\"," +
            "\"family_name\":\"Doe\",\"picture\":\"http://example.com/janedoe/me.jpg\",\"org_id\":\"from-userinfo\"}";
        String accessToken = unsignedJwt("{\"sub\":\"janedoe@example.com\",\"org_id\":\"from-access-token\"}");

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, null);

        assertNotNull(user.getIdpClaims());
        assertEquals("from-access-token", user.getIdpClaims().get("org_id"));
    }

    /** A structurally valid JWT carrying the given payload. The login path decodes but never verifies the signature. */
    private String unsignedJwt(String payloadJson) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return (
            encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8)) +
            "." +
            encoder.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8)) +
            ".signature"
        );
    }

    @Test
    public void shouldNotStoreWhitelistedClaimAbsentFromAllSources() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("not_in_any_source"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        // Missing claim is skipped — no null entry stored (APIM-13951)
        assertNotNull(user.getIdpClaims());
        assertFalse(user.getIdpClaims().containsKey("not_in_any_source"));
    }

    @Test
    public void shouldPersistOnlyWhitelistedClaims() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("service_id"));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertNotNull(user.getIdpClaims());
        assertEquals(1, user.getIdpClaims().size());
        assertEquals("585252525", user.getIdpClaims().get("service_id"));
        // non-whitelisted claims present in the sources are not persisted
        assertNull(user.getIdpClaims().get("sub"));
        assertNull(user.getIdpClaims().get("email"));
    }

    @Test
    public void shouldOverwriteClaimsOnReLogin() throws IOException, TechnicalException {
        reset(identityProvider, userRepository);
        mockDefaultEnvironment();

        User user = mockUser();
        when(userRepository.findBySource(null, user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        // first login persists custom_id_token
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("custom_id_token"));
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        assertEquals("foobar", user.getIdpClaims().get("custom_id_token"));

        // second login with a different whitelist refreshes (overwrites, does not accumulate)
        when(identityProvider.getPersistedClaimsWhitelist()).thenReturn(Collections.singletonList("service_id"));
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        assertEquals(1, user.getIdpClaims().size());
        assertEquals("585252525", user.getIdpClaims().get("service_id"));
        assertNull(user.getIdpClaims().get("custom_id_token"));
    }

    private User mockUser() {
        User user = new User();
        user.setId("janedoe@example.com");
        user.setSource("oauth2");
        user.setSourceId("janedoe@example.com");
        user.setLastname("Doe");
        user.setFirstname("Jane");
        user.setEmail("janedoe@example.com");
        user.setPicture("http://example.com/janedoe/me.jpg");
        user.setOrganizationId(ORGANIZATION);
        return user;
    }

    @Test
    public void shouldCreateNewUser() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, roleService);

        mockDefaultEnvironment();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        verify(userRepository, times(1)).create(any(User.class));
    }

    @Test
    public void shouldCreateNewUserWithNullMappings() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, roleService);

        mockDefaultEnvironment();

        when(identityProvider.getRoleMappings()).thenReturn(null);
        when(identityProvider.getGroupMappings()).thenReturn(null);

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        verify(userRepository, times(1)).create(any(User.class));
    }

    @Test
    public void shouldCreateNewUserWithOpaqueAccessTokenAndNullMappings() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, roleService);

        mockDefaultEnvironment();

        when(identityProvider.getRoleMappings()).thenReturn(null);
        when(identityProvider.getGroupMappings()).thenReturn(null);

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/opaque_access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());

        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);
        verify(userRepository, times(1)).create(any(User.class));
    }

    @Test
    public void shouldCreateNewUserWithNoMatchingGroupsMappingFromUserInfo() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, membershipService);
        mockDefaultEnvironment();
        mockGroupsMapping();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn("oauth2");
        when(userRepository.findBySource("oauth2", "janedoe@example.com", ORGANIZATION)).thenReturn(Optional.empty());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body_no_matching.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, never()).addRoleToMemberOnReference(
            eq(EXECUTION_CONTEXT),
            any(MembershipService.MembershipReference.class),
            any(MembershipService.MembershipMember.class),
            any(MembershipService.MembershipRole.class)
        );
    }

    @Test
    public void shouldCreateNewUserWithGroupsMappingFromUserInfo() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        mockGroupsMapping();
        mockRolesMapping();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn(createdUser.getSource());
        when(userRepository.findBySource(createdUser.getSource(), createdUser.getSourceId(), ORGANIZATION)).thenReturn(Optional.empty());

        //mock group search and association
        when(groupService.findById(EXECUTION_CONTEXT, "Example group")).thenReturn(mockGroupEntity("group_id_1", "Example group"));
        when(groupService.findById(EXECUTION_CONTEXT, "soft user")).thenReturn(mockGroupEntity("group_id_2", "soft user"));
        when(groupService.findById(EXECUTION_CONTEXT, "Api consumer")).thenReturn(mockGroupEntity("group_id_4", "Api consumer"));

        // mock role search
        RoleEntity roleOrganizationAdmin = mockRoleEntity(RoleScope.ORGANIZATION, "ADMIN");
        RoleEntity roleOrganizationUser = mockRoleEntity(RoleScope.ORGANIZATION, "USER");
        RoleEntity roleEnvironmentAdmin = mockRoleEntity(RoleScope.ENVIRONMENT, "ADMIN");
        RoleEntity roleApiUser = mockRoleEntity(RoleScope.API, "USER");
        RoleEntity roleApplicationAdmin = mockRoleEntity(RoleScope.APPLICATION, "ADMIN");

        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "ADMIN", ORGANIZATION)).thenReturn(Optional.of(roleOrganizationAdmin));
        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "USER", ORGANIZATION)).thenReturn(Optional.of(roleOrganizationUser));
        when(roleService.findDefaultRoleByScopes(ORGANIZATION, RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)).thenReturn(
            Arrays.asList(roleApiUser, roleApplicationAdmin)
        );

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_1")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_2")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_4")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, ORGANIZATION)),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "ADMIN")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "USER"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_1")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_2")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(0)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_3")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_4")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, ORGANIZATION)),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "ADMIN")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "USER"))
            ),
            eq("oauth2")
        );
    }

    @Test
    public void shouldUpdateUserWithGroupMappingWithoutOverridingIfGroupDefined() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        mockGroupsMapping();
        mockRolesMapping();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn("oauth2");
        when(userRepository.findBySource("oauth2", "janedoe@example.com", ORGANIZATION)).thenReturn(Optional.empty());

        //mock group search and association
        when(groupService.findById(EXECUTION_CONTEXT, "Example group")).thenReturn(mockGroupEntity("group_id_1", "Example group"));
        when(groupService.findById(EXECUTION_CONTEXT, "soft user")).thenReturn(mockGroupEntity("group_id_2", "soft user"));
        when(groupService.findById(EXECUTION_CONTEXT, "Api consumer")).thenReturn(mockGroupEntity("group_id_4", "Api consumer"));

        // mock role search
        RoleEntity roleOrganizationAdmin = mockRoleEntity(RoleScope.ORGANIZATION, "ADMIN");
        RoleEntity roleOrganizationUser = mockRoleEntity(RoleScope.ORGANIZATION, "USER");
        RoleEntity roleEnvironmentAdmin = mockRoleEntity(RoleScope.ENVIRONMENT, "ADMIN");
        RoleEntity roleApiUser = mockRoleEntity(RoleScope.API, "USER");
        RoleEntity roleApplicationAdmin = mockRoleEntity(RoleScope.APPLICATION, "ADMIN");

        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "ADMIN", ORGANIZATION)).thenReturn(Optional.of(roleOrganizationAdmin));
        when(roleService.findByScopeAndName(RoleScope.ORGANIZATION, "USER", ORGANIZATION)).thenReturn(Optional.of(roleOrganizationUser));
        when(roleService.findDefaultRoleByScopes(ORGANIZATION, RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)).thenReturn(
            Arrays.asList(roleApiUser, roleApplicationAdmin)
        );

        Membership membership = new Membership();
        membership.setSource("oauth2");
        membership.setReferenceId("membershipId");
        membership.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        final HashSet<Membership> memberships = new HashSet<>();
        memberships.add(membership);
        when(
            membershipRepository.findByMemberIdAndMemberTypeAndReferenceType(
                "janedoe@example.com",
                io.gravitee.repository.management.model.MembershipMemberType.USER,
                io.gravitee.repository.management.model.MembershipReferenceType.GROUP
            )
        ).thenReturn(memberships);

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_1")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_2")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_4")),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, ORGANIZATION)),
                eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "ADMIN")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "USER"))
                ),
                eq("oauth2")
            )
        ).thenReturn(Collections.singletonList(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_1")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_2")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(0)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_3")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group_id_4")),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "ADMIN"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, ORGANIZATION)),
            eq(new MembershipService.MembershipMember("janedoe@example.com", null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "ADMIN")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "USER"))
            ),
            eq("oauth2")
        );

        verify(membershipService, times(1)).deleteReferenceMemberBySource(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("membershipId"),
            eq(MembershipMemberType.USER),
            eq("janedoe@example.com"),
            eq("oauth2")
        );
    }

    @Test
    public void shouldCreateNewUserWithGroupsMappingFromUserInfoWhenGroupIsNotFound() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        mockGroupsMapping();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn(createdUser.getSource());
        when(userRepository.findBySource(createdUser.getSource(), createdUser.getSourceId(), ORGANIZATION)).thenReturn(Optional.empty());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, never()).addRoleToMemberOnReference(
            eq(EXECUTION_CONTEXT),
            any(MembershipService.MembershipReference.class),
            any(MembershipService.MembershipMember.class),
            any(MembershipService.MembershipRole.class)
        );

        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ORGANIZATION);
        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ENVIRONMENT);
    }

    @Test
    public void shouldCreateNewUserWithGroupsMappingFromAccessTokenWhenGroupIsNotFound() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();

        GroupMappingEntity groupCondition1 = new GroupMappingEntity();
        groupCondition1.setCondition("{#jsonPath(#accessToken, '$.custom_access_token') == 'foobar'}");
        groupCondition1.setGroups(Collections.singletonList("Api consumer"));
        GroupMappingEntity groupCondition2 = new GroupMappingEntity();
        groupCondition2.setCondition("{#jsonPath(#accessToken, '$.custom_access_token') == 'unknown'}");
        groupCondition2.setGroups(Collections.singletonList("Api consumer"));

        when(identityProvider.getGroupMappings()).thenReturn(Arrays.asList(groupCondition1, groupCondition2));

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn(createdUser.getSource());
        when(userRepository.findBySource(createdUser.getSource(), createdUser.getSourceId(), ORGANIZATION)).thenReturn(Optional.empty());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, never()).addRoleToMemberOnReference(
            eq(EXECUTION_CONTEXT),
            any(MembershipService.MembershipReference.class),
            any(MembershipService.MembershipMember.class),
            any(MembershipService.MembershipRole.class)
        );

        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ORGANIZATION);
        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ENVIRONMENT);
        verify(groupService, times(1)).findById(EXECUTION_CONTEXT, "Api consumer");
    }

    @Test
    public void shouldCreateNewUserWithGroupsMappingFromIdTokenWhenGroupIsNotFound() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();

        GroupMappingEntity groupCondition1 = new GroupMappingEntity();
        groupCondition1.setCondition("{#jsonPath(#idToken, '$.custom_id_token') == 'foobar'}");
        groupCondition1.setGroups(Collections.singletonList("Api consumer"));
        GroupMappingEntity groupCondition2 = new GroupMappingEntity();
        groupCondition2.setCondition("{#jsonPath(#idToken, '$.custom_id_token') == 'unknown'}");
        groupCondition2.setGroups(Collections.singletonList("Api consumer"));

        when(identityProvider.getGroupMappings()).thenReturn(Arrays.asList(groupCondition1, groupCondition2));

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn(createdUser.getSource());
        when(userRepository.findBySource(createdUser.getSource(), createdUser.getSourceId(), ORGANIZATION)).thenReturn(Optional.empty());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        String accessToken = IOUtils.toString(read("/oauth2/jwt/access_token.jwt"), Charset.defaultCharset());
        String idToken = IOUtils.toString(read("/oauth2/jwt/id_token.jwt"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, accessToken, idToken);

        //verify group creations
        verify(membershipService, never()).addRoleToMemberOnReference(
            eq(EXECUTION_CONTEXT),
            any(MembershipService.MembershipReference.class),
            any(MembershipService.MembershipMember.class),
            any(MembershipService.MembershipRole.class)
        );

        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ORGANIZATION);
        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ENVIRONMENT);
        verify(groupService, times(1)).findById(EXECUTION_CONTEXT, "Api consumer");
    }

    @Test
    public void shouldCreateNewUserWithGroupsMappingFromIdTokenWhenGroupIsNull() throws IOException, TechnicalException {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        mockGroupsMapping();

        User createdUser = mockUser();
        when(userRepository.create(any(User.class))).thenReturn(createdUser);

        when(identityProvider.getId()).thenReturn(createdUser.getSource());
        when(userRepository.findBySource(createdUser.getSource(), createdUser.getSourceId(), ORGANIZATION)).thenReturn(Optional.empty());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        //verify group creations
        verify(membershipService, never()).addRoleToMemberOnReference(
            eq(EXECUTION_CONTEXT),
            any(MembershipService.MembershipReference.class),
            any(MembershipService.MembershipMember.class),
            any(MembershipService.MembershipRole.class)
        );

        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ORGANIZATION);
        verify(roleService, times(1)).findDefaultRoleByScopes(ORGANIZATION, RoleScope.ENVIRONMENT);
    }

    @Test
    public void shouldCreateUserWithGroupRolesWhenNoOrgDefaultRoles() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        // Group mapping
        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Group with roles"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));
        // No existing user
        when(userRepository.findBySource(any(), any(), eq(ORGANIZATION))).thenReturn(Optional.empty());
        when(identityProvider.getId()).thenReturn("oauth2");

        User createdUser = mockUser();
        when(userRepository.create(any())).thenReturn(createdUser);

        // Mock group with overrides
        GroupEntity group = new GroupEntity();
        group.setId("group-1");
        group.setRoles(Map.of(RoleScope.API, "API_OVERRIDE", RoleScope.APPLICATION, "APP_OVERRIDE"));
        when(groupService.findById(EXECUTION_CONTEXT, "Group with roles")).thenReturn(group);

        // No org default roles
        when(roleService.findDefaultRoleByScopes(eq(ORGANIZATION), any())).thenReturn(Collections.emptyList());
        // Membership update expectation
        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
                eq(new MembershipService.MembershipMember(createdUser.getId(), null, MembershipMemberType.USER)),
                argThat(
                    roles ->
                        roles.contains(new MembershipService.MembershipRole(RoleScope.API, "API_OVERRIDE")) &&
                        roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "APP_OVERRIDE"))
                ),
                eq("oauth2")
            )
        ).thenReturn(List.of(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);
        verify(membershipService).updateRolesToMemberOnReferenceBySource(any(), any(), any(), any(), any());
    }

    @Test
    public void shouldApplyGroupApiProductDefaultRoleOnGroupMapping() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Group with roles"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));
        when(userRepository.findBySource(any(), any(), eq(ORGANIZATION))).thenReturn(Optional.empty());
        when(identityProvider.getId()).thenReturn("oauth2");

        User createdUser = mockUser();
        when(userRepository.create(any())).thenReturn(createdUser);

        GroupEntity group = new GroupEntity();
        group.setId("group-1");
        group.setRoles(
            Map.of(RoleScope.API, "API_OVERRIDE", RoleScope.APPLICATION, "APP_OVERRIDE", RoleScope.API_PRODUCT, "PRODUCT_OVERRIDE")
        );
        when(groupService.findById(EXECUTION_CONTEXT, "Group with roles")).thenReturn(group);
        when(roleService.findDefaultRoleByScopes(eq(ORGANIZATION), any())).thenReturn(Collections.emptyList());
        when(membershipService.updateRolesToMemberOnReferenceBySource(any(), any(), any(), any(), any())).thenReturn(
            List.of(mockMemberEntity())
        );

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        verify(membershipService).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
            eq(new MembershipService.MembershipMember(createdUser.getId(), null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "API_OVERRIDE")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "APP_OVERRIDE")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API_PRODUCT, "PRODUCT_OVERRIDE"))
            ),
            eq("oauth2")
        );
    }

    @Test
    public void shouldNotAssignRolesWhenNoOrgOrGroupDefaultRoles() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService);
        mockDefaultEnvironment();
        // Group mapping
        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Group without roles"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));

        // No existing user
        when(userRepository.findBySource(any(), any(), eq(ORGANIZATION))).thenReturn(Optional.empty());
        when(identityProvider.getId()).thenReturn("oauth2");

        User createdUser = mockUser();
        when(userRepository.create(any())).thenReturn(createdUser);

        // Mock group with no roles
        GroupEntity group = new GroupEntity();
        group.setId("group-2");
        group.setRoles(Collections.emptyMap());
        when(groupService.findById(EXECUTION_CONTEXT, "Group without roles")).thenReturn(group);

        // No org default roles
        when(roleService.findDefaultRoleByScopes(eq(ORGANIZATION), any())).thenReturn(Collections.emptyList());

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        // No memberships should be created
        verify(membershipService, never()).updateRolesToMemberOnReferenceBySource(any(), any(), any(), any(), any());
    }

    private void mockDefaultEnvironment() {
        Map<String, String> userProfileMapping = new HashMap<>();
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.EMAIL, "email");
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.ID, "email");
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.SUB, "sub");
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.FIRSTNAME, "given_name");
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.LASTNAME, "family_name");
        userProfileMapping.put(SocialIdentityProviderEntity.UserProfile.PICTURE, "picture");
        when(identityProvider.getUserProfileMapping()).thenReturn(userProfileMapping);

        EnvironmentEntity defaultEnv = new EnvironmentEntity();
        defaultEnv.setId(ENVIRONMENT);
        when(environmentService.findByOrganization(ORGANIZATION)).thenReturn(List.of(defaultEnv));
    }

    private void mockGroupsMapping() {
        GroupMappingEntity condition1 = new GroupMappingEntity();
        condition1.setCondition(
            "{#jsonPath(#profile, '$.identity_provider_id') == 'idp_5' && #jsonPath(#profile, '$.job_id') != 'API_BREAKER'}"
        );
        condition1.setGroups(Arrays.asList("Example group", "soft user"));

        GroupMappingEntity condition2 = new GroupMappingEntity();
        condition2.setCondition("{#jsonPath(#profile, '$.identity_provider_id') == 'idp_6'}");
        condition2.setGroups(Collections.singletonList("Others"));

        GroupMappingEntity condition3 = new GroupMappingEntity();
        condition3.setCondition(
            "{#jsonPath(#profile, '$.job_id') != 'API_BREAKER'" +
                "&& #jsonPath(#accessToken, '$.custom_access_token') == 'foobar' " +
                "&& #jsonPath(#idToken, '$.custom_id_token') == 'foobar'}"
        );
        condition3.setGroups(Collections.singletonList("Api consumer"));

        when(identityProvider.getGroupMappings()).thenReturn(Arrays.asList(condition1, condition2, condition3));
    }

    private void mockRolesMapping() {
        final List<RoleMappingEntity> roleMappingList = getRoleMappingEntities();
        when(identityProvider.getRoleMappings()).thenReturn(roleMappingList);
    }

    private List<RoleMappingEntity> getRoleMappingEntities() {
        RoleMappingEntity role1 = new RoleMappingEntity();
        role1.setCondition(
            "{#jsonPath(#profile, '$.identity_provider_id') == 'idp_5' " +
                "&& #jsonPath(#profile, '$.job_id') != 'API_BREAKER' " +
                "&& #jsonPath(#accessToken, '$.custom_access_token') == 'foobar' " +
                "&& #jsonPath(#idToken, '$.custom_id_token') == 'foobar'}"
        );
        role1.setOrganizations(Collections.singletonList("ADMIN"));

        RoleMappingEntity role2 = new RoleMappingEntity();
        role2.setCondition("{#jsonPath(#profile, '$.identity_provider_id') == 'idp_6'}");
        role2.setOrganizations(Collections.singletonList("USER"));

        RoleMappingEntity role3 = new RoleMappingEntity();
        role3.setCondition(
            "{#jsonPath(#profile, '$.job_id') != 'API_BREAKER'" +
                "&& #jsonPath(#accessToken, '$.custom_access_token') == 'foobar' " +
                "&& #jsonPath(#idToken, '$.custom_id_token') == 'foobar'}"
        );
        role3.setOrganizations(Collections.singletonList("USER"));
        role3.setEnvironments(Collections.singletonMap(ENVIRONMENT, Collections.singletonList("USER")));
        final List<RoleMappingEntity> roleMappingList = Arrays.asList(role1, role2, role3);
        return roleMappingList;
    }

    private RoleEntity mockRoleEntity(RoleScope scope, String name) {
        RoleEntity role = new RoleEntity();
        role.setId(scope.name() + "_" + name);
        role.setScope(scope);
        role.setName(name);
        return role;
    }

    private GroupEntity mockGroupEntity(String id, String name) {
        GroupEntity groupEntity = new GroupEntity();
        groupEntity.setId(id);
        groupEntity.setName(name);
        return groupEntity;
    }

    private MemberEntity mockMemberEntity() {
        return mock(MemberEntity.class);
    }

    private InputStream read(String resource) throws IOException {
        return this.getClass().getResourceAsStream(resource);
    }

    @Test
    public void shouldPreserveManuallyAssignedGroupRoleWhenSyncingGroupMappingsFromIdp() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService, membershipRepository);
        mockDefaultEnvironment();

        when(identityProvider.isSyncMappings()).thenReturn(true);
        when(identityProvider.getId()).thenReturn("oauth2");
        when(identityProvider.getRoleMappings()).thenReturn(null);

        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Mapped group"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));

        User user = mockUser();
        when(userRepository.findBySource("oauth2", user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(user)).thenReturn(user);

        when(groupService.findById(EXECUTION_CONTEXT, "Mapped group")).thenReturn(mockGroupEntity("group-1", "Mapped group"));

        RoleEntity roleApiUser = mockRoleEntity(RoleScope.API, "USER");
        RoleEntity roleApiPrimaryOwner = mockRoleEntity(RoleScope.API, "PRIMARY_OWNER");
        RoleEntity roleApplicationUser = mockRoleEntity(RoleScope.APPLICATION, "USER");
        when(roleService.findDefaultRoleByScopes(ORGANIZATION, RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)).thenReturn(
            Arrays.asList(roleApiUser, roleApplicationUser)
        );
        when(roleService.findById(roleApiPrimaryOwner.getId())).thenReturn(roleApiPrimaryOwner);
        when(roleService.findById(roleApiUser.getId())).thenReturn(roleApiUser);

        // IdP previously synced API USER on the same scope the admin later promoted to PRIMARY_OWNER.
        Membership idpApiUserMembership = new Membership();
        idpApiUserMembership.setId("membership-idp-api-user");
        idpApiUserMembership.setSource("oauth2");
        idpApiUserMembership.setReferenceId("group-1");
        idpApiUserMembership.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        idpApiUserMembership.setRoleId(roleApiUser.getId());

        Membership idpApplicationMembership = new Membership();
        idpApplicationMembership.setId("membership-idp-application-user");
        idpApplicationMembership.setSource("oauth2");
        idpApplicationMembership.setReferenceId("group-1");
        idpApplicationMembership.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        idpApplicationMembership.setRoleId(roleApplicationUser.getId());

        Membership manualApiPrimaryOwnerMembership = new Membership();
        manualApiPrimaryOwnerMembership.setId("membership-manual-api-po");
        manualApiPrimaryOwnerMembership.setSource("system");
        manualApiPrimaryOwnerMembership.setReferenceId("group-1");
        manualApiPrimaryOwnerMembership.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        manualApiPrimaryOwnerMembership.setRoleId(roleApiPrimaryOwner.getId());

        when(
            membershipRepository.findByMemberIdAndMemberTypeAndReferenceType(
                user.getId(),
                io.gravitee.repository.management.model.MembershipMemberType.USER,
                io.gravitee.repository.management.model.MembershipReferenceType.GROUP
            )
        ).thenReturn(Set.of(idpApiUserMembership, idpApplicationMembership, manualApiPrimaryOwnerMembership));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
                eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
                any(),
                eq("oauth2")
            )
        ).thenReturn(List.of(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        verify(membershipService, never()).deleteReferenceMember(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("group-1"),
            eq(MembershipMemberType.USER),
            eq(user.getId())
        );
        verify(membershipService, times(2)).deleteReferenceMemberBySource(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("group-1"),
            eq(MembershipMemberType.USER),
            eq(user.getId()),
            eq("oauth2")
        );
        verify(membershipService).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
            eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.size() == 1 &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "USER")) &&
                    roles.stream().noneMatch(role -> role.getScope() == RoleScope.API)
            ),
            eq("oauth2")
        );
    }

    @Test
    public void shouldPreserveManualGroupRoleOnSameScopeWhenGroupNotInIdpMapping() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService, membershipRepository);
        mockDefaultEnvironment();

        when(identityProvider.isSyncMappings()).thenReturn(true);
        when(identityProvider.getId()).thenReturn("oauth2");
        when(identityProvider.getRoleMappings()).thenReturn(null);

        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Mapped group"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));

        User user = mockUser();
        when(userRepository.findBySource("oauth2", user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(user)).thenReturn(user);

        when(groupService.findById(EXECUTION_CONTEXT, "Mapped group")).thenReturn(mockGroupEntity("group-1", "Mapped group"));

        RoleEntity roleApiUser = mockRoleEntity(RoleScope.API, "USER");
        RoleEntity roleApiPrimaryOwner = mockRoleEntity(RoleScope.API, "PRIMARY_OWNER");
        RoleEntity roleApplicationUser = mockRoleEntity(RoleScope.APPLICATION, "USER");
        when(roleService.findDefaultRoleByScopes(ORGANIZATION, RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)).thenReturn(
            Arrays.asList(roleApiUser, roleApplicationUser)
        );
        when(roleService.findById(roleApiPrimaryOwner.getId())).thenReturn(roleApiPrimaryOwner);
        when(roleService.findById(roleApiUser.getId())).thenReturn(roleApiUser);

        // Legacy group: IdP and manual roles share API scope; this group is not in the current IdP mapping.
        Membership idpApiUserOnLegacyGroup = new Membership();
        idpApiUserOnLegacyGroup.setId("membership-legacy-idp-api-user");
        idpApiUserOnLegacyGroup.setSource("oauth2");
        idpApiUserOnLegacyGroup.setReferenceId("group-legacy");
        idpApiUserOnLegacyGroup.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        idpApiUserOnLegacyGroup.setRoleId(roleApiUser.getId());

        Membership manualApiPrimaryOwnerOnLegacyGroup = new Membership();
        manualApiPrimaryOwnerOnLegacyGroup.setId("membership-legacy-manual-api-po");
        manualApiPrimaryOwnerOnLegacyGroup.setSource("system");
        manualApiPrimaryOwnerOnLegacyGroup.setReferenceId("group-legacy");
        manualApiPrimaryOwnerOnLegacyGroup.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        manualApiPrimaryOwnerOnLegacyGroup.setRoleId(roleApiPrimaryOwner.getId());

        when(
            membershipRepository.findByMemberIdAndMemberTypeAndReferenceType(
                user.getId(),
                io.gravitee.repository.management.model.MembershipMemberType.USER,
                io.gravitee.repository.management.model.MembershipReferenceType.GROUP
            )
        ).thenReturn(Set.of(idpApiUserOnLegacyGroup, manualApiPrimaryOwnerOnLegacyGroup));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
                eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
                any(),
                eq("oauth2")
            )
        ).thenReturn(List.of(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        verify(membershipService, never()).deleteReferenceMember(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("group-legacy"),
            eq(MembershipMemberType.USER),
            eq(user.getId())
        );
        verify(membershipService).deleteReferenceMemberBySource(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("group-legacy"),
            eq(MembershipMemberType.USER),
            eq(user.getId()),
            eq("oauth2")
        );
        verify(membershipService, never()).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-legacy")),
            any(),
            any(),
            eq("oauth2")
        );
        verify(membershipService).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
            eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
            any(),
            eq("oauth2")
        );
    }

    @Test
    public void shouldSyncIdpGroupRolesWhenManualMembershipReferencesStaleRoleId() throws Exception {
        reset(identityProvider, userRepository, groupService, roleService, membershipService, membershipRepository);
        mockDefaultEnvironment();

        when(identityProvider.isSyncMappings()).thenReturn(true);
        when(identityProvider.getId()).thenReturn("oauth2");
        when(identityProvider.getRoleMappings()).thenReturn(null);

        GroupMappingEntity mapping = new GroupMappingEntity();
        mapping.setCondition("true");
        mapping.setGroups(List.of("Mapped group"));
        when(identityProvider.getGroupMappings()).thenReturn(List.of(mapping));

        User user = mockUser();
        when(userRepository.findBySource("oauth2", user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(user)).thenReturn(user);

        when(groupService.findById(EXECUTION_CONTEXT, "Mapped group")).thenReturn(mockGroupEntity("group-1", "Mapped group"));

        RoleEntity roleApiUser = mockRoleEntity(RoleScope.API, "USER");
        RoleEntity roleApplicationUser = mockRoleEntity(RoleScope.APPLICATION, "USER");
        when(roleService.findDefaultRoleByScopes(ORGANIZATION, RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)).thenReturn(
            Arrays.asList(roleApiUser, roleApplicationUser)
        );
        when(roleService.findById(roleApiUser.getId())).thenReturn(roleApiUser);
        when(roleService.findById(roleApplicationUser.getId())).thenReturn(roleApplicationUser);
        when(roleService.findById("stale-role-id")).thenThrow(new RoleNotFoundException("stale-role-id"));

        Membership staleManualMembership = new Membership();
        staleManualMembership.setId("membership-stale-manual");
        staleManualMembership.setSource("system");
        staleManualMembership.setReferenceId("group-1");
        staleManualMembership.setReferenceType(io.gravitee.repository.management.model.MembershipReferenceType.GROUP);
        staleManualMembership.setRoleId("stale-role-id");

        when(
            membershipRepository.findByMemberIdAndMemberTypeAndReferenceType(
                user.getId(),
                io.gravitee.repository.management.model.MembershipMemberType.USER,
                io.gravitee.repository.management.model.MembershipReferenceType.GROUP
            )
        ).thenReturn(Set.of(staleManualMembership));

        when(
            membershipService.updateRolesToMemberOnReferenceBySource(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
                eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
                any(),
                eq("oauth2")
            )
        ).thenReturn(List.of(mockMemberEntity()));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        verify(membershipService, never()).deleteReferenceMember(
            eq(EXECUTION_CONTEXT),
            eq(MembershipReferenceType.GROUP),
            eq("group-1"),
            eq(MembershipMemberType.USER),
            eq(user.getId())
        );
        verify(membershipService).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.GROUP, "group-1")),
            eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
            argThat(
                roles ->
                    roles.contains(new MembershipService.MembershipRole(RoleScope.API, "USER")) &&
                    roles.contains(new MembershipService.MembershipRole(RoleScope.APPLICATION, "USER"))
            ),
            eq("oauth2")
        );
    }

    @Test
    public void shouldOverrideAdminRolesWithIdpMappingsWhenSyncMappingsEnabled() throws Exception {
        reset(identityProvider, userRepository, roleService, membershipService);
        mockDefaultEnvironment();

        when(identityProvider.isSyncMappings()).thenReturn(true);
        when(identityProvider.getId()).thenReturn("oauth2");

        RoleMappingEntity roleMapping = new RoleMappingEntity();
        roleMapping.setCondition("true");
        roleMapping.setEnvironments(Map.of(ENVIRONMENT, List.of("USER")));
        when(identityProvider.getRoleMappings()).thenReturn(List.of(roleMapping));

        User user = mockUser();
        when(userRepository.findBySource("oauth2", user.getSourceId(), ORGANIZATION)).thenReturn(Optional.of(user));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.update(user)).thenReturn(user);

        RoleEntity userRole = mockRoleEntity(RoleScope.ENVIRONMENT, "USER");
        when(roleService.findByScopeAndName(RoleScope.ENVIRONMENT, "USER", ORGANIZATION)).thenReturn(Optional.of(userRole));

        String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
        userService.createOrUpdateUserFromSocialIdentityProvider(EXECUTION_CONTEXT, identityProvider, userInfo, null, null);

        verify(membershipService).updateRolesToMemberOnReferenceBySource(
            eq(EXECUTION_CONTEXT),
            eq(new MembershipService.MembershipReference(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT)),
            eq(new MembershipService.MembershipMember(user.getId(), null, MembershipMemberType.USER)),
            argThat(roles -> roles.contains(new MembershipService.MembershipRole(RoleScope.ENVIRONMENT, "USER"))),
            eq("oauth2")
        );
    }

    private User buildUser(String id) {
        User u = new User();
        u.setId(id);
        u.setOrganizationId(ORGANIZATION);
        u.setFirstname(null);
        u.setLastname(null);
        String email = id + "@example.com";
        u.setEmail(email);
        u.setSource("gravitee");
        u.setSourceId(email);
        u.setStatus(UserStatus.ACTIVE);
        u.setLoginCount(0L);
        Date fixedDate = new Date(1765179754234L);
        u.setCreatedAt(fixedDate);
        u.setUpdatedAt(fixedDate);
        return u;
    }

    private void mockPopulateUserFlagsNoop() {
        RoleEntity apiPoRole = new RoleEntity();
        apiPoRole.setId("api-po");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.API)).thenReturn(apiPoRole);
        RoleEntity appPoRole = new RoleEntity();
        appPoRole.setId("app-po");
        when(roleService.findPrimaryOwnerRoleByOrganization(ORGANIZATION, RoleScope.APPLICATION)).thenReturn(appPoRole);
        when(membershipService.getMembershipsByMemberAndReferenceAndRole(any(), anyString(), any(), anyString())).thenReturn(
            Collections.emptySet()
        );
        when(tokenService.findByUser(anyString())).thenReturn(Collections.emptyList());
    }

    @Test
    public void shouldSearchUsers_removeDuplicatesWithinPage_andPreserveOrder() throws TechnicalException {
        mockPopulateUserFlagsNoop();
        List<String> docs = Arrays.asList("u1", "u2", "u1", "u3");
        when(searchEngineService.search(eq(EXECUTION_CONTEXT), any())).thenReturn(
            new io.gravitee.rest.api.service.impl.search.SearchResult(docs, docs.size())
        );

        User u1 = buildUser("u1");
        User u2 = buildUser("u2");
        User u3 = buildUser("u3");
        when(userRepository.findByIds(anyCollection())).thenReturn(new HashSet<>(Arrays.asList(u1, u2, u3)));
        when(userMetadataService.findAllByUserId(anyString())).thenReturn(Collections.emptyList());

        var page = userService.search(EXECUTION_CONTEXT, "john", new io.gravitee.rest.api.model.common.PageableImpl(1, 10));

        List<UserEntity> content = page.getContent();
        assertEquals(3, content.size());
        assertEquals("u1", content.get(0).getId());
        assertEquals("u2", content.get(1).getId());
        assertEquals("u3", content.get(2).getId());

        UserEntity first = content.get(0);
        assertEquals(ORGANIZATION, first.getOrganizationId());
        assertEquals("u1@example.com", first.getEmail());
        assertEquals("gravitee", first.getSource());
        assertEquals("u1@example.com", first.getSourceId());
        assertEquals("ACTIVE", first.getStatus());
        assertEquals(0L, first.getLoginCount());
        assertEquals("u1@example.com", first.getDisplayName());
        assertNotNull(first.getCreatedAt());
        assertNotNull(first.getUpdatedAt());
        assertFalse(first.isPrimaryOwner());
        assertEquals(0, first.getNbActiveTokens());
    }

    @Test
    public void shouldSearchUsers_rankTextQueryByRelevance_butBrowseAlphabetically() throws TechnicalException {
        when(searchEngineService.search(eq(EXECUTION_CONTEXT), any())).thenReturn(
            new io.gravitee.rest.api.service.impl.search.SearchResult(Collections.emptyList(), 0)
        );

        userService.search(EXECUTION_CONTEXT, "jean", new io.gravitee.rest.api.model.common.PageableImpl(1, 20));
        userService.search(EXECUTION_CONTEXT, "", new io.gravitee.rest.api.model.common.PageableImpl(1, 20));

        ArgumentCaptor<io.gravitee.rest.api.service.search.query.Query> queryCaptor = ArgumentCaptor.forClass(
            io.gravitee.rest.api.service.search.query.Query.class
        );
        verify(searchEngineService, times(2)).search(eq(EXECUTION_CONTEXT), queryCaptor.capture());

        // Text query: no sort so the search engine ranks by relevance score (best matches first).
        assertNull(queryCaptor.getAllValues().get(0).getSort());
        // No search term (browse): keep the alphabetical (lastname/firstname) sort.
        assertNotNull(queryCaptor.getAllValues().get(1).getSort());
    }

    @Test
    public void shouldSearchUsers_returnConsistentResults_onRepeatedSameQuery() throws TechnicalException {
        mockPopulateUserFlagsNoop();
        List<String> docs = Arrays.asList("a", "b", "c");
        when(searchEngineService.search(eq(EXECUTION_CONTEXT), any())).thenReturn(
            new io.gravitee.rest.api.service.impl.search.SearchResult(docs, docs.size())
        );

        User a = buildUser("a");
        User b = buildUser("b");
        User c = buildUser("c");
        when(userRepository.findByIds(anyCollection())).thenReturn(new HashSet<>(Arrays.asList(a, b, c)));
        when(userMetadataService.findAllByUserId(anyString())).thenReturn(Collections.emptyList());

        var page1 = userService.search(EXECUTION_CONTEXT, "same-query", new io.gravitee.rest.api.model.common.PageableImpl(1, 3));
        var page2 = userService.search(EXECUTION_CONTEXT, "same-query", new io.gravitee.rest.api.model.common.PageableImpl(1, 3));

        assertEquals(page1.getTotalElements(), page2.getTotalElements());
        assertEquals(page1.getContent().size(), page2.getContent().size());
        for (int i = 0; i < page1.getContent().size(); i++) {
            assertEquals(page1.getContent().get(i).getId(), page2.getContent().get(i).getId());
        }

        UserEntity first = page1.getContent().get(0);
        assertEquals(ORGANIZATION, first.getOrganizationId());
        assertEquals("a@example.com", first.getEmail());
        assertEquals("gravitee", first.getSource());
        assertEquals("a@example.com", first.getSourceId());
        assertEquals("ACTIVE", first.getStatus());
        assertEquals(0L, first.getLoginCount());
        assertEquals("a@example.com", first.getDisplayName());
        assertNotNull(first.getCreatedAt());
        assertNotNull(first.getUpdatedAt());
        assertFalse(first.isPrimaryOwner());
        assertEquals(0, first.getNbActiveTokens());
    }

    @Test
    public void shouldSearchUsers_handleDuplicateAcrossPages_consistently() throws TechnicalException {
        mockPopulateUserFlagsNoop();
        List<String> docsPage1 = Arrays.asList("x1", "x2", "x3");
        List<String> docsPage2 = Arrays.asList("x3", "x4", "x5"); // overlap with page1 on x3

        User x1 = buildUser("x1");
        User x2 = buildUser("x2");
        User x3 = buildUser("x3");
        User x4 = buildUser("x4");
        User x5 = buildUser("x5");

        Map<String, User> registry = new HashMap<>();
        registry.put("x1", x1);
        registry.put("x2", x2);
        registry.put("x3", x3);
        registry.put("x4", x4);
        registry.put("x5", x5);
        when(userRepository.findByIds(anyCollection())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Collection<String> ids = (Collection<String>) invocation.getArgument(0);
            Set<User> result = new HashSet<>();
            if (ids != null) {
                for (String id : ids) {
                    User u = registry.get(id);
                    if (u != null) result.add(u);
                }
            }
            return result;
        });
        when(userMetadataService.findAllByUserId(anyString())).thenReturn(Collections.emptyList());

        when(searchEngineService.search(eq(EXECUTION_CONTEXT), any()))
            .thenReturn(new io.gravitee.rest.api.service.impl.search.SearchResult(docsPage1, 5L))
            .thenReturn(new io.gravitee.rest.api.service.impl.search.SearchResult(docsPage2, 5L));

        var page1 = userService.search(EXECUTION_CONTEXT, "overlap", new io.gravitee.rest.api.model.common.PageableImpl(1, 3));
        var page2 = userService.search(EXECUTION_CONTEXT, "overlap", new io.gravitee.rest.api.model.common.PageableImpl(2, 3));

        assertEquals(List.of("x1", "x2", "x3"), page1.getContent().stream().map(UserEntity::getId).toList());
        assertEquals(List.of("x3", "x4", "x5"), page2.getContent().stream().map(UserEntity::getId).toList());
    }

    // --- isServiceAccount tests ---

    @Test
    public void shouldSetIsServiceAccountToFalseWhenCreatingNormalUser() throws TechnicalException {
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(false);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(LAST_NAME);
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(
            environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
        ).thenReturn(1000);

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(userRepository).create(argThat(userToCreate -> Boolean.FALSE.equals(userToCreate.getIsServiceAccount())));
    }

    @Test
    public void shouldSetIsServiceAccountToTrueWhenCreatingServiceUser() throws TechnicalException {
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(LAST_NAME);
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(FIRST_NAME);
        when(user.getLastname()).thenReturn(LAST_NAME);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(userRepository).create(argThat(userToCreate -> Boolean.TRUE.equals(userToCreate.getIsServiceAccount())));
    }

    @Test
    public void shouldDeriveSourceIdFromEmailWhenServiceAccountHasNoLastname() throws TechnicalException {
        // sourceId is resolved as sourceId -> lastname -> email, so a service account with only an
        // email (the customer's original reproduction in APIM-14832) must never end up with a null sourceId
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(null);
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(null);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(userRepository).create(argThat(userToCreate -> EMAIL.equals(userToCreate.getSourceId())));
    }

    @Test
    public void shouldNotCreateServiceAccountWhenEmailDerivedSourceIdAlreadyExists() {
        // ticket step 3 (APIM-14832): a second service account created with the same email must be
        // rejected as a clean duplicate (InvalidUserException -> 400), not persisted with a colliding
        // sourceId that later blows up as a 500 - findBySource must catch it because sourceId is now
        // derived from email instead of being left null
        assertThrows(InvalidUserException.class, () -> {
            final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
            when(newPreRegisterUserEntity.isService()).thenReturn(true);
            when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
            when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
            when(newPreRegisterUserEntity.getLastname()).thenReturn(null);
            doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
            when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

            when(userRepository.findBySource("gravitee", EMAIL, ORGANIZATION)).thenReturn(Optional.of(new User()));

            userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);
        });
    }

    @Test
    public void shouldTrimDerivedSourceId() throws TechnicalException {
        // " sa " and "sa" must resolve to the same sourceId, otherwise they'd persist as distinct
        // accounts under the exact-match findBySource lookup (APIM-14832)
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        when(newPreRegisterUserEntity.getLastname()).thenReturn(" sa ");
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getFirstname()).thenReturn(null);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(userRepository).create(argThat(userToCreate -> "sa".equals(userToCreate.getSourceId())));
    }

    @Test
    public void shouldNotCreateServiceAccountWithNoDerivableSourceId() {
        // defence in depth: NewPreRegisterUserEntityValidator normally rejects this shape at the API boundary,
        // but the service layer itself must refuse to silently persist a blank sourceId if that invariant is
        // ever bypassed by a future caller - a corrupt null-sourceId write is the original APIM-14832 defect,
        // just one layer deeper, and would still 500 on the next create under the unique-index constraint
        assertThrows(InvalidUserException.class, () -> {
            final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
            when(newPreRegisterUserEntity.isService()).thenReturn(true);
            when(newPreRegisterUserEntity.getEmail()).thenReturn(null);
            when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
            when(newPreRegisterUserEntity.getLastname()).thenReturn(null);
            when(newPreRegisterUserEntity.getSourceId()).thenReturn(null);

            userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);
        });
    }

    @Test
    public void shouldNormalizeBlankFirstnameToNullForServiceAccount() throws TechnicalException {
        // the validator allows a blank ("") firstname on a service account, not just a null one - it must
        // still be persisted as null, since a non-null firstname on a service account is what the rule
        // that rejects an explicit firstname exists to prevent (APIM-14832)
        final NewPreRegisterUserEntity newPreRegisterUserEntity = mock(NewPreRegisterUserEntity.class);
        when(newPreRegisterUserEntity.isService()).thenReturn(true);
        when(newPreRegisterUserEntity.getEmail()).thenReturn(EMAIL);
        when(newPreRegisterUserEntity.getSource()).thenReturn("gravitee");
        doCallRealMethod().when(newPreRegisterUserEntity).setFirstname(any());
        when(newPreRegisterUserEntity.getFirstname()).thenCallRealMethod();
        newPreRegisterUserEntity.setFirstname("");
        doCallRealMethod().when(newPreRegisterUserEntity).setSourceId(any());
        when(newPreRegisterUserEntity.getSourceId()).thenCallRealMethod();

        when(organizationService.findById(ORGANIZATION)).thenReturn(new OrganizationEntity());
        mockDefaultEnvironment();

        when(user.getId()).thenReturn(USER_NAME);
        when(user.getEmail()).thenReturn(EMAIL);
        when(user.getPassword()).thenReturn(PASSWORD);
        when(user.getCreatedAt()).thenReturn(date);
        when(user.getUpdatedAt()).thenReturn(date);
        when(user.getOrganizationId()).thenReturn(ORGANIZATION);
        when(userRepository.create(any(User.class))).thenReturn(user);
        RoleEntity roleEnv = mock(RoleEntity.class);
        when(roleEnv.getScope()).thenReturn(RoleScope.ENVIRONMENT);
        when(roleEnv.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleEnv)));
        RoleEntity roleOrg = mock(RoleEntity.class);
        when(roleOrg.getScope()).thenReturn(RoleScope.ORGANIZATION);
        when(roleOrg.getName()).thenReturn("USER");
        when(
            membershipService.getRoles(MembershipReferenceType.ORGANIZATION, ORGANIZATION, MembershipMemberType.USER, user.getId())
        ).thenReturn(new HashSet<>(List.of(roleOrg)));

        userService.create(EXECUTION_CONTEXT, newPreRegisterUserEntity);

        verify(userRepository).create(argThat(userToCreate -> userToCreate.getFirstname() == null));
    }

    @Test
    public void should_invalidate_the_access_of_a_user_whose_status_changes() throws TechnicalException {
        User existingUser = new User();
        existingUser.setId(USER_NAME);
        existingUser.setOrganizationId(ORGANIZATION);
        existingUser.setStatus(UserStatus.ACTIVE);
        when(userRepository.findById(USER_NAME)).thenReturn(of(existingUser));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        UpdateUserEntity updateUserEntity = new UpdateUserEntity();
        updateUserEntity.setStatus(UserStatus.ARCHIVED.name());

        userService.update(EXECUTION_CONTEXT, USER_NAME, updateUserEntity);

        // Once the change is saved, or a read in between caches the old state again.
        var inOrder = inOrder(userRepository, userAccessGuard);
        inOrder.verify(userRepository).update(any(User.class));
        inOrder.verify(userAccessGuard).invalidate(ORGANIZATION, USER_NAME);
    }

    @Test
    public void should_not_invalidate_the_access_of_a_user_whose_status_is_unchanged() throws TechnicalException {
        User existingUser = new User();
        existingUser.setId(USER_NAME);
        existingUser.setOrganizationId(ORGANIZATION);
        existingUser.setStatus(UserStatus.ACTIVE);
        when(userRepository.findById(USER_NAME)).thenReturn(of(existingUser));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());
        UpdateUserEntity updateUserEntity = new UpdateUserEntity();
        updateUserEntity.setFirstname("Jane");

        userService.update(EXECUTION_CONTEXT, USER_NAME, updateUserEntity);

        verify(userAccessGuard, never()).invalidate(any(), any());
    }

    @Test
    public void shouldUpdateServiceAccountStatus() throws TechnicalException {
        User existingUser = new User();
        existingUser.setId(USER_NAME);
        existingUser.setOrganizationId(ORGANIZATION);
        existingUser.setIsServiceAccount(false);

        when(userRepository.findById(USER_NAME)).thenReturn(of(existingUser));
        when(userRepository.update(any(User.class))).thenAnswer(returnsFirstArg());

        userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, true);

        verify(userRepository).update(
            argThat(updatedUser -> Boolean.TRUE.equals(updatedUser.getIsServiceAccount()) && updatedUser.getUpdatedAt() != null)
        );
    }

    @Test
    public void should_hold_a_suspended_service_account_turned_into_a_person_to_the_license_user_limit() throws TechnicalException {
        User serviceAccount = new User();
        serviceAccount.setId(USER_NAME);
        serviceAccount.setOrganizationId(ORGANIZATION);
        serviceAccount.setSource("gravitee");
        serviceAccount.setStatus(UserStatus.SUSPENDED);
        serviceAccount.setIsServiceAccount(true);
        when(userRepository.findById(USER_NAME)).thenReturn(of(serviceAccount));
        doThrow(new UserLimitReachedException(3)).when(userLimitDomainService).ensureCanCreate(ORGANIZATION);

        assertThrows(UserLimitReachedException.class, () -> userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, false));
        verify(userRepository, never()).update(any(User.class));
    }

    @Test
    public void shouldNotUpdateServiceAccountStatusWhenUserNotFound() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            when(userRepository.findById(USER_NAME)).thenReturn(empty());

            userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, true);
        });
    }

    @Test
    public void shouldNotUpdateServiceAccountStatusWhenUserInDifferentOrganization() throws TechnicalException {
        assertThrows(UserNotFoundException.class, () -> {
            User existingUser = new User();
            existingUser.setId(USER_NAME);
            existingUser.setOrganizationId("other-org");

            when(userRepository.findById(USER_NAME)).thenReturn(of(existingUser));

            userService.updateServiceAccountStatus(EXECUTION_CONTEXT, USER_NAME, true);
        });
    }

    @Nested
    class UpdateUserRoles {

        private static final String CALLER_ID = "caller";
        private static final String ADMIN_ROLE_ID = "admin-role";
        private static final String USER_ROLE_ID = "user-role";

        private final RoleEntity adminRole = role(
            ADMIN_ROLE_ID,
            "ADMIN",
            Map.of("USER", "CRUD".toCharArray(), "ROLE", "CRUD".toCharArray())
        );
        private final RoleEntity userRole = role(USER_ROLE_ID, "USER", Map.of("USER", "R".toCharArray()));

        @BeforeEach
        void setUp() throws TechnicalException {
            User target = new User();
            target.setId(USER_NAME);
            target.setOrganizationId(ORGANIZATION);
            when(userRepository.findById(USER_NAME)).thenReturn(of(target));
            when(roleService.findById(ADMIN_ROLE_ID)).thenReturn(adminRole);
            when(roleService.findById(USER_ROLE_ID)).thenReturn(userRole);
        }

        @AfterEach
        void tearDown() {
            SecurityContextHolder.clearContext();
        }

        @Test
        void should_forbid_granting_a_role_with_permissions_the_caller_does_not_hold() {
            authenticateCaller();
            givenTargetMemberWithRoles(userRole);
            givenCallerPermissions(Map.of("USER", "RU".toCharArray()));

            assertThrows(ForbiddenAccessException.class, () ->
                userService.updateUserRoles(
                    EXECUTION_CONTEXT,
                    USER_NAME,
                    MembershipReferenceType.ORGANIZATION,
                    ORGANIZATION,
                    new ArrayList<>(List.of(ADMIN_ROLE_ID))
                )
            );

            verify(membershipService, never()).removeRole(any(), any(), any(), any(), any());
            verify(membershipService, never()).addRoleToMemberOnReference(any(), any(), any(), any());
        }

        @Test
        void should_grant_a_role_whose_permissions_the_caller_holds() {
            authenticateCaller();
            givenTargetMemberWithRoles();
            givenCallerPermissions(Map.of("USER", "RU".toCharArray()));

            userService.updateUserRoles(
                EXECUTION_CONTEXT,
                USER_NAME,
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                new ArrayList<>(List.of(USER_ROLE_ID))
            );

            verify(membershipService).addRoleToMemberOnReference(
                eq(EXECUTION_CONTEXT),
                eq(new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, ORGANIZATION)),
                eq(new MembershipService.MembershipMember(USER_NAME, null, MembershipMemberType.USER)),
                eq(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "USER"))
            );
        }

        @Test
        void should_grant_any_role_when_the_caller_is_organization_admin() {
            authenticateCaller("ORGANIZATION:ADMIN");
            givenTargetMemberWithRoles(userRole);

            userService.updateUserRoles(
                EXECUTION_CONTEXT,
                USER_NAME,
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                new ArrayList<>(List.of(ADMIN_ROLE_ID))
            );

            verify(membershipService).removeRole(
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                MembershipMemberType.USER,
                USER_NAME,
                USER_ROLE_ID
            );
            verify(membershipService).addRoleToMemberOnReference(
                eq(EXECUTION_CONTEXT),
                any(),
                any(),
                eq(new MembershipService.MembershipRole(RoleScope.ORGANIZATION, "ADMIN"))
            );
        }

        @Test
        void should_keep_a_role_the_user_already_holds_without_checking_the_caller() {
            authenticateCaller();
            givenTargetMemberWithRoles(adminRole);

            userService.updateUserRoles(
                EXECUTION_CONTEXT,
                USER_NAME,
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                new ArrayList<>(List.of(ADMIN_ROLE_ID))
            );

            verify(membershipService, never()).removeRole(any(), any(), any(), any(), any());
            verify(membershipService, never()).addRoleToMemberOnReference(any(), any(), any(), any());
            verify(membershipService, never()).getUserMemberPermissions(any(), any(), any(), any());
        }

        @Test
        void should_forbid_removing_a_role_with_permissions_the_caller_does_not_hold() {
            authenticateCaller();
            givenTargetMemberWithRoles(adminRole, userRole);
            givenCallerPermissions(Map.of("USER", "RU".toCharArray()));

            assertThrows(ForbiddenAccessException.class, () ->
                userService.updateUserRoles(
                    EXECUTION_CONTEXT,
                    USER_NAME,
                    MembershipReferenceType.ORGANIZATION,
                    ORGANIZATION,
                    new ArrayList<>(List.of(USER_ROLE_ID))
                )
            );

            verify(membershipService, never()).removeRole(any(), any(), any(), any(), any());
        }

        @Test
        void should_remove_a_role_whose_permissions_the_caller_holds() {
            authenticateCaller();
            givenTargetMemberWithRoles(userRole);
            givenCallerPermissions(Map.of("USER", "RU".toCharArray()));

            userService.updateUserRoles(
                EXECUTION_CONTEXT,
                USER_NAME,
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                new ArrayList<>()
            );

            verify(membershipService).removeRole(
                MembershipReferenceType.ORGANIZATION,
                ORGANIZATION,
                MembershipMemberType.USER,
                USER_NAME,
                USER_ROLE_ID
            );
        }

        @Test
        void should_forbid_granting_an_environment_role_when_the_caller_only_holds_its_permissions_on_the_organization() {
            authenticateCaller();
            RoleEntity environmentRole = role("env-role", "USER", Map.of("USER", "R".toCharArray()));
            environmentRole.setScope(RoleScope.ENVIRONMENT);
            when(roleService.findById("env-role")).thenReturn(environmentRole);
            givenCallerPermissions(Map.of("USER", "RU".toCharArray()));
            when(
                membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.ENVIRONMENT, ENVIRONMENT, CALLER_ID)
            ).thenReturn(Map.of());

            assertThrows(ForbiddenAccessException.class, () ->
                userService.updateUserRoles(
                    EXECUTION_CONTEXT,
                    USER_NAME,
                    MembershipReferenceType.ENVIRONMENT,
                    ENVIRONMENT,
                    new ArrayList<>(List.of("env-role"))
                )
            );

            verify(membershipService, never()).addRoleToMemberOnReference(any(), any(), any(), any());
        }

        private void authenticateCaller(String... authorities) {
            var principal = new UserDetails(CALLER_ID, "", Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList());
            SecurityContextHolder.setContext(
                new SecurityContextImpl(new UsernamePasswordAuthenticationToken(principal, "", principal.getAuthorities()))
            );
        }

        private void givenTargetMemberWithRoles(RoleEntity... roles) {
            MemberEntity member = new MemberEntity();
            member.setRoles(List.of(roles));
            when(
                membershipService.getUserMember(EXECUTION_CONTEXT, MembershipReferenceType.ORGANIZATION, ORGANIZATION, USER_NAME)
            ).thenReturn(member);
        }

        private void givenCallerPermissions(Map<String, char[]> permissions) {
            when(
                membershipService.getUserMemberPermissions(EXECUTION_CONTEXT, MembershipReferenceType.ORGANIZATION, ORGANIZATION, CALLER_ID)
            ).thenReturn(permissions);
        }

        private static RoleEntity role(String id, String name, Map<String, char[]> permissions) {
            RoleEntity role = new RoleEntity();
            role.setId(id);
            role.setName(name);
            role.setScope(RoleScope.ORGANIZATION);
            role.setPermissions(permissions);
            return role;
        }
    }

    @Nested
    class GroupMappingExpressions {

        private static final String PROFILE_GROUPS = "{#jsonPath(#profile, '$.groups')}";
        private static final String OTHER_ENVIRONMENT = "other-environment";
        private static final ExecutionContext ORGANIZATION_CONTEXT = new ExecutionContext(ORGANIZATION);

        @BeforeEach
        void setUp() throws TechnicalException {
            reset(identityProvider, userRepository, groupService, roleService, membershipService);
            mockDefaultEnvironment();
            when(identityProvider.getId()).thenReturn("oauth2");
            when(userRepository.findBySource(any(), any(), eq(ORGANIZATION))).thenReturn(Optional.empty());
            when(userRepository.create(any())).thenReturn(mockUser());
            when(roleService.findDefaultRoleByScopes(eq(ORGANIZATION), any())).thenReturn(Collections.emptyList());
        }

        @Test
        void should_map_user_to_the_existing_groups_named_by_the_expression() throws Exception {
            givenGroups(
                ENVIRONMENT,
                group("group-admin", "platform-admin"),
                group("group-reviewer", "api-reviewer"),
                group("group-other", "other")
            );

            Set<String> mappedGroupIds = login(mapping("true", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin", "group-reviewer"), mappedGroupIds);
        }

        @Test
        void should_ignore_names_matching_no_existing_group() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"));

            Set<String> mappedGroupIds = login(mapping("true", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin"), mappedGroupIds);
        }

        @Test
        void should_skip_groups_without_a_name() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"), group("group-nameless", null));

            Set<String> mappedGroupIds = login(mapping("true", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin"), mappedGroupIds);
        }

        @Test
        void should_map_an_expression_surrounded_by_spaces() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"), group("group-reviewer", "api-reviewer"));

            Set<String> mappedGroupIds = login(mapping("true", " " + PROFILE_GROUPS + " "));

            assertEquals(Set.of("group-admin", "group-reviewer"), mappedGroupIds);
        }

        @Test
        void should_map_a_single_valued_claim() throws Exception {
            givenGroups(ENVIRONMENT, group("group-friendly", "API_FRIENDLY_USER"));

            Set<String> mappedGroupIds = login(mapping("true", "{#jsonPath(#profile, '$.job_id')}"));

            assertEquals(Set.of("group-friendly"), mappedGroupIds);
        }

        @Test
        void should_map_an_expression_written_with_a_space_after_the_brace() throws Exception {
            givenGroups(ENVIRONMENT, group("group-friendly", "API_FRIENDLY_USER"));

            Set<String> mappedGroupIds = login(mapping("true", "{ #jsonPath(#profile, '$.job_id')}"));

            assertEquals(Set.of("group-friendly"), mappedGroupIds);
        }

        @Test
        void should_map_a_claim_of_the_id_token() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "id-token-admin"));
            String idToken = JWT.create()
                .withSubject("janedoe@example.com")
                .withClaim("groups", List.of("id-token-admin"))
                .sign(Algorithm.HMAC256(JWT_SECRET));

            Set<String> mappedGroupIds = login(EXECUTION_CONTEXT, idToken, mapping("true", "{#jsonPath(#idToken, '$.groups')}"));

            assertEquals(Set.of("group-admin"), mappedGroupIds);
        }

        @Test
        void should_keep_static_group_ids_next_to_expressions() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"));
            when(groupService.findById(EXECUTION_CONTEXT, "static-group")).thenReturn(groupEntity("static-group"));

            Set<String> mappedGroupIds = login(mapping("true", "static-group", PROFILE_GROUPS));

            assertEquals(Set.of("static-group", "group-admin"), mappedGroupIds);
        }

        @Test
        void should_map_the_union_of_several_expressions_of_one_mapping() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"), group("group-friendly", "API_FRIENDLY_USER"));

            Set<String> mappedGroupIds = login(mapping("true", "{#jsonPath(#profile, '$.job_id')}", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin", "group-friendly"), mappedGroupIds);
        }

        @Test
        void should_load_groups_once_for_all_expressions() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"), group("group-friendly", "API_FRIENDLY_USER"));

            Set<String> mappedGroupIds = login(mapping("true", PROFILE_GROUPS), mapping("true", "{#jsonPath(#profile, '$.job_id')}"));

            assertEquals(Set.of("group-admin", "group-friendly"), mappedGroupIds);
            verify(groupService, times(1)).findAllByEnvironment(ENVIRONMENT);
        }

        @Test
        void should_not_load_groups_without_expression() throws Exception {
            when(groupService.findById(EXECUTION_CONTEXT, "static-group")).thenReturn(groupEntity("static-group"));

            Set<String> mappedGroupIds = login(mapping("true", "static-group"));

            assertEquals(Set.of("static-group"), mappedGroupIds);
            verify(groupService, never()).findAllByEnvironment(any());
        }

        @Test
        void should_not_evaluate_the_expression_when_the_condition_does_not_match() throws Exception {
            Set<String> mappedGroupIds = login(mapping("false", PROFILE_GROUPS));

            assertEquals(Set.of(), mappedGroupIds);
            verify(groupService, never()).findAllByEnvironment(any());
        }

        @Test
        void should_still_log_the_user_in_when_the_claim_is_missing() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"));
            when(groupService.findById(EXECUTION_CONTEXT, "static-group")).thenReturn(groupEntity("static-group"));

            Set<String> mappedGroupIds = login(
                mapping("true", "{#jsonPath(#profile, '$.realm_access.roles')}"),
                mapping("true", "static-group")
            );

            assertEquals(Set.of("static-group"), mappedGroupIds);
            verify(groupService, never()).findById(any(), contains("{#"));
        }

        @Test
        void should_still_log_the_user_in_when_the_expression_is_invalid() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"));

            Set<String> mappedGroupIds = login(mapping("true", "{#jsonPath(#profile, '$.groups'}"));

            assertEquals(Set.of(), mappedGroupIds);
            verify(groupService, never()).findById(any(), contains("{#"));
        }

        @Test
        void should_only_match_groups_of_the_login_environment() throws Exception {
            givenGroups(ENVIRONMENT, group("group-admin", "platform-admin"));
            givenGroups(OTHER_ENVIRONMENT, group("other-environment-admin", "platform-admin"));

            Set<String> mappedGroupIds = login(mapping("true", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin"), mappedGroupIds);
            verify(groupService, never()).findAllByEnvironment(OTHER_ENVIRONMENT);
        }

        @Test
        void should_match_groups_of_every_environment_when_the_login_has_no_environment() throws Exception {
            EnvironmentEntity otherEnvironment = new EnvironmentEntity();
            otherEnvironment.setId(OTHER_ENVIRONMENT);
            EnvironmentEntity defaultEnvironment = new EnvironmentEntity();
            defaultEnvironment.setId(ENVIRONMENT);
            when(environmentService.findByOrganization(ORGANIZATION)).thenReturn(List.of(defaultEnvironment, otherEnvironment));
            givenGroups(ORGANIZATION_CONTEXT, ENVIRONMENT, group("group-admin", "platform-admin"));
            givenGroups(ORGANIZATION_CONTEXT, OTHER_ENVIRONMENT, group("other-environment-admin", "platform-admin"));

            Set<String> mappedGroupIds = login(ORGANIZATION_CONTEXT, null, mapping("true", PROFILE_GROUPS));

            assertEquals(Set.of("group-admin", "other-environment-admin"), mappedGroupIds);
        }

        private void givenGroups(String environmentId, Group... groups) {
            givenGroups(EXECUTION_CONTEXT, environmentId, groups);
        }

        private void givenGroups(ExecutionContext executionContext, String environmentId, Group... groups) {
            when(groupService.findAllByEnvironment(environmentId)).thenReturn(Set.of(groups));
            for (Group group : groups) {
                when(groupService.findById(executionContext, group.getId())).thenReturn(groupEntity(group.getId()));
            }
        }

        private Group group(String id, String name) {
            return Group.builder().id(id).name(name).build();
        }

        private GroupEntity groupEntity(String id) {
            GroupEntity group = new GroupEntity();
            group.setId(id);
            group.setRoles(Map.of(RoleScope.API, "USER"));
            return group;
        }

        private GroupMappingEntity mapping(String condition, String... groups) {
            GroupMappingEntity mapping = new GroupMappingEntity();
            mapping.setCondition(condition);
            mapping.setGroups(List.of(groups));
            return mapping;
        }

        private Set<String> login(GroupMappingEntity... mappings) throws IOException {
            return login(EXECUTION_CONTEXT, null, mappings);
        }

        private Set<String> login(ExecutionContext executionContext, String idToken, GroupMappingEntity... mappings) throws IOException {
            when(identityProvider.getGroupMappings()).thenReturn(List.of(mappings));

            String userInfo = IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset());
            userService.createOrUpdateUserFromSocialIdentityProvider(executionContext, identityProvider, userInfo, null, idToken);

            ArgumentCaptor<MembershipService.MembershipReference> references = ArgumentCaptor.forClass(
                MembershipService.MembershipReference.class
            );
            verify(membershipService, atLeast(0)).updateRolesToMemberOnReferenceBySource(any(), references.capture(), any(), any(), any());
            return references
                .getAllValues()
                .stream()
                .filter(reference -> reference.getType() == MembershipReferenceType.GROUP)
                .map(MembershipService.MembershipReference::getId)
                .collect(Collectors.toSet());
        }
    }
}
