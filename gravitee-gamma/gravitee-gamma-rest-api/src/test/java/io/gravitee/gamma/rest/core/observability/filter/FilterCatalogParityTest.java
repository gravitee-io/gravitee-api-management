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

import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.use_case.GetFilterValuesUseCase;
import io.gravitee.apim.infra.domain_service.analytics_engine.definition.AnalyticsDefinitionYAMLQueryService;
import io.gravitee.gamma.rest.core.observability.filter.model.ApiType;
import io.gravitee.gamma.rest.core.observability.filter.model.Signal;
import io.gravitee.gamma.rest.core.observability.filter.model.StaticFilters;
import io.gravitee.gamma.rest.core.observability.filter.port.service_provider.FilterRegistry;
import io.gravitee.gamma.rest.infra.adapter.SpiFilterRegistry;
import io.gravitee.repository.analytics.engine.api.query.AnalyticsSearchPath;
import io.gravitee.repository.analytics.engine.api.query.Filter;
import io.gravitee.repository.analytics.engine.api.query.FilterOutcome;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.FilterAdapter;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.HTTPFieldResolver;
import io.gravitee.repository.elasticsearch.v4.analytics.engine.adapter.MessageFieldResolver;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Holds the observability catalog to the platform analytics catalog it delegates to. A filter Gamma
 * advertises for the analytics signal is served by the platform engine, so the platform must
 * declare it and declare it for analytics; otherwise value listing and queries fail at runtime with
 * an error the caller cannot act on. Gamma-only names are legitimate only on the logs side, where
 * Gamma owns the translation.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FilterCatalogParityTest {

    private static final String RECORD_TYPE = "RECORD_TYPE";

    private final FilterRegistry gamma = new SpiFilterRegistry();
    private final AnalyticsDefinitionYAMLQueryService platform = new AnalyticsDefinitionYAMLQueryService();

    /**
     * The connection document of a Message API carries these fields, and the engine's Message search applies each
     * through the HTTP field it reads. Logs match that same field, so the filter is offered on both signals.
     */
    @ParameterizedTest
    @ValueSource(
        strings = {
            "GATEWAY",
            "HOST",
            "HTTP_PATH",
            "HTTP_PATH_MAPPING",
            "GEO_IP_CITY",
            "GEO_IP_CONTINENT",
            "GEO_IP_COUNTRY",
            "GEO_IP_REGION",
            "CONSUMER_IP",
            "HTTP_USER_AGENT_DEVICE",
            "HTTP_USER_AGENT_NAME",
            "HTTP_USER_AGENT_OS_NAME",
        }
    )
    void should_offer_for_message_a_connection_dimension_on_logs_and_analytics(String name) {
        var engineName = Filter.Name.valueOf(name);

        assertThat(FilterAdapter.outcome(AnalyticsSearchPath.MESSAGE, engineName)).isEqualTo(FilterOutcome.APPLIED);
        assertThat(new MessageFieldResolver().fromFilter(engineName))
            .isNotBlank()
            .isEqualTo(new HTTPFieldResolver().fromFilter(engineName));
        assertThat(StaticFilters.valueOf(name).toSpec()).satisfies(spec -> {
            assertThat(spec.signals()).containsExactlyInAnyOrder(Signal.LOGS, Signal.ANALYTICS);
            assertThat(spec.apiTypes()).contains(ApiType.MESSAGE);
        });
    }

    /** Zone is a dashboard dimension the logs search does not serve. */
    @Test
    void should_keep_zone_on_analytics_only() {
        assertThat(FilterAdapter.outcome(AnalyticsSearchPath.MESSAGE, Filter.Name.ZONE)).isEqualTo(FilterOutcome.APPLIED);
        assertThat(StaticFilters.ZONE.toSpec().signals()).containsExactly(Signal.ANALYTICS);
        assertThat(StaticFilters.ZONE.toSpec().apiTypes()).contains(ApiType.MESSAGE);
    }

    /** The end user is a field of the connection document too: offered on Message screens, for logs and analytics alike. */
    @Test
    void should_offer_the_end_user_for_message_as_the_message_search_applies_it() {
        assertThat(FilterAdapter.outcome(AnalyticsSearchPath.MESSAGE, Filter.Name.USER)).isEqualTo(FilterOutcome.APPLIED);
        assertThat(new MessageFieldResolver().fromFilter(Filter.Name.USER)).isEqualTo("user");
        assertThat(StaticFilters.USER.toSpec().apiTypes()).contains(ApiType.MESSAGE);
    }

    @Test
    void every_gamma_analytics_filter_should_be_a_platform_filter_that_applies_to_analytics() {
        List<String> offenders = gamma
            .getFilters(Set.of(Signal.ANALYTICS), null)
            .stream()
            .map(spec -> spec.name())
            .filter(name -> !RECORD_TYPE.equals(name))
            .filter(name ->
                platformFilter(name)
                    .map(spec -> !appliesToAnalytics(spec))
                    .orElse(true)
            )
            .toList();

        assertThat(offenders).as("Gamma analytics filters the platform catalog does not declare for analytics").isEmpty();
    }

    @Test
    void gamma_only_filter_names_should_never_apply_to_analytics() {
        List<String> gammaOnlyAnalytics = gamma
            .getFilters(null, null)
            .stream()
            .filter(spec -> !RECORD_TYPE.equals(spec.name()))
            .filter(spec -> platformFilter(spec.name()).isEmpty())
            .filter(spec -> spec.signals().contains(Signal.ANALYTICS))
            .map(spec -> spec.name())
            .toList();

        assertThat(gammaOnlyAnalytics).as("filters the platform catalog does not know yet advertised by Gamma for analytics").isEmpty();
    }

    /** A query using a field identifying a caller reads the requests themselves, in Gamma as on the platform. */
    @Test
    void gamma_should_classify_the_identifying_fields_as_the_platform_does() {
        List<String> platformIdentifying = gamma
            .getFilters(null, null)
            .stream()
            .map(spec -> spec.name())
            .filter(name ->
                platformFilter(name)
                    .map(spec -> spec.name().isIdentifying())
                    .orElse(false)
            )
            .toList();

        assertThat(StaticFilters.identifying()).containsExactlyInAnyOrderElementsOf(platformIdentifying);
    }

    /** A keyword filter whose store holds no value pool is refused alike by Gamma and by the platform values use case. */
    @Test
    void gamma_should_refuse_the_value_listing_of_the_filters_the_platform_refuses() {
        List<String> platformRefused = GetFilterValuesUseCase.withoutValueListing().stream().map(Enum::name).toList();

        assertThat(platformRefused).isNotEmpty();
        assertThat(StaticFilters.withoutValueListing()).containsExactlyInAnyOrderElementsOf(platformRefused);
    }

    /**
     * The read scope follows {@link StaticFilters#identifying()}: a platform field identifying callers that Gamma left
     * out would open per-request data to a reader of aggregates, as a condition or as a facet, whether or not Gamma
     * lists it as a filter.
     */
    @Test
    void gamma_should_classify_as_identifying_every_platform_field_identifying_callers() {
        var platformIdentifying = Stream.concat(
            Arrays.stream(FilterSpec.Name.values()).filter(FilterSpec.Name::isIdentifying).map(Enum::name),
            Arrays.stream(FacetSpec.Name.values()).filter(FacetSpec.Name::isIdentifying).map(Enum::name)
        ).toList();

        assertThat(platformIdentifying).isNotEmpty();
        assertThat(StaticFilters.identifying()).containsAll(platformIdentifying);
    }

    /** Two catalogs, two {@code Signal} enums: the platform one is spelled out here, once. */
    private static boolean appliesToAnalytics(FilterSpec platformSpec) {
        return platformSpec.appliesTo(io.gravitee.apim.core.observability.model.Signal.ANALYTICS);
    }

    private Optional<FilterSpec> platformFilter(String gammaName) {
        try {
            return platform.findFilter(FilterSpec.Name.valueOf(gammaName));
        } catch (IllegalArgumentException unknownToThePlatform) {
            return Optional.empty();
        }
    }
}
