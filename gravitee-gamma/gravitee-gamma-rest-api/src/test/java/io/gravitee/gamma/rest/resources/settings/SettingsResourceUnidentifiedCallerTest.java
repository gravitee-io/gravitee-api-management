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
package io.gravitee.gamma.rest.resources.settings;

import static io.gravitee.common.http.HttpStatusCode.UNAUTHORIZED_401;
import static io.gravitee.rest.api.service.common.DefaultRoleEntityDefinition.DEFAULT_ROLE_ORGANIZATION_USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.gravitee.gamma.rest.resource.AbstractResourceTest;
import io.gravitee.gamma.rest.spring.ResourceContextConfiguration;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.service.MembershipService;
import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import java.util.Set;
import java.util.stream.Stream;
import org.glassfish.jersey.server.ResourceConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;

/** A caller Spring Security let through without a Gravitee user behind it. */
@ContextConfiguration(classes = { ResourceContextConfiguration.class, SettingsTestConfiguration.class })
class SettingsResourceUnidentifiedCallerTest extends AbstractResourceTest {

    private static volatile Authentication caller;

    @Inject
    private MembershipService membershipService;

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/settings";
    }

    @Override
    protected void decorate(ResourceConfig resourceConfig) {
        super.decorate(resourceConfig);
        resourceConfig.register(UnidentifiedCallerFilter.class);
    }

    @AfterEach
    void forgetTheCaller() {
        caller = null;
        reset(membershipService);
    }

    static Stream<Arguments> unidentifiedCallers() {
        return Stream.of(
            Arguments.of("no authentication", null),
            Arguments.of("a principal that is not a user", new UsernamePasswordAuthenticationToken("anonymousUser", ""))
        );
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unidentifiedCallers")
    void should_answer_401_to_a_caller_who_is_not_a_user_before_looking_up_a_membership(String caseName, Authentication unidentified) {
        // Given
        when(membershipService.getRoles(any(), any(), any(), any())).thenReturn(
            Set.of(
                RoleEntity.builder().name(DEFAULT_ROLE_ORGANIZATION_USER.getName()).scope(DEFAULT_ROLE_ORGANIZATION_USER.getScope()).build()
            )
        );
        caller = unidentified;

        // When
        var response = rootTarget().request().get();

        // Then
        assertThat(response.getStatus()).isEqualTo(UNAUTHORIZED_401);
        verifyNoInteractions(membershipService);
    }

    /** Runs after the filter that authenticates the caller of the other tests. */
    @Priority(20)
    public static class UnidentifiedCallerFilter implements ContainerRequestFilter {

        @Override
        public void filter(ContainerRequestContext requestContext) {
            SecurityContextHolder.clearContext();
            if (caller != null) {
                SecurityContextHolder.getContext().setAuthentication(caller);
            }
        }
    }
}
