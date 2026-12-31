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

import static io.gravitee.repository.management.model.ApiKeyMode.SHARED;
import static io.gravitee.repository.management.model.Application.METADATA_CLIENT_ID;
import static io.gravitee.repository.management.model.Application.METADATA_REGISTRATION_PAYLOAD;
import static io.gravitee.rest.api.model.ApiKeyMode.UNSPECIFIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.same;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import inmemory.ClientCertificateCrudServiceInMemory;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService.CertificateInfo;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationImagesDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.ClientCertificateValidationDomainServiceImpl;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.model.ApiKeyMode;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PlanSecurityType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.UpdateApplicationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.application.AgentSettings;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.configuration.application.ApplicationGrantTypeEntity;
import io.gravitee.rest.api.model.configuration.application.ApplicationTypeEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.settings.Enabled;
import io.gravitee.rest.api.model.settings.UserGroup;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.configuration.application.ClientRegistrationService;
import io.gravitee.rest.api.service.converter.ApplicationConverter;
import io.gravitee.rest.api.service.exceptions.AgentNameImmutableException;
import io.gravitee.rest.api.service.exceptions.AgentSettingsRequiredException;
import io.gravitee.rest.api.service.exceptions.ApplicationClientIdException;
import io.gravitee.rest.api.service.exceptions.ApplicationGrantTypesNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ClientIdAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationApiKeyModeException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationTypeException;
import io.gravitee.rest.api.service.exceptions.ReservedClientIdPrefixException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.configuration.application.registration.client.register.ClientRegistrationResponse;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import jakarta.ws.rs.BadRequestException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import joptsimple.internal.Strings;
import org.assertj.core.api.Assertions;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.internal.util.collections.Sets;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApplicationService_UpdateTest {

    private static final String APPLICATION_ID = "id-app";
    private static final String APPLICATION_NAME = "myApplication";
    private static final String USER_NAME = "myUser";
    private static final String CLIENT_ID = "myClientId";
    private static final String NEW_APPLICATION_NAME = "newApplication";

    @InjectMocks
    private ApplicationServiceImpl applicationService = new ApplicationServiceImpl();

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private RoleService roleService;

    @Mock
    private UserService userService;

    @Mock
    private UpdateApplicationEntity updateApplication;

    @Mock
    private Application existingApplication;

    @Mock
    private AuditService auditService;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private ClientRegistrationService clientRegistrationService;

    @Mock
    private ApplicationConverter applicationConverter;

    @Mock
    private ApplicationTypeService applicationTypeService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private ConfigService configService;

    @Mock
    private GroupService groupService;

    @Mock
    private io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService clientCertificateCrudService;

    @Mock
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Mock
    private ClientCertificateValidationDomainService clientCertificateValidationDomainService;

    @Mock
    private MtlsSubscriptionSyncDomainService applicationCertificatesUpdateDomainService;

    @Spy
    private ValidateApplicationImagesDomainService validateApplicationImagesDomainService =
        new ValidateApplicationImagesDomainServiceImpl();

    private static final CertificateInfo VALID_CERT_INFO = new CertificateInfo(new Date(), "CN=unit-tests", "CN=unit-tests", "SHA256:abc");

    @BeforeEach
    public void setUp() {
        lenient().when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenReturn(VALID_CERT_INFO);
        lenient()
            .when(clientCertificateValidationDomainService.validate(any()))
            .thenAnswer(invocation -> new CertificateInfo(new Date(), "CN=test", "CN=issuer", "fp:" + invocation.getArgument(0)));
        lenient()
            .when(groupService.retainGroupsTheCallerMayAssign(any(), any(), any(), any()))
            .thenAnswer(invocation -> invocation.getArgument(2));
    }

    @Test
    public void shouldUpdate() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());

        // 'Shared API KEY' setting is enabled, allows to update to SHARED mode
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        ConsoleConfigEntity config = getConsoleConfigEntity(true);

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        lenient().when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1", "group2"));

        final Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updatedApplication.getGroups()).thenReturn(Set.of("group1", "group2"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(applicationRepository.update(any())).thenReturn(updatedApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.update(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            updateApplication
        );

        verify(applicationRepository).update(
            argThat(application -> APPLICATION_NAME.equals(application.getName()) && application.getUpdatedAt() != null)
        );

        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());
    }

    @Test
    public void should_invalidate_permission_cache_when_application_groups_change() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        lenient().when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getGroups()).thenReturn(Set.of());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("APPLICATION_SUPPORT"));

        Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updatedApplication.getGroups()).thenReturn(Set.of("APPLICATION_SUPPORT"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(applicationRepository.update(any())).thenReturn(updatedApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(membershipService).invalidatePermissionCacheForReferenceAndSendCommand(
            eq(MembershipReferenceType.APPLICATION.name()),
            eq(APPLICATION_ID),
            any()
        );
    }

    @Test
    public void should_not_invalidate_permission_cache_when_application_groups_unchanged() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        lenient().when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getGroups()).thenReturn(Set.of("APPLICATION_SUPPORT"));

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("APPLICATION_SUPPORT"));

        Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updatedApplication.getGroups()).thenReturn(Set.of("APPLICATION_SUPPORT"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(applicationRepository.update(any())).thenReturn(updatedApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(membershipService, never()).invalidatePermissionCacheForReferenceAndSendCommand(any(), any(), any());
    }

    @Test
    public void shouldRefuseToRenameAnAgentApplication() throws TechnicalException {
        // The name is shared with the agent identity and set at provisioning: a rename must be refused, not
        // silently dropped.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", CLIENT_ID));

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getMetadata()).thenReturn(Map.of("agent_entity_id", "agent.support"));

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn("A brand new name");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        assertThrows(AgentNameImmutableException.class, () ->
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        );
        verify(applicationRepository, never()).update(any());
    }

    @Test
    public void shouldUpdateAgentApplicationKeepingTheStoredAgentLink() throws TechnicalException {
        // An AGENT application updates with agent settings, without client registration (the DCR branch would
        // throw here), and the agent link is server-authoritative: a payload claiming another agent is ignored.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.other", CLIENT_ID));

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        ConsoleConfigEntity config = getConsoleConfigEntity(true);

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        lenient().when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getMetadata()).thenReturn(Map.of("agent_entity_id", "agent.support"));

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("Acts for an agent");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        final Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(updatedApplication.getGroups()).thenReturn(Set.of("group1"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(applicationRepository.update(any())).thenReturn(updatedApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.update(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            updateApplication
        );

        assertNotNull(applicationEntity);
        verify(applicationRepository).update(
            argThat(
                application ->
                    application.getType() == ApplicationType.AGENT &&
                    "agent.support".equals(application.getMetadata().get("agent_entity_id"))
            )
        );
    }

    @Test
    public void shouldAttachAnIdentityToAnAgentApplication() throws TechnicalException {
        // Attaching an identity is an update carrying it: the identity id is the caller's to set, and it lands
        // on the application beside the agent link and the client id it presents.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", CLIENT_ID, "am-agent-1"));

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getMetadata()).thenReturn(Map.of("agent_entity_id", "agent.support"));

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("Acts for an agent");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        final Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(updatedApplication.getGroups()).thenReturn(Set.of("group1"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(applicationRepository.update(any())).thenReturn(updatedApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(
            argThat(application -> "am-agent-1".equals(application.getMetadata().get("agent_identity_id")))
        );
    }

    @Test
    public void shouldRefuseAnAgentApplicationUpdateThatWouldDropTheAgentLink() throws TechnicalException {
        // A generic settings screen sends app settings for whatever it is editing. Letting one through would
        // rebuild the metadata without agent_entity_id and silently unlink the agent, so it is refused instead.
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings appSettings = new SimpleApplicationSettings();
        appSettings.setClientId(CLIENT_ID);
        settings.setApp(appSettings);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        assertThrows(AgentSettingsRequiredException.class, () ->
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        );

        verify(applicationRepository, never()).update(any());
    }

    @Test
    public void shouldKeepTheStoredIdentityWhenAnUpdateStaysSilentAboutIt() throws TechnicalException {
        // Null is an omission: the stored identity survives an update that says nothing about it.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", CLIENT_ID, null));
        stubAnAgentApplicationCarryingAnIdentity(settings);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(
            argThat(application -> "am-agent-1".equals(application.getMetadata().get("agent_identity_id")))
        );
    }

    @Test
    public void shouldClearTheIdentityAndClientIdWhenTheCallerSaysSoExplicitly() throws TechnicalException {
        // An empty identity id is the explicit word: the identity leaves, and the client id it brought with it.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", null, ""));
        stubAnAgentApplicationCarryingAnIdentity(settings);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(
            argThat(
                application ->
                    !application.getMetadata().containsKey("agent_identity_id") &&
                    !application.getMetadata().containsKey("client_id") &&
                    "agent.support".equals(application.getMetadata().get("agent_entity_id"))
            )
        );
    }

    @Test
    public void shouldKeepTheStoredClientIdWhenAnUpdateStaysSilentAboutIt() throws TechnicalException {
        // Every update of an agent application has to carry its agent settings, so an edit of the description alone
        // arrives with no client id. Dropping it there would unregister the agent's client behind the caller's back.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", null, null));
        stubAnAgentApplicationCarryingAnIdentity(settings);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(
            argThat(
                application ->
                    "client-abc".equals(application.getMetadata().get("client_id")) &&
                    "am-agent-1".equals(application.getMetadata().get("agent_identity_id"))
            )
        );
    }

    @Test
    public void shouldNotUpdateAnAgentApplicationToAClientIdStartingWithTheReservedMtlsRegistrationPrefix() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", "gravitee-mtls-agent-client", null));
        stubAnAgentApplicationCarryingAnIdentity(settings);

        assertThrows(ReservedClientIdPrefixException.class, () ->
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        );
        verify(applicationRepository, never()).update(any());
    }

    @Test
    public void shouldRefuseAgentSettingsOnAnApplicationThatIsNotAnAgentApplication() throws TechnicalException {
        // Agent settings satisfy the "exactly one kind" check on any application, so without this the update falls
        // through to the client-registration branch and dies there on the missing oauth settings: a 500 where the
        // caller should hear that the settings do not match the application.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", CLIENT_ID));

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        assertThrows(InvalidApplicationTypeException.class, () ->
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        );

        verify(applicationRepository, never()).update(any());
    }

    private void stubAnAgentApplicationCarryingAnIdentity(ApplicationSettings settings) throws TechnicalException {
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(true));

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(existingApplication.getMetadata()).thenReturn(
            Map.of("agent_entity_id", "agent.support", "agent_identity_id", "am-agent-1", "client_id", "client-abc")
        );
        // An agent application losing its client id reads its subscriptions, like a simple one does.
        lenient()
            .when(subscriptionService.findByApplicationAndPlan(eq(GraviteeContext.getExecutionContext()), any(), isNull()))
            .thenReturn(List.of());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("Acts for an agent");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
        when(updateApplication.getGroups()).thenReturn(Set.of("group1"));

        final Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.AGENT);
        when(updatedApplication.getGroups()).thenReturn(Set.of("group1"));
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(applicationRepository.update(any())).thenReturn(updatedApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
    }

    @Test
    public void shouldThrowExceptionWhenUserGroupsRequiredButNotPresent() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        ConsoleConfigEntity config = getConsoleConfigEntity(true);
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(Strings.EMPTY);
        settings.setApp(clientSettings);
        mockSubscriptions();
        mockPlans();
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(configService.getConsoleConfig(executionContext)).thenReturn(config);

        Exception exception = assertThrows(BadRequestException.class, () ->
            applicationService.update(executionContext, APPLICATION_ID, updateApplication)
        );

        assertEquals(
            "Updating an application is not allowed as at least one group is required on the application.",
            exception.getMessage()
        );
    }

    @Test
    public void shouldUpdateForV4Api() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(Strings.EMPTY);
        settings.setApp(clientSettings);

        // 'Shared API KEY' setting is enabled, allows to update to SHARED mode
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        mockSubscriptions();
        mockPlans();
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);

        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.update(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            updateApplication
        );

        verify(applicationRepository).update(
            argThat(application -> APPLICATION_NAME.equals(application.getName()) && application.getUpdatedAt() != null)
        );

        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());

        verify(subscriptionService).findByApplicationAndPlan(any(ExecutionContext.class), eq(APPLICATION_ID), isNull());
        verify(planSearchService).findByIdIn(any(ExecutionContext.class), eq(Set.of("apiKeyPlan", "pushPLan")));
    }

    private void mockSubscriptions() {
        SubscriptionEntity apiKeySubscription = new SubscriptionEntity();
        apiKeySubscription.setPlan("apiKeyPlan");
        apiKeySubscription.setStatus(SubscriptionStatus.ACCEPTED);
        SubscriptionEntity pushSubscription = new SubscriptionEntity();
        pushSubscription.setPlan("pushPLan");
        pushSubscription.setStatus(SubscriptionStatus.ACCEPTED);
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Arrays.asList(apiKeySubscription, pushSubscription)
        );
    }

    private void mockPlans() {
        io.gravitee.rest.api.model.v4.plan.PlanEntity apiKeyPlanEntity = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        apiKeyPlanEntity.setId("apiKeyPlan");
        apiKeyPlanEntity.setSecurity(new PlanSecurity(PlanSecurityType.API_KEY.name(), ""));
        apiKeyPlanEntity.setMode(PlanMode.STANDARD);
        io.gravitee.rest.api.model.v4.plan.PlanEntity pushPlanEntity = new io.gravitee.rest.api.model.v4.plan.PlanEntity();
        pushPlanEntity.setId("pushPLan");
        pushPlanEntity.setSecurity(null);
        pushPlanEntity.setMode(PlanMode.PUSH);
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of("apiKeyPlan", "pushPLan"))).thenReturn(
            Set.of(apiKeyPlanEntity, pushPlanEntity)
        );
    }

    @Test
    public void shouldNotUpdateBecauseNotFound() throws TechnicalException {
        assertThrows(ApplicationNotFoundException.class, () -> {
            ConsoleConfigEntity config = getConsoleConfigEntity(false);

            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.empty());
            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void shouldNotUpdateBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);
            ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
            when(updateApplication.getSettings()).thenReturn(settings);
            when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
            when(applicationRepository.update(any())).thenThrow(TechnicalException.class);
            when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

            when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
            when(updateApplication.getDescription()).thenReturn("My description");

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void shouldNotUpdateBecauseClientIdWasTakenConcurrently() throws TechnicalException {
        assertThrows(ClientIdAlreadyExistsException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);

            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(false));
            when(updateApplication.getSettings()).thenReturn(settings);
            when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
            when(updateApplication.getDescription()).thenReturn("My description");
            when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
            when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
            when(applicationRepository.update(any())).thenThrow(new DuplicateKeyException("client_id already used"));

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void shouldUpdateBecauseSameApplication() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getId()).thenReturn(APPLICATION_ID);

        Map<String, String> metadata = new HashMap<>();
        metadata.put(METADATA_CLIENT_ID, CLIENT_ID);
        when(existingApplication.getMetadata()).thenReturn(metadata);

        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        ConsoleConfigEntity config = getConsoleConfigEntity(false);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        final ApplicationEntity applicationEntity = applicationService.update(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            updateApplication
        );

        verify(applicationRepository).update(
            argThat(application -> APPLICATION_NAME.equals(application.getName()) && application.getUpdatedAt() != null)
        );

        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());
    }

    @Test
    public void shouldNotUpdateToAClientIdStartingWithTheReservedMtlsRegistrationPrefix() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getMetadata()).thenReturn(new HashMap<>(Map.of(METADATA_CLIENT_ID, CLIENT_ID)));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(false));

        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId("gravitee-mtls-my-client");
        settings.setApp(clientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        assertThrows(ReservedClientIdPrefixException.class, () ->
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        );
        verify(applicationRepository, never()).update(any());
    }

    @Test
    public void shouldKeepAClientIdThatAlreadyStartedWithTheReservedMtlsRegistrationPrefix() throws TechnicalException {
        var reservedClientId = "gravitee-mtls-legacy-client";
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getId()).thenReturn(APPLICATION_ID);
        when(existingApplication.getMetadata()).thenReturn(new HashMap<>(Map.of(METADATA_CLIENT_ID, reservedClientId)));

        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(reservedClientId);
        settings.setApp(clientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(false));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(any());
    }

    @Test
    public void shouldNotUpdateBecauseDifferentApplication() throws TechnicalException {
        assertThrows(ClientIdAlreadyExistsException.class, () -> {
            Application other = mock(Application.class);
            when(other.getId()).thenReturn("other-app");

            Map<String, String> metadata = new HashMap<>();
            metadata.put(METADATA_CLIENT_ID, CLIENT_ID);
            when(other.getMetadata()).thenReturn(metadata);

            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
            when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
            when(applicationRepository.findAllByEnvironment("DEFAULT", ApplicationStatus.ACTIVE)).thenReturn(Sets.newSet(other));

            when(existingApplication.getId()).thenReturn(APPLICATION_ID);

            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);
            ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
            when(updateApplication.getSettings()).thenReturn(settings);

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void should_throw_exception_cause_client_registration_is_disabled() throws TechnicalException {
        assertThrows(IllegalStateException.class, () -> {
            ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
            when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
            when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
            // oauth app settings
            ApplicationSettings settings = new ApplicationSettings();
            settings.setOauth(new OAuthClientSettings());
            when(updateApplication.getSettings()).thenReturn(settings);

            // client registration is disabled
            when(
                parameterService.findAsBoolean(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(Key.APPLICATION_REGISTRATION_ENABLED),
                    any(),
                    eq(ParameterReferenceType.ENVIRONMENT)
                )
            ).thenReturn(false);

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void should_throw_exception_trying_to_update_apiKeyMode_shared() throws TechnicalException {
        assertThrows(InvalidApplicationApiKeyModeException.class, () -> {
            // existing application has a SHARED API Key mode
            when(existingApplication.getApiKeyMode()).thenReturn(SHARED);
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));

            // updated application has a UNSPECIFIED API Key mode
            when(updateApplication.getApiKeyMode()).thenReturn(UNSPECIFIED);
            when(updateApplication.getSettings()).thenReturn(new ApplicationSettings());
            updateApplication.getSettings().setApp(new SimpleApplicationSettings());

            ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);
            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);

            // this should throw exception cause API Key mode update is forbidden
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void should_throw_exception_trying_to_set_apiKeyMode_shared_with_env_setting_disabled() throws TechnicalException {
        assertThrows(InvalidApplicationApiKeyModeException.class, () -> {
            // 'Shared API KEY' setting is disabled
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(false);

            // existing application has a UNSPECIFIED API Key mode
            when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));

            // updated application has a SHARED API Key mode
            when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);
            when(updateApplication.getSettings()).thenReturn(new ApplicationSettings());
            updateApplication.getSettings().setApp(new SimpleApplicationSettings());

            ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);
            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);

            // this should throw exception cause shard API Key setting is disabled
            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void should_throw_exception_cause_oAuth_client_settings_has_no_grant_types() throws TechnicalException {
        assertThrows(ApplicationGrantTypesNotFoundException.class, () -> {
            ConsoleConfigEntity config = getConsoleConfigEntity(false);

            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
            when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
            when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
            when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
            // oauth app settings doesn't contain grant types
            ApplicationSettings settings = new ApplicationSettings();
            settings.setOauth(new OAuthClientSettings());
            when(updateApplication.getSettings()).thenReturn(settings);
            when(updateApplication.getSettings()).thenReturn(settings);

            // client registration is enabled
            when(
                parameterService.findAsBoolean(
                    eq(GraviteeContext.getExecutionContext()),
                    eq(Key.APPLICATION_REGISTRATION_ENABLED),
                    any(),
                    eq(ParameterReferenceType.ENVIRONMENT)
                )
            ).thenReturn(true);

            applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);
        });
    }

    @Test
    public void should_update_with_oauth2_clientId_from_client_registration_service() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
        when(existingApplication.getMetadata()).thenReturn(Map.of(METADATA_CLIENT_ID, "my-previous-client-id"));
        when(existingApplication.getMetadata()).thenReturn(Map.of(METADATA_REGISTRATION_PAYLOAD, "{}"));
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        // client registration is enabled
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.APPLICATION_REGISTRATION_ENABLED),
                any(),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        // oauth app settings contains everything required
        ApplicationSettings settings = new ApplicationSettings();
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setGrantTypes(List.of("application-grant-type"));
        oAuthClientSettings.setApplicationType(ApplicationType.BROWSER.name());
        settings.setOauth(oAuthClientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("application-grant-type");
        applicationGrantTypeEntity.setResponse_types(List.of("response-type"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

        when(applicationTypeService.getApplicationType(ApplicationType.BROWSER.name())).thenReturn(applicationTypeEntity);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
        // the DCR update must inject the application OWNER's IdP claims, not the editor's
        when(existingApplication.getId()).thenReturn(APPLICATION_ID);
        Map<String, String> ownerClaims = Map.of("org_id", "org_acme_12345");
        when(membershipService.getPrimaryOwnerUserId(any(), eq(MembershipReferenceType.APPLICATION), eq(APPLICATION_ID))).thenReturn(
            "owner-id"
        );
        when(userService.findIdpClaims(any(), eq("owner-id"))).thenReturn(ownerClaims);

        // mock response from DCR with a new client ID
        ClientRegistrationResponse clientRegistrationResponse = new ClientRegistrationResponse();
        clientRegistrationResponse.setClientId("client-id-from-clientRegistration");
        when(clientRegistrationService.update(any(), any(), same(updateApplication), any())).thenReturn(clientRegistrationResponse);
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        // ensure application has been updated with the new client_id from DCR
        verify(applicationRepository).update(
            argThat(application -> application.getMetadata().get(METADATA_CLIENT_ID).equals("client-id-from-clientRegistration"))
        );
        // ensure the owner's resolved claims were the ones passed to the DCR update
        verify(clientRegistrationService).update(any(), any(), same(updateApplication), eq(ownerClaims));
    }

    @Test
    public void should_update_with_previous_oAuth2_clientId_when_registration_service_fails() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
        when(existingApplication.getMetadata()).thenReturn(
            Map.of(METADATA_REGISTRATION_PAYLOAD, "{}", METADATA_CLIENT_ID, "my-previous-client-id")
        );
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        // client registration is enabled
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.APPLICATION_REGISTRATION_ENABLED),
                any(),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        // oauth app settings contains everything required
        ApplicationSettings settings = new ApplicationSettings();
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setGrantTypes(List.of("application-grant-type"));
        oAuthClientSettings.setApplicationType(ApplicationType.BROWSER.name());
        settings.setOauth(oAuthClientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("application-grant-type");
        applicationGrantTypeEntity.setResponse_types(List.of("response-type"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(applicationTypeService.getApplicationType(ApplicationType.BROWSER.name())).thenReturn(applicationTypeEntity);

        // DCR throws exception
        when(clientRegistrationService.update(any(), any(), same(updateApplication), any())).thenThrow(RuntimeException.class);
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        // ensure application has been updated, but kept the previous client_id
        verify(applicationRepository).update(
            argThat(application -> application.getMetadata().get(METADATA_CLIENT_ID).equals("my-previous-client-id"))
        );
    }

    @Test
    public void should_keep_previous_additional_client_metadata_when_registration_service_fails() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
        when(existingApplication.getMetadata()).thenReturn(
            Map.of(
                METADATA_REGISTRATION_PAYLOAD,
                "{}",
                METADATA_CLIENT_ID,
                "my-previous-client-id",
                "additional_client_metadata",
                "{\"software_id\":\"template-app-id\"}"
            )
        );
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        // client registration is enabled
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.APPLICATION_REGISTRATION_ENABLED),
                any(),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        // oauth app settings contains everything required
        ApplicationSettings settings = new ApplicationSettings();
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setGrantTypes(List.of("application-grant-type"));
        oAuthClientSettings.setApplicationType(ApplicationType.BROWSER.name());
        settings.setOauth(oAuthClientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("application-grant-type");
        applicationGrantTypeEntity.setResponse_types(List.of("response-type"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(applicationTypeService.getApplicationType(ApplicationType.BROWSER.name())).thenReturn(applicationTypeEntity);

        // DCR throws exception
        when(clientRegistrationService.update(any(), any(), same(updateApplication), any())).thenThrow(RuntimeException.class);
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        // the additional client metadata must survive a failed DCR update too
        verify(applicationRepository).update(
            argThat(application ->
                "{\"software_id\":\"template-app-id\"}".equals(application.getMetadata().get("additional_client_metadata"))
            )
        );
    }

    @Test
    public void should_keep_previous_oauth_metadata_when_there_is_no_registration_payload() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(existingApplication.getType()).thenReturn(ApplicationType.BROWSER);
        when(existingApplication.getMetadata()).thenReturn(
            Map.of(METADATA_CLIENT_ID, "my-previous-client-id", "additional_client_metadata", "{\"software_id\":\"template-app-id\"}")
        );
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        // client registration is enabled
        when(
            parameterService.findAsBoolean(
                eq(GraviteeContext.getExecutionContext()),
                eq(Key.APPLICATION_REGISTRATION_ENABLED),
                any(),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(true);

        // oauth app settings contains everything required
        ApplicationSettings settings = new ApplicationSettings();
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setGrantTypes(List.of("application-grant-type"));
        oAuthClientSettings.setApplicationType(ApplicationType.BROWSER.name());
        settings.setOauth(oAuthClientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("application-grant-type");
        applicationGrantTypeEntity.setResponse_types(List.of("response-type"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(applicationTypeService.getApplicationType(ApplicationType.BROWSER.name())).thenReturn(applicationTypeEntity);

        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        // with nothing to re-register, the previously persisted OAuth metadata must still be there
        verify(applicationRepository).update(
            argThat(
                application ->
                    "my-previous-client-id".equals(application.getMetadata().get(METADATA_CLIENT_ID)) &&
                    "{\"software_id\":\"template-app-id\"}".equals(application.getMetadata().get("additional_client_metadata"))
            )
        );
    }

    @Test
    public void should_update_client_id_and_application_name_of_subscriptions() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(NEW_APPLICATION_NAME);
        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        SubscriptionEntity subscription1 = new SubscriptionEntity();
        subscription1.setId("sub-1");
        subscription1.setClientId("old id");
        subscription1.setApplicationName(APPLICATION_NAME);

        SubscriptionEntity subscription2 = new SubscriptionEntity();
        subscription2.setId("sub-2");
        subscription2.setClientId("old id");
        subscription2.setApplicationName(APPLICATION_NAME);
        ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

        List<SubscriptionEntity> subscriptions = List.of(subscription1, subscription2);
        when(
            subscriptionService.search(
                any(),
                argThat(
                    criteria ->
                        criteria.getApplications().contains(APPLICATION_ID) &&
                        criteria
                            .getStatuses()
                            .containsAll(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING))
                )
            )
        ).thenReturn(subscriptions);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        ArgumentCaptor<Consumer<Subscription>> subscriptionModifierCaptor = ArgumentCaptor.forClass(Consumer.class);
        verify(subscriptionService, times(2)).update(any(), any(UpdateSubscriptionEntity.class), subscriptionModifierCaptor.capture());

        // Verify the function called to modify the subscription has been modifying its client id
        Subscription fakeSubscription = new Subscription();
        subscriptionModifierCaptor.getValue().accept(fakeSubscription);
        Assertions.assertThat(fakeSubscription.getClientId()).isEqualTo(CLIENT_ID);
        Assertions.assertThat(fakeSubscription.getApplicationName()).isEqualTo(NEW_APPLICATION_NAME);
    }

    @Test
    public void should_keep_subscription_metadata_when_renaming_application() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(NEW_APPLICATION_NAME);
        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId("sub-1");
        subscription.setApplicationName(APPLICATION_NAME);
        subscription.setMetadata(Map.of("tier", "gold", "legacy.key", "kept"));
        when(subscriptionService.search(any(), any())).thenReturn(List.of(subscription));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(false));

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        ArgumentCaptor<Consumer<Subscription>> subscriptionModifierCaptor = ArgumentCaptor.forClass(Consumer.class);
        verify(subscriptionService).update(any(), any(UpdateSubscriptionEntity.class), subscriptionModifierCaptor.capture());

        // Before the modifier runs, the subscription update has replaced the stored metadata with the request's: none
        Subscription storedSubscription = new Subscription();
        subscriptionModifierCaptor.getValue().accept(storedSubscription);
        Assertions.assertThat(storedSubscription.getApplicationName()).isEqualTo(NEW_APPLICATION_NAME);
        Assertions.assertThat(storedSubscription.getMetadata()).containsExactlyInAnyOrderEntriesOf(
            Map.of("tier", "gold", "legacy.key", "kept")
        );
    }

    @Test
    public void should_allow_certificate_rename_when_fingerprint_already_belongs_to_same_application() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    java.util.List.of(
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("new-name", null, null, VALID_PEM_1)
                    )
                )
                .build()
        );

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate existingCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "existing-cert-id",
                null,
                APPLICATION_ID,
                "old-name",
                null,
                null,
                new java.util.Date(),
                new java.util.Date(),
                VALID_PEM_1,
                null,
                null,
                null,
                "fp:" + VALID_PEM_1,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(existingCert));

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).update(eq("existing-cert-id"), any());
        verify(clientCertificateCrudService, never()).create(any(), any());
        verify(clientCertificateValidationDomainService, never()).validateForCreation(any(), any(), any());
    }

    @Test
    public void should_create_certificate_during_sync_when_exclude_ignores_same_application_fingerprint() throws TechnicalException {
        ClientCertificateCrudServiceInMemory backingStore = new ClientCertificateCrudServiceInMemory();
        ClientCertificateValidationDomainServiceImpl realValidation = new ClientCertificateValidationDomainServiceImpl(backingStore);
        var certInfo = realValidation.validate(VALID_PEM_1);

        backingStore.initWith(
            List.of(
                new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                    "stored-cert-id",
                    null,
                    APPLICATION_ID,
                    "existing",
                    null,
                    null,
                    new java.util.Date(),
                    new java.util.Date(),
                    VALID_PEM_1,
                    null,
                    null,
                    null,
                    certInfo.fingerprint(),
                    GraviteeContext.getExecutionContext().getEnvironmentId(),
                    io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
                )
            )
        );

        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate staleExisting =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "stored-cert-id",
                null,
                APPLICATION_ID,
                "existing",
                null,
                null,
                new java.util.Date(),
                new java.util.Date(),
                VALID_PEM_1,
                null,
                null,
                null,
                "stale-fingerprint",
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(staleExisting));
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation ->
            backingStore.create(invocation.getArgument(0), invocation.getArgument(1))
        );
        when(clientCertificateValidationDomainService.validate(any())).thenAnswer(invocation ->
            realValidation.validate(invocation.getArgument(0))
        );
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenAnswer(invocation ->
            realValidation.validateForCreation(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2))
        );

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).create(eq(APPLICATION_ID), any());
        verify(clientCertificateValidationDomainService).validateForCreation(any(), any(), eq(APPLICATION_ID));
        verify(federatedMtlsCertificateRulesDomainService).recordCertificates(eq(APPLICATION_ID), argThat(written -> written.size() == 1));
    }

    @Test
    public void should_restore_a_date_edit_during_sync_when_a_federated_mtls_subscription_was_stored_meanwhile() throws TechnicalException {
        var stored = new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
            "stored-cert-id",
            null,
            APPLICATION_ID,
            "stored name",
            null,
            null,
            new java.util.Date(),
            new java.util.Date(),
            VALID_PEM_1,
            null,
            "CN=consumer_alpha",
            null,
            null,
            GraviteeContext.getExecutionContext().getEnvironmentId(),
            io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
        );
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());
        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(List.of(stored));
        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any())).thenReturn(
            List.of("the edit ends the last valid certificate")
        );

        assertThatThrownBy(() ->
            applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        ).isInstanceOf(ValidationDomainException.class);

        verify(clientCertificateCrudService).update(eq("stored-cert-id"), argThat(edit -> !"stored name".equals(edit.name())));
        verify(clientCertificateCrudService).update("stored-cert-id", stored);
        verify(clientCertificateCrudService, never()).delete(any());
        verify(federatedMtlsCertificateRulesDomainService).writeViolations(
            eq(APPLICATION_ID),
            eq(List.of(stored)),
            argThat(after -> after.size() == 1 && !"stored name".equals(after.iterator().next().name())),
            eq(List.of()),
            argThat(redated -> redated.size() == 1)
        );
    }

    @Test
    public void should_remove_the_created_certificate_during_sync_when_a_federated_mtls_subscription_with_another_cn_was_stored_meanwhile()
        throws TechnicalException {
        ClientCertificateCrudServiceInMemory backingStore = new ClientCertificateCrudServiceInMemory();
        ClientCertificateValidationDomainServiceImpl realValidation = new ClientCertificateValidationDomainServiceImpl(backingStore);
        var certInfo = realValidation.validate(VALID_PEM_1);

        backingStore.initWith(
            List.of(
                new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                    "stored-cert-id",
                    null,
                    APPLICATION_ID,
                    "existing",
                    null,
                    null,
                    new java.util.Date(),
                    new java.util.Date(),
                    VALID_PEM_1,
                    null,
                    null,
                    null,
                    certInfo.fingerprint(),
                    GraviteeContext.getExecutionContext().getEnvironmentId(),
                    io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
                )
            )
        );

        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate staleExisting =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "stored-cert-id",
                null,
                APPLICATION_ID,
                "existing",
                null,
                null,
                new java.util.Date(),
                new java.util.Date(),
                VALID_PEM_1,
                null,
                null,
                null,
                "stale-fingerprint",
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(staleExisting));
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation ->
            backingStore.create(invocation.getArgument(0), invocation.getArgument(1))
        );
        when(clientCertificateValidationDomainService.validate(any())).thenAnswer(invocation ->
            realValidation.validate(invocation.getArgument(0))
        );
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenAnswer(invocation ->
            realValidation.validateForCreation(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2))
        );

        when(federatedMtlsCertificateRulesDomainService.writeViolations(eq(APPLICATION_ID), any(), any(), any(), any())).thenReturn(
            java.util.List.of("a federated mTLS subscription with another CN was stored meanwhile")
        );

        assertThatThrownBy(() ->
            applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication)
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("stored meanwhile");

        var deleted = ArgumentCaptor.forClass(String.class);
        verify(clientCertificateCrudService).delete(deleted.capture());
        assertThat(deleted.getValue()).isEqualTo(backingStore.storage().getLast().id()).isNotEqualTo("stored-cert-id");
        // Judged as the settings check judged it: the certificate the sync removes is not in the result.
        verify(federatedMtlsCertificateRulesDomainService).writeViolations(
            eq(APPLICATION_ID),
            any(),
            argThat(after -> after.size() == 1 && after.stream().noneMatch(certificate -> "stored-cert-id".equals(certificate.id()))),
            argThat(created -> created.size() == 1),
            eq(List.of())
        );
        verify(federatedMtlsCertificateRulesDomainService, never()).recordCertificates(any(), any());
    }

    @Test
    public void should_update_client_certificate_via_crud_service() throws TechnicalException {
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of());

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).create(eq(APPLICATION_ID), any());
    }

    @Test
    public void should_update_certificate_and_expire_old_one() throws TechnicalException {
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate existingCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "old-cert-id",
                null,
                APPLICATION_ID,
                "old-cert-name",
                null,
                null,
                new java.util.Date(),
                new java.util.Date(),
                "old certificate content",
                null,
                null,
                null,
                null,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(existingCert));

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).delete("old-cert-id");
        verify(clientCertificateCrudService).create(eq(APPLICATION_ID), any());
    }

    @Test
    public void should_create_multiple_certificates_from_list() throws TechnicalException {
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    java.util.List.of(
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("cert-1", null, null, VALID_PEM_1),
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate(
                            "cert-2",
                            null,
                            null,
                            "another-pem-content"
                        )
                    )
                )
                .build()
        );

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of());

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService, times(2)).create(eq(APPLICATION_ID), any());
    }

    @Test
    public void should_keep_existing_cert_and_add_new_one() throws TechnicalException {
        when(clientCertificateCrudService.create(eq(APPLICATION_ID), any())).thenAnswer(invocation -> invocation.getArgument(1));
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    java.util.List.of(
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("existing", null, null, "existing-pem"),
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("new-cert", null, null, "new-pem")
                    )
                )
                .build()
        );

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate existingCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "existing-cert-id",
                null,
                APPLICATION_ID,
                "existing",
                null,
                null,
                new java.util.Date(),
                null,
                "existing-pem",
                null,
                null,
                null,
                null,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(existingCert));

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService, times(1)).create(eq(APPLICATION_ID), any());
        verify(clientCertificateCrudService, never()).update(eq("existing-cert-id"), any());
    }

    private static @NonNull MembershipEntity getPrimaryOwner() {
        MembershipEntity po = new MembershipEntity();
        po.setMemberId(USER_NAME);
        po.setMemberType(MembershipMemberType.USER);
        po.setReferenceId(APPLICATION_ID);
        po.setReferenceType(MembershipReferenceType.APPLICATION);
        po.setRoleId("APPLICATION_PRIMARY_OWNER");
        return po;
    }

    @Test
    public void should_update_and_delete_cert() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    java.util.List.of(
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("kept", null, null, "kept-pem"),
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("to-update", null, null, "to-update-pem")
                    )
                )
                .build()
        );

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        io.gravitee.apim.core.application_certificate.model.ClientCertificate keptCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "kept-cert-id",
                null,
                APPLICATION_ID,
                "kept",
                null,
                null,
                new java.util.Date(),
                null,
                "kept-pem",
                null,
                null,
                null,
                null,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        io.gravitee.apim.core.application_certificate.model.ClientCertificate removedCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "removed-cert-id",
                null,
                APPLICATION_ID,
                "removed",
                null,
                null,
                new java.util.Date(),
                null,
                "removed-pem",
                null,
                null,
                null,
                null,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        io.gravitee.apim.core.application_certificate.model.ClientCertificate toUpdateCert =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "update-cert-id",
                null,
                APPLICATION_ID,
                "removed",
                null,
                null,
                new java.util.Date(),
                null,
                "to-update-pem",
                null,
                null,
                null,
                null,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(keptCert, removedCert, toUpdateCert));

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).update(eq("update-cert-id"), any());
        verify(clientCertificateCrudService).delete("removed-cert-id");
        verify(clientCertificateCrudService, never()).update(eq("kept-cert-id"), any());
        verify(clientCertificateCrudService, never()).create(any(), any());
    }

    @Test
    public void should_delete_all_duplicates_when_certificate_removed_from_incoming() throws TechnicalException {
        // Scenario: two existing rows share the same fingerprint (legacy data),
        // incoming list is empty → both must be deleted.
        ApplicationSettings settings = new ApplicationSettings();
        settings.setApp(new SimpleApplicationSettings());
        settings.setTls(TlsSettings.builder().clientCertificates(java.util.List.of()).build());

        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        String sharedFingerprint = "fp:shared-pem";
        io.gravitee.apim.core.application_certificate.model.ClientCertificate dup1 =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "dup-cert-1",
                null,
                APPLICATION_ID,
                "cert-dup-1",
                null,
                null,
                java.util.Date.from(Instant.now().minus(2, ChronoUnit.HOURS)),
                new java.util.Date(),
                "shared-pem",
                null,
                null,
                null,
                sharedFingerprint,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        io.gravitee.apim.core.application_certificate.model.ClientCertificate dup2 =
            new io.gravitee.apim.core.application_certificate.model.ClientCertificate(
                "dup-cert-2",
                null,
                APPLICATION_ID,
                "cert-dup-2",
                null,
                null,
                java.util.Date.from(Instant.now().minus(1, ChronoUnit.HOURS)),
                new java.util.Date(),
                "shared-pem",
                null,
                null,
                null,
                sharedFingerprint,
                null,
                io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.ACTIVE
            );
        when(
            clientCertificateCrudService.findByApplicationIdAndStatuses(
                any(),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class),
                any(io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus.class)
            )
        ).thenReturn(java.util.List.of(dup1, dup2));

        applicationService.syncClientCertificates(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService).delete("dup-cert-1");
        verify(clientCertificateCrudService).delete("dup-cert-2");
        verify(clientCertificateCrudService, never()).create(any(), any());
    }

    @Test
    public void should_not_sync_certificates_on_update() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM_1).build());
        ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
        when(applicationRepository.update(any())).thenReturn(existingApplication);
        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(clientCertificateCrudService, never()).create(any(), any());
        verify(clientCertificateCrudService, never()).update(any(), any());
        verify(clientCertificateCrudService, never()).delete(any());
    }

    private static ConsoleConfigEntity getConsoleConfigEntity(boolean enabled) {
        ConsoleConfigEntity consoleConfig = new ConsoleConfigEntity();
        UserGroup userGroup = new UserGroup();
        userGroup.setRequired(new Enabled(enabled));
        consoleConfig.setUserGroup(userGroup);
        return consoleConfig;
    }

    @Test
    public void shouldNotUpdateWhenClientIdIsEmptyWithJWTPlan() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(Strings.EMPTY);
        settings.setApp(clientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);

        String jwtPlanId = "jwtPLan";
        String apiKeyPlanId = "apiKeyPlan";
        String oauthPlanId = "oauthPLan";
        SubscriptionEntity jwtSubscription = new SubscriptionEntity();
        jwtSubscription.setPlan(jwtPlanId);
        jwtSubscription.setStatus(SubscriptionStatus.ACCEPTED);
        SubscriptionEntity apiKeySubscription = new SubscriptionEntity();
        apiKeySubscription.setPlan(apiKeyPlanId);
        apiKeySubscription.setStatus(SubscriptionStatus.ACCEPTED);
        SubscriptionEntity oauthSubscription = new SubscriptionEntity();
        oauthSubscription.setPlan(oauthPlanId);
        oauthSubscription.setStatus(SubscriptionStatus.ACCEPTED);
        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        when(subscriptionService.findByApplicationAndPlan(executionContext, APPLICATION_ID, null)).thenReturn(
            Arrays.asList(jwtSubscription, apiKeySubscription, oauthSubscription)
        );

        PlanEntity jwtPlanEntity = new PlanEntity();
        jwtPlanEntity.setId(jwtPlanId);
        jwtPlanEntity.setSecurity(PlanSecurityType.JWT);
        PlanEntity apiKeyPlanEntity = new PlanEntity();
        apiKeyPlanEntity.setId(apiKeyPlanId);
        apiKeyPlanEntity.setSecurity(PlanSecurityType.API_KEY);
        PlanEntity oauthPlanEntity = new PlanEntity();
        oauthPlanEntity.setId(oauthPlanId);
        oauthPlanEntity.setSecurity(PlanSecurityType.OAUTH2);
        when(planSearchService.findByIdIn(executionContext, Set.of(jwtPlanId, apiKeyPlanId, oauthPlanId))).thenReturn(
            Set.of(jwtPlanEntity, apiKeyPlanEntity, oauthPlanEntity)
        );

        assertThrows(ApplicationClientIdException.class, () ->
            applicationService.update(executionContext, APPLICATION_ID, updateApplication)
        );

        verify(subscriptionService).findByApplicationAndPlan(any(ExecutionContext.class), eq(APPLICATION_ID), isNull());
        verify(planSearchService).findByIdIn(any(ExecutionContext.class), eq(Set.of(jwtPlanId, apiKeyPlanId, oauthPlanId)));
    }

    @Test
    public void should_filter_subscriptions_when_validate_client_id() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(Strings.EMPTY);
        settings.setApp(clientSettings);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updateApplication.getDescription()).thenReturn("My description");
        when(updateApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);

        String jwtPlanId = "jwtPLan";
        String apiKeyPlanId = "apiKeyPlan";
        SubscriptionEntity jwtSubscription = new SubscriptionEntity();
        jwtSubscription.setPlan(jwtPlanId);
        jwtSubscription.setStatus(SubscriptionStatus.CLOSED);
        SubscriptionEntity jwtSubscription2 = new SubscriptionEntity();
        jwtSubscription2.setPlan(jwtPlanId);
        jwtSubscription2.setStatus(SubscriptionStatus.REJECTED);
        SubscriptionEntity apiKeySubscription = new SubscriptionEntity();
        apiKeySubscription.setPlan(apiKeyPlanId);
        apiKeySubscription.setStatus(SubscriptionStatus.ACCEPTED);
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Arrays.asList(jwtSubscription, apiKeySubscription, jwtSubscription2)
        );

        PlanEntity jwtPlanEntity = new PlanEntity();
        jwtPlanEntity.setId(jwtPlanId);
        jwtPlanEntity.setSecurity(PlanSecurityType.JWT);
        PlanEntity apiKeyPlanEntity = new PlanEntity();
        apiKeyPlanEntity.setId(apiKeyPlanId);
        when(planSearchService.findByIdIn(GraviteeContext.getExecutionContext(), Set.of(apiKeyPlanId))).thenReturn(
            Set.of(apiKeyPlanEntity)
        );

        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(true);

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getName()).thenReturn(APPLICATION_NAME);
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        ConsoleConfigEntity consoleConfig = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(consoleConfig);
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.update(
            GraviteeContext.getExecutionContext(),
            APPLICATION_ID,
            updateApplication
        );

        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());

        verify(applicationRepository).update(
            argThat(application -> APPLICATION_NAME.equals(application.getName()) && application.getUpdatedAt() != null)
        );
        verify(subscriptionService).findByApplicationAndPlan(any(ExecutionContext.class), eq(APPLICATION_ID), isNull());
        verify(planSearchService).findByIdIn(any(ExecutionContext.class), eq(Set.of(apiKeyPlanId)));
    }

    @Test
    public void should_not_update_null_new_client_id() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        settings.setApp(clientSettings);

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
        SubscriptionEntity subscription1 = new SubscriptionEntity();
        subscription1.setId("sub-1");
        subscription1.setClientId("old id");

        SubscriptionEntity subscription2 = new SubscriptionEntity();
        subscription2.setId("sub-2");
        subscription2.setClientId("old id");
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        List<SubscriptionEntity> subscriptions = List.of(subscription1, subscription2);
        when(
            subscriptionService.search(
                any(),
                argThat(
                    criteria ->
                        criteria.getApplications().contains(APPLICATION_ID) &&
                        criteria
                            .getStatuses()
                            .containsAll(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING))
                )
            )
        ).thenReturn(subscriptions);
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(subscriptionService, never()).update(any(), any(UpdateSubscriptionEntity.class), any());
    }

    @Test
    public void should_not_update_client_id_of_subscriptions_with_null_client_id() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        ConsoleConfigEntity config = getConsoleConfigEntity(false);

        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(config);
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updateApplication.getSettings()).thenReturn(settings);
        when(applicationRepository.update(any())).thenReturn(existingApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));

        MembershipEntity po = getPrimaryOwner();
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(po));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();

        List<SubscriptionEntity> subscriptions = List.of(mock(SubscriptionEntity.class), mock(SubscriptionEntity.class));
        when(
            subscriptionService.search(
                any(),
                argThat(
                    criteria ->
                        criteria.getApplications().contains(APPLICATION_ID) &&
                        criteria
                            .getStatuses()
                            .containsAll(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING))
                )
            )
        ).thenReturn(subscriptions);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(subscriptionService, never()).update(any(), any(UpdateSubscriptionEntity.class), any());
    }

    private static final String VALID_PEM_1 = """
        -----BEGIN CERTIFICATE-----
        MIIFxjCCA64CCQD9kAnHVVL02TANBgkqhkiG9w0BAQsFADCBozEsMCoGCSqGSIb3
        DQEJARYddW5pdC50ZXN0c0BncmF2aXRlZXNvdXJjZS5jb20xEzARBgNVBAMMCnVu
        aXQtdGVzdHMxFzAVBgNVBAsMDkdyYXZpdGVlU291cmNlMRcwFQYDVQQKDA5HcmF2
        aXRlZVNvdXJjZTEOMAwGA1UEBwwFTGlsbGUxDzANBgNVBAgMBkZyYW5jZTELMAkG
        A1UEBhMCRlIwIBcNMjExMDE5MTUyMDQxWhgPMjEyMTA5MjUxNTIwNDFaMIGjMSww
        KgYJKoZIhvcNAQkBFh11bml0LnRlc3RzQGdyYXZpdGVlc291cmNlLmNvbTETMBEG
        A1UEAwwKdW5pdC10ZXN0czEXMBUGA1UECwwOR3Jhdml0ZWVTb3VyY2UxFzAVBgNV
        BAoMDkdyYXZpdGVlU291cmNlMQ4wDAYDVQQHDAVMaWxsZTEPMA0GA1UECAwGRnJh
        bmNlMQswCQYDVQQGEwJGUjCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIB
        AOKxBeF33XOd5sVaHbavIGFU+DMTX+cqTbRiJQJqAlrrDeuPQ3YEfga7hpHHB3ev
        OjunNCBJp4p/6VsBhylqcqd8KU+xqQ/wvNsqzp/50ssMkud+0sbPFjjjxM1rDI9X
        JVCqGqa15jlKfylcOOggH6KAOugM4BquBjeTRH0mGv2MBgZvtKHAieW0gzPslXxp
        UZZZ+gvvSSLo7NkAv7awWKSoV+yMlXma0yX0ygAj14EK1AxhFLZFgWDm8Ex919ry
        rbcPV6tqUHjw7Us8cy8p/pqftOUnwyRQ4LmaSdqwESZmdU+GXNXq22sAB6rX0G7u
        tXmoXVwQVlD8kEb79JbbIEOfPvLATyr8VStCK5dSXyc/JuzDo7QCquQUdrGpWrSy
        wdKKbCbOWDStakmBTEkgB0Bqg6yWFrHjgj+rzNeWFvIoZA+sLV2UCrlhDQ8BUV9O
        PMdgGBMKu4TrdEezt1NqDHjvThC3c6quxixxmaO/K7YPncVzguypijw7U7yl8CkG
        DlUJ+rPddEgsQCf+1E6z/xIeh8sCEdLm6TN80Dsw1yTdwzhRO9KvVY/gjE/ZaUYL
        g8Z0Htjq6vvnMwvr4C/8ykRk9oMYlv3o52pXQEcsbiZYm7LCTwgCs6k7KEiaHUze
        ySEqlkqFC8PG2GzCC6dM50xYktbcmwC+mep7c6bTAsexAgMBAAEwDQYJKoZIhvcN
        AQELBQADggIBAIHpb9solYTIPszzgvw0S6BVBAGzARDNDSi/jj+4KXKlKxYvVvq+
        bTX7YE6rC/wFGpyCjwfoWzzIrfLiIcmVTfu1o13Y/B8IEP4WyiAYrGszLqbjy1wM
        cyfwaxYpP/XfIQgcP5idI6kAA7hbGrFrLijIcdfYhh4tr6dsjD81uNrsVhp+JcAV
        CPv2o5YeRSMFUJrImAU5s73yX/x6fb2nCUR6PIMiPm9gveIAuY2+L12NzIJUugwN
        EZjqCeOr52f/yDuA+pAvVCGnZSSdkVWUh02ZsPxM4TiRzmxSkM5ODb59XWHeoFT1
        yvKA2F7+WFAL2R8BhBoVlBp1hug33Mrsix7L6yG4G9Ljss9Y0pzEd4B+IFGbpMZN
        R4dqZGpKS0aiStnvnurXBVWwIcJ3kCaAl2OgXZO5ivi+iNIx8e5qtXqDCnnlpeGz
        1KVhzZaqND1I+X1JS6I/V/HiTsnuVdg5aBZPYbQI0QLSgB+0SOjmTlWzjyJEt0PS
        kyOEs4bB9CPf3JaWgB9aORczsgn/cz8S7kEc8JlXDflePiSl4QPWYbX05wY9l2lJ
        yzuug/vKMCWUq0cU2i8WSA02N0+tEm4hCNol04KLKa3MRAa/yOSmDIJ4z+2D/BSD
        FZHaYejhPQFZzv73SxOAu2QCaXH5vIBEDx4Mb+lvc4BukgeIT2Gyi2gg
        -----END CERTIFICATE-----
        """;

    @ParameterizedTest
    @ValueSource(
        strings = {
            "data:text/html;base64,Y29udGVudA==", "data:image/svg+xml;base64,Y29udGVudA==", "data:image/SVG+xml;base64,Y29udGVudA==",
        }
    )
    void should_not_update_with_an_unsupported_picture_or_background(String image) throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(updateApplication.getSettings()).thenReturn(ApplicationSettings.builder().app(new SimpleApplicationSettings()).build());
        when(updateApplication.getPicture()).thenReturn(image);
        when(updateApplication.getBackground()).thenReturn(image);

        assertThatThrownBy(() -> applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Invalid application picture: unsupported image media type, Invalid application background: unsupported image media type"
            );
        verify(applicationRepository, never()).update(any());
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "data:image/svg+xml;base64,Y29udGVudA==", "data:image/x-icon;base64,AAABAAEAAQEAAAEAIAA=", "data:image/webp;base64,UklGRg==",
        }
    )
    void should_update_when_a_stored_picture_and_background_are_sent_back_unchanged(String storedImage) throws TechnicalException {
        givenAnUpdatableApplication();
        when(existingApplication.getPicture()).thenReturn(storedImage);
        when(existingApplication.getBackground()).thenReturn(storedImage);
        when(updateApplication.getPicture()).thenReturn(storedImage);
        when(updateApplication.getBackground()).thenReturn(storedImage);

        applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication);

        verify(applicationRepository).update(
            argThat(application -> storedImage.equals(application.getPicture()) && storedImage.equals(application.getBackground()))
        );
    }

    @Test
    void should_refuse_an_unsupported_background_sent_with_an_unchanged_stored_picture() throws TechnicalException {
        var storedImage = "data:image/svg+xml;base64,Y29udGVudA==";
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(existingApplication.getPicture()).thenReturn(storedImage);
        when(updateApplication.getSettings()).thenReturn(ApplicationSettings.builder().app(new SimpleApplicationSettings()).build());
        when(updateApplication.getPicture()).thenReturn(storedImage);
        when(updateApplication.getBackground()).thenReturn(storedImage);

        assertThatThrownBy(() -> applicationService.update(GraviteeContext.getExecutionContext(), APPLICATION_ID, updateApplication))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage("Invalid application background: unsupported image media type");
        verify(applicationRepository, never()).update(any());
    }

    private void givenAnUpdatableApplication() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(existingApplication));
        when(configService.getConsoleConfig(GraviteeContext.getExecutionContext())).thenReturn(getConsoleConfigEntity(false));
        when(existingApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(existingApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(existingApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(updateApplication.getSettings()).thenReturn(ApplicationSettings.builder().app(new SimpleApplicationSettings()).build());
        when(updateApplication.getName()).thenReturn(APPLICATION_NAME);

        final Application updatedApplication = mock(Application.class);
        when(updatedApplication.getName()).thenReturn(APPLICATION_NAME);
        when(updatedApplication.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(updatedApplication.getType()).thenReturn(ApplicationType.SIMPLE);
        when(updatedApplication.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(applicationRepository.update(any())).thenReturn(updatedApplication);

        when(roleService.findPrimaryOwnerRoleByOrganization(any(), any())).thenReturn(mock(RoleEntity.class));
        when(membershipService.getMembershipsByReferencesAndRole(any(), any(), any())).thenReturn(Collections.singleton(getPrimaryOwner()));
        when(applicationConverter.toApplication(any(UpdateApplicationEntity.class))).thenCallRealMethod();
    }
}
