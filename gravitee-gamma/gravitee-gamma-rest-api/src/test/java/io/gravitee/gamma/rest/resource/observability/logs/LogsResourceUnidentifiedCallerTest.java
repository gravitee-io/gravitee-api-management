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
package io.gravitee.gamma.rest.resource.observability.logs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.gamma.rest.UnidentifiedCallerFilter;
import io.gravitee.gamma.rest.core.observability.logs.model.ExportLimits;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogsUseCase;
import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.gamma.rest.spring.ResourceContextConfiguration;
import io.gravitee.rest.api.model.EnvironmentEntity;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import java.util.LinkedHashMap;
import java.util.Map;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ContextConfiguration;

/** The logs search for a caller Spring Security let through without a Gravitee user behind it. */
@ContextConfiguration(classes = { ResourceContextConfiguration.class, LogsResourceTest.LogsTestConfiguration.class })
class LogsResourceUnidentifiedCallerTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "fake-env";

    @Inject
    private SearchObservabilityLogsUseCase searchLogsUseCase;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/observability/logs";
    }

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        super.decorate(resourceConfig);
        resourceConfig.register(UnidentifiedCallerFilter.class);
    }

    @BeforeEach
    void prepareEnvironment() {
        var environment = new EnvironmentEntity();
        environment.setId(ENVIRONMENT);
        environment.setOrganizationId(ORGANIZATION);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environment);
    }

    @AfterEach
    void forgetTheCaller() {
        UnidentifiedCallerFilter.forget();
        reset(searchLogsUseCase);
    }

    private Response search(boolean export) {
        var body = new LinkedHashMap<String, Object>();
        body.put("timeRange", Map.of("from", "2026-06-10T00:00:00Z", "to", "2026-06-11T00:00:00Z"));
        body.put("export", export);
        return rootTarget("search").request().post(Entity.json(body));
    }

    /** Its audit entry names who read the page, so nobody may read one. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("io.gravitee.gamma.rest.UnidentifiedCallerFilter#unidentifiedCallers")
    void should_answer_401_to_an_export_page_for_a_caller_who_is_not_a_user(String caseName, Authentication unidentified) {
        // Given
        UnidentifiedCallerFilter.callAs(unidentified);

        // When
        var response = search(true);

        // Then
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        var body = response.readEntity(JsonNode.class);
        assertThat(body.get("http_status").asInt()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        assertThat(body.get("message").asText()).isEqualTo("You must be authenticated to access this resource");
        assertThat(body.get("technicalCode").asText()).isEqualTo("unauthorized");
        verifyNoInteractions(searchLogsUseCase);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("io.gravitee.gamma.rest.UnidentifiedCallerFilter#unidentifiedCallers")
    void should_serve_a_search_page_to_a_caller_who_is_not_a_user(String caseName, Authentication unidentified) {
        // Given
        UnidentifiedCallerFilter.callAs(unidentified);
        when(searchLogsUseCase.execute(any())).thenReturn(
            new SearchObservabilityLogsUseCase.Output(LogsPage.EMPTY, 1, 20, new ExportLimits(10_000, 1_000, 10_000), false)
        );

        // When
        var response = search(false);

        // Then
        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
    }
}
