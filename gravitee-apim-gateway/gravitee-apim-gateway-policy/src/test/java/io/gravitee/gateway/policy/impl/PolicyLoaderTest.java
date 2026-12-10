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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.definition.model.Policy;
import io.gravitee.gateway.core.classloader.DefaultClassLoader;
import io.gravitee.gateway.core.component.CustomComponentProvider;
import io.gravitee.gateway.policy.PolicyManifest;
import io.gravitee.gateway.policy.dummy.*;
import io.gravitee.gateway.policy.fixtures.DummyActivationErrorPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyActivationFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyErrorPolicyContext;
import io.gravitee.gateway.policy.fixtures.DummyFailingPolicyContext;
import io.gravitee.gateway.policy.fixtures.FixedContextPolicyPlugin;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.policy.internal.PolicyClassLoaderFactoryImpl;
import io.gravitee.policy.api.annotations.OnRequest;
import io.gravitee.policy.api.annotations.OnRequestContent;
import io.gravitee.policy.api.annotations.OnResponse;
import io.gravitee.policy.api.annotations.OnResponseContent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
class PolicyLoaderTest {

    private PolicyLoader policyLoader;

    @BeforeEach
    public void init() {
        ConfigurablePluginManager policyPluginManager = mock(ConfigurablePluginManager.class);
        when(policyPluginManager.get("dummy-policy")).thenReturn(
            new DummyPolicyPlugin("dummy-policy", DummyPolicy.class, DummyPolicyConfiguration.class, DummyPolicyContext.class)
        );
        when(policyPluginManager.get("failing-context")).thenReturn(
            new FixedContextPolicyPlugin<>("failing-context", DummyPolicy.class, DummyFailingPolicyContext.class)
        );
        when(policyPluginManager.get("error-context")).thenReturn(
            new FixedContextPolicyPlugin<>("error-context", DummyPolicy.class, DummyErrorPolicyContext.class)
        );
        when(policyPluginManager.get("failing-activation")).thenReturn(
            new FixedContextPolicyPlugin<>("failing-activation", DummyPolicy.class, DummyActivationFailingPolicyContext.class)
        );
        when(policyPluginManager.get("error-activation")).thenReturn(
            new FixedContextPolicyPlugin<>("error-activation", DummyPolicyWithConfig.class, DummyActivationErrorPolicyContext.class)
        );
        when(policyPluginManager.get("dummy-reactive")).thenReturn(
            new DummyPolicyPlugin("dummy-reactive", DummyReactivePolicy.class, DummyPolicyConfiguration.class, DummyPolicyContext.class)
        );
        policyLoader = new PolicyLoader(
            new DefaultClassLoader(this.getClass().getClassLoader()),
            policyPluginManager,
            new PolicyClassLoaderFactoryImpl(),
            new CustomComponentProvider()
        );
    }

    @Test
    public void shouldReturnEmptyLoadedPoliciesFromEmptyDependencies() {
        Map<String, Throwable> failures = new HashMap<>();
        Map<String, PolicyManifest> load = policyLoader.load(Set.of(), failures::put);
        assertTrue(load.isEmpty());
        assertThat(failures).isEmpty();
    }

    @Test
    public void shouldReturnLoadedPolicies() {
        Policy dummyPolicy = new Policy();
        dummyPolicy.setName("dummy-policy");
        dummyPolicy.setConfiguration("{}");
        Policy dummyReactivePolicy = new Policy();
        dummyReactivePolicy.setName("dummy-reactive");
        dummyReactivePolicy.setConfiguration("{}");
        Map<String, Throwable> failures = new HashMap<>();
        Map<String, PolicyManifest> load = policyLoader.load(Set.of(dummyPolicy, dummyReactivePolicy), failures::put);
        assertThat(failures).isEmpty();
        assertThat(load.size()).isEqualTo(2);
        assertThat(load.containsKey("dummy-policy")).isTrue();
        PolicyManifest dummyPolicyManifest = load.get("dummy-policy");
        assertThat(dummyPolicyManifest.id()).isEqualTo("dummy-policy");
        assertThat(dummyPolicyManifest.policy()).isEqualTo(DummyPolicy.class);
        assertThat(dummyPolicyManifest.configuration()).isEqualTo(DummyPolicyConfiguration.class);
        assertThat(dummyPolicyManifest.context()).isNotNull();
        assertThat(dummyPolicyManifest.context()).isInstanceOf(DummyPolicyContext.class);
        assertThat(dummyPolicyManifest.method(OnRequest.class)).isNotNull();
        assertThat(dummyPolicyManifest.method(OnRequestContent.class)).isNotNull();
        assertThat(dummyPolicyManifest.method(OnResponse.class)).isNotNull();
        assertThat(dummyPolicyManifest.method(OnResponseContent.class)).isNotNull();
        assertThat(load.containsKey("dummy-reactive")).isTrue();
        PolicyManifest reactivePolicyManifest = load.get("dummy-reactive");
        assertThat(reactivePolicyManifest.id()).isEqualTo("dummy-reactive");
        assertThat(reactivePolicyManifest.policy()).isEqualTo(DummyReactivePolicy.class);
        assertThat(reactivePolicyManifest.configuration()).isEqualTo(DummyPolicyConfiguration.class);
        assertThat(reactivePolicyManifest.context()).isNotNull();
        assertThat(reactivePolicyManifest.context()).isInstanceOf(DummyPolicyContext.class);
        assertThat(reactivePolicyManifest.method(OnRequest.class)).isNull();
        assertThat(reactivePolicyManifest.method(OnRequestContent.class)).isNull();
        assertThat(reactivePolicyManifest.method(OnResponse.class)).isNull();
        assertThat(reactivePolicyManifest.method(OnResponseContent.class)).isNull();
    }

