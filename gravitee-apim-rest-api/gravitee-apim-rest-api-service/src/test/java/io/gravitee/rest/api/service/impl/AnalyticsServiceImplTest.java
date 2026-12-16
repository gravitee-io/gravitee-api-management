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
package io.gravitee.rest.api.service.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.gravitee.apim.core.analytics_engine.domain_service.EndUserDisplaySettingDomainService;
import io.gravitee.apim.core.analytics_engine.exception.InvalidQueryException;
import io.gravitee.apim.core.parameters.model.ParameterContext;
import io.gravitee.apim.core.parameters.query_service.ParametersQueryService;
import io.gravitee.repository.analytics.AnalyticsException;
import io.gravitee.repository.analytics.api.AnalyticsRepository;
import io.gravitee.repository.analytics.query.count.CountResponse;
import io.gravitee.repository.analytics.query.groupby.GroupByResponse;
import io.gravitee.repository.analytics.query.response.histogram.DateHistogramResponse;
import io.gravitee.repository.analytics.query.stats.StatsResponse;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.rest.api.model.analytics.HistogramAnalytics;
import io.gravitee.rest.api.model.analytics.HitsAnalytics;
import io.gravitee.rest.api.model.analytics.TopHitsAnalytics;
import io.gravitee.rest.api.model.analytics.query.*;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.AnalyticsCalculateException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class AnalyticsServiceImplTest {

    @InjectMocks
    private AnalyticsServiceImpl cut;

    @Mock
    private AnalyticsRepository analyticsRepository;

    private final ParametersQueryService parametersQueryService = mock(ParametersQueryService.class);

    @Spy
    private EndUserDisplaySettingDomainService endUserDisplaySetting = new EndUserDisplaySettingDomainService(parametersQueryService);

    private static final ExecutionContext EXECUTION_CONTEXT = GraviteeContext.getExecutionContext();

    @Test
    public void shouldThrowExceptionForStatusQuery() throws Exception {
        assertThrows(AnalyticsCalculateException.class, () -> {
            when(analyticsRepository.query(any(QueryContext.class), any())).thenThrow(new AnalyticsException());

            cut.execute(EXECUTION_CONTEXT, new StatsQuery());
        });
    }

    @Test
    public void shouldExecuteStatusQueryWithNoResponse() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(null);
        StatsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new StatsQuery());

        assertNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldExecuteStatusQuery() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(new StatsResponse());
        StatsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new StatsQuery());

        assertNotNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldThrowExceptionForCountQuery() throws Exception {
        assertThrows(AnalyticsCalculateException.class, () -> {
            when(analyticsRepository.query(any(QueryContext.class), any())).thenThrow(new AnalyticsException());

            cut.execute(EXECUTION_CONTEXT, new CountQuery());
        });
    }

    @Test
    public void shouldExecuteCountQueryWithNoResponse() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(null);
        HitsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new CountQuery());

        assertNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldExecuteCountQuery() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(new CountResponse());
        HitsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new CountQuery());

        assertNotNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldThrowExceptionForDateHistogramQuery() throws Exception {
        assertThrows(AnalyticsCalculateException.class, () -> {
            when(analyticsRepository.query(any(QueryContext.class), any())).thenThrow(new AnalyticsException());

            cut.execute(EXECUTION_CONTEXT, new DateHistogramQuery());
        });
    }

    @Test
    public void shouldExecuteDateHistogramQueryWithNoResponse() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(null);
        HistogramAnalytics execute = cut.execute(EXECUTION_CONTEXT, new DateHistogramQuery());

        assertNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldExecuteDateHistogramQuery() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(new DateHistogramResponse());
        HistogramAnalytics execute = cut.execute(EXECUTION_CONTEXT, new DateHistogramQuery());

        assertNotNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldThrowExceptionForGroupByQuery() throws Exception {
        assertThrows(AnalyticsCalculateException.class, () -> {
            when(analyticsRepository.query(any(QueryContext.class), any())).thenThrow(new AnalyticsException());

            cut.execute(EXECUTION_CONTEXT, new GroupByQuery());
        });
    }

    @Test
    public void shouldExecuteGroupByQueryWithNoResponse() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(null);
        TopHitsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new GroupByQuery());

        assertNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldExecuteGroupByQuery() throws Exception {
        when(analyticsRepository.query(any(QueryContext.class), any())).thenReturn(new GroupByResponse());
        TopHitsAnalytics execute = cut.execute(EXECUTION_CONTEXT, new GroupByQuery());

        assertNotNull(execute);
        verify(analyticsRepository, times(1)).query(any(QueryContext.class), any());
    }

    @Test
    public void shouldMapOneToQuestionMarkWhenFieldIsNotCustom() throws Exception {
        GroupByResponse.Bucket bucket = mock(GroupByResponse.Bucket.class);
        when(bucket.name()).thenReturn("1");
        when(bucket.value()).thenReturn(100L);
        GroupByResponse response = mock(GroupByResponse.class);
        when(response.getField()).thenReturn("api");
        when(response.values()).thenReturn(List.of(bucket));
        when(analyticsRepository.query(any(), any())).thenReturn(response);
        TopHitsAnalytics result = cut.execute(EXECUTION_CONTEXT, new GroupByQuery());
        assertNotNull(result.getValues());
        assert result.getValues().containsKey("?");
    }

    @Test
    public void shouldKeepOneAsKeyWhenFieldIsCustom() throws Exception {
        GroupByResponse.Bucket bucket = mock(GroupByResponse.Bucket.class);
        when(bucket.name()).thenReturn("1");
        when(bucket.value()).thenReturn(100L);
        GroupByResponse response = mock(GroupByResponse.class);
        when(response.getField()).thenReturn("custom.field_name_for_analytics");
        when(response.values()).thenReturn(List.of(bucket));
        when(analyticsRepository.query(any(), any())).thenReturn(response);
        TopHitsAnalytics result = cut.execute(EXECUTION_CONTEXT, new GroupByQuery());
        assertNotNull(result.getValues());
        assert result.getValues().containsKey("1");
    }

    @Nested
    class EndUser {

        private static final ExecutionContext ORGANIZATION_CONTEXT = new ExecutionContext("organization-id", "environment-id");

        @ParameterizedTest
        @ValueSource(strings = { "user", "user.keyword", "additional-metrics.keyword_native-kafka_principal" })
        void should_answer_an_empty_grouping_by_the_end_user_while_the_organization_does_not_display_it(String field) {
            var query = new GroupByQuery();
            query.setField(field);

            var analytics = cut.execute(ORGANIZATION_CONTEXT, query);

            assertTrue(analytics.getValues().isEmpty());
            assertTrue(analytics.getMetadata().isEmpty());
            verifyNoInteractions(analyticsRepository);
        }

        @ParameterizedTest
        @ValueSource(strings = { "user", "additional-metrics.keyword_native-kafka_principal" })
        void should_answer_an_empty_histogram_aggregating_the_end_user_while_the_organization_does_not_display_it(String field) {
            var query = new DateHistogramQuery();
            query.setFrom(1000);
            query.setTo(2000);
            query.setInterval(100);
            query.setAggregations(List.of(aggregation(AggregationType.FIELD, field)));

            var analytics = cut.execute(ORGANIZATION_CONTEXT, query);

            assertTrue(analytics.getValues().isEmpty());
            assertEquals(1000L, analytics.getTimestamp().getFrom());
            assertEquals(2000L, analytics.getTimestamp().getTo());
            assertEquals(100L, analytics.getTimestamp().getInterval());
            verifyNoInteractions(analyticsRepository);
        }

        @Test
        void should_refuse_a_term_on_the_end_user_while_the_organization_does_not_display_it() {
            var query = new GroupByQuery();
            query.setField("status");
            query.setTerms(Map.of("user", Set.of("alice")));

            assertRefusedBeforeAnyRead(() -> cut.execute(ORGANIZATION_CONTEXT, query));
        }

        @Test
        void should_refuse_counting_the_calls_of_one_end_user_while_the_organization_does_not_display_it() {
            var query = new CountQuery();
            query.setTerms(Map.of("user", Set.of("alice")));

            assertRefusedBeforeAnyRead(() -> cut.execute(ORGANIZATION_CONTEXT, query));
        }

        @Test
        void should_refuse_stats_on_the_calls_of_one_end_user_while_the_organization_does_not_display_it() {
            var query = new StatsQuery();
            query.setField("response-time");
            query.setTerms(Map.of("user.keyword", Set.of("alice")));

            assertRefusedBeforeAnyRead(() -> cut.execute(ORGANIZATION_CONTEXT, query));
        }

        @Test
        void should_compute_stats_on_the_end_user_field_while_the_organization_does_not_display_it() throws Exception {
            var query = new StatsQuery();
            query.setField("user");

            cut.execute(ORGANIZATION_CONTEXT, query);

            verify(analyticsRepository).query(any(QueryContext.class), any());
            verifyNoInteractions(parametersQueryService);
        }

        @Test
        void should_group_by_the_end_user_while_the_organization_displays_it() throws Exception {
            when(
                parametersQueryService.findAsBoolean(
                    Key.LOGGING_USER_DISPLAYED,
                    new ParameterContext(null, ORGANIZATION_CONTEXT.getOrganizationId(), ParameterReferenceType.ORGANIZATION)
                )
            ).thenReturn(true);
            var query = new GroupByQuery();
            query.setField("user");

            cut.execute(ORGANIZATION_CONTEXT, query);

            verify(analyticsRepository).query(any(QueryContext.class), any());
        }

        @Test
        void should_aggregate_the_end_user_while_the_organization_displays_it() throws Exception {
            when(
                parametersQueryService.findAsBoolean(
                    Key.LOGGING_USER_DISPLAYED,
                    new ParameterContext(null, ORGANIZATION_CONTEXT.getOrganizationId(), ParameterReferenceType.ORGANIZATION)
                )
            ).thenReturn(true);
            var query = new DateHistogramQuery();
            query.setAggregations(List.of(aggregation(AggregationType.FIELD, "user")));

            cut.execute(ORGANIZATION_CONTEXT, query);

            verify(analyticsRepository).query(any(QueryContext.class), any());
        }

        @Test
        void should_not_read_the_setting_for_another_field() throws Exception {
            var groupBy = new GroupByQuery();
            groupBy.setField("status");
            var histogram = new DateHistogramQuery();
            histogram.setAggregations(List.of(aggregation(AggregationType.AVG, "response-time")));

            cut.execute(ORGANIZATION_CONTEXT, groupBy);
            cut.execute(ORGANIZATION_CONTEXT, histogram);

            verifyNoInteractions(parametersQueryService);
        }

        private void assertRefusedBeforeAnyRead(Executable execute) {
            var refusal = assertThrows(InvalidQueryException.class, execute);
            assertEquals("observability.filter.end_user_not_displayed", refusal.getTechnicalCode());
            verifyNoInteractions(analyticsRepository);
        }

        private static Aggregation aggregation(AggregationType type, String field) {
            return new Aggregation() {
                @Override
                public AggregationType type() {
                    return type;
                }

                @Override
                public String field() {
                    return field;
                }
            };
        }
    }
}
