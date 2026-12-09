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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.parameters.Key.APPLICATION_DEFAULT_APPLICATION_ENABLED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

@ExtendWith(MockitoExtension.class)
class DefaultApplicationCreationPolicyTest {

    private static final ExecutionContext ENVIRONMENT_A = new ExecutionContext("DEFAULT", "env-a");
    private static final ExecutionContext ENVIRONMENT_B = new ExecutionContext("DEFAULT", "env-b");

    @Mock
    private ParameterService parameterService;

    @Test
    void should_not_be_locked_when_the_installation_value_is_missing() {
        assertThat(policyWith(new MockEnvironment()).isLockedByInstallation()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "true", "TRUE", "on", "yes", "1" })
    void should_not_be_locked_when_the_installation_value_is_on(String value) {
        assertThat(policyWith(installationValue(value)).isLockedByInstallation()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "false", "FALSE", "off", "No", "0" })
    void should_be_locked_when_the_installation_value_is_off(String value) {
        assertThat(policyWith(installationValue(value)).isLockedByInstallation()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "maybe" })
    void should_fail_startup_when_the_installation_value_is_not_a_boolean(String value) {
        assertThatThrownBy(() -> policyWith(installationValue(value))).isInstanceOf(BeanCreationException.class);
    }

    @Test
    void should_follow_each_environment_setting_when_the_installation_value_is_on() {
        var policy = new DefaultApplicationCreationPolicy(true, parameterService);
        storedValue("env-a", "false");
        storedValue("env-b", "true");

        assertThat(policy.isEnabledIn(ENVIRONMENT_A)).isFalse();
        assertThat(policy.isEnabledIn(ENVIRONMENT_B)).isTrue();
    }

    @Test
    void should_enable_an_environment_that_never_saved_the_setting() {
        var policy = new DefaultApplicationCreationPolicy(true, parameterService);

        assertThat(policy.isEnabledIn(new ExecutionContext("DEFAULT", "env-new"))).isTrue();
    }

    @Test
    void should_disable_every_environment_when_the_installation_value_is_off() {
        var policy = new DefaultApplicationCreationPolicy(false, parameterService);

        assertThat(policy.isEnabledIn(ENVIRONMENT_B)).isFalse();
    }

    @Test
    void should_read_each_environment_separately_within_one_request() {
        var policy = new DefaultApplicationCreationPolicy(true, parameterService);
        storedValue("env-a", "false");
        storedValue("env-b", "true");

        policy.isEnabledIn(ENVIRONMENT_A);
        boolean secondEnvironment = policy.isEnabledIn(ENVIRONMENT_B);

        assertThat(secondEnvironment).isTrue();
        assertThat(mockingDetails(parameterService).getInvocations())
            .extracting(invocation -> invocation.getMethod().getName())
            .doesNotContain("find", "findAsBoolean");
    }

    private void storedValue(String environmentId, String value) {
        when(
            parameterService.findAll(
                any(ExecutionContext.class),
                eq(APPLICATION_DEFAULT_APPLICATION_ENABLED),
                any(Function.class),
                eq(environmentId),
                eq(ParameterReferenceType.ENVIRONMENT)
            )
        ).thenReturn(List.of(Boolean.parseBoolean(value)));
    }

    private static MockEnvironment installationValue(String value) {
        return new MockEnvironment().withProperty("user.login.defaultApplication", value);
    }

    private static DefaultApplicationCreationPolicy policyWith(MockEnvironment environment) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.registerBean(ParameterService.class, () -> mock(ParameterService.class));
            context.register(DefaultApplicationCreationPolicy.class);
            context.refresh();
            return context.getBean(DefaultApplicationCreationPolicy.class);
        }
    }
}
