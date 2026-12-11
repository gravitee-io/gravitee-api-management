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
package io.gravitee.rest.api.model.settings.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.settings.PlanSettings;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Duration;
import java.util.Set;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiKeyRenewalTest {

    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Nested
    class Defaults {

        @Test
        void should_take_the_default_from_the_parameter_definition() {
            assertThat(Key.PLAN_SECURITY_APIKEY_RENEWAL_PREVIOUS_KEY_EXPIRY.defaultValue()).isEqualTo("PT2H");
            assertThat(new ApiKeyRenewal().getPreviousKeyExpiry()).isEqualTo("PT2H");
            assertThat(new PlanSettings().getSecurity().getApiKeyRenewal().getPreviousKeyExpiry()).isEqualTo("PT2H");
        }

        @Test
        void should_default_to_two_hours() {
            assertThat(Duration.parse(new ApiKeyRenewal().getPreviousKeyExpiry())).isEqualTo(Duration.ofHours(2));
        }
    }

    @Nested
    class BeanValidation {

        @ParameterizedTest
        @ValueSource(strings = { "PT1H", "PT2H", "P14D", "PT336H", "P30D", "PT720H", "pt2h" })
        void should_accept_a_whole_number_of_hours_from_one_hour_to_one_month(String value) {
            assertThat(violations(value)).isEmpty();
        }

        @ParameterizedTest
        @CsvSource(
            {
                "PT0S,Previous API key expiry should be at least PT1H",
                "PT-2H,Previous API key expiry should be at least PT1H",
                "PT30M,Previous API key expiry should be at least PT1H",
                "PT90M,'Previous API key expiry should be a whole number of hours, for example PT2H or P14D'",
                "PT1H30M,'Previous API key expiry should be a whole number of hours, for example PT2H or P14D'",
                "P31D,Previous API key expiry should not exceed one month (P30D)",
                "PT721H,Previous API key expiry should not exceed one month (P30D)",
                "14 days,'Previous API key expiry should be a valid ISO-8601 duration, for example PT2H or P14D'",
                "banana,'Previous API key expiry should be a valid ISO-8601 duration, for example PT2H or P14D'",
                "2,'Previous API key expiry should be a valid ISO-8601 duration, for example PT2H or P14D'",
            }
        )
        void should_reject_an_out_of_contract_value(String value, String message) {
            assertThat(violations(value)).extracting(ConstraintViolation::getMessage).containsExactly(message);
        }

        @Test
        void should_reject_a_missing_value() {
            assertThat(VALIDATOR.validate(new ApiKeyRenewal(null))).isNotEmpty();
        }

        private Set<ConstraintViolation<ApiKeyRenewal>> violations(String value) {
            return VALIDATOR.validate(new ApiKeyRenewal(value));
        }
    }

    @Nested
    class JsonBinding {

        @Test
        void should_bind_the_block_nested_under_plan_security() throws Exception {
            String json = "{\"security\":{\"apiKeyRenewal\":{\"previousKeyExpiry\":\"P14D\"}}}";

            PlanSettings plan = MAPPER.readValue(json, PlanSettings.class);

            assertThat(plan.getSecurity().getApiKeyRenewal().getPreviousKeyExpiry()).isEqualTo("P14D");
        }

        /** A payload that omits the property binds to the default, so an older client is not rejected. */
        @Test
        void should_default_the_renewal_settings_when_the_payload_omits_them() throws Exception {
            String json = "{\"security\":{\"apikey\":{\"enabled\":true},\"oauth2\":{\"enabled\":true}}}";

            PlanSettings plan = MAPPER.readValue(json, PlanSettings.class);

            assertThat(plan.getSecurity().getApiKeyRenewal()).isNotNull();
            assertThat(plan.getSecurity().getApiKeyRenewal().getPreviousKeyExpiry()).isEqualTo("PT2H");
        }

        @Test
        void should_keep_the_default_for_an_empty_block() throws Exception {
            assertThat(MAPPER.readValue("{}", ApiKeyRenewal.class).getPreviousKeyExpiry()).isEqualTo("PT2H");
        }

        /** P14D must stay P14D: {@code Duration.toString()} would normalise it to PT336H. */
        @Test
        void should_round_trip_the_value_it_was_given() throws Exception {
            ApiKeyRenewal renewal = MAPPER.readValue("{\"previousKeyExpiry\":\"P14D\"}", ApiKeyRenewal.class);

            assertThat(MAPPER.writeValueAsString(renewal)).contains("\"P14D\"");
        }
    }
}
