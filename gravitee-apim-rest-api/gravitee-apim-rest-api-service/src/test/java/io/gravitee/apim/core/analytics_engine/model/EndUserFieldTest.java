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
package io.gravitee.apim.core.analytics_engine.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EndUserFieldTest {

    @Test
    void should_name_the_field_the_gateway_writes_the_kafka_principal_under() {
        assertThat(EndUserField.NATIVE_PRINCIPAL_METRIC).isEqualTo(NativeApiMetricKeys.PRINCIPAL);
        assertThat(EndUserField.NATIVE_PRINCIPAL).isEqualTo("additional-metrics." + NativeApiMetricKeys.PRINCIPAL);
    }

    @ParameterizedTest
    @CsvSource(
        {
            "user, USER",
            "user.keyword, USER",
            "additional-metrics.keyword_native-kafka_principal, NATIVE_PRINCIPAL",
            "additional-metrics.keyword_native-kafka_principal.keyword, NATIVE_PRINCIPAL",
        }
    )
    void should_name_the_end_user_field(String field, FilterSpec.Name named) {
        assertThat(EndUserField.named(field)).contains(named);
        assertThat(EndUserField.names(field)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = { "username", "status", "additional-metrics.keyword_native-kafka_client-id", "additional-metrics" })
    void should_not_name_another_field(String field) {
        assertThat(EndUserField.named(field)).isEmpty();
        assertThat(EndUserField.names(null)).isFalse();
    }
}
