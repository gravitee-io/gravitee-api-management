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
package io.gravitee.rest.api.security.authentication;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;

class GraviteeBasicAuthenticationEntryPointTest {

    private final GraviteeBasicAuthenticationEntryPoint entryPoint = GraviteeBasicAuthenticationEntryPoint.managementV1("realm");

    @Test
    void should_answer_the_user_limit_in_the_management_v1_error_format() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(new MockHttpServletRequest(), response, new UserLimitAuthenticationException(new UserLimitReachedException(3)));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader("WWW-Authenticate")).isNull();
        assertThat(new ObjectMapper().readTree(response.getContentAsString())).isEqualTo(
            new ObjectMapper().readTree(
                "{\"message\":\"The license allows 3 users in this organization\",\"http_status\":403,\"technicalCode\":\"user.limitReached\",\"parameters\":{\"limit\":\"3\"}}"
            )
        );
    }

    @Test
    void should_answer_the_user_limit_in_the_management_v2_error_format() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        GraviteeBasicAuthenticationEntryPoint.managementV2("realm").commence(
            new MockHttpServletRequest(),
            response,
            new UserLimitAuthenticationException(new UserLimitReachedException(3))
        );

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(new ObjectMapper().readTree(response.getContentAsString())).isEqualTo(
            new ObjectMapper().readTree(
                "{\"message\":\"The license allows 3 users in this organization\",\"httpStatus\":403,\"technicalCode\":\"user.limitReached\",\"parameters\":{\"limit\":\"3\"}}"
            )
        );
    }

    @Test
    void should_answer_the_user_limit_in_the_portal_error_format() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        GraviteeBasicAuthenticationEntryPoint.portal("realm").commence(
            new MockHttpServletRequest(),
            response,
            new UserLimitAuthenticationException(new UserLimitReachedException(3))
        );

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(new ObjectMapper().readTree(response.getContentAsString())).isEqualTo(
            new ObjectMapper().readTree(
                "{\"errors\":[{\"status\":\"403\",\"code\":\"errors.user.limitReached\",\"message\":\"The license allows 3 users in this organization\",\"parameters\":{\"limit\":\"3\"}}]}"
            )
        );
    }

    @Test
    void should_answer_an_xhr_call_without_a_basic_challenge() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Requested-With", "XMLHttpRequest");
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(request, response, new BadCredentialsException("bad"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).isNull();
    }

    @Test
    void should_challenge_basic_authentication_otherwise() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        entryPoint.commence(new MockHttpServletRequest(), response, new BadCredentialsException("bad"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).isEqualTo("Basic realm=\"realm\", charset=\"UTF-8\"");
    }
}
