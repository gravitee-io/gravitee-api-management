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

import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.auth0.jwt.JWT;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.core.Response;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.util.UriComponentsBuilder;

@ExtendWith(MockitoExtension.class)
class PortalRedirectResourceTest {

    private static final String JWT_SECRET = "test-only-jwt-secret-for-portal-redirect-tests";
    private static final String USER_ID = "user-id";

    @Mock
    private Environment environment;

    @Mock
    private UserService userService;

    @Mock
    private MembershipService membershipService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private InstallationAccessQueryService installationAccessQueryService;

    @InjectMocks
    private PortalRedirectResource resource;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(new UserDetails(USER_ID, "", List.of()), null, List.of())
        );
        GraviteeContext.setCurrentOrganization("DEFAULT");
        GraviteeContext.setCurrentEnvironment("DEFAULT");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        GraviteeContext.cleanContext();
    }

    @Test
    void should_hand_the_portal_a_console_redirect_token_valid_for_30_seconds() {
        UserEntity user = new UserEntity();
        user.setId(USER_ID);
        user.setOrganizationId("DEFAULT");
        when(userService.findById(any(), eq(USER_ID))).thenReturn(user);
        when(environment.getProperty("jwt.secret")).thenReturn(JWT_SECRET);
        when(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER)).thenReturn(DEFAULT_JWT_ISSUER);
        when(installationAccessQueryService.getPortalAPIUrl("DEFAULT")).thenReturn("https://portal-api.example.com");

        Response response = resource.redirectToPortal(mock(HttpServletRequest.class), null);

        assertThat(response.getStatus()).isEqualTo(HttpStatusCode.TEMPORARY_REDIRECT_307);
        String token = UriComponentsBuilder.fromUri(response.getLocation()).build().getQueryParams().getFirst("token");
        DecodedJWT jwt = JWT.decode(token);
        assertThat(jwt.getClaim(JWTHelper.Claims.TOKEN_TYPE).asString()).isEqualTo(JWTHelper.TokenType.CONSOLE_REDIRECT);
        assertThat(Duration.between(jwt.getIssuedAtAsInstant(), jwt.getExpiresAtAsInstant())).isLessThanOrEqualTo(Duration.ofSeconds(30));
    }
}
