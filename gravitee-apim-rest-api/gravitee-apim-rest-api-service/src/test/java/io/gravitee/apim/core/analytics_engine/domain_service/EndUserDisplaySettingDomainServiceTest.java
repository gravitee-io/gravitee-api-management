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
package io.gravitee.apim.core.analytics_engine.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fixtures.core.model.FilterSpecFixtures;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.analytics_engine.model.ApiSpec;
import io.gravitee.apim.core.analytics_engine.model.FacetSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.MetricSpec;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EndUserDisplaySettingDomainServiceTest {

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);
    private final EndUserDisplaySettingDomainService service = new EndUserDisplaySettingDomainService(parametersQueryService);

    @Test
    void should_read_the_logging_user_displayed_setting_of_the_organization() {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, "org-displaying", ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);

        assertThat(service.isDisplayed("org-displaying")).isTrue();
        assertThat(service.isDisplayed("org-hiding")).isFalse();
    }

    @Nested
    class Refusal {

        @Test
        void should_refuse_with_end_user_not_displayed_while_the_organization_does_not_display_it() {
            assertThatThrownBy(() -> service.requireDisplayed("org-hiding", FilterSpec.Name.USER))
                .isInstanceOfSatisfying(InvalidQueryException.class, refusal ->
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
                )
                .hasMessage("Filter 'USER' needs the organization setting 'logging.user.displayed'");
        }

        @Test
        void should_name_the_kafka_principal_when_it_is_the_field_refused() {
            assertThatThrownBy(() -> service.requireDisplayed("org-hiding", FilterSpec.Name.NATIVE_PRINCIPAL))
                .isInstanceOfSatisfying(InvalidQueryException.class, refusal ->
                    assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
                )
                .hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'");
        }

        @Test
        void should_accept_while_the_organization_displays_it() {
            givenDisplayedBy("org-displaying");

            assertThatCode(() -> service.requireDisplayed("org-displaying", FilterSpec.Name.USER)).doesNotThrowAnyException();
            assertThatCode(() -> service.requireDisplayed("org-displaying", FilterSpec.Name.NATIVE_PRINCIPAL)).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_the_field_named_only_when_one_is() {
            assertThatThrownBy(() ->
                service.requireDisplayedIfNamed("org-hiding", Optional.of(FilterSpec.Name.NATIVE_PRINCIPAL))
            ).hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'");

            assertThatCode(() -> service.requireDisplayedIfNamed("org-hiding", Optional.empty())).doesNotThrowAnyException();
            verify(parametersQueryService, times(1)).findAsBoolean(any(), any());
        }
    }

    @Nested
    class Catalogs {

        private final List<FilterSpec> filters = List.of(
            FilterSpecFixtures.keyword(FilterSpec.Name.GATEWAY, "Gateway"),
            FilterSpecFixtures.keyword(FilterSpec.Name.USER, "End user"),
            FilterSpecFixtures.keyword(FilterSpec.Name.NATIVE_PRINCIPAL, "Kafka Principal")
        );

        private final List<FacetSpec> facets = List.of(
            new FacetSpec(FacetSpec.Name.API, "API", "KEYWORD", null, null),
            new FacetSpec(FacetSpec.Name.USER, "End user", "KEYWORD", null, null),
            new FacetSpec(FacetSpec.Name.NATIVE_PRINCIPAL, "Kafka Principal", "KEYWORD", null, null)
        );

        private final List<MetricSpec> metrics = List.of(
            new MetricSpec(
                MetricSpec.Name.HTTP_REQUESTS,
                "Requests",
                List.of(ApiSpec.Name.HTTP_PROXY),
                MetricSpec.Unit.NUMBER,
                List.of(MetricSpec.Measure.COUNT),
                List.of(FilterSpec.Name.GATEWAY, FilterSpec.Name.USER),
                List.of(FacetSpec.Name.API, FacetSpec.Name.USER)
            ),
            new MetricSpec(
                MetricSpec.Name.NATIVE_CONNECTIONS_SUMMARY,
                "Connections",
                List.of(ApiSpec.Name.NATIVE),
                MetricSpec.Unit.NUMBER,
                List.of(MetricSpec.Measure.COUNT),
                List.of(FilterSpec.Name.API, FilterSpec.Name.NATIVE_PRINCIPAL),
                List.of(FacetSpec.Name.API, FacetSpec.Name.NATIVE_PRINCIPAL)
            )
        );

        @Test
        void should_leave_the_end_user_and_the_kafka_principal_out_of_filters_facets_and_metrics_while_the_organization_does_not_display_it() {
            assertThat(service.shownFilters("org-hiding", filters)).extracting(FilterSpec::name).containsExactly(FilterSpec.Name.GATEWAY);
            assertThat(service.shownFacets("org-hiding", facets)).extracting(FacetSpec::name).containsExactly(FacetSpec.Name.API);
            assertThat(service.shownMetrics("org-hiding", metrics)).satisfiesExactly(
                metric -> {
                    assertThat(metric.filters()).containsExactly(FilterSpec.Name.GATEWAY);
                    assertThat(metric.facets()).containsExactly(FacetSpec.Name.API);
                    assertThat(metric.name()).isEqualTo(MetricSpec.Name.HTTP_REQUESTS);
                    assertThat(metric.measures()).containsExactly(MetricSpec.Measure.COUNT);
                },
                metric -> {
                    assertThat(metric.filters()).containsExactly(FilterSpec.Name.API);
                    assertThat(metric.facets()).containsExactly(FacetSpec.Name.API);
                    assertThat(metric.name()).isEqualTo(MetricSpec.Name.NATIVE_CONNECTIONS_SUMMARY);
                }
            );
        }

        @Test
        void should_keep_the_end_user_while_the_organization_displays_it() {
            givenDisplayedBy("org-displaying");

            assertThat(service.shownFilters("org-displaying", filters)).isEqualTo(filters);
            assertThat(service.shownFacets("org-displaying", facets)).isEqualTo(facets);
            assertThat(service.shownMetrics("org-displaying", metrics)).isEqualTo(metrics);
        }
    }

    @Nested
    class AdditionalMetrics {

        private final Map<String, Object> withPrincipal = Map.of(
            NativeApiMetricKeys.CLIENT_ID,
            "orders-client",
            NativeApiMetricKeys.PRINCIPAL,
            "User:alice"
        );

        @Test
        void should_drop_the_kafka_principal_on_a_copy_while_the_organization_does_not_display_it() {
            var metrics = new HashMap<>(withPrincipal);

            var shown = service.additionalMetricsShownTo("org-hiding").apply(metrics);

            assertThat(shown).containsOnlyKeys(NativeApiMetricKeys.CLIENT_ID);
            assertThat(metrics).isEqualTo(withPrincipal);
        }

        @Test
        void should_keep_the_kafka_principal_while_the_organization_displays_it() {
            givenDisplayedBy("org-displaying");

            assertThat(service.additionalMetricsShownTo("org-displaying").apply(withPrincipal)).isSameAs(withPrincipal);
        }

        @Test
        void should_not_read_the_setting_without_a_kafka_principal() {
            var shown = service.additionalMetricsShownTo("org-hiding");

            assertThat(shown.apply(null)).isNull();
            assertThat(shown.apply(Map.of(NativeApiMetricKeys.CLIENT_ID, "orders-client"))).containsOnlyKeys(NativeApiMetricKeys.CLIENT_ID);
            verifyNoInteractions(parametersQueryService);
        }

        @Test
        void should_read_the_setting_once_per_operator() {
            var shown = service.additionalMetricsShownTo("org-hiding");

            shown.apply(withPrincipal);
            shown.apply(withPrincipal);

            verify(parametersQueryService, times(1)).findAsBoolean(any(), any());
        }
    }

    private void givenDisplayedBy(String organizationId) {
        when(
            parametersQueryService.findAsBoolean(
                Key.LOGGING_USER_DISPLAYED,
                new ParameterContext(null, organizationId, ParameterReferenceType.ORGANIZATION)
            )
        ).thenReturn(true);
    }
}