    @Test
    void should_report_policy_whose_context_cannot_be_initialized() {
        Map<String, Throwable> failures = new HashMap<>();

        Map<String, PolicyManifest> load = policyLoader.load(Set.of(policy("failing-context"), policy("dummy-reactive")), failures::put);

        assertThat(load.keySet()).containsExactly("dummy-reactive");
        assertThat(failures.keySet()).containsExactly("failing-context");
        assertThat(failures.get("failing-context")).isInstanceOf(IllegalStateException.class).hasMessage("Mock context failure");
    }

    @Test
    void should_report_policy_failing_with_an_error() {
        Map<String, Throwable> failures = new HashMap<>();

        Map<String, PolicyManifest> load = policyLoader.load(Set.of(policy("error-context")), failures::put);

        assertThat(load).isEmpty();
        assertThat(failures.get("error-context")).isInstanceOf(NoClassDefFoundError.class);
    }

    @Test
    void should_still_reject_a_policy_missing_from_the_registry() {
        assertThrows(IllegalStateException.class, () -> policyLoader.load(Set.of(policy("unknown")), (id, failure) -> {}));
    }

    private static Policy policy(String name) {
        Policy policy = new Policy();
        policy.setName(name);
        policy.setConfiguration("{}");
        return policy;
    }

    @Test
    void should_report_policy_whose_context_cannot_be_activated_and_keep_it_for_deactivation() {
        Map<String, Throwable> failures = new HashMap<>();
        Map<String, PolicyManifest> load = new HashMap<>(
            policyLoader.load(Set.of(policy("failing-activation"), policy("dummy-reactive")), failures::put)
        );

        policyLoader.activatePolicyContext(load, failures::put);

        assertThat(failures.keySet()).containsExactly("failing-activation");
        assertThat(failures.get("failing-activation")).isInstanceOf(IllegalStateException.class).hasMessage("Mock activation failure");
        assertThat(load.keySet()).containsExactlyInAnyOrder("failing-activation", "dummy-reactive");
    }

    @Test
    void should_report_policy_whose_context_activation_fails_with_an_error() {
        Map<String, Throwable> failures = new HashMap<>();
        Map<String, PolicyManifest> load = new HashMap<>(policyLoader.load(Set.of(policy("error-activation")), failures::put));

        policyLoader.activatePolicyContext(load, failures::put);

        assertThat(failures.get("error-activation")).isInstanceOf(NoClassDefFoundError.class);
        assertThat(load).containsKey("error-activation");
    }

    @Test
    void should_deactivate_and_clean_every_policy_when_a_context_deactivation_fails_with_an_error() {
        Map<String, Throwable> failures = new HashMap<>();
        Map<String, PolicyManifest> load = new HashMap<>(
            policyLoader.load(Set.of(policy("error-activation"), policy("dummy-reactive")), failures::put)
        );
        policyLoader.activatePolicyContext(load, failures::put);
        List<String> cleaned = new ArrayList<>();

        assertDoesNotThrow(() -> policyLoader.disablePolicyContext(load, manifest -> cleaned.add(manifest.id())));

        assertThat(cleaned).containsExactlyInAnyOrder("error-activation", "dummy-reactive");
    }
}
