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
package io.gravitee.rest.api.management.v2.rest.resource.ui;

import static org.assertj.core.api.Assertions.assertThat;

import inmemory.InstallationAccessQueryServiceInMemory;
import io.gravitee.rest.api.model.bootstrap.ManagementUIBootstrapEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

class ManagementUIResource_BootstrapTest {

    private static final String ORGANIZATION = "DEFAULT";

    private final ManagementUIResource resource = new ManagementUIResource();

    @BeforeEach
    void setUp() {
        // Has no console API URL configured, so the resource falls back to the request URL.
        ReflectionTestUtils.setField(resource, "installationAccessQueryService", new InstallationAccessQueryServiceInMemory());
    }

    @Test
    void should_build_the_console_api_url_from_the_forwarded_headers() {
        var request = new MockHttpServletRequest("GET", "/management/v2/ui/bootstrap");
        request.setQueryString("organizationId=" + ORGANIZATION);
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Host", "apim.example.com");
        request.addHeader("X-Forwarded-Port", "8443");

        var body = (ManagementUIBootstrapEntity) resource.bootstrap(request, ORGANIZATION).getEntity();

        assertThat(body.getOrganizationId()).isEqualTo(ORGANIZATION);
        assertThat(body.getBaseURL()).isEqualTo("https://apim.example.com:8443/management");
    }

    @Test
    void should_build_the_console_api_url_from_the_request_without_forwarded_headers() {
        var request = new MockHttpServletRequest("GET", "/management/v2/ui/bootstrap");
        request.setServerName("localhost");
        request.setServerPort(8083);
        request.setQueryString("organizationId=" + ORGANIZATION);

        var body = (ManagementUIBootstrapEntity) resource.bootstrap(request, ORGANIZATION).getEntity();

        assertThat(body.getBaseURL()).isEqualTo("http://localhost:8083/management");
    }
}
