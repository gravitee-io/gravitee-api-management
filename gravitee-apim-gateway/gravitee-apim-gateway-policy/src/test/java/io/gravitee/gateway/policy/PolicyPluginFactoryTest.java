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
package io.gravitee.gateway.policy;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import io.gravitee.gateway.policy.dummy.DummyFailingConstructorPolicy;
import io.gravitee.gateway.policy.dummy.DummyFailingStaticInitPolicy;
import io.gravitee.gateway.policy.dummy.DummyNoUsableConstructorPolicy;
import io.gravitee.gateway.policy.dummy.DummyPolicy;
import io.gravitee.gateway.policy.dummy.DummyPolicyConfiguration;
import io.gravitee.gateway.policy.dummy.DummyPolicyWithConfig;
import io.gravitee.gateway.policy.dummy.DummyReactivePolicy;
import io.gravitee.gateway.policy.dummy.DummyReactivePolicyWithConfig;
import io.gravitee.gateway.policy.impl.PolicyPluginFactoryImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public class PolicyPluginFactoryTest {

    private PolicyPluginFactory policyFactory;

    @BeforeEach
    public void setUp() {
        policyFactory = new PolicyPluginFactoryImpl();
    }

    @Test
    public void createPolicyWithConfigurationAndWithoutConfigurationData() {
        Object policy = policyFactory.create(DummyPolicyWithConfig.class, null);

        Assertions.assertNotNull(policy);
    }

    @Test
    public void createPolicyWithConfigurationAndWithConfigurationData() {
        Object policy = policyFactory.create(DummyPolicyWithConfig.class, mock(DummyPolicyConfiguration.class));

        Assertions.assertNotNull(policy);
    }

    @Test
    public void createPolicyWithoutConfigurationAndWithoutConfigurationData() {
        Object policy = policyFactory.create(DummyPolicy.class, null);

        Assertions.assertNotNull(policy);
    }

    @Test
    public void createReactivePolicyWithConfigurationAndWithoutConfigurationData() {
        Object policy = policyFactory.create(DummyReactivePolicyWithConfig.class, null);

        Assertions.assertNotNull(policy);
    }

    @Test
    public void createReactivePolicyWithConfigurationAndWithConfigurationData() {
        Object policy = policyFactory.create(DummyReactivePolicyWithConfig.class, mock(DummyPolicyConfiguration.class));

        Assertions.assertNotNull(policy);
    }

    @Test
    public void createReactivePolicyWithoutConfigurationAndWithoutConfigurationData() {
        Object policy = policyFactory.create(DummyReactivePolicy.class, null);

        Assertions.assertNotNull(policy);
    }

    @Test
    void should_fail_when_policy_constructor_throws() {
        assertThatThrownBy(() -> policyFactory.create(DummyFailingConstructorPolicy.class, mock(DummyPolicyConfiguration.class)))
            .isInstanceOf(PolicyInitializationException.class)
            .hasRootCauseMessage("Mock constructor failure");
    }

    @Test
    void should_fail_when_policy_has_no_usable_constructor() {
        assertThatThrownBy(() -> policyFactory.create(DummyNoUsableConstructorPolicy.class, null)).isInstanceOf(
            PolicyInitializationException.class
        );
    }

    @Test
    void should_fail_every_time_when_policy_static_initialization_fails() {
        assertThatThrownBy(() -> policyFactory.create(DummyFailingStaticInitPolicy.class, null))
            .isInstanceOf(PolicyInitializationException.class)
            .hasCauseInstanceOf(ExceptionInInitializerError.class);
        assertThatThrownBy(() -> policyFactory.create(DummyFailingStaticInitPolicy.class, null))
            .isInstanceOf(PolicyInitializationException.class)
            .hasCauseInstanceOf(NoClassDefFoundError.class);
    }
}
