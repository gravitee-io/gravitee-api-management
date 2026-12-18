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
package io.gravitee.repository.log.v4.model.connection;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IpAddressLiteralsTest {

    @ParameterizedTest
    @ValueSource(strings = { "10.0.0.8", "2001:db8::1", "::1" })
    void should_accept_an_ip_literal(String value) {
        assertThat(IpAddressLiterals.isLiteral(value)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "10.0.0", "not-an-ip", "fe80::1%eth0", "١٠.٠.٠.٨" })
    void should_refuse_a_value_that_is_not_a_stored_ip(String value) {
        assertThat(IpAddressLiterals.isLiteral(value)).isFalse();
    }

    @Test
    void should_refuse_null() {
        assertThat(IpAddressLiterals.isLiteral(null)).isFalse();
    }
}
