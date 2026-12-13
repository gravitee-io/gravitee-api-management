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
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class SubscriptionRejectedNotificationTemplatesTest {

    private static final String ORGANIZATION_ID = "ORG_ID";
    // The default templates ship with the distribution, which is not on this module's classpath.
    // The path is relative to this module's base directory, which is where Maven runs the tests.
    private static final Path TEMPLATES_DIRECTORY = Path.of(
        "../../gravitee-apim-distribution/gravitee-apim-distribution-standalone/gravitee-apim-distribution-standalone-rest-api/src/main/resources/templates"
    );
    private static final String INTEGRATION_ERROR = "Registration <registration-1> already holds another CN";
    private static final String ERROR_LABEL = "Error reported by the federation agent";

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
    void should_show_the_integration_error_in_the_api_email_when_set() {
        var body = render("API.SUBSCRIPTION_REJECTED.EMAIL", model(INTEGRATION_ERROR));

        assertThat(body)
            .contains("has been rejected")
            .contains(ERROR_LABEL)
            .contains("Registration &lt;registration-1&gt; already holds another CN");
    }

    @Test
    void should_render_nothing_of_the_integration_error_in_the_api_email_when_absent() {
        var body = render("API.SUBSCRIPTION_REJECTED.EMAIL", model(null));

        assertThat(body).contains("has been rejected").contains("Short reason").doesNotContain(ERROR_LABEL);
    }

    @Test
    void should_show_the_integration_error_in_the_api_portal_notification_when_set() {
        var message = render("API.SUBSCRIPTION_REJECTED.PORTAL", model(INTEGRATION_ERROR));

        assertThat(message).contains("was rejected.").contains(ERROR_LABEL + ": " + INTEGRATION_ERROR);
    }

    @Test
    void should_keep_a_long_integration_error_whole_in_the_email_and_within_the_stored_message_size_in_the_portal() {
        var longError = "x".repeat(5000);

        var body = render("API.SUBSCRIPTION_REJECTED.EMAIL", model(longError));
        var message = render("API.SUBSCRIPTION_REJECTED.PORTAL", model(longError));

        assertThat(body).contains(longError);
        assertThat(message).contains(ERROR_LABEL).contains("x".repeat(1900)).doesNotContain("x".repeat(2001));
        assertThat(message.length()).isLessThan(4000);
    }

    @Test
    void should_render_nothing_of_the_integration_error_in_the_api_portal_notification_when_absent() {
        var message = render("API.SUBSCRIPTION_REJECTED.PORTAL", model(null));

        assertThat(message).contains("was rejected.").doesNotContain(ERROR_LABEL);
    }

    @Test
    void should_render_nothing_of_the_integration_error_in_the_application_notifications_without_it() {
        var email = render("APPLICATION.SUBSCRIPTION_REJECTED.EMAIL", model(null));
        var message = render("APPLICATION.SUBSCRIPTION_REJECTED.PORTAL", model(null));

        assertThat(email).contains("has been rejected").doesNotContain(ERROR_LABEL);
        assertThat(message).contains("was rejected.").doesNotContain(ERROR_LABEL);
    }

    private String render(String templateName, Map<String, Object> model) {
        return service.resolveTemplateWithParam(ORGANIZATION_ID, templateName, model);
    }

    private static Map<String, Object> model(String integrationError) {
        Map<String, Object> model = new HashMap<>();
        model.put("api", Map.of("name", "Orders"));
        model.put("application", Map.of("name", "Billing"));
        model.put("plan", Map.of("name", "mTLS"));
        model.put("subscription", Map.of("reason", "Short reason"));
        if (integrationError != null) {
            model.put("integrationError", integrationError);
        }
        return model;
    }
}
