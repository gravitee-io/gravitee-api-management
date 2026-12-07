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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.configuration.application.ClientRegistrationService;
import java.util.Map;
import java.util.Optional;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApplicationService_FindByIdAsMapTest {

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
    private EnvironmentService environmentService;

    @Mock
    private io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService clientCertificateCrudService;

    @Mock
    private ClientRegistrationService clientRegistrationService;

    @Test
    public void shouldFindByIdAsMap() throws TechnicalException {
        Application application = new Application();
        application.setEnvironmentId("env-id");
        application.setId("my-id");
        application.setName("my-name");
        application.setPicture("my-picture");
        application.setStatus(ApplicationStatus.ACTIVE);
        application.setDescription("my test application");

        EnvironmentEntity environment = new EnvironmentEntity();
        environment.setId("env-id");
        environment.setOrganizationId("org-id");

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(environmentService.findById("env-id")).thenReturn(environment);

        Map<String, Object> resultMap = applicationService.findByIdAsMap(APPLICATION_ID);

        assertEquals("my-id", resultMap.get("id"));
        assertEquals("my-name", resultMap.get("name"));
        assertEquals("ACTIVE", resultMap.get("status"));
        assertEquals("my test application", resultMap.get("description"));

        // picture has been explicitly removed from map data
        assertFalse(resultMap.containsKey("picture"));
    }

    @Test
    public void should_map_an_oauth_application_with_its_client_id_only() throws TechnicalException {
        Application application = new Application();
        application.setId(APPLICATION_ID);
        application.setEnvironmentId("env-id");
        application.setStatus(ApplicationStatus.ACTIVE);
        application.setType(ApplicationType.BACKEND_TO_BACKEND);
        application.setMetadata(
            Map.of(Application.METADATA_REGISTRATION_PAYLOAD, "{\"client_id\":\"my-client-id\",\"client_secret\":\"my-secret\"}")
        );

        EnvironmentEntity environment = new EnvironmentEntity();
        environment.setId("env-id");
        environment.setOrganizationId("org-id");

        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(environmentService.findById("env-id")).thenReturn(environment);

        Map<String, Object> resultMap = applicationService.findByIdAsMap(APPLICATION_ID);

        assertThat(resultMap)
            .extractingByKey("settings", InstanceOfAssertFactories.MAP)
            .extractingByKey("oauth", InstanceOfAssertFactories.MAP)
            .containsEntry("client_id", "my-client-id")
            .extractingByKey("client_secret")
            .isNull();
    }
}
