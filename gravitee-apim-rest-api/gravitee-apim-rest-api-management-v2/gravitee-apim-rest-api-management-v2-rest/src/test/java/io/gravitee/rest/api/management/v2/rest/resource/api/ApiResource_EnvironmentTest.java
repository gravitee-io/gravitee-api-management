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
package io.gravitee.rest.api.management.v2.rest.resource.api;

import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static io.gravitee.common.http.HttpStatusCode.OK_200;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.repository.management.model.Api;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class ApiResource_EnvironmentTest extends ApiResourceTest {

    private static final String UNKNOWN_API = "unknown";

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/apis";
    }

    @BeforeEach
    public void resetMembershipService() {
        reset(membershipService);
    }

    @Test
    public void should_return_404_on_delete_when_api_is_not_found_in_the_environment() {
        when(apiSearchServiceV4.findRepositoryApiById(any(), eq(UNKNOWN_API))).thenThrow(new ApiNotFoundException(UNKNOWN_API));

        Response response = rootTarget(UNKNOWN_API).request().delete();

        assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        verify(apiServiceV4, never()).delete(any(), any(), anyBoolean(), anyBoolean());
    }

    @Test
    public void should_return_404_on_members_when_api_is_not_found_in_the_environment() {
        when(apiSearchServiceV4.findRepositoryApiById(any(), eq(UNKNOWN_API))).thenThrow(new ApiNotFoundException(UNKNOWN_API));

        Response response = rootTarget(UNKNOWN_API).path("members").request().get();

        assertThat(response.getStatus()).isEqualTo(NOT_FOUND_404);
        verify(membershipService, never()).getMembersByReference(any(), any(), any());
    }

    @Test
    public void should_return_200_when_api_is_found_in_the_environment() {
        var api = Api.builder().id(API).environmentId(ENVIRONMENT).build();
        when(apiSearchServiceV4.findRepositoryApiById(any(), eq(API))).thenReturn(api);

        Response response = rootTarget(API).path("members").request().get();

        assertThat(response.getStatus()).isEqualTo(OK_200);
        verify(apiSearchServiceV4).findRepositoryApiById(any(), eq(API));
    }

    @Test
    public void should_not_resolve_an_api_without_environment() {
        GraviteeContext.fromExecutionContext(new ExecutionContext(ORGANIZATION));

        assertThatThrownBy(() -> new ApisResource().getApiResource(API)).isInstanceOf(ApiNotFoundException.class);
    }
}
