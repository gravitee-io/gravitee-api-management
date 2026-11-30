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

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

public record MetricSpec(
    Name name,
    String label,
    List<ApiSpec.Name> apis,
    Unit unit,
    List<Measure> measures,
    List<FilterSpec.Name> filters,
    List<FacetSpec.Name> facets
) {
    public MetricSpec withoutEndUser() {
        return new MetricSpec(
            name,
            label,
            apis,
            unit,
            measures,
            Stream.ofNullable(filters)
                .flatMap(List::stream)
                .filter(filter -> filter != FilterSpec.Name.USER)
                .toList(),
            Stream.ofNullable(facets)
                .flatMap(List::stream)
                .filter(facet -> facet != FacetSpec.Name.USER)
                .toList()
        );
    }

    public enum Name implements MetricName {
        HTTP_REQUESTS,
        HTTP_ERRORS,
        HTTP_ERROR_RATE,
        HTTP_REQUEST_CONTENT_LENGTH,
        HTTP_RESPONSE_CONTENT_LENGTH,
        HTTP_ENDPOINT_RESPONSE_TIME,
        HTTP_GATEWAY_RESPONSE_TIME,
        HTTP_GATEWAY_LATENCY,
        LLM_PROMPT_TOKEN_SENT,
        LLM_PROMPT_TOKEN_RECEIVED,
        LLM_PROMPT_TOKEN_SENT_COST,
        LLM_PROMPT_TOKEN_RECEIVED_COST,
        LLM_PROMPT_TOTAL_TOKEN,
        LLM_PROMPT_TOKEN_TOTAL_COST,
        MESSAGE_PAYLOAD_SIZE,
        MESSAGES,
        MESSAGE_ERRORS,
        MESSAGE_GATEWAY_LATENCY,
        EDGE_DETECTION_COUNT,
        EDGE_TOKENS_IN,
        EDGE_TOKENS_OUT,
        EDGE_HEARTBEAT_COUNT,
        NATIVE_CONNECTIONS_SUMMARY,
        NATIVE_MESSAGES_PRODUCED_DOWNSTREAM,
        NATIVE_MESSAGES_PRODUCED_UPSTREAM,
        NATIVE_MESSAGES_CONSUMED_DOWNSTREAM,
        NATIVE_MESSAGES_CONSUMED_UPSTREAM,
        NATIVE_BYTES_PRODUCED_DOWNSTREAM,
        NATIVE_BYTES_PRODUCED_UPSTREAM,
        NATIVE_BYTES_CONSUMED_DOWNSTREAM,
        NATIVE_BYTES_CONSUMED_UPSTREAM,
        NATIVE_ACTIVE_CONNECTIONS_DOWNSTREAM,
        NATIVE_ACTIVE_CONNECTIONS_UPSTREAM,
        NATIVE_AUTHENTICATIONS_SUCCESS_DOWNSTREAM,
        NATIVE_AUTHENTICATIONS_SUCCESS_UPSTREAM,
        NATIVE_AUTHENTICATIONS_FAILURE_DOWNSTREAM,
        NATIVE_AUTHENTICATIONS_FAILURE_UPSTREAM,
        NATIVE_OPERATIONS_RECEIVED,
        NATIVE_OPERATIONS_FORWARDED,
        NATIVE_OPERATIONS_ANSWERED,
        NATIVE_OPERATIONS_COMPLETED,
        NATIVE_OPERATION_GATEWAY_REQUEST_DURATION,
        NATIVE_OPERATION_BROKER_DURATION,
        NATIVE_OPERATION_GATEWAY_RESPONSE_DURATION,
        AUTHZ_OPERATIONS,
        AUTHZ_DECISIONS,
        AUTHZ_PERMITS,
        AUTHZ_FORBIDS,
        AUTHZ_NOT_APPLICABLE,
        AUTHZ_SEARCHES,
        AUTHZ_FAILURES,
        AUTHZ_EVAL_DURATION,
    }

    /** The unit of a built-in's values, as the definition and the responses report it; a client renders the suffix. */
    public enum Unit {
        NUMBER,
        MILLISECONDS,
        BYTES,
        PERCENT,
        /** LLM tokens, prompt and completion alike. */
        TOKENS,
        /** A cost in the currency of the model's price list, which the documents do not carry. */
        CURRENCY,
    }

    /**
     * The unit served with an entry of measures on a metric whose values are in {@code unit}. A COUNT is a number of
     * documents, so an entry reading COUNT only is served {@link Unit#NUMBER}, on a built-in and an additional metric
     * alike; any other entry keeps {@code unit}, which then applies to its measures other than COUNT.
     */
    public static Unit servedUnit(Unit unit, Collection<Measure> measures) {
        return !measures.isEmpty() && measures.stream().allMatch(Measure.COUNT::equals) ? Unit.NUMBER : unit;
    }

    public enum Measure {
        AVG,
        COUNT,
        MAX,
        MIN,
        PERCENTAGE,
        P50,
        P99,
        P95,
        P90,
        SUM;

        /**
         * What the measure reads when no request carries the value, on a built-in and an additional metric alike: 0
         * for a count, a sum or a percentage, no value for an average, a bound or a percentile.
         */
        public Number emptyValue() {
            return switch (this) {
                case COUNT, SUM, PERCENTAGE -> 0;
                case AVG, MAX, MIN, P50, P99, P95, P90 -> null;
            };
        }
    }
}
