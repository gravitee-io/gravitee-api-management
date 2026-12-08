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

import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.Filter.Operator;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import lombok.Builder;
import lombok.Data;

@Builder
@Data
public class MetricsQuery {

    @Builder.Default
    private int size = 20;

    @Builder.Default
    private int page = 1;

    /**
     * {@code false} skips counting the matches: the response's total then reads 0 and carries no meaning. Pages read
     * one after another (an export) already know the count from a first counted search.
     */
    @Builder.Default
    private boolean countTotal = true;

    /**
     * The position past which no row is served, or {@code null} for none. The page keeps its offset,
     * {@code (page - 1) * size}, and is cut so it ends at this position; a page starting at or past it is refused
     * with an {@link IllegalArgumentException}. Read from v4 documents only: the pages of such a search break timestamp
     * ties on the v4 request id.
     */
    private Integer maxRows;

    private Filter filter;

    @Data
    @Builder
    public static class Filter {

        private Long from;
        private Long to;
        private Set<String> applicationIds;
        private Set<String> planIds;
        private Set<HttpMethod> methods;
        private Set<String> mcpMethods;
        private Set<Integer> statuses;
        private List<StatusRange> statusRanges;
        private Set<String> statusCodeGroups;
        private Set<String> entrypointIds;
        /**
         * Replaces {@link #entrypointIds} when present. Absent, the legacy predicate applies: the ids as terms plus
         * the field-missing fallback, kept as is for the Console runtime logs and the v2 environment logs.
         */
        private EntrypointScope entrypointScope;
        private Set<String> apiIds;
        /** Narrows the calls of {@link #apiIds} for a caller scoped by API kind; absent otherwise. */
        private TrafficScope trafficScope;
        private Set<String> apiProductIds;
        private Set<String> requestIds;
        private Set<String> transactionIds;
        private String uri;
        private List<ResponseTimeRange> responseTimeRanges;
        private Set<String> errorKeys;
        private Set<String> users;
        private Set<String> llmProxyModels;
        private Set<String> llmProxyProviders;
        private Set<String> mcpProxyTools;
        private Set<String> mcpProxyResources;
        private Set<String> mcpProxyPrompts;
        private Set<String> nativeConnectionStatuses;
        private Set<String> nativeClientIds;
        private Set<String> nativeClientSoftwareNames;
        private Set<String> nativeClientSoftwareVersions;
        private Set<String> nativePrincipals;
        private Set<String> failureOrigins;
        private Set<String> tenants;
        /** Conditions on the {@code additional-metrics} map of the v4 metrics documents, all ANDed. */
        private List<AdditionalMetricCondition> additionalMetrics;

        /**
         * A condition on an additional metric field; its values are written as the request gave them and read with the
         * field's value type.
         */
        public record AdditionalMetricCondition(AdditionalMetricField field, Operator operator, List<String> values) {
            public AdditionalMetricCondition {
                Objects.requireNonNull(field, "An additional metric condition needs a field");
                Objects.requireNonNull(operator, "An additional metric condition needs an operator");
                values = List.copyOf(Objects.requireNonNull(values, "An additional metric condition needs values"));
            }
        }

        /**
         * Which documents an entrypoint predicate selects: everything but the given ids (a default scope, which by
         * construction also keeps documents without an entrypoint id), or exactly the given values, where
         * {@link io.gravitee.repository.analytics.engine.api.query.ObservabilityEntrypoints#NO_ENTRYPOINT_VALUE}
         * stands for documents without an entrypoint id.
         */
        public record EntrypointScope(Kind kind, List<String> ids) {
            public EntrypointScope {
                Objects.requireNonNull(kind, "An entrypoint scope needs a kind");
                ids = List.copyOf(ids);
            }

            public enum Kind {
                EXCLUDING,
                EXACTLY,
            }

            public static EntrypointScope excluding(Collection<String> ids) {
                return new EntrypointScope(Kind.EXCLUDING, List.copyOf(ids));
            }

            public static EntrypointScope exactly(Collection<String> values) {
                return new EntrypointScope(Kind.EXACTLY, List.copyOf(values));
            }
        }

        @Data
        @Builder
        public static class ResponseTimeRange {

            private Long to;
            private Long from;
        }

        @Data
        @Builder
        public static class StatusRange {

            private Integer gte;
            private Integer lte;
        }
    }
}
