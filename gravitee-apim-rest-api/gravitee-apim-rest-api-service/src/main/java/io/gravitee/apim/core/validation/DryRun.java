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
package io.gravitee.apim.core.validation;

import io.gravitee.apim.core.exception.AbstractDomainException;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import java.util.List;
import java.util.function.Supplier;

public final class DryRun {

    private DryRun() {}

    /**
     * The errors of the validation a write runs before writing: a check that refuses by throwing becomes a severe error with
     * its message, so the dry run reports what the write would answer. A technical failure still fails.
     */
    public static List<Validator.Error> errorsOf(Supplier<? extends Validator.Result<?>> validation) {
        return errorsOf(validation, null);
    }

    /**
     * The errors of the validation a write runs before writing, with a refusal of type {@code notCreatedYet}
     * reported as a warning instead of a severe error: what that check misses may be created by the same apply,
     * which a dry run of a single resource cannot see. A technical failure still fails.
     */
    public static List<Validator.Error> errorsOf(
        Supplier<? extends Validator.Result<?>> validation,
        Class<? extends AbstractDomainException> notCreatedYet
    ) {
        try {
            return validation.get().errors().orElseGet(List::of);
        } catch (TechnicalDomainException e) {
            throw e;
        } catch (AbstractDomainException e) {
            return refusalAsErrors(e, notCreatedYet);
        }
    }

    /**
     * Runs the validation a write runs before writing and answers its whole result: the errors it found, and the
     * value it produced when it accepted the input, which lets a dry run report what the write would store. A
     * refusal answers errors and no value, a {@code notCreatedYet} refusal as a warning. A technical failure still fails.
     */
    public static <V> Validator.Result<V> resultOf(
        Supplier<? extends Validator.Result<V>> validation,
        Class<? extends AbstractDomainException> notCreatedYet
    ) {
        try {
            return validation.get();
        } catch (TechnicalDomainException e) {
            throw e;
        } catch (AbstractDomainException e) {
            return Validator.Result.ofErrors(refusalAsErrors(e, notCreatedYet));
        }
    }

    private static List<Validator.Error> refusalAsErrors(
        AbstractDomainException e,
        Class<? extends AbstractDomainException> notCreatedYet
    ) {
        return notCreatedYet != null && notCreatedYet.isInstance(e)
            ? List.of(Validator.Error.warning("%s", e.getMessage()))
            : List.of(Validator.Error.severe("%s", e.getMessage()));
    }
}
