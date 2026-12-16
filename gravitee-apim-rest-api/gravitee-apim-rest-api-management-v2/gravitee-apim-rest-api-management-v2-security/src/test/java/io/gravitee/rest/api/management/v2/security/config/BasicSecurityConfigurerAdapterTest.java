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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.security.config.AbstractSecurityConfigurerAdapterTest;
import io.gravitee.rest.api.service.EnvironmentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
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
        return "/openapi-v2.yaml";
    }

    @Test
    void should_refuse_to_start_with_a_weak_jwt_secret() {
        assertStartupRefusedWithJwtSecret(BasicSecurityConfigurerAdapter.class, "too-short-jwt-secret");
    }

    /**
     * A path let through reaches the dispatcher, which has no handler for it (404); any other is challenged (401).
     * Organization-level rules also apply under an environment, as the former {@code /organizations/**} Ant patterns did.
     */
    @ParameterizedTest(name = "{0} {1} -> {2}")
    @CsvSource(
        {
            "GET, /ui/bootstrap, 404",
            "GET, /organizations/DEFAULT/ui/customization, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/ui/themes, 404",
            "GET, /organizations/DEFAULT/modules/my-module/assets/logo.svg, 404",
            "OPTIONS, /organizations/DEFAULT/environments/DEFAULT/apis/my-api/plans, 404",
            "GET, /organizations/DEFAULT/environments/DEFAULT/apis, 401",
            "GET, /organizations/DEFAULT/environments/DEFAULT/apis/my-api/plans, 401",
            "POST, /organizations/DEFAULT/environments/DEFAULT/apis/_search, 401",
        }
    )
    void should_apply_the_access_rules_to_anonymous_requests(String method, String path, int expectedStatus) throws Exception {
        assertEquals(expectedStatus, mockMvc.perform(request(HttpMethod.valueOf(method), path)).andReturn().getResponse().getStatus());
    }

    @Configuration
    @EnableWebMvc
    @RestController
    static class DummyController {

        @GetMapping(path = { "/openapi-v2.yaml" })
        public void handle() {}
    }
}
