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

import static io.gravitee.repository.management.model.Application.METADATA_CLIENT_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService.CertificateInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationImagesDomainServiceImpl;
import io.gravitee.definition.model.Origin;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.model.ApiKeyMode;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.application.AgentSettings;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.configuration.application.ApplicationGrantTypeEntity;
import io.gravitee.rest.api.model.configuration.application.ApplicationTypeEntity;
import io.gravitee.rest.api.model.notification.GenericNotificationConfigEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationAlertService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.configuration.application.ClientRegistrationService;
import io.gravitee.rest.api.service.converter.ApplicationConverter;
import io.gravitee.rest.api.service.exceptions.AgentAlreadyLinkedException;
import io.gravitee.rest.api.service.exceptions.ApplicationGrantTypesNotAllowedException;
import io.gravitee.rest.api.service.exceptions.ApplicationGrantTypesNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationRedirectUrisNotFound;
import io.gravitee.rest.api.service.exceptions.ClientCertificateAlreadyUsedException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateAuthorityException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateEmptyException;
import io.gravitee.rest.api.service.exceptions.ClientCertificateInvalidException;
import io.gravitee.rest.api.service.exceptions.ClientIdAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.InvalidAgentSettingsException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationApiKeyModeException;
import io.gravitee.rest.api.service.exceptions.ReservedClientIdPrefixException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.configuration.application.registration.client.register.ClientRegistrationResponse;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.SneakyThrows;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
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
public class ApplicationService_CreateTest {

    private static final String APPLICATION_NAME = "myApplication";
    private static final String CLIENT_ID = "myClientId";
    private static final String USER_NAME = "myUser";

