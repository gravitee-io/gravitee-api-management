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
package io.gravitee.gateway.security.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.gateway.api.ExecutionContext;
import io.gravitee.gateway.api.Request;
import io.gravitee.gateway.policy.Policy;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyManager;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.policy.StreamType;
import io.gravitee.gateway.policy.impl.InitializationFailedLegacyPolicy;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class SecurityPolicyResolverTest {

    private SecurityPolicyResolver securityPolicyResolver;

    @Mock
    private AuthenticationHandlerSelector handlerSelector;

    @Mock
    private PolicyManager policyManager;

    @Mock
    private Request request;

    @Mock
    private ExecutionContext executionContext;

    @BeforeEach
    public void setUp() {
        securityPolicyResolver = new SecurityPolicyResolver(policyManager, handlerSelector);

        when(executionContext.request()).thenReturn(request);
    }

    @Test
    public void shouldReturnRequestPolicyChain_onRequest() {
        AuthenticationHandler securityProvider = mock(AuthenticationHandler.class);
        when(securityProvider.name()).thenReturn("my-provider");
        when(securityProvider.handle(executionContext)).thenReturn(Collections.emptyList());

        when(handlerSelector.select(executionContext)).thenReturn(securityProvider);

        List<Policy> policies = securityPolicyResolver.resolve(StreamType.ON_REQUEST, executionContext);

        assertNotNull(policies);
    }

    @Test
    void should_reject_requests_when_the_security_policy_cannot_be_initialized() {
        AuthenticationHandler securityProvider = mock(AuthenticationHandler.class);
        PluginAuthenticationPolicy authenticationPolicy = mock(PluginAuthenticationPolicy.class);
        when(authenticationPolicy.name()).thenReturn("api-key");
        when(securityProvider.handle(executionContext)).thenReturn(List.of(authenticationPolicy));
        when(handlerSelector.select(executionContext)).thenReturn(securityProvider);
        when(policyManager.create(eq(StreamType.ON_REQUEST), any(PolicyMetadata.class))).thenThrow(
            new PolicyInitializationException("api-key", new IllegalStateException("Mock context failure"))
        );

        List<Policy> policies = securityPolicyResolver.resolve(StreamType.ON_REQUEST, executionContext);

        assertEquals(1, policies.size());
        assertInstanceOf(InitializationFailedLegacyPolicy.class, policies.get(0));
    }

    @Test
    void should_reject_requests_when_a_hook_authentication_policy_cannot_be_instantiated() {
        AuthenticationHandler securityProvider = mock(AuthenticationHandler.class);
        HookAuthenticationPolicy hookPolicy = () -> NotInstantiablePolicy.class;
        when(securityProvider.handle(executionContext)).thenReturn(List.of(hookPolicy));
        when(handlerSelector.select(executionContext)).thenReturn(securityProvider);

        List<Policy> policies = securityPolicyResolver.resolve(StreamType.ON_REQUEST, executionContext);

        assertEquals(1, policies.size());
        assertInstanceOf(InitializationFailedLegacyPolicy.class, policies.get(0));
    }

    abstract static class NotInstantiablePolicy implements Policy {}
}
