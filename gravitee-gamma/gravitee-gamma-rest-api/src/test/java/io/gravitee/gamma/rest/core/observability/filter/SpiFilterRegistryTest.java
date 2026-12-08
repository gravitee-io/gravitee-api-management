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
package io.gravitee.gamma.rest.core.observability.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.ExtensibleFilters;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterOperator;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterSpec;
import io.gravitee.gamma.rest.core.observability.filter.model.FilterType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.FilterContributor;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.FilterRegistry;
import io.gravitee.gamma.rest.infra.adapter.SpiFilterRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SpiFilterRegistryTest {

    @Test
    void should_expose_the_host_catalog_by_default() {
        FilterRegistry registry = registryWith();

        List<FilterSpec> result = registry.getFilters(null, null);

        // Full unified vocabulary: every static filter plus the extensible API_TYPE (no contributors).
        assertThat(result).hasSize(StaticFilters.values().length + ExtensibleFilters.values().length);
        assertThat(result)
            .extracting(FilterSpec::name)
            .contains(
                "API",
                "HTTP_STATUS",
                "API_TYPE",
                "HTTP_GATEWAY_RESPONSE_TIME",
                "MCP_PROXY_METHOD",
                "URI",
                "HTTP_PATH",
                "HTTP_PATH_MAPPING"
            );
    }

    @Test
    void should_offer_the_path_mapping_filter_on_analytics_for_every_kind_whose_gateway_writes_it() {
        FilterRegistry registry = registryWith();

        FilterSpec pathMapping = byName(registry, "HTTP_PATH_MAPPING");

        assertThat(pathMapping.label()).isEqualTo("Path mapping");
        assertThat(pathMapping.type()).isEqualTo(FilterType.KEYWORD);
        assertThat(pathMapping.operators()).containsExactly(FilterOperator.EQ, FilterOperator.IN);
        assertThat(pathMapping.signals()).containsExactly(Signal.ANALYTICS);
        for (ApiType apiType : List.of(ApiType.HTTP_PROXY, ApiType.LLM, ApiType.MCP, ApiType.A2A, ApiType.MESSAGE)) {
            assertThat(registry.getFilters(Set.of(Signal.ANALYTICS), Set.of(apiType)))
                .as("HTTP_PATH_MAPPING on %s", apiType)
                .extracting(FilterSpec::name)
                .contains("HTTP_PATH_MAPPING");
        }
    }

    @Test
    void should_not_offer_the_path_mapping_filter_where_no_analytics_metric_applies_it() {
        FilterRegistry registry = registryWith();

        // NATIVE and EDGE write no mapped-path; on AuthZ the engine ignores it for the decision metrics and empties the operation/search ones.
        for (ApiType apiType : List.of(ApiType.AUTHZ, ApiType.AUTHZ_DECISION, ApiType.NATIVE, ApiType.EDGE)) {
            assertThat(registry.getFilters(Set.of(), Set.of(apiType)))
                .as("HTTP_PATH_MAPPING on %s", apiType)
                .extracting(FilterSpec::name)
                .isNotEmpty()
                .doesNotContain("HTTP_PATH_MAPPING");
        }
        assertThat(registry.getFilters(Set.of(Signal.LOGS), Set.of()))
            .extracting(FilterSpec::name)
            .isNotEmpty()
            .doesNotContain("HTTP_PATH_MAPPING");
    }

    @Test
    void should_seed_api_type_with_the_api_type_baseline() {
        FilterRegistry registry = registryWith();

        FilterSpec apiType = byName(registry, "API_TYPE");

        assertThat(apiType.type()).isEqualTo(FilterType.ENUM);
        assertThat(apiType.operators()).containsExactly(FilterOperator.EQ, FilterOperator.IN);
        assertThat(apiType.enumValues())
            .extracting(FilterSpec.EnumValue::value)
            .containsExactly(pickableApiTypeNames())
            .doesNotContain(ApiType.AUTHZ_DECISION.name());
        assertThat(apiType.enumValues())
            .filteredOn(v -> v.value().equals("NATIVE"))
            .singleElement()
            .extracting(FilterSpec.EnumValue::label)
            .isEqualTo("Kafka (native)");
    }

    @Test
    void should_scope_http_status_to_http_based_api_kinds() {
        FilterRegistry registry = registryWith();

        // NATIVE (Kafka) context: cross-cutting + native-relevant filters only; HTTP / gateway filters drop out.
        List<FilterSpec> result = registry.getFilters(null, Set.of(ApiType.NATIVE));

        assertThat(result)
            .extracting(FilterSpec::name)
            .contains("API", "APPLICATION", "PLAN", "NATIVE_CONNECTION_STATUS", "API_TYPE")
            .doesNotContain("HTTP_STATUS", "GATEWAY", "API_PRODUCT", "MCP_PROXY_METHOD");
    }

    @Test
    void should_offer_the_api_product_filter_wherever_a_product_routes_traffic() {
        FilterRegistry registry = registryWith();

        // An API product fronts LLM, MCP and A2A APIs as well as HTTP ones — an AI Workspace is one. Leaving
        // those out left the filter unlistable there: its values endpoint answers "filter not found", so the
        // picker on an LLM dashboard came back empty.
        for (ApiType apiType : List.of(ApiType.HTTP_PROXY, ApiType.LLM, ApiType.MCP, ApiType.A2A)) {
            assertThat(registry.getFilters(null, Set.of(apiType)))
                .as("API_PRODUCT on %s", apiType)
                .extracting(FilterSpec::name)
                .contains("API_PRODUCT");
        }
    }

    @Test
    void should_offer_the_decisions_screen_only_what_the_decision_search_can_apply() {
        FilterRegistry registry = registryWith();

        // The library narrows the picker by matching apiTypes against RECORD_TYPE=AUTHZ_DECISION, so
        // whatever carries that token is offered on the decisions screen — and must be applicable there.
        // API_TYPE and RECORD_TYPE deliberately stay out: the first can be picked as a kind that never
        // carries a decision (Message, Kafka) and returns an empty table with no explanation, and the
        // second is the screen's own scope, which a user has no business flipping from here.
        List<FilterSpec> result = registry.getFilters(Set.of(Signal.LOGS), Set.of(ApiType.AUTHZ_DECISION));

        assertThat(result)
            .extracting(FilterSpec::name)
            .containsExactlyInAnyOrder(
                "API",
                "AUTHZ_DECISION",
                "AUTHZ_SUBJECT_ID",
                "AUTHZ_ACTION",
                "AUTHZ_RESOURCE_ID",
                "AUTHZ_CALLER",
                "AUTHZ_STATUS",
                "AUTHZ_INDETERMINATE_CAUSE",
                "AUTHZ_ERROR_TYPE",
                "AUTHZ_PDP",
                "AUTHZ_MATCHED_POLICY",
                "AUTHZ_REASON",
                "AUTHZ_POLICY_VERSION",
                // A decision carries the request id of the call it guarded, so this is the join back
                // to that call's HTTP log. It was absent here only until the search could apply it.
                "REQUEST_ID"
            )
            .doesNotContain("API_TYPE", "RECORD_TYPE", "ENTRYPOINT", "HTTP_STATUS", "PAYLOAD", "AUTHZ_OPERATION");
    }

    @Test
    void should_expose_the_authz_analytics_filters_without_request_only_filters() {
        FilterRegistry registry = registryWith();

        List<FilterSpec> result = registry.getFilters(Set.of(Signal.ANALYTICS), Set.of(ApiType.AUTHZ_DECISION));

        assertThat(result.stream().map(FilterSpec::name).toList())
            .contains("AUTHZ_DECISION", "AUTHZ_STATUS", "AUTHZ_CALLER", "AUTHZ_ACTION", "AUTHZ_PDP")
            .doesNotContain("ENTRYPOINT", "HTTP_STATUS", "PAYLOAD", "API_TYPE", "RECORD_TYPE", "AUTHZ_OPERATION", "AUTHZ_SEARCH_TYPE");
    }

    @Test
    void should_scope_the_authzen_traffic_filters_to_authz_apis_not_to_decisions() {
        FilterRegistry registry = registryWith();

        List<FilterSpec> result = registry.getFilters(Set.of(Signal.ANALYTICS), Set.of(ApiType.AUTHZ));

        assertThat(result.stream().map(FilterSpec::name).toList()).contains("AUTHZ_OPERATION", "AUTHZ_SEARCH_TYPE");
    }

    @Test
    void should_give_every_authz_analytics_filter_operators_and_inline_enum_values() {
        FilterRegistry registry = registryWith();

        List<FilterSpec> result = registry.getFilters(Set.of(Signal.ANALYTICS), Set.of(ApiType.AUTHZ_DECISION));

        assertThat(result).allSatisfy(spec -> assertThat(spec.operators()).isNotEmpty());
        assertThat(result)
            .filteredOn(spec -> spec.type() == FilterType.ENUM)
            .allSatisfy(spec -> assertThat(spec.enumValues()).isNotEmpty());
    }

    @Test
    void should_add_a_contributor_filter() {
        FilterRegistry registry = registryWith(filtersContributor(llmModel()));

        List<FilterSpec> result = registry.getFilters(null, null);

        // Contributor filters are appended after the host catalog.
        assertThat(result).extracting(FilterSpec::name).contains("API", "API_TYPE", "LLM_MODEL");
        assertThat(result).last().extracting(FilterSpec::name).isEqualTo("LLM_MODEL");
    }

    @Test
    void should_reject_a_module_filter_that_redefines_a_host_owned_name() {
        FilterSpec rogueApi = new FilterSpec(
            "API",
            "Rogue API",
            FilterType.KEYWORD,
            List.of(FilterOperator.EQ),
            null,
            null,
            Set.of(Signal.LOGS),
            Set.of(ApiType.LLM)
        );
        FilterRegistry registry = registryWith(filtersContributor(rogueApi));

        FilterSpec api = byName(registry, "API");

        // Host definition wins (cross-cutting), the module's is ignored.
        assertThat(api.label()).isEqualTo("API");
        assertThat(api.apiTypes()).isEqualTo(ApiType.ALL);
        assertThat(registry.getFilters(null, null)).extracting(FilterSpec::name).filteredOn("API"::equals).hasSize(1);
    }

    @Test
    void should_reject_a_module_filter_that_redefines_an_extensible_host_filter() {
        FilterSpec rogueApiType = new FilterSpec(
            "API_TYPE",
            "Rogue",
            FilterType.ENUM,
            List.of(FilterOperator.EQ),
            List.of(new FilterSpec.EnumValue("X", "X")),
            null,
            Signal.ALL,
            ApiType.ALL
        );
        FilterRegistry registry = registryWith(filtersContributor(rogueApiType));

        // API_TYPE stays the host extensible filter (baseline values), the module's is ignored.
        assertThat(byName(registry, "API_TYPE").enumValues()).hasSize(pickableApiTypeNames().length);
    }

    @Test
    void should_extend_api_type_with_contributed_values() {
        FilterRegistry registry = registryWith(
            valuesContributor(ExtensibleFilters.API_TYPE, new FilterSpec.EnumValue("CUSTOM", "Custom kind"))
        );

        assertThat(byName(registry, "API_TYPE").enumValues())
            .extracting(FilterSpec.EnumValue::value, FilterSpec.EnumValue::label)
            .contains(tuple("NATIVE", "Kafka (native)"), tuple("CUSTOM", "Custom kind"));
    }

    @Test
    void should_deduplicate_a_contributed_value_already_in_the_baseline() {
        FilterRegistry registry = registryWith(
            valuesContributor(ExtensibleFilters.API_TYPE, new FilterSpec.EnumValue("LLM", "duplicate label"))
        );

        FilterSpec apiType = byName(registry, "API_TYPE");

        assertThat(apiType.enumValues()).hasSize(pickableApiTypeNames().length); // no duplicate added
        assertThat(apiType.enumValues())
            .filteredOn(v -> v.value().equals("LLM"))
            .singleElement()
            .extracting(FilterSpec.EnumValue::label)
            .isEqualTo("LLM"); // baseline label wins
    }

    @Test
    void should_advertise_the_kafka_client_dimensions_on_the_analytics_signal() {
        // Both are backed by a dimension the core engine can group by (NativeApiFieldResolver), and Gamma
        // runs that same engine through ObservabilityAnalyticsDataPortAdapter. Nothing else pins the
        // ANALYTICS axis for native filters, so dropping a signal here would silently make a filter that
        // works through management-v2 fail in Gamma — which is the state this replaced.
        List<FilterSpec> result = registryWith().getFilters(Set.of(Signal.ANALYTICS), Set.of(ApiType.NATIVE));

        assertThat(result)
            .extracting(FilterSpec::name)
            .contains("NATIVE_CLIENT_ID", "NATIVE_CLIENT_SOFTWARE_NAME", "NATIVE_PRINCIPAL")
            // FAILURE_ORIGIN is derived from the error key rather than stored, so the engine cannot group by
            // it. NATIVE_CLIENT_SOFTWARE_VERSION is stored but not groupable on its own — several clients
            // share version numbers — and the core AnalyticsQueryValidator rejects it, so advertising it here
            // would make Gamma offer a filter that answers with a 400.
            .doesNotContain("FAILURE_ORIGIN", "NATIVE_CLIENT_SOFTWARE_VERSION");
    }

    @Test
    void should_apply_both_axes_to_host_and_contributor_filters() {
        FilterRegistry registry = registryWith(filtersContributor(llmModel()));

        // LOGS + NATIVE: logs-served filters relevant to native APIs. HTTP-only filters and
        // LLM_MODEL (LLM-only) are excluded by one axis or the other.
        List<FilterSpec> result = registry.getFilters(Set.of(Signal.LOGS), Set.of(ApiType.NATIVE));

        assertThat(result)
            .extracting(FilterSpec::name)
            .containsExactly(
                "API",
                "APPLICATION",
                "PLAN",
                "ENTRYPOINT",
                "ERROR_KEY",
                "REQUEST_ID",
                "TRANSACTION_ID",
                "NATIVE_CONNECTION_STATUS",
                "FAILURE_ORIGIN",
                "NATIVE_CLIENT_ID",
                "NATIVE_CLIENT_SOFTWARE_NAME",
                "NATIVE_CLIENT_SOFTWARE_VERSION",
                "NATIVE_PRINCIPAL",
                "API_TYPE",
                "RECORD_TYPE"
            );
    }

    @Test
    void should_keep_a_spec_tied_to_no_api_kind_for_any_kind_and_drop_it_for_the_decisions_screen_alone() {
        var unscoped = new FilterSpec(
            "TENANT_TIER",
            "Tenant tier",
            FilterType.KEYWORD,
            List.of(FilterOperator.EQ, FilterOperator.IN),
            null,
            null,
            Set.of(Signal.LOGS, Signal.ANALYTICS),
            Set.of()
        );
        var registry = registryWith(filtersContributor(unscoped));

        assertThat(registry.getFilters(null, Set.of(ApiType.HTTP_PROXY))).contains(unscoped);
        assertThat(registry.getFilters(null, Set.of(ApiType.AUTHZ_DECISION, ApiType.NATIVE))).contains(unscoped);
        assertThat(registry.getFilters(null, Set.of(ApiType.AUTHZ_DECISION))).doesNotContain(unscoped);
        assertThat(registry.getFilters(null, null)).contains(unscoped);
    }

    private static FilterRegistry registryWith(FilterContributor... contributors) {
        return new SpiFilterRegistry(List.of(contributors));
    }

    /**
     * API kinds a user can pick in the API_TYPE filter. AUTHZ_DECISION lives in the same enum only to
     * scope decision filters to the decisions screen, and is deliberately not offered as an API kind.
     */
    private static String[] pickableApiTypeNames() {
        return ApiType.API_KINDS.stream().map(Enum::name).toArray(String[]::new);
    }

    private static FilterSpec byName(FilterRegistry registry, String name) {
        return registry
            .getFilters(null, null)
            .stream()
            .filter(spec -> spec.name().equals(name))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Filter '" + name + "' not found"));
    }

    private static FilterSpec llmModel() {
        return new FilterSpec(
            "LLM_MODEL",
            "LLM model",
            FilterType.KEYWORD,
            List.of(FilterOperator.EQ, FilterOperator.IN),
            null,
            null,
            Set.of(Signal.LOGS, Signal.ANALYTICS),
            Set.of(ApiType.LLM)
        );
    }

    /**
     * Two filters sharing a label inside one api kind are indistinguishable in the picker: the user
     * sees the same word twice and can only tell them apart by the signal icon. It happened once
     * already, when a second "Reason" was added for the analytics signal.
     */
    @Test
    void should_not_declare_two_filters_with_the_same_label_for_an_api_kind() {
        var specs = Arrays.stream(StaticFilters.values()).map(StaticFilters::toSpec).toList();

        var duplicates = Arrays.stream(ApiType.values())
            .flatMap(kind ->
                specs
                    .stream()
                    .filter(spec -> spec.apiTypes().contains(kind))
                    .collect(Collectors.groupingBy(FilterSpec::label))
                    .entrySet()
                    .stream()
                    .filter(e -> e.getValue().size() > 1)
                    .map(e -> kind + ": " + e.getKey())
            )
            .toList();

        assertThat(duplicates).isEmpty();
    }

    private static FilterContributor filtersContributor(FilterSpec... filters) {
        return new FilterContributor() {
            @Override
            public List<FilterSpec> filters() {
                return List.of(filters);
            }
        };
    }

    private static FilterContributor valuesContributor(ExtensibleFilters key, FilterSpec.EnumValue... values) {
        return new FilterContributor() {
            @Override
            public Map<ExtensibleFilters, List<FilterSpec.EnumValue>> enumValues() {
                return Map.of(key, List.of(values));
            }
        };
    }
}
