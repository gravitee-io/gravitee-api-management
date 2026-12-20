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
package io.gravitee.rest.api.portal.rest.resource.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.portal.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.service.common.JWTHelper;
import jakarta.ws.rs.core.Response;
import java.time.Instant;
import org.glassfish.jersey.client.ClientProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

class ConsoleAuthenticationResourceTest extends AbstractResourceTest {

    private static final String JWT_SECRET = "test-only-jwt-secret-for-rest-resource-tests";
    private static final String PORTAL_URL = "https://portal.example.com";

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Override
    protected String contextPath() {
        return "auth/console";
    }

    @BeforeEach
    void resetMocks() {
        reset(userService, cookieGenerator, installationAccessQueryService);
    }

    @Test
    void should_connect_a_user_with_a_console_redirect_token_and_redirect_to_the_portal() {
        UserEntity user = userWithStatus("ACTIVE");
        when(userService.findById(any(), any())).thenReturn(user);
        when(userService.connect(any(), any())).thenReturn(user);
        when(installationAccessQueryService.getPortalUrl(any())).thenReturn(PORTAL_URL);
        String token = consoleRedirectToken();

        Response response = target().queryParam("token", token).property(ClientProperties.FOLLOW_REDIRECTS, false).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.TEMPORARY_REDIRECT_307);
        assertThat(response.getLocation()).hasToString(PORTAL_URL);
        verify(cookieGenerator).generate(any());
    }

    @Test
    void should_reject_a_request_without_a_token_with_bad_request() {
        Response response = target().request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
        assertThat(response.hasEntity()).isFalse();
        verify(userService, never()).findById(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "garbage", "a.b.c" })
    void should_reject_a_malformed_token_with_bad_request(String token) {
        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.BAD_REQUEST_400);
        assertThat(response.hasEntity()).isFalse();
        verify(userService, never()).findById(any(), any());
    }

    @Test
    void should_reject_a_token_signed_with_another_secret_with_unauthorized() {
        String token = baseToken()
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.CONSOLE_REDIRECT)
            .sign(Algorithm.HMAC256("another-secret-that-is-at-least-32-bytes-long"));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        assertThat(response.hasEntity()).isFalse();
        verify(userService, never()).findById(any(), any());
    }

    @Test
    void should_reject_an_expired_token_with_unauthorized() {
        String token = baseToken()
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.CONSOLE_REDIRECT)
            .withExpiresAt(Instant.now().minusSeconds(60))
            .sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        assertThat(response.hasEntity()).isFalse();
        verify(userService, never()).findById(any(), any());
    }

    @ParameterizedTest
    @EnumSource(JWTHelper.ACTION.class)
    void should_not_connect_a_user_with_a_user_action_token(JWTHelper.ACTION action) {
        String token = baseToken()
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION)
            .withClaim(JWTHelper.Claims.ACTION, action.name())
            .sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        verify(userService, never()).findById(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    @ParameterizedTest
    @EnumSource(JWTHelper.ACTION.class)
    void should_not_connect_a_user_with_an_untyped_token(JWTHelper.ACTION action) {
        String token = baseToken().withClaim(JWTHelper.Claims.ACTION, action.name()).sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        verify(userService, never()).findById(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    @Test
    void should_not_connect_a_user_with_a_session_token() {
        String token = baseToken().withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION).sign(Algorithm.HMAC256(JWT_SECRET));

        Response response = target().queryParam("token", token).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        verify(userService, never()).findById(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "ARCHIVED", "PENDING", "REJECTED" })
    @NullSource
    void should_not_connect_a_user_who_is_not_active(String status) {
        when(userService.findById(any(), any())).thenReturn(userWithStatus(status));

        Response response = target().queryParam("token", consoleRedirectToken()).request().get();

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.UNAUTHORIZED_401);
        verify(userService, never()).connect(any(), any());
        verify(cookieGenerator, never()).generate(any());
    }

    private static String consoleRedirectToken() {
        return baseToken().withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.CONSOLE_REDIRECT).sign(Algorithm.HMAC256(JWT_SECRET));
    }

    private static UserEntity userWithStatus(String status) {
        UserEntity user = new UserEntity();
        user.setId("user-id");
        user.setOrganizationId("DEFAULT");
        user.setStatus(status);
        return user;
    }

    private static JWTCreator.Builder baseToken() {
        return JWT.create()
            .withIssuer(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER)
            .withSubject("user-id")
            .withClaim(JWTHelper.Claims.ORG, "DEFAULT")
            .withExpiresAt(Instant.now().plusSeconds(600));
    }
}
