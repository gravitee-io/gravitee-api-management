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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.gravitee.rest.api.service.common.ExecutionContext;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;

class DefaultApplicationCreationPolicyTest {

    private static final List<ExecutionContext> ACCESSIBLE_ENVIRONMENTS = List.of(
        new ExecutionContext("DEFAULT", "DEFAULT"),
        new ExecutionContext("DEFAULT", "OTHER")
    );

    @Test
    void should_enable_creation_when_the_installation_value_is_missing() {
        assertThat(policyWith(new MockEnvironment()).environmentsWhereEnabled(() -> ACCESSIBLE_ENVIRONMENTS)).isEqualTo(
            ACCESSIBLE_ENVIRONMENTS
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "true", "TRUE", "on", "yes", "1" })
    void should_enable_creation_when_the_installation_value_is_on(String value) {
        assertThat(policyWith(installationValue(value)).environmentsWhereEnabled(() -> ACCESSIBLE_ENVIRONMENTS)).isEqualTo(
            ACCESSIBLE_ENVIRONMENTS
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "false", "FALSE", "off", "No", "0" })
    void should_disable_creation_without_looking_up_environments_when_the_installation_value_is_off(String value) {
        assertThat(
            policyWith(installationValue(value)).environmentsWhereEnabled(() -> fail("accessible environments must not be looked up"))
        ).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "maybe" })
    void should_fail_startup_when_the_installation_value_is_not_a_boolean(String value) {
        assertThatThrownBy(() -> policyWith(installationValue(value))).isInstanceOf(BeanCreationException.class);
    }

    private static MockEnvironment installationValue(String value) {
        return new MockEnvironment().withProperty("user.login.defaultApplication", value);
    }

    private static DefaultApplicationCreationPolicy policyWith(MockEnvironment environment) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(environment);
            context.register(DefaultApplicationCreationPolicy.class);
            context.refresh();
            return context.getBean(DefaultApplicationCreationPolicy.class);
        }
    }
}
