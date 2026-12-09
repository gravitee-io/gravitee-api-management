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
package io.gravitee.rest.api.management.v2.rest.resource.observability;

import static assertions.MAPIAssertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import inmemory.PlanQueryServiceInMemory;
import io.gravitee.apim.core.analytics_engine.domain_service.AnalyticsQueryContextLoaderResolver;
import io.gravitee.apim.core.analytics_engine.domain_service.FilterValueNameResolver;
import io.gravitee.apim.core.analytics_engine.model.AnalyticsQueryContext;
import io.gravitee.apim.core.analytics_engine.model.FilterSpec;
import io.gravitee.apim.core.analytics_engine.model.FilterValue;
import io.gravitee.apim.core.analytics_engine.model.FilterValuesPage;
import io.gravitee.apim.core.analytics_engine.query_service.FilterValuesQueryService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.management.v2.rest.model.Error;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterValueItem;
import io.gravitee.rest.api.management.v2.rest.model.analytics.engine.FilterValuesResponse;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ObservabilityFilterValuesResourceTest extends AbstractResourceTest {

    private static final String ENVIRONMENT = "my-env";

    @Inject
    FilterValuesQueryService filterValuesQueryService;

    @Inject
    FilterValueNameResolver filterValueNameResolver;

    @Inject
    AnalyticsQueryContextLoaderResolver analyticsQueryContextLoader;

    @Inject
    PlanQueryServiceInMemory planQueryServiceInMemory;

    @BeforeEach
    void setup() {
        var environmentEntity = new EnvironmentEntity();
        environmentEntity.setId(ENVIRONMENT);
        environmentEntity.setOrganizationId(ORGANIZATION);

        when(environmentService.findById(ENVIRONMENT)).thenReturn(environmentEntity);
        when(environmentService.findByOrgAndIdOrHrid(ORGANIZATION, ENVIRONMENT)).thenReturn(environmentEntity);

        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );

        GraviteeContext.setCurrentEnvironment(ENVIRONMENT);
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
    }

    @Override
    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
    }

    @Override
    protected String contextPath() {
        return "/environments/" + ENVIRONMENT + "/observability/filters";
    }

    @Test
    void should_return_enum_values_for_http_method() {
        var response = rootTarget("HTTP_METHOD/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).isNotEmpty();
                assertThat(data).extracting(FilterValueItem::getValue).contains("GET", "POST", "PUT");
            });
    }

    @Test
    void should_return_400_for_number_filter() {
        var response = rootTarget("HTTP_STATUS/values").request().get();

        assertThat(response).hasStatus(400);
    }

    @Test
    void should_return_400_for_string_filter() {
        var response = rootTarget("HTTP_PATH/values").request().get();

        assertThat(response).hasStatus(400);
    }

    @ParameterizedTest
    @ValueSource(strings = { "NATIVE_TOPIC", "NATIVE_OPERATION" })
    void should_return_400_for_a_keyword_filter_whose_store_holds_no_value_pool(String filterName) {
        var response = rootTarget(filterName + "/values").queryParam("query", "ka").request().get();

        assertThat(response)
            .hasStatus(400)
            .asEntity(Error.class)
            .satisfies(error -> {
                assertThat(error.getHttpStatus()).isEqualTo(400);
                assertThat(error.getTechnicalCode()).isEqualTo("observability.filter.value_listing_not_supported");
                assertThat(error.getMessage()).isEqualTo("Filter '" + filterName + "' of type KEYWORD does not support value listing");
            });
    }

    @Test
    void should_return_keyword_filter_values() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gw-1"), new FilterValue("gw-2")), null, 2L));

        var response = rootTarget("GATEWAY/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(2);
                assertThat(data).extracting(FilterValueItem::getValue).containsExactly("gw-1", "gw-2");
            });
    }

    /** OBS-253: 36 APIs listed 20 per page are two pages, not one of unknown size. */
    @Test
    void should_page_the_api_values_on_the_total_counted_by_the_store() {
        var twentyApis = IntStream.rangeClosed(1, 20)
            .mapToObj(i -> new FilterValue("api-" + i))
            .toList();
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.API),
                any(),
                any(),
                eq(1),
                eq(20),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(twentyApis, Map.of("value", "api-20"), 36L));

        var response = rootTarget("API/values").queryParam("page", 1).queryParam("perPage", 20).request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getPagination)
            .satisfies(pagination -> {
                assertThat(pagination.getPageItemsCount()).isEqualTo(20);
                assertThat(pagination.getTotalCount()).isEqualTo(36L);
                assertThat(pagination.getPageCount()).isEqualTo(2);
            });
    }

    @Test
    void should_pass_authorized_api_ids_from_analytics_context_to_keyword_filter_query() {
        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of("auth-api-1", "auth-api-2"),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                eq(Set.of("auth-api-1", "auth-api-2"))
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gw-1")), null, 1L));

        var response = rootTarget("GATEWAY/values").request().get();

        assertThat(response).hasStatus(200);
        verify(filterValuesQueryService).searchFilterValues(
            eq(ORGANIZATION),
            eq(ENVIRONMENT),
            eq(FilterSpec.Name.GATEWAY),
            any(),
            any(),
            eq(1),
            eq(10),
            any(),
            any(),
            eq(Set.of("auth-api-1", "auth-api-2"))
        );
    }

    @Test
    void should_pass_time_range_to_keyword_filter() {
        when(
            filterValuesQueryService.searchFilterValues(any(), any(), any(), any(), any(), anyInt(), eq(10), any(), any(), any())
        ).thenReturn(new FilterValuesPage(Collections.emptyList(), null, 0L));

        var response = rootTarget("API/values").queryParam("from", 1704067200000L).queryParam("to", 1735689599000L).request().get();

        assertThat(response).hasStatus(200);
    }

    @Test
    void should_return_the_values_of_a_keyword_additional_metric_field() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                argThat(name -> name != null && name.name().equals("additional-metrics.keyword_fraud-check_tier")),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("high"), new FilterValue("low")), null, 2L));

        var response = rootTarget("additional-metrics.keyword_fraud-check_tier/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> assertThat(data).extracting(FilterValueItem::getValue).containsExactly("high", "low"));
    }

    /** The wider core grammar also opens assign-metrics values to the Console (OBS-175): aggregates, like any keyword field. */
    @Test
    void should_return_the_values_of_a_custom_field() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                argThat(name -> name != null && name.name().equals("custom.fraud-tier")),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gold"), new FilterValue("silver")), null, 2L));

        var response = rootTarget("custom.fraud-tier/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> assertThat(data).extracting(FilterValueItem::getValue).containsExactly("gold", "silver"));
    }

    @ParameterizedTest
    @ValueSource(strings = { "custom.tier*", "custom. " })
    void should_return_400_for_a_custom_name_outside_the_grammar(String name) {
        var response = rootTarget(name + "/values").request().get();

        assertThat(response).hasStatus(400).asError().hasHttpStatus(400).hasMessage("Invalid filter name");
    }

    @Test
    void should_return_400_for_invalid_filter_name() {
        var response = rootTarget("INVALID_FILTER/values").request().get();

        assertThat(response).hasStatus(400);
    }

    @Test
    void should_pass_query_param_for_keyword_filter() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                eq("gw-prod-1"),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gw-prod-1")), null, 1L));

        var response = rootTarget("GATEWAY/values").queryParam("query", "gw-prod-1").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("gw-prod-1");
            });
    }

    @Test
    void should_search_by_name_for_id_based_filter_with_query() {
        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of(),
                Map.of("api-id-1", "My API 1", "api-id-2", "Other API"),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );

        var response = rootTarget("API/values").queryParam("query", "My").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("My API 1");
                assertThat(data.get(0).getId()).isEqualTo("api-id-1");
            });
    }

    @Test
    void should_filter_enum_values_with_query() {
        var response = rootTarget("HTTP_METHOD/values").queryParam("query", "PO").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("POST");
            });
    }

    @Test
    void should_resolve_id_based_filter_names_without_query() {
        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of(),
                Map.of("api-id-1", "My API 1", "api-id-2", "My API 2"),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.API),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("api-id-1"), new FilterValue("api-id-2")), null, 2L));

        var response = rootTarget("API/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(2);
                assertThat(data).extracting(FilterValueItem::getValue).containsExactly("My API 1", "My API 2");
                assertThat(data).extracting(FilterValueItem::getId).containsExactly("api-id-1", "api-id-2");
            });
    }

    @Test
    void should_paginate_enum_values_with_query() {
        var response = rootTarget("HTTP_METHOD/values")
            .queryParam("query", "PO")
            .queryParam("page", 1)
            .queryParam("perPage", 1)
            .request()
            .get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("POST");
            });
    }

    @Test
    void should_pass_query_and_time_range_for_direct_value_keyword() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                eq("gw-prod"),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gw-prod")), null, 1L));

        var response = rootTarget("GATEWAY/values")
            .queryParam("query", "gw-prod")
            .queryParam("from", 1704067200000L)
            .queryParam("to", 1735689599000L)
            .request()
            .get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("gw-prod");
                assertThat(data.get(0).getId()).isNull();
            });
    }

    @Test
    void should_resolve_application_names_for_id_based_filter() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.APPLICATION),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("app-id-1")), null, 1L));
        when(filterValueNameResolver.resolveNames(any(), eq(FilterSpec.Name.APPLICATION), any())).thenReturn(
            java.util.Map.of("app-id-1", "My Application")
        );

        var response = rootTarget("APPLICATION/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> {
                assertThat(data).hasSize(1);
                assertThat(data.get(0).getValue()).isEqualTo("My Application");
                assertThat(data.get(0).getId()).isEqualTo("app-id-1");
            });
    }

    @Test
    void should_search_plan_by_name_with_query() {
        planQueryServiceInMemory.reset();
        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of("api-1"),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );
        // initWith uses Plan#copy(); definitionVersion must be set or copy() fails on switch (null).
        planQueryServiceInMemory.initWith(
            List.of(
                Plan.builder()
                    .id("plan-id-1")
                    .name("Gold Plan")
                    .definitionVersion(DefinitionVersion.V4)
                    .referenceId("api-1")
                    .referenceType(GenericPlanEntity.ReferenceType.API)
                    .environmentId(ENVIRONMENT)
                    .build()
            )
        );
        when(
            filterValuesQueryService.findValuesInCalls(
                eq(ORGANIZATION),
                eq(ENVIRONMENT),
                eq(FilterSpec.Name.PLAN),
                any(),
                any(),
                eq(Set.of("plan-id-1")),
                eq(Set.of("api-1"))
            )
        ).thenReturn(Set.of("plan-id-1"));

        try {
            var response = rootTarget("PLAN/values").queryParam("query", "Gold").request().get();

            assertThat(response)
                .hasStatus(200)
                .asEntity(FilterValuesResponse.class)
                .extracting(FilterValuesResponse::getData)
                .satisfies(data -> {
                    assertThat(data).hasSize(1);
                    assertThat(data.get(0).getValue()).isEqualTo("Gold Plan");
                    assertThat(data.get(0).getId()).isEqualTo("plan-id-1");
                });
        } finally {
            planQueryServiceInMemory.reset();
        }
    }

    @Test
    void should_return_pagination_for_keyword_filter_page_2() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                eq(2),
                eq(5),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("gw-6"), new FilterValue("gw-7")), null, 12L));

        var response = rootTarget("GATEWAY/values").queryParam("page", 2).queryParam("perPage", 5).request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .satisfies(body -> {
                assertThat(body.getData()).hasSize(2);
                assertThat(body.getData()).extracting(FilterValueItem::getValue).containsExactly("gw-6", "gw-7");
                assertThat(body.getPagination().getPage()).isEqualTo(2);
                assertThat(body.getPagination().getPerPage()).isEqualTo(5);
                assertThat(body.getPagination().getPageItemsCount()).isEqualTo(2);
                assertThat(body.getPagination().getTotalCount()).isEqualTo(12L);
                assertThat(body.getPagination().getPageCount()).isEqualTo(3);
            });
    }

    @Test
    void should_return_pagination_for_enum_values() {
        var response = rootTarget("HTTP_METHOD/values").queryParam("page", 1).queryParam("perPage", 3).request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .satisfies(body -> {
                assertThat(body.getData()).hasSize(3);
                assertThat(body.getPagination().getPage()).isEqualTo(1);
                assertThat(body.getPagination().getPerPage()).isEqualTo(3);
                assertThat(body.getPagination().getPageItemsCount()).isEqualTo(3);
                assertThat(body.getPagination().getTotalCount()).isEqualTo(10L);
            });
    }

    @Test
    void should_return_400_for_per_page_out_of_range() {
        var response = rootTarget("HTTP_METHOD/values").queryParam("perPage", 101).request().get();

        assertThat(response).hasStatus(400);
    }

    @Test
    void should_return_400_for_per_page_zero() {
        var response = rootTarget("HTTP_METHOD/values").queryParam("perPage", 0).request().get();

        assertThat(response).hasStatus(400);
    }

    @Test
    void should_return_empty_page_for_keyword_filter_beyond_data() {
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.GATEWAY),
                any(),
                any(),
                eq(5),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(Collections.emptyList(), null, 3L));

        var response = rootTarget("GATEWAY/values").queryParam("page", 5).request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .satisfies(body -> {
                assertThat(body.getData()).isEmpty();
                assertThat(body.getPagination().getPage()).isEqualTo(5);
                assertThat(body.getPagination().getPageItemsCount()).isEqualTo(0);
                assertThat(body.getPagination().getTotalCount()).isEqualTo(3L);
                assertThat(body.getPagination().getPageCount()).isEqualTo(1);
            });
    }

    @Test
    void should_return_id_based_filter_values_on_page_2() {
        when(analyticsQueryContextLoader.load(any(), any(), any())).thenReturn(
            new AnalyticsQueryContext(
                null,
                new ExecutionContext(ORGANIZATION, ENVIRONMENT),
                Set.of(),
                Map.of("api-id-6", "My API 6"),
                Map.of(),
                Map.of(),
                Optional.empty()
            )
        );
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.API),
                any(),
                any(),
                eq(2),
                eq(5),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("api-id-6")), null, 11L));

        var response = rootTarget("API/values").queryParam("page", 2).queryParam("perPage", 5).request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .satisfies(body -> {
                assertThat(body.getData()).hasSize(1);
                assertThat(body.getData().get(0).getValue()).isEqualTo("My API 6");
                assertThat(body.getData().get(0).getId()).isEqualTo("api-id-6");
                assertThat(body.getPagination().getPage()).isEqualTo(2);
                assertThat(body.getPagination().getPerPage()).isEqualTo(5);
            });
    }

    @Test
    void should_refuse_listing_end_users_while_the_organization_does_not_display_them() {
        reset(filterValuesQueryService);

        var response = rootTarget("USER/values").request().get();

        assertThat(response)
            .hasStatus(400)
            .asError()
            .hasMessage("Filter 'USER' needs the organization setting 'logging.user.displayed'")
            .extracting(error -> error.getTechnicalCode())
            .isEqualTo("observability.filter.end_user_not_displayed");
        verifyNoInteractions(filterValuesQueryService);
    }

    @Test
    void should_list_end_users_while_the_organization_displays_them() {
        parametersQueryService.initWith(
            List.of(new Parameter(Key.LOGGING_USER_DISPLAYED.key(), ORGANIZATION, ParameterReferenceType.ORGANIZATION, "true"))
        );
        when(
            filterValuesQueryService.searchFilterValues(
                any(),
                any(),
                eq(FilterSpec.Name.USER),
                any(),
                any(),
                anyInt(),
                eq(10),
                any(),
                any(),
                any()
            )
        ).thenReturn(new FilterValuesPage(List.of(new FilterValue("alice")), null, 1L));

        var response = rootTarget("USER/values").request().get();

        assertThat(response)
            .hasStatus(200)
            .asEntity(FilterValuesResponse.class)
            .extracting(FilterValuesResponse::getData)
            .satisfies(data -> assertThat(data).extracting(FilterValueItem::getValue).containsExactly("alice"));
    }
}
