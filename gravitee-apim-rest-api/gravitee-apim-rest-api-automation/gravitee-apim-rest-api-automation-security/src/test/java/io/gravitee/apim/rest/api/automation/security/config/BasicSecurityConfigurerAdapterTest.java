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
package io.gravitee.apim.rest.api.automation.security.config;

import static io.gravitee.rest.api.security.config.AbstractSecurityConfigurerAdapterTest.assertStartupRefusedWithJwtSecret;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.gravitee.node.api.configuration.Configuration;
import io.gravitee.rest.api.security.config.AbstractSecurityConfigurerAdapterTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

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
@TestPropertySource(properties = { "spring.main.lazy-initialization=true", "jwt.secret=" + BasicSecurityConfigurerAdapterTest.JWT_SECRET })
class BasicSecurityConfigurerAdapterTest {

    static final String JWT_SECRET = "a-test-only-jwt-secret-of-at-least-32-bytes";
    private static final String PROTECTED_PATH = "/protected";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private Configuration graviteeConfiguration;

    @BeforeEach
    void setUp() {
        when(graviteeConfiguration.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
    }

    @Test
    void should_refuse_to_start_with_a_weak_jwt_secret() {
        assertStartupRefusedWithJwtSecret(BasicSecurityConfigurerAdapter.class, "too-short-jwt-secret");
    }

    @Test
    void should_serve_the_open_api_descriptor_without_authentication() throws Exception {
        mockMvc.perform(get("/open-api.yaml")).andExpect(status().isOk());
    }

    @Test
    void should_challenge_unauthenticated_requests_with_basic_authentication() throws Exception {
        mockMvc
            .perform(get(PROTECTED_PATH))
            .andExpect(status().isUnauthorized())
            .andExpect(result ->
                assertThat(result.getResponse().getHeader("WWW-Authenticate")).startsWith("Basic realm=\"Gravitee.io Management API\"")
            );
    }

    @Test
    void should_let_preflight_requests_through_without_authentication() throws Exception {
        mockMvc.perform(options(PROTECTED_PATH)).andExpect(status().isOk());
    }

    @org.springframework.context.annotation.Configuration
    @EnableWebMvc
    @RestController
    static class DummyController {

        @GetMapping(path = "/open-api.yaml")
        public void openApi() {}

        @RequestMapping(path = PROTECTED_PATH, method = { RequestMethod.GET, RequestMethod.OPTIONS })
        public void protectedResource() {}
    }
}
