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
import static org.mockito.Mockito.mock;

import io.gravitee.repository.management.api.NotificationTemplateRepository;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class SelfHostedBrokerDroppedNotificationTemplatesTest {

    private static final String ORGANIZATION_ID = "ORG_ID";
    // The default templates ship with the distribution, which is not on this module's classpath.
    private static final Path TEMPLATES_DIRECTORY = Path.of(
        "../../gravitee-apim-distribution/gravitee-apim-distribution-standalone/gravitee-apim-distribution-standalone-rest-api/src/main/resources/templates"
    );
    private static final Map<String, Object> MODEL = Map.of("integration", Map.of("name", "Solace <prod>"), "messagingServiceId", "ms-1");

    private NotificationTemplateServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        GraviteeContext.setCurrentOrganization(ORGANIZATION_ID);
        service = new NotificationTemplateServiceImpl();
        ReflectionTestUtils.setField(service, "templatesPath", TEMPLATES_DIRECTORY.toString());
        ReflectionTestUtils.setField(service, "notificationTemplateRepository", mock(NotificationTemplateRepository.class));
        service.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @Test
    void should_name_the_integration_and_the_messaging_service_in_the_email() {
        var body = service.resolveTemplateWithParam(ORGANIZATION_ID, "PORTAL.SELF_HOSTED_BROKER_DROPPED.EMAIL", MODEL);

        assertThat(body)
            .contains("<code>ms-1</code>")
            .contains("<b>Solace &lt;prod&gt;</b>")
            .contains("self-hosted declaration is dropped");
    }

    @Test
    void should_name_the_integration_and_the_messaging_service_in_the_portal_notification() {
        var message = service.resolveTemplateWithParam(ORGANIZATION_ID, "PORTAL.SELF_HOSTED_BROKER_DROPPED.PORTAL", MODEL);

        assertThat(message).contains("Messaging service ms-1 of Solace <prod>").contains("self-hosted declaration is dropped");
    }
}
