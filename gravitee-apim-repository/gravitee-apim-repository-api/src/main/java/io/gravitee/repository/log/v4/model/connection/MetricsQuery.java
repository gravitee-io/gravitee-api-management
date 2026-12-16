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
import java.util.ArrayList;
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
        private String endpoint;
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
        private Set<String> failureOrigins;
        private Set<String> tenants;
        /** Conditions on the {@code additional-metrics} map of the v4 metrics documents, all ANDed. */
        private List<AdditionalMetricCondition> additionalMetrics;

        /**
         * How {@link #endpoint} is matched. A static target omits the default port and dynamic routing writes it, so a
         * prefix with a path or a query matches both. A fragment is dropped: the gateway does not store one.
         * {@code https://host} is one prefix, because it already matches {@code https://host:443}. A host copied with
         * the default port and nothing after it also matches {@code scheme://host/} and {@code scheme://host?}, and the
         * bare host exactly. The bare host is not a prefix: {@code https://host} would also match
         * {@code https://hostother}. A fragment alone, or whitespace, stays the typed text, so it matches no stored
         * endpoint.
         */
        public EndpointMatch endpointMatch() {
            if (endpoint == null || endpoint.isEmpty()) {
                return EndpointMatch.none();
            }
            int fragment = endpoint.indexOf('#');
            String value = fragment < 0 ? endpoint : endpoint.substring(0, fragment);
            if (value.isBlank()) {
                return new EndpointMatch(List.of(endpoint), List.of());
            }
            PortAlternates others = otherPortForms(value);
            var prefixes = new ArrayList<String>(others.prefixes().size() + 1);
            prefixes.add(value);
            prefixes.addAll(others.prefixes());
            return new EndpointMatch(prefixes, others.exact());
        }

        /** The prefix half of {@link #endpointMatch()}. */
        public List<String> endpointPrefixes() {
            return endpointMatch().prefixes();
        }

        /**
         * @param prefixes literal prefixes, including the value as typed
         * @param exact values matched in full, never as a prefix
         */
        public record EndpointMatch(List<String> prefixes, List<String> exact) {
            public EndpointMatch {
                prefixes = List.copyOf(prefixes);
                exact = List.copyOf(exact);
            }

            static EndpointMatch none() {
                return new EndpointMatch(List.of(), List.of());
            }

            public boolean applies() {
                return !prefixes.isEmpty() || !exact.isEmpty();
            }
        }

        private record PortAlternates(List<String> prefixes, List<String> exact) {
            static PortAlternates none() {
                return new PortAlternates(List.of(), List.of());
            }
        }

        private static PortAlternates otherPortForms(String value) {
            int schemeSep = value.indexOf("://");
            if (schemeSep < 0) {
                return PortAlternates.none();
            }
            int defaultPort = switch (value.substring(0, schemeSep)) {
                case "https" -> 443;
                case "http" -> 80;
                default -> -1;
            };
            if (defaultPort < 0) {
                return PortAlternates.none();
            }
            int hostStart = schemeSep + 3;
            if (hostStart >= value.length()) {
                return PortAlternates.none();
            }
            String host;
            int explicitPort = -1;
            int restStart;
            if (value.charAt(hostStart) == '[') {
                int close = value.indexOf(']', hostStart);
                if (close < 0) {
                    return PortAlternates.none();
                }
                host = value.substring(hostStart, close + 1);
                int after = close + 1;
                if (after < value.length() && value.charAt(after) == ':') {
                    int portEnd = after + 1;
                    while (portEnd < value.length() && isAsciiDigit(value.charAt(portEnd))) {
                        portEnd++;
                    }
                    if (portEnd == after + 1) {
                        return PortAlternates.none();
                    }
                    Integer parsedPort = portOrNull(value.substring(after + 1, portEnd));
                    if (parsedPort == null) {
                        return PortAlternates.none();
                    }
                    explicitPort = parsedPort;
                    restStart = portEnd;
                } else {
                    restStart = after;
                }
            } else {
                int hostEnd = value.length();
                int slash = value.indexOf('/', hostStart);
                int query = value.indexOf('?', hostStart);
                if (slash >= 0) {
                    hostEnd = slash;
                }
                if (query >= 0 && query < hostEnd) {
                    hostEnd = query;
                }
                String authority = value.substring(hostStart, hostEnd);
                if (authority.isEmpty()) {
                    return PortAlternates.none();
                }
                int colon = authority.lastIndexOf(':');
                if (colon >= 0) {
                    String portText = authority.substring(colon + 1);
                    if (portText.isEmpty() || portText.chars().anyMatch(ch -> !isAsciiDigit((char) ch))) {
                        return PortAlternates.none();
                    }
                    Integer parsedPort = portOrNull(portText);
                    if (parsedPort == null) {
                        return PortAlternates.none();
                    }
                    explicitPort = parsedPort;
                    host = authority.substring(0, colon);
                } else {
                    host = authority;
                }
                restStart = hostEnd;
            }
            if (host.isEmpty()) {
                return PortAlternates.none();
            }
            String rest = value.substring(restStart);
            boolean pathOrQuery = rest.startsWith("/") || rest.startsWith("?");
            if (!pathOrQuery && !rest.isEmpty()) {
                return PortAlternates.none();
            }
            String scheme = value.substring(0, schemeSep);
            String bare = scheme + "://" + host;
            if (explicitPort < 0) {
                if (!pathOrQuery) {
                    return PortAlternates.none();
                }
                return new PortAlternates(List.of(bare + ":" + defaultPort + rest), List.of());
            }
            if (explicitPort == defaultPort) {
                if (pathOrQuery) {
                    return new PortAlternates(List.of(bare + rest), List.of());
                }
                // Exact, not a prefix: "https://host" would also match "https://hostother".
                return new PortAlternates(List.of(bare + "/", bare + "?"), List.of(bare));
            }
            return PortAlternates.none();
        }

        private static boolean isAsciiDigit(char ch) {
            return ch >= '0' && ch <= '9';
        }

        private static Integer portOrNull(String portText) {
            try {
                return Integer.valueOf(portText);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        /**
         * Built-in request dimensions, by catalog name, all ANDed. The search resolves each name to the field
         * the analytics query reads and matches the values exactly.
         */
        private List<DimensionCondition> dimensions;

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

        /** One catalog dimension and the values to match exactly. Only {@link Operator#EQ} and {@link Operator#IN} apply. */
        public record DimensionCondition(String name, Operator operator, List<String> values) {
            public DimensionCondition {
                Objects.requireNonNull(name, "A dimension condition needs a name");
                Objects.requireNonNull(operator, "A dimension condition needs an operator");
                values = List.copyOf(Objects.requireNonNull(values, "A dimension condition needs values"));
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
