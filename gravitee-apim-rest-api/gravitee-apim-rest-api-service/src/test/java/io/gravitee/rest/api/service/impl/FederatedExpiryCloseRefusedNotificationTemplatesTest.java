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
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class FederatedExpiryCloseRefusedNotificationTemplatesTest {

    private static final String ORGANIZATION_ID = "ORG_ID";
    // The default templates ship with the distribution, which is not on this module's classpath.
    private static final String TEMPLATES_DIRECTORY =
        "../../gravitee-apim-distribution/gravitee-apim-distribution-standalone/gravitee-apim-distribution-standalone-rest-api/src/main/resources/templates";

    private NotificationTemplateServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        GraviteeContext.setCurrentOrganization(ORGANIZATION_ID);
        service = new NotificationTemplateServiceImpl();
        ReflectionTestUtils.setField(service, "templatesPath", TEMPLATES_DIRECTORY);
        ReflectionTestUtils.setField(service, "notificationTemplateRepository", mock(NotificationTemplateRepository.class));
        service.afterPropertiesSet();
    }

    @AfterEach
    void tearDown() {
        GraviteeContext.cleanContext();
    }

    @ParameterizedTest
    @ValueSource(strings = { "API", "APPLICATION" })
    void should_escape_the_names_and_the_reason_in_the_email(String scope) {
        var email = service.resolveTemplateWithParam(
            ORGANIZATION_ID,
            scope + ".FEDERATED_EXPIRY_CLOSE_REFUSED.EMAIL",
            Map.of(
                "application",
                Map.of("name", "<b>app</b>"),
                "plan",
                Map.of("name", "<b>plan</b>"),
                "api",
                Map.of("name", "<b>api</b>"),
                "closeRefusalReason",
                "<i>reason</i>"
            )
        );

        assertThat(email)
            .contains("&lt;b&gt;app&lt;/b&gt;", "&lt;b&gt;plan&lt;/b&gt;", "&lt;b&gt;api&lt;/b&gt;", "&lt;i&gt;reason&lt;/i&gt;")
            .doesNotContain("<b>app</b>", "<b>plan</b>", "<b>api</b>", "<i>reason</i>");
    }

    @ParameterizedTest
    @ValueSource(strings = { "API", "APPLICATION" })
    void should_give_the_names_and_the_reason_in_the_portal_notice(String scope) {
        var notice = service.resolveTemplateWithParam(
            ORGANIZATION_ID,
            scope + ".FEDERATED_EXPIRY_CLOSE_REFUSED.PORTAL",
            Map.of(
                "application",
                Map.of("name", "my-app"),
                "plan",
                Map.of("name", "my-plan"),
                "api",
                Map.of("name", "my-api"),
                "closeRefusalReason",
                "the agent is not connected"
            )
        );

        assertThat(notice).contains("my-app", "my-plan", "the agent is not connected");
    }
}
