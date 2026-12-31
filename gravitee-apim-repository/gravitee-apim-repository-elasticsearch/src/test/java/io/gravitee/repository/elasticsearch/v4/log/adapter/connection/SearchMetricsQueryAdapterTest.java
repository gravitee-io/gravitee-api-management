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
package io.gravitee.repository.elasticsearch.v4.log.adapter.connection;

import static net.javacrumbs.jsonunit.assertj.JsonAssertions.assertThatJson;
import static net.javacrumbs.jsonunit.core.Option.IGNORING_ARRAY_ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField;
import io.gravitee.repository.analytics.engine.api.query.AdditionalMetricField.ValueType;
import io.gravitee.repository.analytics.engine.api.query.EndUser;
import io.gravitee.repository.analytics.engine.api.query.Filter.Operator;
import io.gravitee.repository.analytics.engine.api.query.TrafficScope;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery.Filter.AdditionalMetricCondition;
import io.gravitee.repository.log.v4.model.connection.MetricsQuery.Filter.DimensionCondition;
import io.gravitee.repository.log.v4.model.connection.NativeApiMetricKeys;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class SearchMetricsQueryAdapterTest {

    @ParameterizedTest
    @MethodSource("noFilter")
    void should_build_query_without_filter(MetricsQuery.Filter filter) {
        var result = SearchMetricsQueryAdapter.adapt(MetricsQuery.builder().page(1).size(20).filter(filter).build());

        assertThatJson(result).isEqualTo(
            """
            {
              "from": 0,
              "size": 20,
              "sort": [
                { "@timestamp": { "order": "desc" } }
              ]
            }
            """
        );
    }

    @Test
    void should_match_an_endpoint_by_the_prefix_as_typed() {
        var result = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://backend.example.com").build())
                .build()
        );

        assertThatJson(result)
            .when(IGNORING_ARRAY_ORDER)
            .isEqualTo(
                """
                {
                  "from": 0,
                  "size": 20,
                  "sort": [
                    { "@timestamp": { "order": "desc" } }
                  ],
                  "query": {
                    "bool": {
                      "must": [
                        { "prefix": { "endpoint": "https://backend.example.com" } }
                      ]
                    }
                  }
                }
                """
            );
    }

    @Test
    void should_not_rewrite_an_endpoint_prefix_the_way_a_request_uri_is_rewritten() {
        var result = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("backend*").build()).build()
        );

        assertThat(result).contains("\"prefix\"").contains("\"endpoint\"").contains("backend*");
        assertThat(result).doesNotContain("wildcard").doesNotContain("\"/backend").doesNotContain(":443").doesNotContain(":80");
    }

    @Test
    void should_also_match_the_default_port_a_dynamic_route_stores() {
        var https = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://other.example.com/v2").build())
                .build()
        );
        assertThatJson(https)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must[0].bool.should")
            .isEqualTo(
                """
                [
                  { "prefix": { "endpoint": "https://other.example.com/v2" } },
                  { "prefix": { "endpoint": "https://other.example.com:443/v2" } }
                ]
                """
            );

        var http = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("http://backend.example.com/v1").build())
                .build()
        );
        assertThat(http).contains("http://backend.example.com/v1").contains("http://backend.example.com:80/v1");

        var query = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("https://host?x=1").build()).build()
        );
        assertThatJson(query)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must[0].bool.should")
            .isEqualTo(
                """
                [
                  { "prefix": { "endpoint": "https://host?x=1" } },
                  { "prefix": { "endpoint": "https://host:443?x=1" } }
                ]
                """
            );

        var ipv6 = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("https://[::1]/v2").build()).build()
        );
        assertThat(ipv6).contains("https://[::1]/v2").contains("https://[::1]:443/v2");

        var fragment = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("https://host#f").build()).build()
        );
        assertThat(fragment).contains("\"https://host\"").doesNotContain("#").doesNotContain(":443");
    }

    @Test
    void should_also_match_the_form_stored_without_the_default_port() {
        var result = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://other.example.com:443/v2").build())
                .build()
        );

        assertThatJson(result)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must[0].bool.should")
            .isEqualTo(
                """
                [
                  { "prefix": { "endpoint": "https://other.example.com:443/v2" } },
                  { "prefix": { "endpoint": "https://other.example.com/v2" } }
                ]
                """
            );

        var otherPort = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://other.example.com:8443/v2").build())
                .build()
        );
        assertThatJson(otherPort)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must")
            .isEqualTo(
                """
                [ { "prefix": { "endpoint": "https://other.example.com:8443/v2" } } ]
                """
            );

        var oversized = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://host:9999999999/v2").build())
                .build()
        );
        assertThatJson(oversized)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must")
            .isEqualTo(
                """
                [ { "prefix": { "endpoint": "https://host:9999999999/v2" } } ]
                """
            );

        var oversizedIpv6 = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().endpoint("https://[::1]:9999999999/v2").build())
                .build()
        );
        assertThatJson(oversizedIpv6)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must")
            .isEqualTo(
                """
                [ { "prefix": { "endpoint": "https://[::1]:9999999999/v2" } } ]
                """
            );

        var hostAndPort = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("https://host:443").build()).build()
        );
        assertThatJson(hostAndPort)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must[0].bool.should")
            .isEqualTo(
                """
                [
                  { "prefix": { "endpoint": "https://host:443" } },
                  { "prefix": { "endpoint": "https://host/" } },
                  { "prefix": { "endpoint": "https://host?" } },
                  { "term": { "endpoint": "https://host" } }
                ]
                """
            );
    }

    @Test
    void should_keep_a_typed_prefix_that_matches_no_stored_endpoint() {
        var fragment = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("#x").build()).build()
        );
        assertThatJson(fragment)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must")
            .isEqualTo(
                """
                [ { "prefix": { "endpoint": "#x" } } ]
                """
            );

        var whitespace = SearchMetricsQueryAdapter.adapt(
            MetricsQuery.builder().page(1).size(20).filter(MetricsQuery.Filter.builder().endpoint("   ").build()).build()
        );
        assertThat(whitespace).contains("\"prefix\"").contains("\"   \"");
    }

    @Test
    void should_match_one_consumer_address_exactly() {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.EQ, List.of("10.0.0.8")));

        assertThatJson(result)
            .when(IGNORING_ARRAY_ORDER)
            .isEqualTo(
                """
                {
                  "from": 0,
                  "size": 20,
                  "sort": [
                    { "@timestamp": { "order": "desc" } }
                  ],
                  "query": {
                    "bool": {
                      "must": [
                        { "term": { "remote-address": "10.0.0.8" } }
                      ]
                    }
                  }
                }
                """
            );
    }

    @Test
    void should_keep_the_first_non_blank_dimension_value() {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.EQ, List.of("", "10.0.0.8")));

        assertThat(result).contains("\"remote-address\"").contains("\"10.0.0.8\"");
        assertThat(result).doesNotContain("\"term\": { \"remote-address\": \"\" }");
    }

    @Test
    void should_refuse_an_all_blank_dimension_value_list() {
        assertThatThrownBy(() -> SearchMetricsQueryAdapter.adapt(dimensionQuery("HOST", Operator.IN, List.of("", " ")))).isInstanceOf(
            IllegalArgumentException.class
        );
    }

    @Test
    void should_refuse_a_dimension_operator_that_is_not_eq_or_in() {
        assertThatThrownBy(() ->
            SearchMetricsQueryAdapter.adapt(dimensionQuery("HOST", Operator.GTE, List.of("api.example.com")))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_refuse_a_consumer_ip_that_is_not_an_address() {
        assertThatThrownBy(() ->
            SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.EQ, List.of("not-an-ip")))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_match_an_ipv6_consumer_address() {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.EQ, List.of("2001:db8::1")));

        assertThat(result).contains("\"remote-address\"").contains("\"2001:db8::1\"");
    }

    @Test
    void should_refuse_a_zone_suffixed_consumer_ip() {
        assertThatThrownBy(() ->
            SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.EQ, List.of("fe80::1%eth0")))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void should_match_several_consumer_addresses() {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery("CONSUMER_IP", Operator.IN, List.of("10.0.0.8", "10.0.0.9")));

        assertThatJson(result)
            .when(IGNORING_ARRAY_ORDER)
            .node("query.bool.must[0].terms.remote-address")
            .isArray()
            .containsExactlyInAnyOrder("10.0.0.8", "10.0.0.9");
    }

    @Test
    void should_match_an_http_path_exactly_on_path_info() {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery("HTTP_PATH", Operator.EQ, List.of("/orders")));

        assertThat(result).contains("\"path-info.keyword\"").contains("\"/orders\"");
        assertThat(result).doesNotContain("wildcard").doesNotContain("\"uri\"");
    }

    @ParameterizedTest
    @MethodSource("dashboardDimensions")
    void should_match_a_dashboard_dimension_on_the_analytics_field(String name, Operator operator, List<String> values, String field) {
        var result = SearchMetricsQueryAdapter.adapt(dimensionQuery(name, operator, values));

        assertThat(result).contains("\"" + field + "\"");
        values.forEach(value -> assertThat(result).contains("\"" + value + "\""));
    }

    static Stream<Arguments> dashboardDimensions() {
        return Stream.of(
            Arguments.of("HTTP_PATH_MAPPING", Operator.IN, List.of("/orders/:id"), "mapped-path"),
            Arguments.of("HOST", Operator.EQ, List.of("api.example.com"), "host"),
            Arguments.of("GEO_IP_COUNTRY", Operator.EQ, List.of("FR"), "geoip.country_iso_code"),
            Arguments.of("GEO_IP_REGION", Operator.EQ, List.of("IDF"), "geoip.region_name"),
            Arguments.of("GEO_IP_CITY", Operator.EQ, List.of("Paris"), "geoip.city_name"),
            Arguments.of("GEO_IP_CONTINENT", Operator.EQ, List.of("EU"), "geoip.continent_name"),
            Arguments.of("HTTP_USER_AGENT_OS_NAME", Operator.EQ, List.of("Linux"), "user_agent.os_name"),
            Arguments.of("HTTP_USER_AGENT_DEVICE", Operator.EQ, List.of("Other"), "user_agent.device.name"),
            Arguments.of("GATEWAY", Operator.EQ, List.of("gw-1"), "gateway")
        );
    }

    @Test
    void should_refuse_a_name_that_is_not_a_request_dimension() {
        assertThatThrownBy(() ->
            SearchMetricsQueryAdapter.adapt(dimensionQuery("NOT_A_DIMENSION", Operator.EQ, List.of("x")))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    private static MetricsQuery dimensionQuery(String name, Operator operator, List<String> values) {
        return MetricsQuery.builder()
            .page(1)
            .size(20)
            .filter(MetricsQuery.Filter.builder().dimensions(List.of(new DimensionCondition(name, operator, values))).build())
            .build();
    }

    @ParameterizedTest
    @MethodSource("getFilters")
    void should_build_query_with_filters(MetricsQuery.Filter filter, String expected) {
        var result = SearchMetricsQueryAdapter.adapt(MetricsQuery.builder().page(1).size(20).filter(filter).build());

        assertThatJson(result).when(IGNORING_ARRAY_ORDER).isEqualTo(expected);
    }

    @Test
    void should_build_query_asking_another_page() {
        var result = SearchMetricsQueryAdapter.adapt(MetricsQuery.builder().page(3).size(10).build());

        assertThatJson(result).isEqualTo(
            """
            {
              "from": 20,
              "size": 10,
              "sort": [
                { "@timestamp": { "order": "desc" } }
              ]
            }
            """
        );
    }

    /** Pages read one after another up to a last row, without counting: the logs export. */
    @Nested
    class ExportWindow {

        @Test
        void should_leave_a_counted_search_one_per_connection_unchanged() {
            var result = SearchMetricsQueryAdapter.adaptOnePerConnection(MetricsQuery.builder().page(2).size(20).build());

            assertThatJson(result).isEqualTo(
                """
                {
                  "from": 20,
                  "size": 20,
                  "sort": [
                    { "@timestamp": { "order": "desc" } },
                    { "request-ended": { "order": "desc", "unmapped_type": "boolean" } }
                  ],
                  "collapse": { "field": "request-id" },
                  "aggs": {
                    "connections": { "cardinality": { "field": "request-id", "precision_threshold": 40000 } }
                  }
                }
                """
            );
        }

        @Test
        void should_end_the_sort_of_an_export_page_on_the_request_id() {
            var query = MetricsQuery.builder().page(1).size(1000).maxRows(10_000).countTotal(false).build();

            var result = new JsonObject(SearchMetricsQueryAdapter.adaptOnePerConnection(query));

            assertThatJson(result.getJsonArray("sort").encode()).isEqualTo(
                """
                [
                  { "@timestamp": { "order": "desc" } },
                  { "request-ended": { "order": "desc", "unmapped_type": "boolean" } },
                  { "request-id": { "order": "desc" } }
                ]
                """
            );
        }

        /** APIM-15376: a request-id key times the search out on large ranges in cold indices. */
        @Test
        void should_sort_a_search_page_without_a_request_id_tie_break() {
            var query = MetricsQuery.builder().page(1).size(100).countTotal(false).build();

            var result = new JsonObject(SearchMetricsQueryAdapter.adaptOnePerConnection(query));

            assertThatJson(result.getJsonArray("sort").encode()).isEqualTo(
                """
                [
                  { "@timestamp": { "order": "desc" } },
                  { "request-ended": { "order": "desc", "unmapped_type": "boolean" } }
                ]
                """
            );
        }

        @Test
        void should_neither_count_hits_nor_connections_when_the_total_is_not_asked() {
            var query = MetricsQuery.builder().page(2).size(1000).countTotal(false).build();

            var plain = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
            var onePerConnection = new JsonObject(SearchMetricsQueryAdapter.adaptOnePerConnection(query));

            assertThat(plain.getBoolean("track_total_hits")).isFalse();
            assertThat(onePerConnection.getBoolean("track_total_hits")).isFalse();
            assertThat(onePerConnection.containsKey("aggs")).isFalse();
            assertThat(onePerConnection.getJsonObject("collapse")).isEqualTo(JsonObject.of("field", "request-id"));
        }

        @Test
        void should_keep_the_page_whole_when_it_ends_before_the_last_row() {
            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(MetricsQuery.builder().page(2).size(1000).maxRows(10_000).build()));

            assertThat(result.getInteger("from")).isEqualTo(1000);
            assertThat(result.getInteger("size")).isEqualTo(1000);
        }

        @Test
        void should_end_the_last_page_at_the_last_row_without_moving_its_offset() {
            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(MetricsQuery.builder().page(3).size(1000).maxRows(2500).build()));

            assertThat(result.getInteger("from")).isEqualTo(2000);
            assertThat(result.getInteger("size")).isEqualTo(500);
        }

        /** Trimming a whole page instead would ask Elasticsearch for rows 9,900 to 10,200: refused past a 10,000 window. */
        @Test
        void should_stay_within_a_window_the_page_size_does_not_divide() {
            var result = new JsonObject(
                SearchMetricsQueryAdapter.adaptOnePerConnection(MetricsQuery.builder().page(34).size(300).maxRows(10_000).build())
            );

            assertThat(result.getInteger("from")).isEqualTo(9900);
            assertThat(result.getInteger("size")).isEqualTo(100);
        }

        @Test
        void should_refuse_a_page_starting_at_the_last_row() {
            var query = MetricsQuery.builder().page(11).size(1000).maxRows(10_000).build();

            assertThatThrownBy(() -> SearchMetricsQueryAdapter.adapt(query))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Page 11 of 1000 rows starts at row 10000, at or past the last row served (10000)");
        }
    }

    private static Stream<Arguments> noFilter() {
        return Stream.of(Arguments.of((Object) null), Arguments.of(MetricsQuery.Filter.builder().build()));
    }

    private static Stream<Arguments> getFilters() {
        return Stream.of(
            Arguments.of(
                MetricsQuery.Filter.builder().endpoint("").build(),
                """
                {
                  "from": 0,
                  "size": 20,
                  "sort": [
                    { "@timestamp": { "order": "desc" } }
                  ]
                }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                            {
                                "bool": {
                                   "should": [
                                       {
                                            "terms": {
                                                "api-id": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                            }
                                       }, {
                                            "terms": {
                                                "api": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                            }
                                       }
                                   ]
                                }
                            }]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder()
                    .apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9"))
                    .from(1695081660000L)
                    .to(1695167999000L)
                    .build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "api-id": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }, {
                                                "terms": {
                                                    "api": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }
                                       ]
                                    }
                                },
                                {
                                    "range": {
                                        "@timestamp": {
                                            "gte": 1695081660000,
                                            "lte": 1695167999000
                                        }
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().from(1695081660000L).to(1695167999000L).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "range": {
                                        "@timestamp": {
                                            "gte": 1695081660000,
                                            "lte": 1695167999000
                                        }
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().to(1695167999000L).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "range": {
                                        "@timestamp": {
                                            "lte": 1695167999000
                                        }
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().from(1695081660000L).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "range": {
                                        "@timestamp": {
                                            "gte": 1695081660000
                                        }
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().apiIds(Set.of("1")).applicationIds(Set.of("2", "3")).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "api-id": [ "1" ]
                                                }
                                           }, {
                                                "terms": {
                                                    "api": [ "1" ]
                                                }
                                           }
                                       ]
                                    }
                                },{
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "application-id": ["2", "3"]
                                                }
                                           }, {
                                                "terms": {
                                                    "application": ["2", "3"]
                                                }
                                           }
                                       ]
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder()
                    .apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9"))
                    .planIds(Set.of("plan-1", "plan-2"))
                    .build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                            {
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "api-id": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }, {
                                                "terms": {
                                                    "api": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }
                                       ]
                                    }
                                },{
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "plan-id": ["plan-1", "plan-2"]
                                                }
                                           }, {
                                                "terms": {
                                                    "plan": ["plan-1", "plan-2"]
                                                }
                                           }
                                       ]
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder()
                    .apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9"))
                    .planIds(Set.of("plan-1", "plan-2"))
                    .applicationIds(Set.of("app-1", "app-2", "app-3"))
                    .build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                               {
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "api-id": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }, {
                                                "terms": {
                                                    "api": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                                }
                                           }
                                       ]
                                    }
                                },{
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "plan-id": ["plan-1", "plan-2"]
                                                }
                                           }, {
                                                "terms": {
                                                    "plan": ["plan-1", "plan-2"]
                                                }
                                           }
                                       ]
                                    }
                                },{
                                    "bool": {
                                       "should": [
                                           {
                                                "terms": {
                                                    "application-id": ["app-1", "app-2", "app-3"]
                                                }
                                           }, {
                                                "terms": {
                                                    "application": ["app-1", "app-2", "app-3"]
                                                }
                                           }
                                       ]
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().apiIds(Set.of("1")).methods(Set.of(HttpMethod.GET, HttpMethod.CONNECT)).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                            {
                                "bool": {
                                   "should": [
                                       {
                                            "terms": {
                                                "api-id": [ "1" ]
                                            }
                                       }, {
                                            "terms": {
                                                "api": [ "1" ]
                                            }
                                       }
                                   ]
                                }
                            },{
                                "bool": {
                                   "should": [
                                       {
                                            "terms": {
                                                "http-method": [3, 1]
                                            }
                                       }, {
                                            "terms": {
                                                "method": [3, 1]
                                            }
                                       }
                                   ]
                                }
                            }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).statuses(Set.of(200, 202)).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                "bool": {
                                   "should": [
                                       {
                                            "terms": {
                                                "api-id": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                            }
                                       }, {
                                            "terms": {
                                                "api": [ "f1608475-dd77-4603-a084-75dd775603e9" ]
                                            }
                                       }
                                   ]
                                }
                            },
                                {
                                    "terms": {
                                        "status": [200, 202]
                                    }
                               }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                 }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().entrypointIds(Set.of("http-post", "http-get")).build(),
                """
                {
                    "from": 0,
                    "size": 20,
                    "query": {
                        "bool": {
                            "must": [
                                {
                                    "bool": {
                                        "should": [
                                            {
                                                "terms": {
                                                    "entrypoint-id": ["http-post", "http-get"]
                                                }
                                            },
                                            {
                                                "bool": {
                                                    "must_not": {
                                                        "exists": {
                                                            "field": "entrypoint-id"
                                                        }
                                                    }
                                                }
                                            }
                                        ],
                                        "minimum_should_match": 1
                                    }
                                }
                            ]
                        }
                    },
                    "sort": [
                        { "@timestamp": { "order": "desc" } }
                    ]
                }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder().requestIds(Set.of("req-1", "req-2")).transactionIds(Set.of("t-1")).uri("my-path").build(),
                """
                                         {
                                             "from": 0,
                                             "size": 20,
                                             "query": {
                                                 "bool": {
                                                     "must": [
                                                         {
                                                             "bool": {
                                                                "should": [
                                                                    {
                                                                         "terms": {
                                                                             "_id": [ "req-1", "req-2" ]
                                                                         }
                                                                    }, {
                                                                         "terms": {
                                                                             "request-id": [ "req-1", "req-2" ]
                                                                         }
                                                                    }
                                                                ]
                                                             }
                                                         },
                                                         {
                                                             "bool": {
                                                                "should": [
                                                                    {
                                                                         "terms": {
                                                                             "transaction": [ "t-1" ]
                                                                         }
                                                                    }, {
                                                                         "terms": {
                                                                             "transaction-id": [ "t-1" ]
                                                                         }
                                                                    }
                                                                ]
                                                             }
                                                         },
                                                         {
                                                             "wildcard": {
                                                                 "uri": "/my-path*"
                                                             }
                                                         }
                                                     ]
                                                 }
                                             },
                                             "sort": [
                                                 { "@timestamp": { "order": "desc" } }
                                             ]
                                          }
                """
            ),
            Arguments.of(
                MetricsQuery.Filter.builder()
                    .responseTimeRanges(
                        List.of(
                            MetricsQuery.Filter.ResponseTimeRange.builder().to(10L).build(),
                            MetricsQuery.Filter.ResponseTimeRange.builder().from(400L).to(500L).build()
                        )
                    )
                    .build(),
                """
                                         {
                                             "from": 0,
                                             "size": 20,
                                             "query": {
                                                 "bool": {
                                                     "must": [
                                                         {
                                                             "bool": {
                                                                "should": [
                                                                    {
                                                                         "range": {
                                                                             "response-time": {
                                                                                "lte": 10
                                                                             }
                                                                         }
                                                                    }, {
                                                                         "range": {
                                                                             "gateway-response-time-ms": {
                                                                                "lte": 10
                                                                             }
                                                                         }
                                                                    }, {
                                                                         "range": {
                                                                             "response-time": {
                                                                                "lte": 500,
                                                                                "gte": 400
                                                                             }
                                                                         }
                                                                    }, {
                                                                         "range": {
                                                                             "gateway-response-time-ms": {
                                                                                "lte": 500,
                                                                                "gte": 400
                                                                             }
                                                                         }
                                                                    }
                                                                ]
                                                             }
                                                         }
                                                     ]
                                                 }
                                             },
                                             "sort": [
                                                 { "@timestamp": { "order": "desc" } }
                                             ]
                                          }
                """
            )
        );
    }

    @Nested
    class ErrorKeysFilter {

        @Test
        void should_add_error_keys_terms_filter_when_error_keys_provided() {
            var query = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder()
                        .apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9"))
                        .errorKeys(Set.of("GATEWAY_CLIENT_CONNECTION_ERROR", "NO_ENDPOINT_FOUND"))
                        .build()
                )
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.ERROR_KEY)).isTrue();
        }

        @Test
        void should_not_add_error_keys_filter_when_error_keys_null() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).errorKeys(null).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.ERROR_KEY)).isFalse();
        }

        @Test
        void should_not_add_error_keys_filter_when_error_keys_empty() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).errorKeys(Set.of()).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.ERROR_KEY)).isFalse();
        }
    }

    @Nested
    class EntrypointIdsFilter {

        @Test
        void should_include_missing_entrypoint_fallback_when_entrypoint_ids_provided() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(MetricsQuery.Filter.builder().entrypointIds(Set.of("llm-proxy", "mcp-proxy")).build())
                    .build()
            );

            assertThatJson(result)
                .when(IGNORING_ARRAY_ORDER)
                .isEqualTo(
                    """
                    {
                        "from": 0,
                        "size": 20,
                        "query": {
                            "bool": {
                                "must": [
                                    {
                                        "bool": {
                                            "should": [
                                                {
                                                    "terms": {
                                                        "entrypoint-id": ["llm-proxy", "mcp-proxy"]
                                                    }
                                                },
                                                {
                                                    "bool": {
                                                        "must_not": {
                                                            "exists": {
                                                                "field": "entrypoint-id"
                                                            }
                                                        }
                                                    }
                                                }
                                            ],
                                            "minimum_should_match": 1
                                        }
                                    }
                                ]
                            }
                        },
                        "sort": [
                            { "@timestamp": { "order": "desc" } }
                        ]
                    }
                    """
                );
        }

        @Test
        void should_not_add_entrypoint_filter_when_entrypoint_ids_null() {
            var query = MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).entrypointIds(null).build())
                .build();

            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
            var mustClauses = result.getJsonObject("query").getJsonObject("bool").getJsonArray("must");
            assertThat(
                mustClauses
                    .stream()
                    .map(o -> (JsonObject) o)
                    .noneMatch(clause -> clause.toString().contains("entrypoint-id"))
            ).isTrue();
        }

        @Test
        void should_not_add_entrypoint_filter_when_entrypoint_ids_empty() {
            var query = MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).entrypointIds(Set.of()).build())
                .build();

            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
            var mustClauses = result.getJsonObject("query").getJsonObject("bool").getJsonArray("must");
            assertThat(
                mustClauses
                    .stream()
                    .map(o -> (JsonObject) o)
                    .noneMatch(clause -> clause.toString().contains("entrypoint-id"))
            ).isTrue();
        }
    }

    /** A module scoped by API kind, as analytics reads it: see {@code FilterAdapterTest.TrafficScopeFilter}. */
    @Nested
    class TrafficScopeFilter {

        @Test
        void should_select_the_calls_of_the_apis_in_scope_by_type_or_made_through_an_entrypoint_adding_a_kind() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(MetricsQuery.Filter.builder().trafficScope(new TrafficScope(Set.of("studio"), Set.of("mcp"))).build())
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo(
                    """
                    [{"bool":{"should":[
                        {"bool":{"should":[{"terms":{"api":["studio"]}},{"terms":{"api-id":["studio"]}}]}},
                        {"bool":{"should":[{"terms":{"entrypoint-id":["mcp"]}},{"terms":{"entrypoint-id.keyword":["mcp"]}}],"minimum_should_match":1}}
                    ],"minimum_should_match":1}}]
                    """
                );
        }

        @Test
        void should_select_only_the_entrypoint_calls_when_no_api_is_in_scope_by_type() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(MetricsQuery.Filter.builder().trafficScope(new TrafficScope(Set.of(), Set.of("mcp"))).build())
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo(
                    """
                    [{"bool":{"should":[{"terms":{"entrypoint-id":["mcp"]}},{"terms":{"entrypoint-id.keyword":["mcp"]}}],"minimum_should_match":1}}]
                    """
                );
        }
    }

    @Nested
    class EntrypointScopeFilter {

        @Test
        void should_exclude_the_scope_ids_on_the_field_and_its_keyword_sub_field() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .entrypointScope(MetricsQuery.Filter.EntrypointScope.excluding(List.of("sse", "edge")))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo(
                    """
                    [
                        {
                            "bool": {
                                "must_not": [
                                    { "terms": { "entrypoint-id": ["sse", "edge"] } },
                                    { "terms": { "entrypoint-id.keyword": ["sse", "edge"] } }
                                ]
                            }
                        }
                    ]
                    """
                );
        }

        @Test
        void should_select_exactly_the_given_entrypoints_without_the_field_missing_fallback() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .entrypointScope(MetricsQuery.Filter.EntrypointScope.exactly(List.of("mcp-studio")))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo(
                    """
                    [{"bool":{"should":[{"terms":{"entrypoint-id":["mcp-studio"]}},{"terms":{"entrypoint-id.keyword":["mcp-studio"]}}],"minimum_should_match":1}}]
                    """
                );
        }

        @Test
        void should_select_documents_without_an_entrypoint_for_the_synthetic_value() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .entrypointScope(MetricsQuery.Filter.EntrypointScope.exactly(List.of("(none)")))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo("[{ \"bool\": { \"must_not\": { \"exists\": { \"field\": \"entrypoint-id\" } } } }]");
        }

        @Test
        void should_let_the_scope_replace_the_legacy_ids_when_both_are_given() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .entrypointIds(Set.of("http-proxy"))
                            .entrypointScope(MetricsQuery.Filter.EntrypointScope.exactly(List.of("mcp")))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result)
                .node("query.bool.must")
                .isEqualTo(
                    """
                    [{"bool":{"should":[{"terms":{"entrypoint-id":["mcp"]}},{"terms":{"entrypoint-id.keyword":["mcp"]}}],"minimum_should_match":1}}]
                    """
                );
        }
    }

    @Nested
    class UsersFilter {

        @Test
        void should_add_a_terms_clause_on_the_user_field_when_users_provided() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).users(Set.of("idp-subject-42")).build())
                .build();

            var mustClauses = new JsonObject(SearchMetricsQueryAdapter.adapt(query))
                .getJsonObject("query")
                .getJsonObject("bool")
                .getJsonArray("must");

            assertThat(mustClauses).contains(
                new JsonObject().put("terms", new JsonObject().put("user", new JsonArray().add("idp-subject-42")))
            );
        }

        @Test
        void should_select_the_calls_without_a_user_for_the_no_end_user_key() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).users(Set.of(EndUser.NONE)).build())
                .build();

            var mustClauses = new JsonObject(SearchMetricsQueryAdapter.adapt(query))
                .getJsonObject("query")
                .getJsonObject("bool")
                .getJsonArray("must");

            assertThat(mustClauses).contains(
                new JsonObject(
                    "{\"bool\":{\"should\":[{\"bool\":{\"must_not\":{\"exists\":{\"field\":\"user\"}}}},{\"terms\":{\"user\":[\"" +
                        EndUser.NONE +
                        "\"]}}],\"minimum_should_match\":1}}"
                )
            );
        }

        @Test
        void should_not_add_a_user_clause_when_users_empty() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).users(Set.of()).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.USER.v4Metrics())).isFalse();
        }
    }

    @Nested
    class ApiProductIdsFilter {

        @Test
        void should_add_api_product_ids_terms_filter_when_provided() {
            var query = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder()
                        .apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9"))
                        .apiProductIds(Set.of("f5e6a5a0-1234-4b3a-9c1e-000000000001", "f5e6a5a0-1234-4b3a-9c1e-000000000002"))
                        .build()
                )
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.API_PRODUCT_ID.v4Metrics())).isTrue();
        }

        @Test
        void should_not_add_api_product_ids_filter_when_null() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).apiProductIds(null).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.API_PRODUCT_ID.v4Metrics())).isFalse();
        }

        @Test
        void should_not_add_api_product_ids_filter_when_empty() {
            var query = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder().apiIds(Set.of("f1608475-dd77-4603-a084-75dd775603e9")).apiProductIds(Set.of()).build()
                )
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.API_PRODUCT_ID.v4Metrics())).isFalse();
        }
    }

    @Nested
    class StatusRangesFilter {

        @Test
        void should_add_single_status_range_filter() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .statusRanges(List.of(MetricsQuery.Filter.StatusRange.builder().gte(200).lte(299).build()))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].range.status").isEqualTo("{\"gte\":200,\"lte\":299}");
        }

        @Test
        void should_add_open_lower_bound_status_range() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .statusRanges(List.of(MetricsQuery.Filter.StatusRange.builder().gte(500).build()))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].range.status").isEqualTo("{\"gte\":500}");
        }

        @Test
        void should_add_open_upper_bound_status_range() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .statusRanges(List.of(MetricsQuery.Filter.StatusRange.builder().lte(299).build()))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].range.status").isEqualTo("{\"lte\":299}");
        }

        @Test
        void should_add_multiple_status_ranges_as_bool_should() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .statusRanges(
                                List.of(
                                    MetricsQuery.Filter.StatusRange.builder().gte(200).lte(299).build(),
                                    MetricsQuery.Filter.StatusRange.builder().gte(400).lte(499).build()
                                )
                            )
                            .build()
                    )
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].bool.should").isArray().hasSize(2);
            assertThatJson(result).inPath("$.query.bool.must[0].bool.minimum_should_match").isEqualTo(1);
        }

        @Test
        void should_not_add_status_range_filter_when_null() {
            var query = MetricsQuery.builder()
                .page(1)
                .size(20)
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).statusRanges(null).build())
                .build();

            var result = SearchMetricsQueryAdapter.adapt(query);

            assertThatJson(result).node("query.bool.must").isArray().hasSize(1);
        }
    }

    @Nested
    class StatusCodeGroupsFilter {

        @Test
        void should_add_single_group_as_range_filter() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(MetricsQuery.Filter.builder().statusCodeGroups(Set.of("4XX")).build())
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].range.status").isEqualTo("{\"gte\":400,\"lte\":499}");
        }

        @Test
        void should_add_multiple_groups_as_bool_should() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(MetricsQuery.Filter.builder().statusCodeGroups(Set.of("2XX", "4XX")).build())
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must[0].bool.should").isArray().hasSize(2);
            assertThatJson(result).inPath("$.query.bool.must[0].bool.minimum_should_match").isEqualTo(1);
        }

        @Test
        void should_produce_separate_must_clauses_for_groups_and_ranges() {
            var result = SearchMetricsQueryAdapter.adapt(
                MetricsQuery.builder()
                    .page(1)
                    .size(20)
                    .filter(
                        MetricsQuery.Filter.builder()
                            .statusCodeGroups(Set.of("4XX"))
                            .statusRanges(List.of(MetricsQuery.Filter.StatusRange.builder().gte(450).build()))
                            .build()
                    )
                    .build()
            );

            assertThatJson(result).inPath("$.query.bool.must").isArray().hasSize(2);
        }
    }

    @Nested
    class LlmMcpFilters {

        @Test
        void should_add_llm_proxy_model_terms_filter() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().llmProxyModels(Set.of("gpt-4", "claude-3")).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.LLM_PROXY_MODEL.v4Metrics())).isTrue();
        }

        @Test
        void should_add_llm_proxy_provider_terms_filter() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().llmProxyProviders(Set.of("openai", "anthropic")).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.LLM_PROXY_PROVIDER.v4Metrics())).isTrue();
        }

        @Test
        void should_add_mcp_proxy_tool_terms_filter() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().mcpProxyTools(Set.of("tool-a")).build()).build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.MCP_PROXY_TOOL.v4Metrics())).isTrue();
        }

        @Test
        void should_add_mcp_proxy_resource_terms_filter() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().mcpProxyResources(Set.of("resource-a")).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.MCP_PROXY_RESOURCE.v4Metrics())).isTrue();
        }

        @Test
        void should_add_mcp_proxy_prompt_terms_filter() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().mcpProxyPrompts(Set.of("prompt-a")).build()).build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.MCP_PROXY_PROMPT.v4Metrics())).isTrue();
        }

        @Test
        void should_not_add_llm_model_filter_when_null() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().llmProxyModels(null).build()).build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.LLM_PROXY_MODEL.v4Metrics())).isFalse();
        }

        @Test
        void should_not_add_llm_model_filter_when_empty() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().llmProxyModels(Set.of()).build()).build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.LLM_PROXY_MODEL.v4Metrics())).isFalse();
        }
    }

    @Nested
    class NativeConnectionStatusFilter {

        private static final String FIELD = RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CONNECTION_STATUS;

        @Test
        void should_add_native_connection_status_terms_filter_on_additional_metrics() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativeConnectionStatuses(Set.of("CONNECTED", "SESSION_ERROR")).build())
                .build();

            assertThat(hasTermsOn(query, FIELD)).isTrue();
        }

        @Test
        void should_not_add_native_connection_status_filter_when_null_or_empty() {
            var nullQuery = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().nativeConnectionStatuses(null).build()).build();
            var emptyQuery = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativeConnectionStatuses(Set.of()).build())
                .build();

            assertThat(hasTermsOn(nullQuery, FIELD)).isFalse();
            assertThat(hasTermsOn(emptyQuery, FIELD)).isFalse();
        }
    }

    @Nested
    class NativeClientFilters {

        private static final String CLIENT_ID_FIELD = RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_ID;
        private static final String SOFTWARE_NAME_FIELD =
            RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_SOFTWARE_NAME;
        private static final String SOFTWARE_VERSION_FIELD =
            RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CLIENT_SOFTWARE_VERSION;
        private static final String PRINCIPAL_FIELD = "additional-metrics." + NativeApiMetricKeys.PRINCIPAL;

        @Test
        void should_add_kafka_client_id_terms_filter_on_additional_metrics() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativeClientIds(Set.of("rdkafka", "adminclient-1")).build())
                .build();

            assertThat(hasTermsOn(query, CLIENT_ID_FIELD)).isTrue();
        }

        @Test
        void should_add_kafka_client_software_name_terms_filter_on_additional_metrics() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativeClientSoftwareNames(Set.of("librdkafka")).build())
                .build();

            assertThat(hasTermsOn(query, SOFTWARE_NAME_FIELD)).isTrue();
        }

        @Test
        void should_add_kafka_client_software_version_terms_filter_on_additional_metrics() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativeClientSoftwareVersions(Set.of("1.8.2")).build())
                .build();

            assertThat(hasTermsOn(query, SOFTWARE_VERSION_FIELD)).isTrue();
        }

        @Test
        void should_add_kafka_principal_terms_filter_on_additional_metrics() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().nativePrincipals(Set.of("orders-service")).build())
                .build();

            assertThat(hasTermsOn(query, PRINCIPAL_FIELD)).isTrue();
        }

        @Test
        void should_not_add_a_kafka_principal_filter_when_null_or_empty() {
            var nullQuery = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().nativePrincipals(null).build()).build();
            var emptyQuery = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().nativePrincipals(Set.of()).build()).build();

            assertThat(hasTermsOn(nullQuery, PRINCIPAL_FIELD)).isFalse();
            assertThat(hasTermsOn(emptyQuery, PRINCIPAL_FIELD)).isFalse();
        }

        @Test
        void should_not_add_native_client_filters_when_null_or_empty() {
            var nullQuery = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder()
                        .nativeClientIds(null)
                        .nativeClientSoftwareNames(null)
                        .nativeClientSoftwareVersions(null)
                        .build()
                )
                .build();
            var emptyQuery = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder()
                        .nativeClientIds(Set.of())
                        .nativeClientSoftwareNames(Set.of())
                        .nativeClientSoftwareVersions(Set.of())
                        .build()
                )
                .build();

            assertThat(hasTermsOn(nullQuery, CLIENT_ID_FIELD)).isFalse();
            assertThat(hasTermsOn(nullQuery, SOFTWARE_NAME_FIELD)).isFalse();
            assertThat(hasTermsOn(nullQuery, SOFTWARE_VERSION_FIELD)).isFalse();
            assertThat(hasTermsOn(emptyQuery, CLIENT_ID_FIELD)).isFalse();
            assertThat(hasTermsOn(emptyQuery, SOFTWARE_NAME_FIELD)).isFalse();
            assertThat(hasTermsOn(emptyQuery, SOFTWARE_VERSION_FIELD)).isFalse();
        }
    }

    @Nested
    class FailureOriginFilter {

        private static final String STATUS_FIELD =
            RequestV2MetricsV4Fields.ADDITIONAL_METRICS + "." + NativeApiMetricKeys.CONNECTION_STATUS;

        @Test
        void should_translate_none_to_no_error_and_no_internal_status() {
            var predicate = singleOriginPredicate("NONE");

            var mustNot = predicate.getJsonObject("bool").getJsonArray("must_not");
            assertThat(mustNot).isNotNull();
            assertThat(mustNot.encode()).contains("\"exists\"").contains(STATUS_FIELD);
        }

        @Test
        void should_translate_client_to_gateway_with_client_keys_and_connection_phase_fallback() {
            var predicate = singleOriginPredicate("CLIENT_TO_GATEWAY");

            var encoded = predicate.encode();
            assertThat(encoded).contains("SASL_AUTHENTICATION_FAILED").contains("CONNECTION_ERROR").contains("DOWNSTREAM");
            // the fallback branch must exclude broker-side and internal classifications
            assertThat(encoded).contains("UNKNOWN_SERVER_ERROR").contains("BROKER_");
        }

        @Test
        void should_translate_gateway_to_broker_with_prefixes_and_explicit_upstream_side() {
            var predicate = singleOriginPredicate("GATEWAY_TO_BROKER");

            var encoded = predicate.encode();
            assertThat(encoded).contains("\"prefix\"").contains("COORDINATOR_").contains("GROUP_");
            assertThat(encoded).contains(NativeApiMetricKeys.FAILURE_SIDE).contains("UPSTREAM");
        }

        @Test
        void should_translate_unknown_to_undecidable_without_explicit_side() {
            var predicate = singleOriginPredicate("UNKNOWN");

            var mustNot = predicate.getJsonObject("bool").getJsonArray("must_not").encode();
            assertThat(mustNot)
                .contains(NativeApiMetricKeys.FAILURE_SIDE)
                .contains("SASL_AUTHENTICATION_FAILED")
                .contains("UNKNOWN_SERVER_ERROR")
                .contains("CONNECTION_ERROR");
        }

        @Test
        void should_translate_gateway_internal_with_keyless_internal_status_branch() {
            var predicate = singleOriginPredicate("GATEWAY_INTERNAL");

            var encoded = predicate.encode();
            assertThat(encoded).contains("UNKNOWN_SERVER_ERROR").contains("INTERNAL_ERROR");
        }

        @Test
        void should_scope_the_failure_origin_clause_to_native_documents() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().failureOrigins(Set.of("NONE")).build()).build();

            var clause = mustClauses(query).getJsonObject(0).getJsonObject("bool");
            assertThat(clause.getJsonArray("must").encode()).contains(STATUS_FIELD).contains("\"exists\"");
        }

        @Test
        void should_let_unrecognized_failure_sides_fall_back_to_the_heuristic() {
            var predicate = singleOriginPredicate("GATEWAY_TO_BROKER");

            // the heuristic branch excludes only the KNOWN side values (terms), not any exists —
            // a future side value must not make rows unfilterable
            var heuristicBranch = predicate.getJsonObject("bool").getJsonArray("should").getJsonObject(1);
            var mustNot = heuristicBranch.getJsonObject("bool").getJsonArray("must_not").encode();
            assertThat(mustNot).contains("\"terms\"").contains("DOWNSTREAM").doesNotContain("\"exists\"");
        }

        @Test
        void should_or_multiple_requested_origins() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().failureOrigins(Set.of("NONE", "GATEWAY_INTERNAL")).build())
                .build();

            var must = mustClauses(query);
            assertThat(must).hasSize(1);
            assertThat(must.getJsonObject(0).getJsonObject("bool").getJsonArray("should")).hasSize(2);
        }

        @Test
        void should_ignore_unknown_origin_values_and_empty_sets() {
            var unknown = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().failureOrigins(Set.of("BOGUS")).build()).build();
            var empty = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().failureOrigins(Set.of()).build()).build();

            assertThat(new JsonObject(SearchMetricsQueryAdapter.adapt(unknown)).getJsonObject("query")).isNull();
            assertThat(new JsonObject(SearchMetricsQueryAdapter.adapt(empty)).getJsonObject("query")).isNull();
        }

        private JsonObject singleOriginPredicate(String origin) {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().failureOrigins(Set.of(origin)).build()).build();
            var must = mustClauses(query);
            assertThat(must).hasSize(1);
            var should = must.getJsonObject(0).getJsonObject("bool").getJsonArray("should");
            assertThat(should).hasSize(1);
            return should.getJsonObject(0);
        }

        private JsonArray mustClauses(MetricsQuery query) {
            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
            return result.getJsonObject("query").getJsonObject("bool").getJsonArray("must");
        }
    }

    @Nested
    class TenantsFilter {

        @Test
        void should_add_tenants_terms_filter_when_provided() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).tenants(Set.of("tenant-a", "tenant-b")).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.TENANT)).isTrue();
        }

        /**
         * The gateway writes {@code tenant} under the same name in both indexes, so — unlike the api or plan
         * ids — the clause must not be split into a v2/v4 should.
         */
        @Test
        void should_query_the_tenant_field_directly_for_both_indexes() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().tenants(Set.of("tenant-a")).build()).build();

            var mustClauses = new JsonObject(SearchMetricsQueryAdapter.adapt(query))
                .getJsonObject("query")
                .getJsonObject("bool")
                .getJsonArray("must");

            assertThat(mustClauses).hasSize(1);
            assertThat(mustClauses.getJsonObject(0)).isEqualTo(
                JsonObject.of("terms", JsonObject.of(RequestV2MetricsV4Fields.TENANT, JsonArray.of("tenant-a")))
            );
        }

        @Test
        void should_not_add_tenants_filter_when_null() {
            var query = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).tenants(null).build()).build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.TENANT)).isFalse();
        }

        @Test
        void should_not_add_tenants_filter_when_empty() {
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).tenants(Set.of()).build())
                .build();

            assertThat(hasTermsOn(query, RequestV2MetricsV4Fields.TENANT)).isFalse();
        }
    }

    @Nested
    class AdditionalMetricsFilter {

        private static final AdditionalMetricField TIER = new AdditionalMetricField(ValueType.KEYWORD, "keyword_fraud-check_tier");
        private static final AdditionalMetricField FAILOVERS = new AdditionalMetricField(ValueType.LONG, "long_failover_count");
        private static final AdditionalMetricField RETRIES = new AdditionalMetricField(ValueType.INT, "int_retry_count");
        private static final AdditionalMetricField SCORE = new AdditionalMetricField(ValueType.DOUBLE, "double_fraud-check_score");
        private static final AdditionalMetricField FLAGGED = new AdditionalMetricField(ValueType.BOOL, "bool_fraud-check_flagged");

        @Test
        void should_match_a_keyword_value_with_a_term() {
            var clauses = mustClausesOf(condition(TIER, Operator.EQ, "high"));

            assertThat(clauses).containsExactly(
                JsonObject.of("term", JsonObject.of("additional-metrics.keyword_fraud-check_tier", "high"))
            );
        }

        @Test
        void should_match_any_of_several_keyword_values_with_terms() {
            var clauses = mustClausesOf(condition(TIER, Operator.IN, "high", "medium"));

            assertThat(clauses).containsExactly(
                JsonObject.of("terms", JsonObject.of("additional-metrics.keyword_fraud-check_tier", JsonArray.of("high", "medium")))
            );
        }

        @Test
        void should_match_a_whole_number_with_a_term_on_its_numeric_value() {
            var clauses = mustClausesOf(condition(FAILOVERS, Operator.EQ, "2"));

            assertThat(clauses).containsExactly(JsonObject.of("term", JsonObject.of("additional-metrics.long_failover_count", 2L)));
        }

        @Test
        void should_read_a_lower_bound_alone_as_an_open_range() {
            var clauses = mustClausesOf(condition(FAILOVERS, Operator.GTE, "1"));

            assertThat(clauses).containsExactly(
                JsonObject.of("range", JsonObject.of("additional-metrics.long_failover_count", JsonObject.of("gte", 1L)))
            );
        }

        @Test
        void should_merge_both_bounds_of_a_field_into_one_range() {
            var clauses = mustClausesOf(condition(RETRIES, Operator.GTE, "1"), condition(RETRIES, Operator.LTE, "5"));

            assertThat(clauses).containsExactly(
                JsonObject.of("range", JsonObject.of("additional-metrics.int_retry_count", JsonObject.of("gte", 1L, "lte", 5L)))
            );
        }

        @Test
        void should_read_a_number_trimmed_as_the_validator_does() {
            var clauses = mustClausesOf(
                condition(FAILOVERS, Operator.GTE, " 1"),
                condition(RETRIES, Operator.EQ, "3 "),
                condition(SCORE, Operator.LTE, " 0.5 ")
            );

            assertThat(clauses).containsExactlyInAnyOrder(
                JsonObject.of("term", JsonObject.of("additional-metrics.int_retry_count", 3L)),
                JsonObject.of("range", JsonObject.of("additional-metrics.long_failover_count", JsonObject.of("gte", 1L))),
                JsonObject.of("range", JsonObject.of("additional-metrics.double_fraud-check_score", JsonObject.of("lte", 0.5d)))
            );
        }

        @Test
        void should_match_a_keyword_value_as_written() {
            var clauses = mustClausesOf(condition(TIER, Operator.IN, " high", "low "));

            assertThat(clauses).containsExactly(
                JsonObject.of("terms", JsonObject.of("additional-metrics.keyword_fraud-check_tier", JsonArray.of(" high", "low ")))
            );
        }

        @Test
        void should_keep_the_decimals_of_a_double_field() {
            var clauses = mustClausesOf(condition(SCORE, Operator.LTE, "0.75"));

            assertThat(clauses).containsExactly(
                JsonObject.of("range", JsonObject.of("additional-metrics.double_fraud-check_score", JsonObject.of("lte", 0.75d)))
            );
        }

        @Test
        void should_match_a_boolean_field_on_its_boolean_value() {
            var clauses = mustClausesOf(condition(FLAGGED, Operator.EQ, "true"));

            assertThat(clauses).containsExactly(JsonObject.of("term", JsonObject.of("additional-metrics.bool_fraud-check_flagged", true)));
        }

        @Test
        void should_and_every_field_next_to_the_built_in_filters() {
            var query = MetricsQuery.builder()
                .filter(
                    MetricsQuery.Filter.builder()
                        .apiIds(Set.of("api-1"))
                        .statuses(Set.of(200))
                        .additionalMetrics(List.of(condition(TIER, Operator.EQ, "high"), condition(FAILOVERS, Operator.GTE, "1")))
                        .build()
                )
                .build();

            var clauses = mustClausesOf(query);

            assertThat(clauses).contains(
                JsonObject.of("terms", JsonObject.of(RequestV2MetricsV4Fields.STATUS, JsonArray.of(200))),
                JsonObject.of("term", JsonObject.of("additional-metrics.keyword_fraud-check_tier", "high")),
                JsonObject.of("range", JsonObject.of("additional-metrics.long_failover_count", JsonObject.of("gte", 1L)))
            );
            assertThat(clauses).hasSize(4);
        }

        @Test
        void should_refuse_a_condition_on_a_field_indexed_as_text() {
            var text = new AdditionalMetricField(ValueType.STRING, "string_fraud-check_reason");
            var query = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().additionalMetrics(List.of(condition(text, Operator.EQ, "velocity"))).build())
                .build();

            assertThatThrownBy(() -> SearchMetricsQueryAdapter.adapt(query))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("additional-metrics.string_fraud-check_reason");
        }

        @Test
        void should_add_no_clause_without_conditions() {
            var withNone = MetricsQuery.builder().filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).build()).build();
            var withEmpty = MetricsQuery.builder()
                .filter(MetricsQuery.Filter.builder().apiIds(Set.of("api-1")).additionalMetrics(List.of()).build())
                .build();

            assertThat(mustClausesOf(withEmpty)).isEqualTo(mustClausesOf(withNone)).hasSize(1);
        }

        private static AdditionalMetricCondition condition(AdditionalMetricField field, Operator operator, String... values) {
            return new AdditionalMetricCondition(field, operator, List.of(values));
        }

        private List<JsonObject> mustClausesOf(AdditionalMetricCondition... conditions) {
            return mustClausesOf(
                MetricsQuery.builder().filter(MetricsQuery.Filter.builder().additionalMetrics(List.of(conditions)).build()).build()
            );
        }

        private List<JsonObject> mustClausesOf(MetricsQuery query) {
            var result = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
            return result.getJsonObject("query").getJsonObject("bool").getJsonArray("must").stream().map(JsonObject.class::cast).toList();
        }
    }

    private boolean hasTermsOn(MetricsQuery query, String field) {
        var result = new JsonObject(SearchMetricsQueryAdapter.adapt(query));
        var queryNode = result.getJsonObject("query");
        if (queryNode == null || queryNode.getJsonObject("bool") == null) {
            return false;
        }
        var mustClauses = queryNode.getJsonObject("bool").getJsonArray("must");
        if (mustClauses == null) {
            return false;
        }
        return mustClauses
            .stream()
            .map(o -> (JsonObject) o)
            .anyMatch(clause -> clause.containsKey("terms") && clause.getJsonObject("terms").containsKey(field));
    }
}
