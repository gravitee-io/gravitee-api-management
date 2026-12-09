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
package io.gravitee.gamma.rest;

import jakarta.annotation.Priority;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Replaces the user {@link JerseySpringTest.AuthenticationFilter} signs in with a caller Spring Security let through
 * without a Gravitee user behind it: none by default, or the one {@link #callAs(Authentication)} names. Runs after that
 * filter.
 */
@Priority(20)
public class UnidentifiedCallerFilter implements ContainerRequestFilter {

    private static volatile Authentication caller;

    public static void callAs(Authentication unidentified) {
        caller = unidentified;
    }

    public static void forget() {
        caller = null;
    }

    /** The callers a test should refuse, for a {@code @MethodSource}. */
    public static Stream<Arguments> unidentifiedCallers() {
        return Stream.of(
            Arguments.of("no authentication", null),
            Arguments.of("a principal that is not a user", new UsernamePasswordAuthenticationToken("anonymousUser", ""))
        );
    }

    @Override
    public void filter(ContainerRequestContext requestContext) {
        SecurityContextHolder.clearContext();
        if (caller != null) {
            SecurityContextHolder.getContext().setAuthentication(caller);
        }
    }
}
