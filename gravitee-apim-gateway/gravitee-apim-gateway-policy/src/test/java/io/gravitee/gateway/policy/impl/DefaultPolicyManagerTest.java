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
package io.gravitee.gateway.policy.impl;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Policy;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.policy.PolicyConfigurationFactory;
import io.gravitee.gateway.policy.PolicyFactory;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyManager;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.policy.StreamType;
import io.gravitee.gateway.policy.dummy.DummyPolicy;
import io.gravitee.gateway.policy.fixtures.DummyActivationFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyErrorPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.FixedContextPolicyPlugin;
import io.gravitee.gateway.resource.ResourceLifecycleManager;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.core.api.PluginClassLoader;
import io.gravitee.plugin.policy.PolicyClassLoaderFactory;
import io.gravitee.plugin.policy.internal.PolicyClassLoaderFactoryImpl;
import io.gravitee.policy.api.PolicyContext;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * @author GraviteeSource Team
 */
class DefaultPolicyManagerTest {

    private static final String BROKEN = "broken";

    static Stream<Arguments> brokenContexts() {
        return Stream.of(false, true).flatMap(legacyMode ->
            Stream.of(
                Arguments.of(legacyMode, DummyFailingPolicyContext.class, "Mock context failure"),
                Arguments.of(legacyMode, DummyErrorPolicyContext.class, "io/gravitee/MissingClass"),
                Arguments.of(legacyMode, DummyActivationFailingPolicyContext.class, "Mock activation failure")
            )
        );
    }

    @ParameterizedTest(name = "legacy mode: {0}, context: {1}")
    @MethodSource("brokenContexts")
    void should_fail_creating_a_policy_that_failed_to_initialize(
        boolean legacyMode,
        Class<? extends PolicyContext> contextClass,
        String rootCauseMessage
    ) throws Exception {
        PolicyManager cut = startedManager(legacyMode, contextClass);

        assertThatThrownBy(() -> cut.create(StreamType.ON_REQUEST, new PolicyMetadata(BROKEN, "{}")))
            .isInstanceOf(PolicyInitializationException.class)
            .hasRootCauseMessage(rootCauseMessage);
    }

    private PolicyManager startedManager(boolean legacyMode, Class<? extends PolicyContext> contextClass) throws Exception {
        ConfigurablePluginManager policyPluginManager = mock(ConfigurablePluginManager.class);
        when(policyPluginManager.get(BROKEN)).thenReturn(new FixedContextPolicyPlugin<>(BROKEN, DummyPolicy.class, contextClass));
        PolicyClassLoaderFactory policyClassLoaderFactory = legacyMode ? legacyClassLoaderFactory() : new PolicyClassLoaderFactoryImpl();
        PolicyManager manager = new DefaultPolicyManager(
            legacyMode,
            new DefaultClassLoader(getClass().getClassLoader()),
            mock(PolicyFactory.class),
            mock(PolicyConfigurationFactory.class),
            policyPluginManager,
            policyClassLoaderFactory,
            mock(ResourceLifecycleManager.class),
            new CustomComponentProvider()
        ) {
            @Override
            protected Set<Policy> dependencies() {
                Policy policy = new Policy();
                policy.setName(BROKEN);
                policy.setConfiguration("{}");
                return Set.of(policy);
            }
        };
        manager.start();
        return manager;
    }

    private PolicyClassLoaderFactory legacyClassLoaderFactory() {
        PolicyClassLoaderFactory factory = mock(PolicyClassLoaderFactory.class);
        when(factory.getOrCreateClassLoader(any(), any())).thenReturn(
            new PluginClassLoader(new URLClassLoader(new URL[0], getClass().getClassLoader()))
        );
        return factory;
    }
}
