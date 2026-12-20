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
package io.gravitee.rest.api.security.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTCreator;
import com.auth0.jwt.algorithms.Algorithm;
import io.gravitee.common.http.HttpHeaders;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.repository.management.model.Token;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.security.cookies.CookieGenerator;
import io.gravitee.rest.api.security.utils.AuthoritiesProvider;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserSessionRevokedException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * @author Eric LELEU (eric.leleu at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TokenAuthenticationFilterTest {

    private static final String SECRET = "JWT_SECRET_TOEKN_TEST";
    private static final String ISSUER = "custom-management-issuer";
    private static final String SUBJECT = "session-user-id";

    @Mock
    private CookieGenerator cookieGenerator;

    @Mock
    private UserService userService;

    @Mock
    private TokenService tokenService;

    @Mock
    private AuthoritiesProvider authoritiesProvider;

    @Mock
    private UserAccessGuard userAccessGuard;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    @Test
    public void shouldGenerateAuthorities() throws Exception {
        final String ORG_ID = "My-org";
        final String USER_ID = "userid1";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";
        final String BEARER = "Bearer " + TOKEN;

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn(BEARER);

        final Token token = mock(Token.class);
        when(token.getReferenceId()).thenReturn(USER_ID);
        when(tokenService.findByToken(TOKEN)).thenReturn(token);

        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(USER_ID);
        when(user.getOrganizationId()).thenReturn(ORG_ID);
        when(user.getStatus()).thenReturn("ACTIVE");
        when(userService.findById(GraviteeContext.getExecutionContext(), USER_ID)).thenReturn(user);

        filter.doFilter(request, response, filterChain);

        verify(authoritiesProvider).retrieveAuthorities(USER_ID);
        UserDetails principal = (UserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertEquals(ORG_ID, principal.getOrganizationId());
    }

    @Test
    public void shouldExposeGcatCarriedBySessionJwt() throws Exception {
        final String USER_ID = "userid1";
        final String GCAT = "Bearer cockpit-session-token";
        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );
        String jwt = sessionToken(USER_ID)
            .withClaim(JWTHelper.Claims.GCAT, GCAT)
            .withClaim(JWTHelper.Claims.LOGOUT_URL, "https://ai-hub.gravitee.io/logout")
            .sign(Algorithm.HMAC256("JWT_SECRET_TOEKN_TEST"));
        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn("Bearer " + jwt);
        when(authoritiesProvider.retrieveAuthorities(USER_ID)).thenReturn(Set.of());

        filter.doFilter(request, response, filterChain);

        UserDetails principal = (UserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertEquals(GCAT, principal.getGcat());
        assertEquals("https://ai-hub.gravitee.io/logout", principal.getLogoutUrl());
    }

    @Test
    public void shouldLeaveGcatNullWhenSessionJwtHasNone() throws Exception {
        final String USER_ID = "userid1";
        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );
        String jwt = sessionToken(USER_ID).sign(Algorithm.HMAC256("JWT_SECRET_TOEKN_TEST"));
        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn("Bearer " + jwt);
        when(authoritiesProvider.retrieveAuthorities(USER_ID)).thenReturn(Set.of());

        filter.doFilter(request, response, filterChain);

        UserDetails principal = (UserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        assertNull(principal.getGcat());
        assertNull(principal.getLogoutUrl());
    }

    @Test
    public void shouldRejectRequest_UnknownToken() throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";
        final String BEARER = "Bearer " + TOKEN;

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn(BEARER);

        when(tokenService.findByToken(TOKEN)).thenThrow(new IllegalStateException("Token not found"));

        filter.doFilter(request, response, filterChain);

        verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
        verify(authoritiesProvider, never()).retrieveAuthorities(USER_ID);
    }

    @ParameterizedTest
    @ValueSource(strings = { "ARCHIVED", "PENDING", "REJECTED", "SUSPENDED" })
    @NullSource
    void should_reject_the_personal_access_token_of_a_user_who_is_not_active(String status) throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn("Bearer " + TOKEN);
        final Token token = mock(Token.class);
        when(token.getReferenceId()).thenReturn(USER_ID);
        when(tokenService.findByToken(TOKEN)).thenReturn(token);
        UserEntity user = mock(UserEntity.class);
        when(user.getId()).thenReturn(USER_ID);
        when(user.getStatus()).thenReturn(status);
        when(userService.findById(GraviteeContext.getExecutionContext(), USER_ID)).thenReturn(user);

        filter.doFilter(request, response, filterChain);

        verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
        verify(authoritiesProvider, never()).retrieveAuthorities(USER_ID);
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    void should_read_the_status_of_the_token_owner_afresh_rather_than_from_a_previous_request_on_the_same_thread() throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn("Bearer " + TOKEN);
        final Token token = mock(Token.class);
        when(token.getReferenceId()).thenReturn(USER_ID);
        when(tokenService.findByToken(TOKEN)).thenReturn(token);
        UserEntity cachedWhileActive = new UserEntity();
        cachedWhileActive.setId(USER_ID);
        cachedWhileActive.setStatus("ACTIVE");
        UserEntity nowArchived = new UserEntity();
        nowArchived.setId(USER_ID);
        nowArchived.setStatus("ARCHIVED");
        // A request that ended before the JAX-RS response filter left the user in the thread's cache.
        GraviteeContext.getCurrentUsers().put(USER_ID, cachedWhileActive);
        when(userService.findById(GraviteeContext.getExecutionContext(), USER_ID)).thenAnswer(invocation ->
            GraviteeContext.getCurrentUsers().computeIfAbsent(USER_ID, id -> nowArchived)
        );

        try {
            filter.doFilter(request, response, filterChain);
        } finally {
            GraviteeContext.cleanContext();
        }

        verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    public void shouldRejectRequest_UnknownUser() throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";
        final String BEARER = "Bearer " + TOKEN;

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            ISSUER,
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider,
            userAccessGuard
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn(BEARER);

        final Token token = mock(Token.class);
        when(token.getReferenceId()).thenReturn(USER_ID);
        when(tokenService.findByToken(TOKEN)).thenReturn(token);

        when(userService.findById(GraviteeContext.getExecutionContext(), USER_ID)).thenThrow(new UserNotFoundException(USER_ID));

        filter.doFilter(request, response, filterChain);

        verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
        verify(authoritiesProvider, never()).retrieveAuthorities(USER_ID);
    }

    @Nested
    class SessionTokens {

        private TokenAuthenticationFilter filter;

        @BeforeEach
        void setUp() {
            SecurityContextHolder.clearContext();
            filter = new TokenAuthenticationFilter(
                SECRET,
                ISSUER,
                cookieGenerator,
                userService,
                tokenService,
                authoritiesProvider,
                userAccessGuard
            );
        }

        @AfterEach
        void tearDown() {
            SecurityContextHolder.clearContext();
        }

        @Test
        void should_authenticate_session_token() throws Exception {
            when(authoritiesProvider.retrieveAuthorities(SUBJECT)).thenReturn(Set.of());

            filterWithBearer(sessionToken(SUBJECT).sign(Algorithm.HMAC256(SECRET)));

            UserDetails principal = (UserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            assertEquals(SUBJECT, principal.getUsername());
            verify(filterChain).doFilter(request, response);
            verify(response, never()).sendError(anyInt());
        }

        @Test
        void should_reject_token_without_expected_issuer() throws Exception {
            String wrongIssuer = JWT.create()
                .withSubject(SUBJECT)
                .withIssuer(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER)
                .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(Algorithm.HMAC256(SECRET));

            assertRejected(wrongIssuer);
        }

        @Test
        void should_reject_token_without_issuer() throws Exception {
            String noIssuer = JWT.create()
                .withSubject(SUBJECT)
                .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(Algorithm.HMAC256(SECRET));

            assertRejected(noIssuer);
        }

        @Test
        void should_reject_token_without_session_type() throws Exception {
            String noType = JWT.create()
                .withSubject(SUBJECT)
                .withIssuer(ISSUER)
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(Algorithm.HMAC256(SECRET));

            assertRejected(noType);
        }

        @Test
        void should_reject_registration_token() throws Exception {
            assertRejected(userActionToken(JWTHelper.ACTION.USER_REGISTRATION));
        }

        @Test
        void should_reject_reset_password_token() throws Exception {
            assertRejected(userActionToken(JWTHelper.ACTION.RESET_PASSWORD));
        }

        @Test
        void should_reject_token_with_action_claim() throws Exception {
            String sessionWithAction = sessionToken(SUBJECT)
                .withClaim(JWTHelper.Claims.ACTION, JWTHelper.ACTION.USER_REGISTRATION.name())
                .sign(Algorithm.HMAC256(SECRET));

            assertRejected(sessionWithAction);
        }

        @Test
        void should_reject_csrf_token() throws Exception {
            String csrfShaped = JWT.create().withIssuer(ISSUER).withClaim("token", "csrf-token-value").sign(Algorithm.HMAC256(SECRET));

            assertRejected(csrfShaped);
        }

        @Test
        void should_check_the_session_against_the_user_access_with_its_issue_time() throws Exception {
            final Instant issuedAt = Instant.parse("2026-12-20T10:00:00Z");
            when(authoritiesProvider.retrieveAuthorities(SUBJECT)).thenReturn(Set.of());

            filterWithBearer(sessionToken(SUBJECT).withIssuedAt(issuedAt).sign(Algorithm.HMAC256(SECRET)));

            verify(userAccessGuard).assertSessionIsValid(SUBJECT, Date.from(issuedAt));
            verify(filterChain).doFilter(request, response);
        }

        @Test
        void should_reject_the_session_of_a_user_who_may_not_act() throws Exception {
            doThrow(new UserNotActiveException(SUBJECT)).when(userAccessGuard).assertSessionIsValid(eq(SUBJECT), any());

            assertRejected(sessionToken(SUBJECT).withIssuedAt(Instant.now()).sign(Algorithm.HMAC256(SECRET)));
        }

        @Test
        void should_reject_a_revoked_session() throws Exception {
            doThrow(new UserSessionRevokedException(SUBJECT)).when(userAccessGuard).assertSessionIsValid(eq(SUBJECT), any());

            assertRejected(sessionToken(SUBJECT).withIssuedAt(Instant.now()).sign(Algorithm.HMAC256(SECRET)));
        }

        private void filterWithBearer(String jwt) throws Exception {
            when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn("Bearer " + jwt);
            filter.doFilter(request, response, filterChain);
        }

        private void assertRejected(String jwt) throws Exception {
            filterWithBearer(jwt);

            verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
            verify(filterChain, never()).doFilter(any(), any());
            verify(authoritiesProvider, never()).retrieveAuthorities(anyString());
            assertNull(SecurityContextHolder.getContext().getAuthentication());
        }

        private String userActionToken(JWTHelper.ACTION action) {
            return JWT.create()
                .withIssuer(ISSUER)
                .withSubject(SUBJECT)
                .withClaim(JWTHelper.Claims.EMAIL, "user@example.com")
                .withClaim(JWTHelper.Claims.ACTION, action.name())
                .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.USER_ACTION)
                .withExpiresAt(Instant.now().plusSeconds(600))
                .sign(Algorithm.HMAC256(SECRET));
        }
    }

    private static JWTCreator.Builder sessionToken(String subject) {
        return JWT.create()
            .withIssuer(ISSUER)
            .withSubject(subject)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
            .withExpiresAt(Instant.now().plusSeconds(600));
    }
}
