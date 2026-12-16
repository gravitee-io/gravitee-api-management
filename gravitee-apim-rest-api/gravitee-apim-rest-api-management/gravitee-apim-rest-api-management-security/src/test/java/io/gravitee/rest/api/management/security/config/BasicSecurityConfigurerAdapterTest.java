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
package io.gravitee.rest.api.management.security.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.security.config.AbstractSecurityConfigurerAdapterTest;
import io.gravitee.rest.api.service.EnvironmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@ContextConfiguration(
    classes = {
        BasicSecurityConfigurerAdapter.class,
        AbstractSecurityConfigurerAdapterTest.TestConfig.class,
        BasicSecurityConfigurerAdapterTest.DummyController.class,
    }
)
class BasicSecurityConfigurerAdapterTest extends AbstractSecurityConfigurerAdapterTest {

    @Autowired
    private EnvironmentService environmentService;

    @BeforeEach
    void stub_default_environment() {
        EnvironmentEntity environment = new EnvironmentEntity();
        environment.setId("DEFAULT");
        environment.setOrganizationId("DEFAULT");
        when(environmentService.findById(any())).thenReturn(environment);
        when(environmentService.findByOrgAndIdOrHrid(any(), any())).thenReturn(environment);
    }

    @Override
    protected String getPath() {
        return "/openapi.json";
    }

    @Test
    void should_refuse_to_start_with_a_weak_jwt_secret() {
        assertStartupRefusedWithJwtSecret(BasicSecurityConfigurerAdapter.class, "too-short-jwt-secret");
    }

    /**
     * A path let through reaches the dispatcher, which has no handler for it (404); any other is challenged (401).
     */
    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource(
        {
            "GET, /organizations/DEFAULT/console/settings, 404",
            "GET, /organizations/DEFAULT/social-identities, 404",
            "GET, /organizations/DEFAULT/users/custom-fields, 404",
            "GET, /organizations/DEFAULT/configuration/rolescopes, 404",
            "GET, /organizations/DEFAULT/configuration/password-policy, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/rolescopes, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/users/custom-fields, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/entrypoints, 404",
            "POST, /organizations/DEFAULT/users/my-user/changePassword, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/groups, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/categories, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/tags, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/tenants, 404",
            "OPTIONS, /organizations/DEFAULT/environments/DEFAULT/apis/my-api/plans, 404",
            "GET, /organizations/DEFAULT/users, 401",
            "GET, /organizations/DEFAULT/configuration/identities, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/configuration/identities, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/console/settings, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/social-identities, 401",
            "POST, /organizations/DEFAULT/environments/DEFAULT/users/my-user/changePassword, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/apis/my-api, 401",
            "PUT, /organizations/DEFAULT/environments/DEFAULT/applications/my-application, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/platform/analytics, 401",
        }
    )
    void should_apply_the_access_rules_to_anonymous_requests(String method, String path, int expectedStatus) throws Exception {
        assertEquals(expectedStatus, mockMvc.perform(request(HttpMethod.valueOf(method), path)).andReturn().getResponse().getStatus());
    }

    @Test
    void should_let_the_cockpit_login_form_through() throws Exception {
        postLoginFormFromCockpit("/auth/cockpit").andExpect(status().isOk());
    }

    @Test
    void should_not_let_the_cockpit_login_form_through_on_another_path() throws Exception {
        postLoginFormFromCockpit("/auth/cockpitx").andExpect(status().isForbidden());
    }

    private ResultActions postLoginFormFromCockpit(String path) throws Exception {
        return mockMvc.perform(
            post(path)
                .with(request -> {
                    request.setPathInfo(path);
                    return request;
                })
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("token", "login-token")
                .header(HttpHeaders.ORIGIN, "https://cockpit.example.com")
        );
    }

    @Configuration
    @EnableWebMvc
    @RestController
    static class DummyController {

        @GetMapping(path = { "/openapi.json" })
        public void handle() {}

        @PostMapping(path = { "/auth/cockpit", "/auth/cockpitx" })
        public void login() {}
    }
}
