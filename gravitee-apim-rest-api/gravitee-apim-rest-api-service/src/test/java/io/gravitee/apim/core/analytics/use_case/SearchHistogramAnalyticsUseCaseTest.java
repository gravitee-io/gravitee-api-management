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
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import fakes.FakeAnalyticsQueryService;
import fixtures.core.model.ApiFixtures;
import inmemory.ApiCrudServiceInMemory;
import io.gravitee.apim.core.analytics.domain_service.AnalyticsMetadataProvider;
import io.gravitee.apim.core.analytics.exception.IllegalTimeRangeException;
import io.gravitee.apim.core.analytics.model.Aggregation;
import io.gravitee.apim.core.analytics.model.EventAnalytics;
import io.gravitee.apim.core.analytics.model.HistogramAnalytics;
import io.gravitee.apim.core.analytics.model.Term;
import io.gravitee.apim.core.analytics.model.Timestamp;
import io.gravitee.apim.core.analytics.use_case.SearchHistogramAnalyticsUseCase.Input;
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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class SearchHistogramAnalyticsUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ENV_ID = "environment-id";

    private final FakeAnalyticsQueryService analyticsQueryService = new FakeAnalyticsQueryService();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);
    private SearchHistogramAnalyticsUseCase useCase;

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
        GraviteeContext.setCurrentEnvironment(ENV_ID);
    }

    @AfterAll
    static void afterAll() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        useCase = new SearchHistogramAnalyticsUseCase(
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
    void shouldReturnHistogramAnalytics() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;
        List<Aggregation> aggregations = List.of();

        var expectedTimestamp = new Timestamp(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to), Duration.ofMillis(interval));
        var expectedBuckets = List.of((HistogramAnalytics.Bucket) new HistogramAnalytics.CountBucket("name", "field", Map.of()));
        analyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

        var input = new Input(ApiFixtures.MY_API, from, to, interval, aggregations, Optional.empty(), null);
        var output = useCase.execute(GraviteeContext.getExecutionContext(), input);

        assertThat(output).isNotNull();
        assertThat(output.timestamp()).isEqualTo(expectedTimestamp);
        assertThat(output.values()).isEqualTo(expectedBuckets);
    }

    @Test
    void shouldReturnHistogramAnalyticsWithQuery() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;
        List<Aggregation> aggregations = List.of();
        String queryString = "status:200 AND method:GET";

        var expectedTimestamp = new Timestamp(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to), Duration.ofMillis(interval));
        var expectedBuckets = List.of((HistogramAnalytics.Bucket) new HistogramAnalytics.MetricBucket("name", "field", List.of()));
        analyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

        var input = new Input(ApiFixtures.MY_API, from, to, interval, aggregations, Optional.of(queryString), null);
        var output = useCase.execute(GraviteeContext.getExecutionContext(), input);

        assertThat(output).isNotNull();
        assertThat(output.timestamp()).isEqualTo(expectedTimestamp);
        assertThat(output.values()).isEqualTo(expectedBuckets);
    }

    @Test
    void shouldReturnTopValueHitsForANativeAPI() {
        apiCrudService.initWith(List.of(ApiFixtures.aNativeApi()));
        GraviteeContext.setCurrentEnvironment("environment-id");
        Map<String, List<Double>> analytics = Map.of(
            "downstream-active-connections",
            List.of(2D),
            "upstream-active-connections",
            List.of(2D)
        );
        analyticsQueryService.eventAnalytics = new EventAnalytics(analytics);
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;
        var input = new SearchHistogramAnalyticsUseCase.Input(MY_API, from, to, interval, List.of(), Optional.empty(), null);

        var result = useCase.execute(GraviteeContext.getExecutionContext(), input);

        List<HistogramAnalytics.Bucket> buckets = result.values();
        assertFalse(buckets.isEmpty());
        assertEquals(2, buckets.size());
        // Order-agnostic assertions: pick buckets by field name
        HistogramAnalytics.MetricBucket downstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "downstream-active-connections".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing downstream-active-connections bucket"));

        HistogramAnalytics.MetricBucket upstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "upstream-active-connections".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing upstream-active-connections bucket"));

        assertEquals("downstream-active-connections", downstream.getField());
        assertEquals("downstream-active-connections", downstream.getName());
        assertEquals(2L, downstream.getValues().getFirst());

        assertEquals("upstream-active-connections", upstream.getField());
        assertEquals("upstream-active-connections", upstream.getName());
        assertEquals(2L, upstream.getValues().getFirst());
    }

    @Test
    void shouldReturnTopDeltaHitsForANativeAPI() {
        apiCrudService.initWith(List.of(ApiFixtures.aNativeApi()));
        GraviteeContext.setCurrentEnvironment("environment-id");
        Map<String, List<Double>> analytics = Map.of(
            "downstream-publish-messages-total",
            List.of(200D),
            "upstream-publish-messages-total",
            List.of(200D)
        );
        analyticsQueryService.eventAnalytics = new EventAnalytics(analytics);
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;
        var input = new SearchHistogramAnalyticsUseCase.Input(MY_API, from, to, interval, List.of(), Optional.empty(), null);

        var result = useCase.execute(GraviteeContext.getExecutionContext(), input);

        List<HistogramAnalytics.Bucket> buckets = result.values();
        assertFalse(buckets.isEmpty());
        assertEquals(2, buckets.size());
        // Order-agnostic assertions: pick buckets by field name
        HistogramAnalytics.MetricBucket downstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "downstream-publish-messages-total".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing downstream-publish-messages-total bucket"));

        HistogramAnalytics.MetricBucket upstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "upstream-publish-messages-total".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing upstream-publish-messages-total bucket"));

        assertEquals("downstream-publish-messages-total", downstream.getField());
        assertEquals("downstream-publish-messages-total", downstream.getName());
        assertEquals(200L, downstream.getValues().getFirst());
        assertEquals("upstream-publish-messages-total", upstream.getField());
        assertEquals("upstream-publish-messages-total", upstream.getName());
        assertEquals(200L, upstream.getValues().getFirst());
    }

    @Test
    void shouldReturnMetricsTrendForANativeAPI() {
        apiCrudService.initWith(List.of(ApiFixtures.aNativeApi()));
        GraviteeContext.setCurrentEnvironment("environment-id");
        Map<String, List<Double>> analytics = Map.of(
            "downstream-publish-messages-total",
            List.of(0D, 10D, 10D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 50D, 50D, 0D),
            "upstream-publish-messages-total",
            List.of(0D, 10D, 10D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 50D, 50D, 0D)
        );
        analyticsQueryService.eventAnalytics = new EventAnalytics(analytics);
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;
        var input = new SearchHistogramAnalyticsUseCase.Input(MY_API, from, to, interval, List.of(), Optional.empty(), Optional.empty());

        var result = useCase.execute(GraviteeContext.getExecutionContext(), input);

        List<HistogramAnalytics.Bucket> buckets = result.values();
        assertFalse(buckets.isEmpty());
        assertEquals(2, buckets.size());
        // Order-agnostic assertions: pick buckets by field name
        HistogramAnalytics.MetricBucket downstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "downstream-publish-messages-total".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing downstream-publish-messages-total bucket"));

        HistogramAnalytics.MetricBucket upstream = buckets
            .stream()
            .filter(b -> b instanceof HistogramAnalytics.MetricBucket)
            .map(b -> (HistogramAnalytics.MetricBucket) b)
            .filter(b -> "upstream-publish-messages-total".equals(b.getField()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing upstream-publish-messages-total bucket"));
        assertEquals("downstream-publish-messages-total", downstream.getField());
        assertEquals("downstream-publish-messages-total", downstream.getName());
        assertEquals(List.of(0D, 10D, 10D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 50D, 50D, 0D), downstream.getValues());
        assertEquals("upstream-publish-messages-total", upstream.getField());
        assertEquals("upstream-publish-messages-total", upstream.getName());
        assertEquals(List.of(0D, 10D, 10D, 0D, 0D, 0D, 0D, 0D, 0D, 0D, 50D, 50D, 0D), upstream.getValues());
    }

    @Test
    void shouldThrowWhenApiNotV2OrV4() {
        apiCrudService.initWith(List.of(ApiFixtures.aFederatedApi()));
        var input = new Input(ApiFixtures.MY_API, 0, 0, 0, List.of(), Optional.empty(), null);
        var throwable = catchThrowable(() -> useCase.execute(GraviteeContext.getExecutionContext(), input));
        assertThat(throwable).isInstanceOf(ApiInvalidDefinitionVersionException.class);
    }

    @Test
    void shouldAcceptV2Api() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV2()));
        GraviteeContext.setCurrentEnvironment(ENV_ID);
        long from = INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli();
        long to = INSTANT_NOW.toEpochMilli();
        long interval = 60000L;

        var expectedTimestamp = new Timestamp(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to), Duration.ofMillis(interval));
        var expectedBuckets = List.of((HistogramAnalytics.Bucket) new HistogramAnalytics.CountBucket("name", "field", Map.of()));
        analyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);

        var input = new Input(ApiFixtures.MY_API, from, to, interval, List.of(), Optional.empty(), null);
        var output = useCase.execute(GraviteeContext.getExecutionContext(), input);

        assertThat(output).isNotNull();
        assertThat(output.values()).isEqualTo(expectedBuckets);
    }

    @Test
    void shouldThrowWhenTcpProxy() {
        apiCrudService.initWith(List.of(ApiFixtures.aTcpApiV4()));
        var input = new Input(ApiFixtures.MY_API, 0, 0, 0, List.of(), Optional.empty(), null);
        var throwable = catchThrowable(() -> useCase.execute(GraviteeContext.getExecutionContext(), input));
        assertThat(throwable).isInstanceOf(TcpProxyNotSupportedException.class);
    }

    @Test
    void shouldThrowWhenApiNotInEnvironment() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4().toBuilder().environmentId("definitely not" + ENV_ID).build()));
        var input = new Input(ApiFixtures.MY_API, 0, 0, 0, List.of(), Optional.empty(), null);
        var throwable = catchThrowable(() -> useCase.execute(GraviteeContext.getExecutionContext(), input));
        assertThat(throwable).isInstanceOf(ApiNotFoundException.class);
    }

    @Test
    void shouldThrowWhenFromIsAfterTo() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        long from = 2000L;
        long to = 1000L;
        long interval = 100L;
        var input = new Input(ApiFixtures.MY_API, from, to, interval, List.of(), Optional.empty(), null);
        var throwable = catchThrowable(() -> useCase.execute(GraviteeContext.getExecutionContext(), input));
        assertThat(throwable).isInstanceOf(IllegalTimeRangeException.class);
    }

    @Test
    void shouldReturnMetadataForApiIdFieldAggregation() {
        apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
        long from = 1000L;
        long to = 2000L;
        long interval = 100L;
        var input = new Input(
            ApiFixtures.MY_API,
            from,
            to,
            interval,
            List.of(new Aggregation("api-id", Aggregation.AggregationType.FIELD)),
            Optional.empty(),
            null
        );
        var expectedTimestamp = new Timestamp(Instant.ofEpochMilli(from), Instant.ofEpochMilli(to), Duration.ofMillis(interval));
        var expectedBuckets = List.of(
            (HistogramAnalytics.Bucket) new HistogramAnalytics.CountBucket("name", "api-id", Map.of("aid1", List.of(), "aid2", List.of()))
        );
        analyticsQueryService.histogramAnalytics = new HistogramAnalytics(expectedTimestamp, expectedBuckets);
        var result = useCase.execute(GraviteeContext.getExecutionContext(), input);
        assertThat(result.metadata()).isNotNull();
        assertThat(result.metadata().containsKey("name")).isTrue();
        assertThat(result.metadata().get("name")).containsKeys("aid1", "aid2");
        assertThat(result.metadata().get("name").get("aid1")).containsKey("name");
        assertThat(result.metadata().get("name").get("aid1").get("name")).isEqualTo("api-aid1");
    }

    @Nested
    class EndUser {

        private static final String ORGANIZATION_ID = "organization-id";

        private static final String END_USER_NOT_DISPLAYED = "observability.filter.end_user_not_displayed";

        @ParameterizedTest
        @EnumSource(Aggregation.AggregationType.class)
        void should_refuse_an_aggregation_on_the_end_user_before_reading_the_api_while_the_organization_does_not_display_it(
            Aggregation.AggregationType type
        ) {
            var input = histogram(List.of(new Aggregation("user", type)), null);

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input)).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> assertThat(refusal.getTechnicalCode()).isEqualTo(END_USER_NOT_DISPLAYED)
            );
        }

        @Test
        void should_refuse_an_aggregation_on_an_end_user_sub_field_while_the_organization_does_not_display_it() {
            var input = histogram(List.of(new Aggregation("user.keyword", Aggregation.AggregationType.FIELD)), null);

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input)).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> assertThat(refusal.getTechnicalCode()).isEqualTo(END_USER_NOT_DISPLAYED)
            );
        }

        @ParameterizedTest
        @ValueSource(strings = { "user", "user.keyword" })
        void should_refuse_a_term_on_the_end_user_before_reading_the_api_while_the_organization_does_not_display_it(String field) {
            var input = histogram(List.of(), Optional.of(List.of(new Term(field, "alice"))));

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input)).isInstanceOfSatisfying(
                InvalidQueryException.class,
                refusal -> assertThat(refusal.getTechnicalCode()).isEqualTo(END_USER_NOT_DISPLAYED)
            );
        }

        @Test
        void should_name_the_native_principal_in_the_refusal_of_an_aggregation_on_it() {
            var input = histogram(
                List.of(new Aggregation("additional-metrics.keyword_native-kafka_principal", Aggregation.AggregationType.FIELD)),
                null
            );

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input))
                .isInstanceOfSatisfying(InvalidQueryException.class, refusal ->
                    assertThat(refusal.getTechnicalCode()).isEqualTo(END_USER_NOT_DISPLAYED)
                )
                .hasMessage("Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'");
        }

        @Test
        void should_name_the_native_principal_in_the_refusal_of_a_term_on_it() {
            var input = histogram(List.of(), Optional.of(List.of(new Term("additional-metrics.keyword_native-kafka_principal", "alice"))));

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input)).hasMessage(
                "Filter 'NATIVE_PRINCIPAL' needs the organization setting 'logging.user.displayed'"
            );
        }

        @Test
        void should_name_the_end_user_in_the_refusal_of_an_aggregation_on_it() {
            var input = histogram(List.of(new Aggregation("user", Aggregation.AggregationType.FIELD)), null);

            assertThatThrownBy(() -> useCase.execute(GraviteeContext.getExecutionContext(), input)).hasMessage(
                "Filter 'USER' needs the organization setting 'logging.user.displayed'"
            );
        }

        @Test
        void should_aggregate_on_the_end_user_while_the_organization_displays_it() {
            apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));
            when(
                parametersQueryService.findAsBoolean(
                    Key.LOGGING_USER_DISPLAYED,
                    new ParameterContext(null, ORGANIZATION_ID, ParameterReferenceType.ORGANIZATION)
                )
            ).thenReturn(true);

            var output = useCase.execute(
                new ExecutionContext(ORGANIZATION_ID, ENV_ID),
                histogram(List.of(new Aggregation("user", Aggregation.AggregationType.FIELD)), null)
            );

            assertThat(output).isNotNull();
        }

        @Test
        void should_not_read_the_setting_when_aggregating_another_field() {
            apiCrudService.initWith(List.of(ApiFixtures.aProxyApiV4()));

            useCase.execute(
                GraviteeContext.getExecutionContext(),
                histogram(
                    List.of(new Aggregation("status", Aggregation.AggregationType.FIELD)),
                    Optional.of(List.of(new Term("status", "200")))
                )
            );

            verifyNoInteractions(parametersQueryService);
        }

        private static Input histogram(List<Aggregation> aggregations, Optional<List<Term>> terms) {
            return new Input(
                ApiFixtures.MY_API,
                INSTANT_NOW.minus(Duration.ofHours(1)).toEpochMilli(),
                INSTANT_NOW.toEpochMilli(),
                60000L,
                aggregations,
                Optional.empty(),
                terms
            );
        }
    }
}
