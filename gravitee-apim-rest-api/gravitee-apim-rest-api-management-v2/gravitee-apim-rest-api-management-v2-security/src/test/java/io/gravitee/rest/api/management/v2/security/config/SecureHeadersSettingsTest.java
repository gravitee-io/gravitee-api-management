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
package io.gravitee.rest.api.management.v2.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.rest.api.security.config.AbstractSecurityConfigurerAdapterTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Covers the secure header settings that the shared adapter test leaves at their defaults.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
    classes = {
        BasicSecurityConfigurerAdapter.class,
        AbstractSecurityConfigurerAdapterTest.TestConfig.class,
        BasicSecurityConfigurerAdapterTest.DummyController.class,
    }
)
@WebAppConfiguration
@ActiveProfiles("basic")
@TestPropertySource(properties = { "spring.main.lazy-initialization=true", "jwt.secret=" + SecureHeadersSettingsTest.JWT_SECRET })
class SecureHeadersSettingsTest {

    static final String JWT_SECRET = "a-test-only-jwt-secret-of-at-least-32-bytes";

    abstract static class SecureHeadersScenario {

        @Autowired
        MockMvc mockMvc;

        @Autowired
        Configuration graviteeConfiguration;

        @BeforeEach
        void setUp() {
            when(graviteeConfiguration.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        }

        MockHttpServletResponse openApi() throws Exception {
            return mockMvc.perform(get("/openapi-v2.yaml").secure(true)).andReturn().getResponse();
        }
    }

    @Nested
    @TestPropertySource(properties = { "http.secureHeaders.xframe.action=DENY", "http.secureHeaders.hsts.enabled=false" })
    class DenyFramingWithoutHsts extends SecureHeadersScenario {

        @Test
        void should_deny_framing() throws Exception {
            assertThat(openApi().getHeader("X-Frame-Options")).isEqualTo("DENY");
        }

        @Test
        void should_not_send_strict_transport_security() throws Exception {
            assertThat(openApi().getHeader("Strict-Transport-Security")).isNull();
        }
    }

    @Nested
    @TestPropertySource(properties = "http.secureHeaders.xframe.enabled=false")
    class FramingAllowed extends SecureHeadersScenario {

        @Test
        void should_not_send_frame_options() throws Exception {
            assertThat(openApi().getHeader("X-Frame-Options")).isNull();
        }
    }

    @Nested
    @TestPropertySource(properties = "http.secureHeaders.referrerPolicy.policy=no-referrer")
    class PoliciesLeftUnsetButReferrer extends SecureHeadersScenario {

        @Test
        void should_send_the_configured_referrer_policy() throws Exception {
            assertThat(openApi().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        }

        @Test
        void should_not_send_a_content_security_policy() throws Exception {
            assertThat(openApi().getHeader("Content-Security-Policy")).isNull();
        }

        @Test
        void should_not_send_a_permissions_policy() throws Exception {
            assertThat(openApi().getHeader("Permissions-Policy")).isNull();
        }
    }
}
