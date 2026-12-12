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
package io.gravitee.apim.core.analytics.use_case;

import static fixtures.core.model.ApiFixtures.MY_API;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fakes.FakeAnalyticsQueryService;
import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import io.gravitee.apim.core.analytics.domain_service.AnalyticsMetadataProvider;
import io.gravitee.apim.core.analytics.exception.IllegalTimeRangeException;
import io.gravitee.apim.core.analytics.model.GroupByAnalytics;
import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.api.exception.ApiInvalidDefinitionVersionException;
import io.gravitee.apim.core.api.exception.ApiNotFoundException;
import io.gravitee.apim.core.api.exception.TcpProxyNotSupportedException;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class SearchGroupByAnalyticsUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ENV_ID = "environment-id";

    private final FakeAnalyticsQueryService analyticsQueryService = Mockito.spy(new FakeAnalyticsQueryService());
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);
    private SearchGroupByAnalyticsUseCase useCase;

    private final AnalyticsMetadataProvider provider = new AnalyticsMetadataProvider() {
        @Override
        public boolean appliesTo(Field field) {
            return field == Field.API;
        }

        @Override
        public Map<String, String> provide(String key, String environmentId) {
            return Map.of("name", "api-" + key);
        }
    };

    @BeforeAll
    static void beforeAll() {
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        useCase = new SearchGroupByAnalyticsUseCase(
            apiCrudService,
            analyticsQueryService,
            List.of(provider),
            new EndUserDisplaySettingDomainService(parametersQueryService)
        );
    }

    @AfterEach
    void tearDown() {
        apiCrudService.reset();
        analyticsQueryService.reset();
    }

    @Test
    void should_throw_exception_if_api_is_tcp() {
        apiCrudService.initWith(List.of(ApiFixtures.aTcpApiV4()));
        var throwable = catchThrowable(() ->
            useCase.execute(
                GraviteeContext.getExecutionContext(),
                new SearchGroupByAnalyticsUseCase.Input(
                    MY_API,
                    INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                    INSTANT_NOW.toEpochMilli(),
                    "api-id",
                    null,
                    null,
                    Optional.empty()
                )
            )
        );
        assertThat(throwable).isInstanceOf(TcpProxyNotSupportedException.class);
    }

    @Test
    void should_throw_if_api_doesnt_belong_to_environment() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4().toBuilder().environmentId("other-env").build()));
        var throwable = catchThrowable(() ->
            useCase.execute(
                GraviteeContext.getExecutionContext(),
                new SearchGroupByAnalyticsUseCase.Input(
                    MY_API,
                    INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                    INSTANT_NOW.toEpochMilli(),
                    "api-id",
                    null,
                    null,
                    Optional.empty()
                )
            )
        );
        assertThat(throwable).isInstanceOf(ApiNotFoundException.class);
    }

    @Test
    void should_throw_if_api_definition_is_not_v2_or_v4() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi()));
        var throwable = catchThrowable(() ->
            useCase.execute(
                GraviteeContext.getExecutionContext(),
                new SearchGroupByAnalyticsUseCase.Input(
                    MY_API,
                    INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                    INSTANT_NOW.toEpochMilli(),
                    "api-id",
                    null,
                    null,
                    Optional.empty()
                )
            )
        );
        assertThat(throwable).isInstanceOf(ApiInvalidDefinitionVersionException.class);
    }

    @Test
    void should_accept_v2_api() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV2()));
        GraviteeContext.setCurrentEnvironment(ENV_ID);
        analyticsQueryService.groupByAnalytics = GroupByAnalytics.builder().values(Map.of("k1", 5L)).order(List.of("k1")).build();

        var result = useCase.execute(
            GraviteeContext.getExecutionContext(),
            new SearchGroupByAnalyticsUseCase.Input(
                MY_API,
                INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                INSTANT_NOW.toEpochMilli(),
                "status",
                null,
                null,
                Optional.empty()
            )
        );

        assertThat(result.analytics()).isNotNull();
    }

    @Test
    void should_throw_if_api_is_not_found() {
        var throwable = catchThrowable(() ->
            useCase.execute(
                GraviteeContext.getExecutionContext(),
                new SearchGroupByAnalyticsUseCase.Input(
                    MY_API,
                    INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                    INSTANT_NOW.toEpochMilli(),
                    "api-id",
                    null,
                    null,
                    Optional.empty()
                )
            )
        );
        assertThat(throwable).isInstanceOf(ApiNotFoundException.class);
    }

    @Test
    void should_throw_if_api_dates_are_invalid() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        GraviteeContext.setCurrentEnvironment(ENV_ID);
        var throwable = catchThrowable(() ->
            useCase.execute(
                GraviteeContext.getExecutionContext(),
                new SearchGroupByAnalyticsUseCase.Input(
                    MY_API,
                    INSTANT_NOW.toEpochMilli(),
                    INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                    "api-id",
                    null,
                    null,
                    Optional.empty()
                )
            )
        );
        assertThat(throwable).isInstanceOf(IllegalTimeRangeException.class);
    }

    @Test
    void should_return_group_by_analytics_and_metadata_for_specified_date_range() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        GraviteeContext.setCurrentEnvironment(ENV_ID);
        var values = Map.of("k1", 10L, "k2", 20L);
        analyticsQueryService.groupByAnalytics = GroupByAnalytics.builder().values(values).order(List.of("k1", "k2")).build();

        var result = useCase.execute(
            GraviteeContext.getExecutionContext(),
            new SearchGroupByAnalyticsUseCase.Input(
                MY_API,
                INSTANT_NOW.minus(3, ChronoUnit.DAYS).toEpochMilli(),
                INSTANT_NOW.minus(1, ChronoUnit.DAYS).toEpochMilli(),
                "api-id",
                null,
                null,
                Optional.empty()
            )
        );

        assertThat(result.analytics()).isEqualTo(analyticsQueryService.groupByAnalytics);
        assertThat(result.metadata()).containsKeys("k1", "k2");
        assertThat(result.metadata().get("k1")).containsEntry("name", "api-k1");
        assertThat(result.metadata().get("k2")).containsEntry("name", "api-k2");

        var queryCaptor = ArgumentCaptor.forClass(io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService.GroupByQuery.class);
        verify(analyticsQueryService).searchGroupByAnalytics(any(), queryCaptor.capture());
        assertSoftly(softly -> {
            softly.assertThat(queryCaptor.getValue().searchTermId().id()).isEqualTo(MY_API);
            softly.assertThat(queryCaptor.getValue().from()).isEqualTo(INSTANT_NOW.minus(3, ChronoUnit.DAYS));
            softly.assertThat(queryCaptor.getValue().to()).isEqualTo(INSTANT_NOW.minus(1, ChronoUnit.DAYS));
            softly.assertThat(queryCaptor.getValue().field()).isEqualTo("api-id");
        });
    }

    @Test
    void should_propagate_query_parameter_to_group_by_query() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        GraviteeContext.setCurrentEnvironment(ENV_ID);
        String queryString = "status:200 AND method:GET";
        analyticsQueryService.groupByAnalytics = GroupByAnalytics.builder().order(Collections.emptyList()).build();

        useCase.execute(
            GraviteeContext.getExecutionContext(),
            new SearchGroupByAnalyticsUseCase.Input(
                MY_API,
                INSTANT_NOW.minus(2, ChronoUnit.DAYS).toEpochMilli(),
                INSTANT_NOW.minus(1, ChronoUnit.DAYS).toEpochMilli(),
                "api-id",
                null,
                null,
                Optional.of(queryString)
            )
        );

        var queryCaptor = ArgumentCaptor.forClass(io.gravitee.apim.core.analytics.query_service.AnalyticsQueryService.GroupByQuery.class);
        verify(analyticsQueryService).searchGroupByAnalytics(any(), queryCaptor.capture());
        assertThat(queryCaptor.getValue().query().map(queryString::equals).orElse(false)).isTrue();
    }

    @Nested
    class EndUser {

        private static final String ORGANIZATION_ID = "organization-id";

        @ParameterizedTest
        @ValueSource(strings = { "user", "user.keyword" })
        void should_refuse_grouping_by_the_end_user_before_reading_the_api_while_the_organization_does_not_display_it(String field) {
            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), groupBy(field))).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> assertThat(refusal.getTechnicalCode()).isEqualTo("observability.filter.end_user_not_displayed")
            );
            verifyNoInteractions(analyticsQueryService);
        }

        @ParameterizedTest
        @CsvSource(
            {
                "user, USER",
                "additional-metrics.keyword_native-kafka_principal, NATIVE_PRINCIPAL",
                "additional-metrics.keyword_native-kafka_principal.keyword, NATIVE_PRINCIPAL",
            }
        )
        void should_name_the_end_user_field_grouped_by_in_the_refusal(String field, String named) {
            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), groupBy(field)))
                .isInstanceOf(InvalidQueryException.class)
                .hasMessage("Filter '" + named + "' needs the organization setting 'logging.user.displayed'");
            verifyNoInteractions(analyticsQueryService);
        }

        @Test
        void should_group_by_the_end_user_while_the_organization_displays_it() {
            apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
            when(
                parametersQueryService.findAsBoolean(
                    Key.LOGGING_USER_DISPLAYED,
                    new ParameterContext(null, ORGANIZATION_ID, ParameterReferenceType.ORGANIZATION)
                )
            ).thenReturn(true);

            useCase.execute(new ExecutionContext(ORGANIZATION_ID, ENV_ID), groupBy("user"));

            verify(analyticsQueryService).searchGroupByAnalytics(any(), any());
        }

        @Test
        void should_not_read_the_setting_when_grouping_by_another_field() {
            apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
            GraviteeContext.setCurrentEnvironment(ENV_ID);

            useCase.execute(GraviteeContext.getExecutionContext(), groupBy("status"));

            verifyNoInteractions(parametersQueryService);
        }

        private static SearchGroupByAnalyticsUseCase.Input groupBy(String field) {
            return new SearchGroupByAnalyticsUseCase.Input(
                MY_API,
                INSTANT_NOW.minus(Duration.ofDays(1)).toEpochMilli(),
                INSTANT_NOW.toEpochMilli(),
                field,
                null,
                Optional.empty(),
                Optional.empty()
            );
        }
    }
}
