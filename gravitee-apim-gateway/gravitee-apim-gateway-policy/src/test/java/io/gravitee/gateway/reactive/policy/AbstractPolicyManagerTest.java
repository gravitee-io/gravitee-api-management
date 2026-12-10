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
package io.gravitee.gateway.reactive.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Policy;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.policy.PolicyConfigurationFactory;
import io.gravitee.gateway.policy.PolicyInitializationException;
import io.gravitee.gateway.policy.PolicyMetadata;
import io.gravitee.gateway.policy.dummy.DummyPolicy;
import io.gravitee.gateway.policy.dummy.DummyPolicyConfiguration;
import io.gravitee.gateway.policy.dummy.DummyPolicyContext;
import io.gravitee.gateway.policy.dummy.DummyPolicyPlugin;
import io.gravitee.gateway.policy.dummy.DummyPolicyWithConfig;
import io.gravitee.gateway.policy.dummy.DummyReactivePolicy;
import io.gravitee.gateway.policy.fixtures.DummyActivationFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.FixedContextPolicyPlugin;
import io.gravitee.gateway.reactive.api.ExecutionPhase;
import io.gravitee.gateway.reactive.api.policy.base.BasePolicy;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.policy.internal.PolicyClassLoaderFactoryImpl;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
class AbstractPolicyManagerTest {

    private static final String HEALTHY = "healthy";
    private static final String BROKEN = "broken";
    private static final String INACTIVE = "inactive";

    @Mock
    private ConfigurablePluginManager policyPluginManager;

    @Mock
    private PolicyFactoryManager policyFactoryManager;

    @Mock
    private PolicyFactory policyFactory;

    @Mock
    private PolicyConfigurationFactory policyConfigurationFactory;

    private final CustomComponentProvider componentProvider = new CustomComponentProvider();

    @BeforeEach
    void init() {
        when(policyPluginManager.get(HEALTHY)).thenReturn(
            new DummyPolicyPlugin(HEALTHY, DummyReactivePolicy.class, DummyPolicyConfiguration.class, DummyPolicyContext.class)
        );
        when(policyPluginManager.get(BROKEN)).thenReturn(
            new FixedContextPolicyPlugin<>(BROKEN, DummyPolicy.class, DummyFailingPolicyContext.class)
        );
        when(policyPluginManager.get(INACTIVE)).thenReturn(
            new FixedContextPolicyPlugin<>(INACTIVE, DummyPolicyWithConfig.class, DummyActivationFailingPolicyContext.class)
        );
        lenient().when(policyFactoryManager.get(any())).thenReturn(policyFactory);
    }

    @Test
    void should_create_a_loaded_policy() throws Exception {
        BasePolicy policy = mock(BasePolicy.class);
        when(policyFactory.create(any(), any(), any(), any())).thenReturn(policy);
        PolicyManager cut = startedManager();

        assertThat((BasePolicy) cut.create(ExecutionPhase.REQUEST, new PolicyMetadata(HEALTHY, "{}"))).isSameAs(policy);
    }

    @Test
    void should_fail_creating_a_policy_that_failed_to_load() throws Exception {
        PolicyManager cut = startedManager();

        assertThatThrownBy(() -> cut.create(ExecutionPhase.REQUEST, new PolicyMetadata(BROKEN, "{}")))
            .isInstanceOf(PolicyInitializationException.class)
            .hasRootCauseMessage("Mock context failure");
    }

    @Test
    void should_fail_creating_a_policy_whose_context_failed_to_activate() throws Exception {
        PolicyManager cut = startedManager();

        assertThatThrownBy(() -> cut.create(ExecutionPhase.REQUEST, new PolicyMetadata(INACTIVE, "{}")))
            .isInstanceOf(PolicyInitializationException.class)
            .hasRootCauseMessage("Mock activation failure");
    }

    @Test
    void should_fail_creating_a_policy_that_cannot_be_instantiated() throws Exception {
        when(policyFactory.create(any(), any(), any(), any())).thenThrow(
            new PolicyInitializationException(HEALTHY, new IllegalStateException("Mock constructor failure"))
        );
        PolicyManager cut = startedManager();

        assertThatThrownBy(() -> cut.create(ExecutionPhase.REQUEST, new PolicyMetadata(HEALTHY, "{}"))).isInstanceOf(
            PolicyInitializationException.class
        );
    }

    @Test
    void should_return_null_for_a_policy_that_is_not_a_dependency() throws Exception {
        PolicyManager cut = startedManager();

        assertThat((BasePolicy) cut.create(ExecutionPhase.REQUEST, new PolicyMetadata("undeclared", "{}"))).isNull();
    }

    private PolicyManager startedManager() throws Exception {
        PolicyManager manager = new AbstractPolicyManager(
            new DefaultClassLoader(getClass().getClassLoader()),
            policyFactoryManager,
            policyConfigurationFactory,
            policyPluginManager,
            new PolicyClassLoaderFactoryImpl(),
            componentProvider
        ) {
            @Override
            protected Set<Policy> dependencies() {
                return Set.of(dependency(HEALTHY), dependency(BROKEN), dependency(INACTIVE));
            }
        };
        manager.start();
        return manager;
    }

    private static Policy dependency(String name) {
        Policy policy = new Policy();
        policy.setName(name);
        policy.setConfiguration("{}");
        return policy;
    }
}
