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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class CertificateOnlyNotConfirmedNotificationTemplatesTest {

    private static final String ORGANIZATION_ID = "ORG_ID";
    // The default templates ship with the distribution, which is not on this module's classpath.
    // The path is relative to this module's base directory, which is where Maven runs the tests.
    private static final Path TEMPLATES_DIRECTORY = Path.of(
        "../../gravitee-apim-distribution/gravitee-apim-distribution-standalone/gravitee-apim-distribution-standalone-rest-api/src/main/resources/templates"
    );
    private static final String DISABLE_BASIC_AUTH = "Disable basic authentication";
    private static final String CHECK_AGENT_READ = "Check that the integration's agent can read these brokers";
    private static final String CHECK_PRODUCT = "Check that the product still exists in Event Portal";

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

    @ParameterizedTest
    @ValueSource(strings = { "EMAIL", "PORTAL" })
    void should_give_the_basic_authentication_remedy_only_when_basic_authentication_is_enabled(String channel) {
        var notice = render(channel, "BASIC_AUTH_ENABLED");

        assertThat(notice).contains(DISABLE_BASIC_AUTH).doesNotContain(CHECK_AGENT_READ).doesNotContain(CHECK_PRODUCT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "EMAIL", "PORTAL" })
    void should_give_the_read_remedy_when_the_setting_could_not_be_read(String channel) {
        var notice = render(channel, "NOT_READ");

        assertThat(notice).contains(CHECK_AGENT_READ).doesNotContain(DISABLE_BASIC_AUTH).doesNotContain(CHECK_PRODUCT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "EMAIL", "PORTAL" })
    void should_give_the_product_remedy_when_a_broker_could_not_be_resolved(String channel) {
        var notice = render(channel, "NOT_RESOLVED");

        assertThat(notice).contains(CHECK_PRODUCT).doesNotContain(DISABLE_BASIC_AUTH).doesNotContain(CHECK_AGENT_READ);
    }

    @ParameterizedTest
    @ValueSource(strings = { "EMAIL", "PORTAL" })
    void should_give_the_remedy_of_each_kind_of_issue_it_carries(String channel) {
        var notice = render(channel, "BASIC_AUTH_ENABLED,NOT_READ,NOT_RESOLVED");

        assertThat(notice).contains(DISABLE_BASIC_AUTH).contains(CHECK_AGENT_READ).contains(CHECK_PRODUCT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "EMAIL", "PORTAL" })
    void should_render_the_reason_without_any_remedy_when_the_issues_are_absent(String channel) {
        var notice = service.resolveTemplateWithParam(
            ORGANIZATION_ID,
            "API.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED." + channel,
            Map.of("api", Map.of("name", "Orders"), "certificateOnlyHoldReason", "Broker of Orders could not be resolved")
        );

        assertThat(notice)
            .contains("Broker of Orders could not be resolved")
            .contains("releases the holds")
            .doesNotContain(DISABLE_BASIC_AUTH)
            .doesNotContain(CHECK_AGENT_READ)
            .doesNotContain(CHECK_PRODUCT);
    }

    @Test
    void should_escape_the_markup_of_the_api_name_and_the_reason_in_the_email() {
        var notice = service.resolveTemplateWithParam(
            ORGANIZATION_ID,
            "API.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED.EMAIL",
            Map.of("api", Map.of("name", "<i>Orders</i>"), "certificateOnlyHoldReason", "basic authentication enabled on <b>vpn-1</b>")
        );

        assertThat(notice)
            .contains("&lt;i&gt;Orders&lt;/i&gt;")
            .contains("basic authentication enabled on &lt;b&gt;vpn-1&lt;/b&gt;")
            .doesNotContain("<i>")
            .doesNotContain("<b>");
    }

    private String render(String channel, String issues) {
        return service.resolveTemplateWithParam(
            ORGANIZATION_ID,
            "API.FEDERATED_CERTIFICATE_ONLY_NOT_CONFIRMED." + channel,
            Map.of(
                "api",
                Map.of("name", "Orders"),
                "certificateOnlyHoldReason",
                "certificate-only access is not confirmed: the reason",
                "certificateOnlyHoldIssues",
                issues
            )
        );
    }
}
