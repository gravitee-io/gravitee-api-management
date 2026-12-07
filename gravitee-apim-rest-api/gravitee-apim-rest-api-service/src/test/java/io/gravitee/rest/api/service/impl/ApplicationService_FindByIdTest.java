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

import static io.gravitee.repository.management.model.Application.METADATA_REGISTRATION_PAYLOAD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.model.ApiKeyMode;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.application.ClientRegistrationService;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author Florent CHAMFROY (forent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApplicationService_FindByIdTest {

    private static final String APPLICATION_ID = "id-app";

    @InjectMocks
    private ApplicationServiceImpl applicationService = new ApplicationServiceImpl();

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private MembershipService membershipService;

    @Mock
    private UserService userService;

    @Mock
    private Application application;

    @Mock
    private ClientCertificateCrudService clientCertificateCrudService;

    @Mock
    private ClientRegistrationService clientRegistrationService;

    @BeforeEach
    public void setUp() {
        GraviteeContext.setCurrentEnvironment("DEFAULT");
        when(application.getEnvironmentId()).thenReturn("DEFAULT");
    }

    @AfterEach
    public void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    public void shouldFindById() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);

        when(clientCertificateCrudService.findByApplicationIdAndStatuses(any(), any(), any())).thenReturn(
            List.of(
                clientCertificate("old", Date.from(Instant.now().minus(1, ChronoUnit.DAYS))),
                clientCertificate("most_recent", Date.from(Instant.now().plus(1, ChronoUnit.DAYS))),
                clientCertificate("now", Date.from(Instant.now()))
            )
        );

        final ApplicationEntity applicationEntity = applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);
        assertNotNull(applicationEntity);
        assertThat(applicationEntity.getSettings().getTls().getClientCertificates())
            .extracting("certificate")
            .containsExactly("old", "now", "most_recent");
        assertThat(applicationEntity.getSettings().getTls().getClientCertificate()).isNull();
    }

    @Test
    public void shouldFindByIdWithLegacyCert() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getName()).thenReturn("app-1");

        // same name as app, only one certificate => legacy/migrated cert
        ClientCertificate clientCertificate = new ClientCertificate("app-1", "certificate", null, null);
        when(clientCertificateCrudService.findByApplicationIdAndStatuses(any(), any(), any())).thenReturn(List.of(clientCertificate));

        final ApplicationEntity applicationEntity = applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);
        assertNotNull(applicationEntity);
        assertThat(applicationEntity.getSettings().getTls().getClientCertificate()).isEqualTo("certificate");
        assertThat(applicationEntity.getSettings().getTls().getClientCertificates()).isNull();
    }

    @Test
    public void should_find_by_id_with_oauth_client_settings() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(application.getType()).thenReturn(ApplicationType.BACKEND_TO_BACKEND);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getMetadata()).thenReturn(
            Map.of(METADATA_REGISTRATION_PAYLOAD, "{\"client_id\":\"my-client-id\",\"client_secret\":\"my-client-secret\"}")
        );

        final ApplicationEntity applicationEntity = applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);

        assertThat(applicationEntity.getSettings().getOauth().getClientSecret()).isEqualTo("my-client-secret");
    }

    private static ClientCertificate clientCertificate(String cert, Date createdAt) {
        return new ClientCertificate(
            "id",
            "crossId",
            APPLICATION_ID,
            "test",
            null,
            null,
            createdAt,
            null,
            cert,
            null,
            null,
            null,
            null,
            null,
            null
        );
    }

    @Test
    public void shouldFindByIdWithNullCertName() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(application.getStatus()).thenReturn(ApplicationStatus.ACTIVE);
        when(application.getType()).thenReturn(ApplicationType.SIMPLE);
        when(application.getApiKeyMode()).thenReturn(ApiKeyMode.UNSPECIFIED);
        when(application.getName()).thenReturn("app-1");

        ClientCertificate clientCertificate = new ClientCertificate(
            "id",
            "crossId",
            APPLICATION_ID,
            null,
            null,
            null,
            Date.from(Instant.now()),
            null,
            "certificate",
            null,
            null,
            null,
            null,
            null,
            null
        );
        when(clientCertificateCrudService.findByApplicationIdAndStatuses(any(), any(), any())).thenReturn(List.of(clientCertificate));

        final ApplicationEntity applicationEntity = applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);
        assertNotNull(applicationEntity);
        assertThat(applicationEntity.getSettings().getTls().getClientCertificates()).hasSize(1);
        assertThat(applicationEntity.getSettings().getTls().getClientCertificate()).isNull();
    }

    @Test
    public void shouldNotFindByIdBecauseNotExists() throws TechnicalException {
        assertThrows(ApplicationNotFoundException.class, () -> {
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.empty());
            applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);
        });
    }

    @Test
    public void shouldNotFindByIdBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(applicationRepository.findById(APPLICATION_ID)).thenThrow(TechnicalException.class);

            applicationService.findById(GraviteeContext.getExecutionContext(), APPLICATION_ID);
        });
    }
}
