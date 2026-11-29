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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import io.gravitee.repository.analytics.api.AnalyticsRepository;
import io.gravitee.repository.common.query.QueryContext;
import io.gravitee.rest.api.model.analytics.query.Aggregation;
import io.gravitee.rest.api.model.analytics.query.AggregationType;
import io.gravitee.rest.api.model.analytics.query.CountQuery;
import io.gravitee.rest.api.model.analytics.query.DateHistogramQuery;
import io.gravitee.rest.api.model.analytics.query.GroupByQuery;
import io.gravitee.rest.api.model.analytics.query.StatsQuery;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * The analytics queries refuse to aggregate, sort or compute stats on the field where the gateway stores the API key of a request.
 */
@ExtendWith(MockitoExtension.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnalyticsServiceImpl_SensitiveFieldTest {

    private static final String SECURITY_TOKEN = "security-token";

    @InjectMocks
    private AnalyticsServiceImpl analyticsService;

    @Mock
    private AnalyticsRepository analyticsRepository;

    @Test
    void should_refuse_stats_on_the_security_token() {
        var query = new StatsQuery();
        query.setField(SECURITY_TOKEN);

        assertThatThrownBy(() -> analyticsService.execute(GraviteeContext.getExecutionContext(), query)).isInstanceOf(
            InvalidDataException.class
        );
        verifyNoInteractions(analyticsRepository);
    }

    @Test
    void should_refuse_a_group_by_on_the_security_token() {
        var query = new GroupByQuery();
        query.setField(SECURITY_TOKEN);

        assertThatThrownBy(() -> analyticsService.execute(GraviteeContext.getExecutionContext(), query)).isInstanceOf(
            InvalidDataException.class
        );
        verifyNoInteractions(analyticsRepository);
    }

    @Test
    void should_refuse_a_group_by_sorted_on_the_security_token() {
        var order = new GroupByQuery.Order();
        order.setField(SECURITY_TOKEN);
        var query = new GroupByQuery();
        query.setField("application");
        query.setOrder(order);

        assertThatThrownBy(() -> analyticsService.execute(GraviteeContext.getExecutionContext(), query)).isInstanceOf(
            InvalidDataException.class
        );
        verifyNoInteractions(analyticsRepository);
    }

    @Test
    void should_refuse_a_date_histogram_aggregated_on_the_security_token() {
        var query = new DateHistogramQuery();
        query.setAggregations(List.of(aggregation(AggregationType.FIELD, "status"), aggregation(AggregationType.FIELD, SECURITY_TOKEN)));

        assertThatThrownBy(() -> analyticsService.execute(GraviteeContext.getExecutionContext(), query)).isInstanceOf(
            InvalidDataException.class
        );
        verifyNoInteractions(analyticsRepository);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("analyticsQueryTypes")
    void should_refuse_a_query_searching_the_security_token(String type, Consumer<String> execute) {
        assertThatThrownBy(() -> execute.accept("status:200 AND security-token:abc*")).isInstanceOf(InvalidDataException.class);
        verifyNoInteractions(analyticsRepository);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("analyticsQueryTypes")
    void should_run_a_query_searching_other_fields(String type, Consumer<String> execute) throws Exception {
        execute.accept("status:[500 TO 599] AND api:\\\"api-1\\\"");

        verify(analyticsRepository).query(any(QueryContext.class), any());
    }

    Stream<Arguments> analyticsQueryTypes() {
        var executionContext = GraviteeContext.getExecutionContext();
        return Stream.of(
            arguments(
                "count",
                (Consumer<String>) q -> {
                    var query = new CountQuery();
                    query.setQuery(q);
                    analyticsService.execute(executionContext, query);
                }
            ),
            arguments(
                "stats",
                (Consumer<String>) q -> {
                    var query = new StatsQuery();
                    query.setField("response-time");
                    query.setQuery(q);
                    analyticsService.execute(executionContext, query);
                }
            ),
            arguments(
                "date histogram",
                (Consumer<String>) q -> {
                    var query = new DateHistogramQuery();
                    query.setQuery(q);
                    analyticsService.execute(executionContext, query);
                }
            ),
            arguments(
                "group by",
                (Consumer<String>) q -> {
                    var query = new GroupByQuery();
                    query.setField("application");
                    query.setQuery(q);
                    analyticsService.execute(executionContext, query);
                }
            )
        );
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
