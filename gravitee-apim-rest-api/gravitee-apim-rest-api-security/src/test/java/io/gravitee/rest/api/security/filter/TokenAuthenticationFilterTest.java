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

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

import io.gravitee.common.http.HttpHeaders;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.repository.management.model.Token;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.security.cookies.CookieGenerator;
import io.gravitee.rest.api.security.utils.AuthoritiesProvider;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * @author Eric LELEU (eric.leleu at graviteesource.com)
 * @author GraviteeSource Team
 */
@RunWith(MockitoJUnitRunner.class)
public class TokenAuthenticationFilterTest {

    @Mock
    private CookieGenerator cookieGenerator;

    @Mock
    private UserService userService;

    @Mock
    private TokenService tokenService;

    @Mock
    private AuthoritiesProvider authoritiesProvider;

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
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider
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
    public void shouldRejectRequest_UnknownToken() throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";
        final String BEARER = "Bearer " + TOKEN;

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider
        );

        when(request.getHeader(HttpHeaders.AUTHORIZATION)).thenReturn(BEARER);

        when(tokenService.findByToken(TOKEN)).thenThrow(new IllegalStateException("Token not found"));

        filter.doFilter(request, response, filterChain);

        verify(response).sendError(HttpStatusCode.UNAUTHORIZED_401);
        verify(authoritiesProvider, never()).retrieveAuthorities(USER_ID);
    }

    @Test
    public void should_reject_the_personal_access_token_of_a_user_who_is_not_active() throws Exception {
        for (String status : Arrays.asList("ARCHIVED", "PENDING", "REJECTED", null)) {
            reset(response, filterChain, authoritiesProvider);
            final String USER_ID = "SomeId";
            final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";

            TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
                "JWT_SECRET_TOEKN_TEST",
                cookieGenerator,
                userService,
                tokenService,
                authoritiesProvider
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
    }

    @Test
    public void should_read_the_status_of_the_token_owner_afresh_rather_than_from_a_previous_request_on_the_same_thread() throws Exception {
        final String USER_ID = "SomeId";
        final String TOKEN = "b4c6102e-6c95-464f-8610-2e6c95064f02";

        TokenAuthenticationFilter filter = new TokenAuthenticationFilter(
            "JWT_SECRET_TOEKN_TEST",
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider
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
            cookieGenerator,
            userService,
            tokenService,
            authoritiesProvider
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
}
