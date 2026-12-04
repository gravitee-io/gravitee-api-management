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
package io.gravitee.rest.api.management.rest.resource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.definition.model.DefinitionContext;
import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.model.api.DefinitionContextEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class ApiResourceEnvironmentTest extends AbstractResourceTest {

    private static final String API = "my-api";

    @Override
    protected String contextPath() {
        return "apis/";
    }

    @BeforeEach
    public void init() {
        reset(apiService, apiSearchServiceV4, definitionContextService);
        when(permissionService.hasPermission(any(), any(), any(), any())).thenReturn(true);
        when(apiSearchServiceV4.exists(API)).thenReturn(true);
        when(apiSearchServiceV4.findRepositoryApiById(eq(GraviteeContext.getExecutionContext()), eq(API))).thenThrow(
            new ApiNotFoundException(API)
        );
    }

    @AfterEach
    public void tearDown() {
        reset(apiService, apiSearchServiceV4, definitionContextService);
        GraviteeContext.cleanContext();
    }

    @ParameterizedTest
    @ValueSource(strings = { "members", "audit", "alerts", "groups", "quality-rules", "media/some-hash" })
    public void should_return_404_when_api_is_not_found_in_the_environment(String path) {
        Response response = envTarget(API).path(path).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        assertThat(response.readEntity(String.class)).contains("api.notFound");
    }

    @Test
    public void should_return_404_on_delete_when_api_is_not_found_in_the_environment() {
        Response response = envTarget(API).request().delete();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        verify(apiService, never()).delete(any(), any(), anyBoolean());
    }

    @Test
    public void should_return_404_on_definition_context_update_when_api_is_not_found_in_the_environment() {
        var definitionContext = new DefinitionContextEntity(
            DefinitionContext.ORIGIN_KUBERNETES,
            DefinitionContext.MODE_FULLY_MANAGED,
            DefinitionContext.ORIGIN_KUBERNETES
        );

        Response response = envTarget(API).path("definition-context").request().put(Entity.json(definitionContext));

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.NOT_FOUND_404);
        verify(definitionContextService, never()).setDefinitionContext(any(), any());
    }

    @Test
    public void should_return_200_when_api_is_found_in_the_environment() {
        var api = Api.builder().id(API).environmentId(GraviteeContext.getCurrentEnvironment()).build();
        doReturn(api).when(apiSearchServiceV4).findRepositoryApiById(GraviteeContext.getExecutionContext(), API);

        Response response = envTarget(API).path("members").request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.OK_200);
        verify(apiSearchServiceV4).findRepositoryApiById(GraviteeContext.getExecutionContext(), API);
    }

    @Test
    public void should_not_resolve_an_api_without_environment() {
        GraviteeContext.fromExecutionContext(new ExecutionContext(GraviteeContext.getDefaultOrganization()));

        assertThatThrownBy(() -> new ApisResource().getApiResource(API)).isInstanceOf(ApiNotFoundException.class);
        assertThatThrownBy(() -> new ApisResource().getApiMediaResource(API)).isInstanceOf(ApiNotFoundException.class);
    }
}
