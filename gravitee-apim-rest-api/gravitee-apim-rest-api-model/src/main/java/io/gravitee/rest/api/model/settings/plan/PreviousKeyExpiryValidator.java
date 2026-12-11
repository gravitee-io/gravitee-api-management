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

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.Duration;
import java.time.format.DateTimeParseException;

public class PreviousKeyExpiryValidator implements ConstraintValidator<ValidPreviousKeyExpiry, String> {

    private static final Duration MIN = Duration.ofHours(1);
    private static final Duration MAX = Duration.ofDays(30);
    private static final long SECONDS_PER_HOUR = 3600;

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        final Duration expiry;
        try {
            expiry = Duration.parse(value);
        } catch (DateTimeParseException e) {
            return reject(context, "Previous API key expiry should be a valid ISO-8601 duration, for example PT2H or P14D");
        }
        if (expiry.compareTo(MIN) < 0) {
            return reject(context, "Previous API key expiry should be at least PT1H");
        }
        // The contract is a whole number of hours or days; the ISO-8601 form cannot carry that on its own.
        if (expiry.getSeconds() % SECONDS_PER_HOUR != 0 || expiry.getNano() != 0) {
            return reject(context, "Previous API key expiry should be a whole number of hours, for example PT2H or P14D");
        }
        if (expiry.compareTo(MAX) > 0) {
            return reject(context, "Previous API key expiry should not exceed one month (P30D)");
        }
        return true;
    }

    private boolean reject(ConstraintValidatorContext context, String message) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(message).addConstraintViolation();
        return false;
    }
}
