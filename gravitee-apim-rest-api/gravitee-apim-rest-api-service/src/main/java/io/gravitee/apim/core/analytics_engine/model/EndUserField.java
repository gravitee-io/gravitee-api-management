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

import java.util.Optional;

/**
 * The analytics store fields naming who made a call, as the legacy API analytics name them: the end user of an HTTP call
 * ({@code user}) and the authenticated principal of a native Kafka connection, which the connection documents keep under
 * their additional metrics. The store reads field names verbatim, so a sub-field such as {@code user.keyword} names the
 * end user too.
 */
public final class EndUserField {

    private static final String USER = "user";

    /** The additional metric naming the Kafka principal of a connection: {@code NativeApiMetricKeys.PRINCIPAL}, pinned by {@code EndUserFieldTest}. */
    public static final String NATIVE_PRINCIPAL_METRIC = "keyword_native-kafka_principal";

    /** {@code additional-metrics.} + {@link #NATIVE_PRINCIPAL_METRIC}, pinned by {@code EndUserFieldTest}. */
    static final String NATIVE_PRINCIPAL = "additional-metrics." + NATIVE_PRINCIPAL_METRIC;

    private EndUserField() {}

    public static boolean names(String field) {
        return named(field).isPresent();
    }

    /** The end-user field {@code field} names, as the refusal quotes it: {@code USER} or {@code NATIVE_PRINCIPAL}. */
    public static Optional<FilterSpec.Name> named(String field) {
        if (field == null) {
            return Optional.empty();
        }
        if (isOrUnder(field, USER)) {
            return Optional.of(FilterSpec.Name.USER);
        }
        if (isOrUnder(field, NATIVE_PRINCIPAL)) {
            return Optional.of(FilterSpec.Name.NATIVE_PRINCIPAL);
        }
        return Optional.empty();
    }

    private static boolean isOrUnder(String field, String name) {
        return field.equals(name) || field.startsWith(name + ".");
    }
}
