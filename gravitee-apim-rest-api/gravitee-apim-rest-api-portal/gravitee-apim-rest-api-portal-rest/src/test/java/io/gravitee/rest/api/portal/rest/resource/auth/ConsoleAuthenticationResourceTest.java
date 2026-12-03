/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.rest.api.portal.rest.resource.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.portal.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.service.common.JWTHelper;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ConsoleAuthenticationResourceTest extends AbstractResourceTest {

    private static final String JWT_SECRET = "test-only-jwt-secret-for-rest-resource-tests";

    @Override
    protected String contextPath() {
        return "auth/console";
    }

    @BeforeEach
    void resetMocks() {
        reset(userService, cookieGenerator);
    }

    @ParameterizedTest
    @EnumSource(JWTHelper.ACTION.class)
    void should_not_connect_a_user_with_a_user_action_token(JWTHelper.ACTION action) {
        String token = baseToken()
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION)
            .withClaim(JWTHelper.Claims.ACTION, action.name())
            .sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isNotEqualTo(HttpStatusCode.TEMPORARY_REDIRECT_307);
        verify(userService, never()).findById(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    @ParameterizedTest
    @EnumSource(JWTHelper.ACTION.class)
    void should_not_connect_a_user_with_an_untyped_token(JWTHelper.ACTION action) {
        String token = baseToken().withClaim(JWTHelper.Claims.ACTION, action.name()).sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isNotEqualTo(HttpStatusCode.TEMPORARY_REDIRECT_307);
        verify(userService, never()).findById(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    private static JWTCreator.Builder baseToken() {
        return JWT.create()
            .withIssuer(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER)
            .withSubject("user-id")
            .withClaim(JWTHelper.Claims.ORG, "DEFAULT")
            .withExpiresAt(Instant.now().plusSeconds(600));
    }
}