    private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "DEFAULT");

    @InjectMocks
    private ApplicationServiceImpl applicationService = new ApplicationServiceImpl();

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private UserService userService;

    @Mock
    private GroupService groupService;

    @Mock
    private NewApplicationEntity newApplication;

    @Mock
    private Application application;

    @Mock
    private AuditService auditService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private ApplicationTypeService applicationTypeService;

    @Mock
    private ApplicationConverter applicationConverter;

    @Mock
    private ClientRegistrationService clientRegistrationService;

    @Mock
    private ClientCertificateCrudService clientCertificateCrudService;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private ApplicationAlertService applicationAlertService;

    @Mock
    private ClientCertificateRequestCrudService clientCertificateRequestCrudService;

    @Mock
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    @Mock
    private ClientCertificateValidationDomainService clientCertificateValidationDomainService;

    @Spy
    private ValidateApplicationImagesDomainService validateApplicationImagesDomainService =
        new ValidateApplicationImagesDomainServiceImpl();

    @Mock
    private GenericNotificationConfigService genericNotificationConfigService;

    private static final CertificateInfo VALID_CERT_INFO = new CertificateInfo(new Date(), "CN=unit-tests", "CN=unit-tests", "SHA256:abc");

    @BeforeEach
    public void setup() {
        GraviteeContext.cleanContext();
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenReturn(VALID_CERT_INFO);
        lenient().when(federatedSubscriptionsClosureDomainService.closeAll(any(), any())).thenReturn(DeletionWarning.NONE);
        lenient()
            .when(federatedSubscriptionsClosureDomainService.closeAllOrInGraviteeOnly(any(), anyBoolean(), any()))
            .thenReturn(DeletionWarning.NONE);
        lenient().when(federatedSubscriptionsClosureDomainService.releaseClosedByProvider(any(), any())).thenReturn(DeletionWarning.NONE);
    }

    @Test
    public void shouldCreateForUser() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(UserEntity.class));
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.create(
            GraviteeContext.getExecutionContext(),
            newApplication,
            USER_NAME
        );

        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());
        verify(applicationRepository).create(argThat(appToCreate -> appToCreate.getGroups().isEmpty()));
    }

    @Test
    public void shouldLeaveCertificateHooksOffTheDefaultMailNotification() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(application.getId()).thenReturn("app-1");
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        UserEntity user = new UserEntity();
        user.setEmail("owner@example.com");
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(user);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);

        ArgumentCaptor<GenericNotificationConfigEntity> notification = ArgumentCaptor.forClass(GenericNotificationConfigEntity.class);
        verify(genericNotificationConfigService).create(notification.capture());
        Assertions.assertThat(notification.getValue().getHooks())
            .contains(ApplicationHook.SUBSCRIPTION_NEW.name())
            .doesNotContain(
                ApplicationHook.CSR_UPLOAD.name(),
                ApplicationHook.CERTIFICATE_UPLOADED.name(),
                ApplicationHook.CERTIFICATE_EXPIRY.name()
            );
    }

    @Test
    public void shouldCreateAppWithDefaultGroup() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");

        GroupEntity defaultGroupToAdd = new GroupEntity();
        defaultGroupToAdd.setId("default-group-to-add");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Set.of(defaultGroupToAdd));
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(UserEntity.class));
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.create(
            GraviteeContext.getExecutionContext(),
            newApplication,
            USER_NAME
        );

        assertNotNull(applicationEntity);
        verify(applicationRepository).create(
            argThat(appToCreate -> appToCreate.getGroups().size() == 1 && appToCreate.getGroups().contains("default-group-to-add"))
        );
    }

    @Test
    public void shouldRemoveAForeignGroupWhenCreateClaimsKubernetesOrigin() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(newApplication.getGroups()).thenReturn(Set.of("foreign-group"));
        when(newApplication.getOrigin()).thenReturn(Origin.KUBERNETES);
        when(groupService.retainGroupsTheCallerMayAssign(any(), any(), any(), any())).thenReturn(Set.of());
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(UserEntity.class));
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);

        verify(groupService).retainGroupsTheCallerMayAssign(any(), eq(USER_NAME), eq(Set.of("foreign-group")), eq(Set.of()));
        verify(newApplication).setGroups(Set.of());
    }

    @Test
    public void shouldCreateWithMultipleCertificates() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    java.util.List.of(
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("cert-1", null, null, VALID_PEM),
                        new io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate("cert-2", null, null, "another-pem")
                    )
                )
                .build()
        );
        when(newApplication.getSettings()).thenReturn(settings);
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(UserEntity.class));
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.create(
            GraviteeContext.getExecutionContext(),
            newApplication,
            USER_NAME
        );

        assertNotNull(applicationEntity);
        // Verify both certificates were created with their names
        verify(clientCertificateCrudService, times(2)).create(any(), any());
        verify(clientCertificateCrudService).create(
            any(),
            argThat(cert -> "cert-1".equals(cert.name()) && VALID_PEM.equals(cert.certificate()))
        );
        verify(clientCertificateCrudService).create(
            any(),
            argThat(cert -> "cert-2".equals(cert.name()) && "another-pem".equals(cert.certificate()))
        );
    }

    @Test
    public void shouldCreateAgentApplicationFromAgentSettings() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", CLIENT_ID));
        when(newApplication.getSettings()).thenReturn(settings);
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.AGENT);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("Acts for an agent");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(eq(GraviteeContext.getExecutionContext()), any())).thenReturn(mock(UserEntity.class));
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        final ApplicationEntity applicationEntity = applicationService.create(
            GraviteeContext.getExecutionContext(),
            newApplication,
            USER_NAME
        );

        assertNotNull(applicationEntity);
        verify(applicationRepository).create(
            argThat(
                appToCreate ->
                    appToCreate.getType() == ApplicationType.AGENT &&
                    "agent.support".equals(appToCreate.getMetadata().get("agent_entity_id"))
            )
        );
    }

    @Test
    public void shouldNotCreateAnAgentApplicationWithAClientIdStartingWithTheReservedMtlsRegistrationPrefix() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        settings.setAgent(new AgentSettings("agent.support", "gravitee-mtls-agent-client"));
        when(newApplication.getSettings()).thenReturn(settings);

        assertThrows(ReservedClientIdPrefixException.class, () ->
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME)
        );
        verify(applicationRepository, never()).create(any());
    }

    @Test
    public void shouldNotCreateAgentApplicationWithoutTheAgentLink() {
        assertThrows(InvalidAgentSettingsException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            settings.setAgent(new AgentSettings(" ", CLIENT_ID));
            when(newApplication.getSettings()).thenReturn(settings);

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateASecondApplicationForTheSameAgent() {
        assertThrows(AgentAlreadyLinkedException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            settings.setAgent(new AgentSettings("agent.support", CLIENT_ID));
            when(newApplication.getSettings()).thenReturn(settings);
            when(applicationRepository.existsMetadataEntryForEnv("agent_entity_id", "agent.support", "DEFAULT")).thenReturn(true);

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseClientRegistrationDisable() {
        assertThrows(IllegalStateException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            OAuthClientSettings clientSettings = new OAuthClientSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setOauth(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_REGISTRATION_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.FALSE);

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseAppTypeIsNotAllowed() {
        assertThrows(IllegalStateException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            OAuthClientSettings clientSettings = new OAuthClientSettings();
            clientSettings.setApplicationType("web");
            settings.setOauth(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_REGISTRATION_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseGrantTypesIsEmpty() {
        assertThrows(ApplicationGrantTypesNotFoundException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            OAuthClientSettings clientSettings = new OAuthClientSettings();
            clientSettings.setApplicationType("web");
            settings.setOauth(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_REGISTRATION_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_TYPE_WEB_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseGrantTypesIsNotAllowed() {
        assertThrows(ApplicationGrantTypesNotAllowedException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            OAuthClientSettings clientSettings = new OAuthClientSettings();
            clientSettings.setApplicationType("web");
            clientSettings.setGrantTypes(Arrays.asList("foobar"));
            settings.setOauth(clientSettings);
            ApplicationTypeEntity applicationType = mock(ApplicationTypeEntity.class);
            when(applicationTypeService.getApplicationType(any())).thenReturn(applicationType);
            when(newApplication.getSettings()).thenReturn(settings);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_REGISTRATION_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_TYPE_WEB_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseRedirectURIsNotFound() {
        assertThrows(ApplicationRedirectUrisNotFound.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            OAuthClientSettings clientSettings = new OAuthClientSettings();
            clientSettings.setApplicationType("web");
            clientSettings.setGrantTypes(Arrays.asList("foobar"));
            settings.setOauth(clientSettings);
            ApplicationTypeEntity applicationType = mock(ApplicationTypeEntity.class);
            ApplicationGrantTypeEntity foobar = new ApplicationGrantTypeEntity();
            foobar.setType("foobar");
            when(applicationType.getRequires_redirect_uris()).thenReturn(true);
            when(applicationType.getAllowed_grant_types()).thenReturn(Arrays.asList(foobar));
            when(applicationTypeService.getApplicationType(any())).thenReturn(applicationType);
            when(newApplication.getSettings()).thenReturn(settings);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_REGISTRATION_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.APPLICATION_TYPE_WEB_ENABLED,
                    "DEFAULT",
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(Boolean.TRUE);
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateBecauseClientIdExists() {
        assertThrows(ClientIdAlreadyExistsException.class, () -> {
            Map<String, String> metadata = new HashMap<>();
            metadata.put("client_id", CLIENT_ID);

            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);

            when(applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, CLIENT_ID, "DEFAULT")).thenReturn(true);

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateWithAClientIdStartingWithTheReservedMtlsRegistrationPrefix() throws TechnicalException {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId("Gravitee-MTLS-my-client");
        settings.setApp(clientSettings);
        when(newApplication.getSettings()).thenReturn(settings);

        assertThrows(ReservedClientIdPrefixException.class, () ->
            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME)
        );
        verify(applicationRepository, never()).create(any());
    }

    @Test
    public void shouldNotCreateBecauseClientIdWasTakenConcurrently() {
        assertThrows(ClientIdAlreadyExistsException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);
            when(newApplication.getName()).thenReturn(APPLICATION_NAME);
            when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
            when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

            when(applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, CLIENT_ID, "DEFAULT")).thenReturn(false);
            when(applicationRepository.create(any())).thenThrow(new DuplicateKeyException("client_id already used"));

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @Test
    public void shouldNotCreateCauseSharedApiKeyModeDisabled() {
        assertThrows(InvalidApplicationApiKeyModeException.class, () -> {
            ApplicationSettings settings = new ApplicationSettings();
            SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
            clientSettings.setClientId(CLIENT_ID);
            settings.setApp(clientSettings);
            when(newApplication.getSettings()).thenReturn(settings);

            when(
                parameterService.findAsBoolean(
                    GraviteeContext.getExecutionContext(),
                    Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED,
                    ParameterReferenceType.ENVIRONMENT
                )
            ).thenReturn(false);

            when(newApplication.getApiKeyMode()).thenReturn(io.gravitee.rest.api.model.ApiKeyMode.SHARED);

            applicationService.create(GraviteeContext.getExecutionContext(), newApplication, USER_NAME);
        });
    }

    @SneakyThrows
    @Test
    public void shouldNotCreateBecauseOfInvalidClientCertificate() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(
            TlsSettings.builder()
                .clientCertificate(
                    """
                    -----BEGIN CERTIFICATE-----
                    This one is invalid
                    -----END CERTIFICATE-----
                    """
                )
                .build()
        );
        when(newApplication.getSettings()).thenReturn(settings);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenThrow(
            new ClientCertificateInvalidException()
        );

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        Assertions.assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME))
            .isInstanceOf(ClientCertificateInvalidException.class)
            .hasMessage("An error has occurred while parsing client certificate");
    }

    @SneakyThrows
    @Test
    public void shouldNotCreateBecauseOfNotRecognizedClientCertificate() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(
            TlsSettings.builder()
                .clientCertificate(
                    """
                    no certificate header, so no parsed as an exception by the library.
                    """
                )
                .build()
        );
        when(newApplication.getSettings()).thenReturn(settings);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenThrow(
            new ClientCertificateEmptyException()
        );

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        Assertions.assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME))
            .isInstanceOf(ClientCertificateEmptyException.class)
            .hasMessage("No certificate can be extracted");
    }

    @SneakyThrows
    @Test
    public void shouldNotCreateBecauseOfAlreadyUsedClientCertificate() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenThrow(
            ClientCertificateAlreadyUsedException.class
        );

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        Assertions.assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME))
            .isInstanceOf(ClientCertificateAlreadyUsedException.class)
            .hasMessageContaining("is already used by another active application");
    }

    @SneakyThrows
    @Test
    public void shouldNotCreateBecauseOfCertificateAuthorityCertificate() {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(TlsSettings.builder().clientCertificate(VALID_CA_PEM).build());
        when(newApplication.getSettings()).thenReturn(settings);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any())).thenThrow(
            new ClientCertificateAuthorityException()
        );

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        Assertions.assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME))
            .isInstanceOf(ClientCertificateAuthorityException.class)
            .hasMessage("Certificate Authorities are not supported, requires a client certificate");
    }

    @Test
    public void shouldCreateOauthApp() throws TechnicalException {
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.BROWSER);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(any(), any())).thenReturn(mock(UserEntity.class));

        // client registration is enabled, and browser app type also
        when(
            parameterService.findAsBoolean(any(), eq(Key.APPLICATION_REGISTRATION_ENABLED), any(), eq(ParameterReferenceType.ENVIRONMENT))
        ).thenReturn(true);
        when(
            parameterService.findAsBoolean(any(), eq(Key.APPLICATION_TYPE_BROWSER_ENABLED), any(), eq(ParameterReferenceType.ENVIRONMENT))
        ).thenReturn(true);

        // oauth app setting contains everything required
        ApplicationSettings settings = new ApplicationSettings();
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setGrantTypes(List.of("application-grant-type"));
        oAuthClientSettings.setApplicationType("BROWSER");
        settings.setOauth(oAuthClientSettings);
        when(newApplication.getSettings()).thenReturn(settings);

        // mock application type service
        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("application-grant-type");
        applicationGrantTypeEntity.setResponse_types(List.of("response-type"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        when(applicationTypeService.getApplicationType("BROWSER")).thenReturn(applicationTypeEntity);

        // the creating user's persisted IdP claims must be threaded into the DCR registration call
        Map<String, String> idpClaims = Map.of("org_id", "org_acme_12345");
        when(userService.findIdpClaims(any(), eq(USER_NAME))).thenReturn(idpClaims);

        // mock response from DCR with a new client ID
        ClientRegistrationResponse clientRegistrationResponse = new ClientRegistrationResponse();
        clientRegistrationResponse.setClientId("client-id-from-clientRegistration");
        when(clientRegistrationService.register(any(), any(), any())).thenReturn(clientRegistrationResponse);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        applicationService.create(EXECUTION_CONTEXT, newApplication, USER_NAME);

        // ensure app has been created with client_id from DCR in metadata
        verify(applicationRepository).create(
            argThat(app -> app.getMetadata().get(METADATA_CLIENT_ID).equals("client-id-from-clientRegistration"))
        );
        // ensure the user's persisted IdP claims were passed through to the DCR registration (the new wiring)
        verify(clientRegistrationService).register(any(), any(), eq(idpClaims));
    }

    private static final String VALID_PEM = """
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

    private static final String VALID_CA_PEM = """
        -----BEGIN CERTIFICATE-----
        MIIGAzCCA+ugAwIBAgIUcso7he1LovzeKw5od1lZD3vlNOAwDQYJKoZIhvcNAQEL
        BQAwgZAxKTAnBgkqhkiG9w0BCQEWGmNvbnRhY3RAZ3Jhdml0ZWVzb3VyY2UuY29t
        MRAwDgYDVQQDDAdBUElNX0NOMQ0wCwYDVQQLDARBUElNMRQwEgYDVQQKDAtBUElN
        X1Rlc3RlcjEOMAwGA1UEBwwFTGlsbGUxDzANBgNVBAgMBkZyYW5jZTELMAkGA1UE
        BhMCRlIwHhcNMjQwODI4MDY0NzMzWhcNMzQwODI2MDY0NzMzWjCBkDEpMCcGCSqG
        SIb3DQEJARYaY29udGFjdEBncmF2aXRlZXNvdXJjZS5jb20xEDAOBgNVBAMMB0FQ
        SU1fQ04xDTALBgNVBAsMBEFQSU0xFDASBgNVBAoMC0FQSU1fVGVzdGVyMQ4wDAYD
        VQQHDAVMaWxsZTEPMA0GA1UECAwGRnJhbmNlMQswCQYDVQQGEwJGUjCCAiIwDQYJ
        KoZIhvcNAQEBBQADggIPADCCAgoCggIBAMOEVa4niB+yfSz9+cxoydZTMoHVPUEJ
        6o4NT34pcGf4Q6+DwNmV3Lrk291rw4hhXnlzflw4AOEZEbbpVBCC304vfjSt+enE
        MP8AtuIAsAJXjKMNBO3saD+6fhLdyIdz3rjq+fMcIAcjGFGQqgQJoniLnrnDU3ee
        WX0XnRHFOB1iGfMZ2X+0PptKvKH8Pq33er6tCCCH2cA7Owc4+6herDtP4oQ+xSqY
        spEORK37iRg7Pm8NgA/GsfjBIDjyjBsYN+waNGuS02MR8znQfgk+DjZlc4+e93vK
        VJfTzgMdOG1a/imB1mdwZvO1l9nSlArJlfvItCzi+2dc6Us67Pp8XyCiHK/2I7nJ
        DBDs84o3SA4uWe6SXfOGulTma6ENPsKC5Oh8VbbZvubbgNqFRCY19yz66zhq4wH4
        7W90TGZelHez6Dk/cCnl3WRPljuEzRcqRiU8YWdMCVqAfjdgxdSiQCOWa+Ug7Hlz
        LUvRcCAS2i20oGePKJ1Zl9IJuoik8QCovzjPP4bGgySTzvlhuKB7kyxJ6EDmo1Ic
        k2HVr0VvLRV4O1gT2lGFSu2k0QquV6WeKoQni+/oZfMRv1LTc0m+r34PN+ZdL+01
        2Bkcs2lmdp5oTwbSjw8w76Yf1vtz0SSwaQDgss8t0dJZNPECnHL+wki5byyrsdBM
        bJbovk7g8HUJAgMBAAGjUzBRMB0GA1UdDgQWBBQ3IIhDN+2FihTlbDjDIPdXjIEz
        GDAfBgNVHSMEGDAWgBQ3IIhDN+2FihTlbDjDIPdXjIEzGDAPBgNVHRMBAf8EBTAD
        AQH/MA0GCSqGSIb3DQEBCwUAA4ICAQBCyUHgdsx5tG09ol5PoHULn7QpUNYqdRo2
        Go3Qy+VTl1PngnKzWcpzFgc4zf+gaQG55KelulqOSAr13GBL2Wd9u7diM5OQQ6pK
        dhxWu9i2U/7LMSASYpNgawHTVdZ6tLi5hPxL8WQxoEBtXGIynQNKI6z76AjZwRcr
        fgq+CB2Ai8jcJxWCcMfbABPAPSwK9bRAmuP95+K7CXiCOvVnHQFQT3xMw4yyZ2Qq
        HrAL42RGyiejAx8eraE8fH8Dq9iWn6q91WY60nesyOnZLkZz/c8mTvibCE97d767
        rJUJREeS4MHFOw/wHXN/JeLryedUGSR4pEllBS/QjUhiUysvM+02a1XuwP0qD/5v
        697tDuozn/i7N9O0ThbZNR9KlSSMqAJ1iWpijt7e7Rr/CqP/42HYOZSyuoYGiydA
        P5TTsFBjbDTs2XtPEjPkoZ2vzegKLcT7H/pBtNHdwNnEcLbgDLwMGwxWI6urkjx4
        uz/iY/SibzgTnuxgTjW03HFVOFq9w2Tv/4qFNJrCxt+aQwG4RjnS77zS4AFoJ6ZI
        YQvqCvXVVosYZWLZGkbQSc2iNS2Wr5dFqngl3py6kps8BcUDzF/J/9QLMLI3ZTUt
        P5EfACFOUJGjCiuDC02wG2mO44Y98bT3oIMdjH9haMd5eoEAxmFy+M4UVTa2YK6u
        Q6teMha+jg==
        -----END CERTIFICATE-----""";

    @Test
    public void shouldHandleAdditionalClientMetadata() throws TechnicalException {
        var additionalClientMetadata = Map.of("policy_uri", "http://example.com/policy");

        // Mock OAuthClientSettings
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setAdditionalClientMetadata(additionalClientMetadata);
        oAuthClientSettings.setApplicationType("BROWSER");
        oAuthClientSettings.setGrantTypes(List.of("authorization_code"));

        // Mock ApplicationSettings
        ApplicationSettings settings = new ApplicationSettings();
        settings.setOauth(oAuthClientSettings);
        when(newApplication.getSettings()).thenReturn(settings);

        // Mock other necessary methods
        when(application.getName()).thenReturn(APPLICATION_NAME);
        when(application.getType()).thenReturn(ApplicationType.BROWSER);
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(applicationRepository.create(any())).thenReturn(application);
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(newApplication.getDescription()).thenReturn("My description");
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(userService.findById(any(), any())).thenReturn(mock(UserEntity.class));

        // Mock application type service
        ApplicationTypeEntity applicationTypeEntity = new ApplicationTypeEntity();
        ApplicationGrantTypeEntity applicationGrantTypeEntity = new ApplicationGrantTypeEntity();
        applicationGrantTypeEntity.setType("authorization_code");
        applicationGrantTypeEntity.setResponse_types(List.of("code"));
        applicationTypeEntity.setAllowed_grant_types(List.of(applicationGrantTypeEntity));
        applicationTypeEntity.setRequires_redirect_uris(false);
        when(applicationTypeService.getApplicationType("BROWSER")).thenReturn(applicationTypeEntity);

        // Mock response from DCR with a new client ID
        ClientRegistrationResponse clientRegistrationResponse = new ClientRegistrationResponse();
        clientRegistrationResponse.setClientId("client-id-from-clientRegistration");
        when(clientRegistrationService.register(any(), any(), any())).thenReturn(clientRegistrationResponse);
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();

        // Enable DCR
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.APPLICATION_REGISTRATION_ENABLED,
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);

        // Enable BROWSER application type
        when(
            parameterService.findAsBoolean(
                GraviteeContext.getExecutionContext(),
                Key.APPLICATION_TYPE_BROWSER_ENABLED,
                "DEFAULT",
                ParameterReferenceType.ENVIRONMENT
            )
        ).thenReturn(Boolean.TRUE);

        // Call the create method
        ApplicationEntity applicationEntity = applicationService.create(EXECUTION_CONTEXT, newApplication, USER_NAME);

        // Verify that the additionalClientMetadata is handled properly
        assertNotNull(applicationEntity);
        assertEquals(APPLICATION_NAME, applicationEntity.getName());
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "data:text/html;base64,Y29udGVudA==", "data:image/svg+xml;base64,Y29udGVudA==", "data:image/SVG+xml;base64,Y29udGVudA==",
        }
    )
    void should_not_create_with_an_unsupported_picture_or_background(String image) throws TechnicalException {
        when(newApplication.getSettings()).thenReturn(ApplicationSettings.builder().app(new SimpleApplicationSettings()).build());
        when(newApplication.getPicture()).thenReturn(image);
        when(newApplication.getBackground()).thenReturn(image);

        assertThatThrownBy(() -> applicationService.create(EXECUTION_CONTEXT, newApplication, USER_NAME))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessage(
                "Invalid application picture: unsupported image media type, Invalid application background: unsupported image media type"
            );
        verify(applicationRepository, never()).create(any());
    }

    @Test
    public void should_not_store_certificates_when_the_application_insert_fails() throws TechnicalException {
        when(newApplication.getSettings()).thenReturn(settingsWithCertificates("cert-1", "cert-2"));
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(applicationRepository.create(any())).thenThrow(new TechnicalException("insert failed"));

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME)).isInstanceOf(
            TechnicalManagementException.class
        );
        verify(applicationRepository).create(any());
        verify(clientCertificateCrudService, never()).create(any(), any());
    }

    @Test
    public void should_not_insert_the_application_when_a_certificate_is_invalid() throws TechnicalException {
        when(newApplication.getSettings()).thenReturn(settingsWithCertificates("cert-1", "cert-2"));
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(clientCertificateValidationDomainService.validateForCreation(any(), any(), any()))
            .thenReturn(VALID_CERT_INFO)
            .thenThrow(new ClientCertificateAuthorityException());

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME)).isInstanceOf(
            ClientCertificateAuthorityException.class
        );
        verify(applicationRepository, never()).create(any());
        verify(clientCertificateCrudService, never()).create(any(), any());
    }

    @Test
    public void should_keep_an_application_created_with_a_given_id_when_storing_a_certificate_fails() throws TechnicalException {
        var storeFailure = givenAnApplicationWhoseSecondCertificateIsNotStored();
        when(newApplication.getId()).thenReturn("app-id");

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME)).isSameAs(storeFailure);
        verify(membershipService).addRoleToMemberOnReference(
            executionContext,
            new MembershipService.MembershipReference(MembershipReferenceType.APPLICATION, "app-id"),
            new MembershipService.MembershipMember(USER_NAME, null, MembershipMemberType.USER),
            new MembershipService.MembershipRole(RoleScope.APPLICATION, SystemRole.PRIMARY_OWNER.name())
        );
        verify(applicationRepository, never()).update(any());
        verify(clientCertificateCrudService, never()).deleteByApplicationId(any());
    }

    @Test
    public void should_archive_an_application_created_with_a_generated_id_when_storing_a_certificate_fails() throws TechnicalException {
        var storeFailure = givenAnApplicationWhoseSecondCertificateIsNotStored();
        when(applicationRepository.findById("app-id")).thenReturn(Optional.of(application));

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME)).isSameAs(storeFailure);
        verify(application).setStatus(ApplicationStatus.ARCHIVED);
        verify(applicationRepository).update(application);
        verify(clientCertificateCrudService).deleteByApplicationId("app-id");
    }

    @Test
    public void should_return_the_storage_error_when_the_application_cannot_be_archived() throws TechnicalException {
        var storeFailure = givenAnApplicationWhoseSecondCertificateIsNotStored();
        var archiveFailure = new TechnicalException("archive failed");
        when(applicationRepository.findById("app-id")).thenThrow(archiveFailure);

        ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        assertThatThrownBy(() -> applicationService.create(executionContext, newApplication, USER_NAME))
            .isSameAs(storeFailure)
            .satisfies(error -> assertThat(error.getSuppressed()).singleElement().extracting(Throwable::getCause).isSameAs(archiveFailure));
    }

    private TechnicalManagementException givenAnApplicationWhoseSecondCertificateIsNotStored() throws TechnicalException {
        when(newApplication.getSettings()).thenReturn(settingsWithCertificates("cert-1", "cert-2"));
        when(newApplication.getName()).thenReturn(APPLICATION_NAME);
        when(groupService.findByEvent(eq(GraviteeContext.getCurrentEnvironment()), any())).thenReturn(Collections.emptySet());
        when(applicationConverter.toApplication(any(NewApplicationEntity.class))).thenCallRealMethod();
        when(application.getId()).thenReturn("app-id");
        when(applicationRepository.create(any())).thenReturn(application);
        when(userService.findById(GraviteeContext.getExecutionContext(), USER_NAME)).thenReturn(mock(UserEntity.class));
        var storeFailure = new TechnicalManagementException("certificate not stored");
        when(clientCertificateCrudService.create(eq("app-id"), any())).thenReturn(null).thenThrow(storeFailure);
        return storeFailure;
    }

    private static ApplicationSettings settingsWithCertificates(String... certificateNames) {
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings clientSettings = new SimpleApplicationSettings();
        clientSettings.setClientId(CLIENT_ID);
        settings.setApp(clientSettings);
        settings.setTls(
            TlsSettings.builder()
                .clientCertificates(
                    Arrays.stream(certificateNames)
                        .map(name -> new CreateClientCertificate(name, null, null, VALID_PEM))
                        .toList()
                )
                .build()
        );
        return settings;
    }
}
