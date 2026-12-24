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
package io.gravitee.repository.elasticsearch.v4.analytics.adapter;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.common.http.HttpMethod;
import io.gravitee.elasticsearch.model.SearchResponse;
import io.gravitee.repository.elasticsearch.AbstractAdapterTest;
import io.gravitee.repository.log.v4.model.analytics.ApiMetricsDetail;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class FindApiMetricsDetailResponseAdapterTest extends AbstractAdapterTest {

    @Nested
    class AdaptFirst {

        @Test
        void should_return_empty_when_no_hit() {
            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(new SearchResponse());
            assertThat(result).isEmpty();
        }

        @Test
        void should_build_api_metrics_detail() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics.json");
            final Optional<ApiMetricsDetail> apiMetricsDetail = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse);

            assertThat(apiMetricsDetail).isEqualTo(
                Optional.of(
                    ApiMetricsDetail.builder()
                        .timestamp("2025-08-01T17:29:20.385+02:00")
                        .apiId("2ebe3deb-1859-4d5b-be3d-eb1859dd5b16")
                        .requestId("39107cc9-b8bf-4f16-907c-c9b8bf8f16fb")
                        .transactionId("39107cc9-b8bf-4f16-907c-c9b8bf8f16fb")
                        .host("localhost:8082")
                        .applicationId("1")
                        .planId("ccefeab8-2f7c-45dc-afea-b82f7c75dc1a")
                        .subscriptionId("0:0:0:0:0:0:0:1")
                        .gateway("b504bb7b-8b6e-426f-84bb-7b8b6e626f3f")
                        .status(202)
                        .uri("/v4/echo")
                        .requestContentLength(0L)
                        .responseContentLength(276L)
                        .remoteAddress("0:0:0:0:0:0:0:1")
                        .gatewayLatency(3L)
                        .gatewayResponseTime(19L)
                        .endpointResponseTime(16L)
                        .method(HttpMethod.GET)
                        .endpoint("https://api.gravitee.io/echo")
                        .entrypointId("http-proxy")
                        .warnings(List.of())
                        .securityType("JWT")
                        .securityToken("oauth-client-1")
                        .customMetrics(Map.of("foo", "bar"))
                        .build()
                )
            );
        }

        @Test
        void should_read_the_api_product_of_a_request_that_went_through_one() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-api-product.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getApiProductId()).isEqualTo("f5e6a5a0-1234-4b3a-9c1e-aabbccddeeff");
        }

        @Test
        void should_read_the_end_user_the_plan_reported() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-user.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getUser()).isEqualTo("idp-subject-42");
        }

        @Test
        void should_map_the_trace_id_when_the_document_carries_one() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-trace.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getTraceId()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        }

        @Test
        void should_leave_the_trace_id_null_when_tracing_was_disabled() {
            // The gateway writes trace-id only when a real tracer is in play, so most documents omit it.
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getTraceId()).isNull();
        }

        @Test
        void should_leave_the_security_credential_null_when_the_document_omits_the_fields() {
            // security-type / security-token sit at the document root, not in additional-metrics, so they are
            // read explicitly — and read the same way on a v2 document, which uses the identical field names
            // (LogBuilder). This fixture carries neither, which is what a key-less plan produces; the test
            // proves the adapter yields null rather than anything about why the fields are absent.
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v2-metrics.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getSecurityType()).isNull();
            assertThat(result.getSecurityToken()).isNull();
        }

        @Test
        void should_build_api_metrics_detail_from_v2_source() {
            final String v2RequestId = "c6b1a2e3-4d5f-6a7b-8c9d-0e1f2a3b4c5d";
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v2-metrics.json", v2RequestId);
            final Optional<ApiMetricsDetail> apiMetricsDetail = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse);

            assertThat(apiMetricsDetail).isEqualTo(
                Optional.of(
                    ApiMetricsDetail.builder()
                        .timestamp("2025-07-15T10:00:00.000+02:00")
                        .apiId("f1608475-dd77-4603-a084-75dd77d60350")
                        .requestId(v2RequestId)
                        .transactionId("c6b1a2e3-4d5f-6a7b-8c9d-0e1f2a3b4c5d")
                        .host("localhost:8082")
                        .applicationId("1")
                        .planId("a1b2c3d4-5e6f-7a8b-9c0d-e1f2a3b4c5d6")
                        .gateway("gw-node-1")
                        .status(200)
                        .uri("/v2/echo")
                        .requestContentLength(0L)
                        .responseContentLength(140L)
                        .remoteAddress("127.0.0.1")
                        .gatewayLatency(5L)
                        .gatewayResponseTime(42L)
                        .endpointResponseTime(37L)
                        .method(HttpMethod.GET)
                        .endpoint("https://api.gravitee.io/echo")
                        .warnings(List.of())
                        .build()
                )
            );
        }

        @Test
        void should_read_the_tenant_and_leave_an_absent_content_length_null() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-tenant-without-content-length.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getTenant()).isEqualTo("europe");
            assertThat(result.getRequestContentLength()).isNull();
            assertThat(result.getResponseContentLength()).isNull();
        }

        @Test
        void should_leave_the_tenant_and_the_content_lengths_null_when_the_document_stores_null() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-null-tenant-and-content-length.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getTenant()).isNull();
            assertThat(result.getRequestContentLength()).isNull();
            assertThat(result.getResponseContentLength()).isNull();
        }

        @Test
        void should_read_the_custom_metrics_apart_from_the_additional_metrics() {
            final SearchResponse searchResponse = buildSearchHit("api-proxy-v4-metrics-with-custom-and-additional-metrics.json");

            var result = FindApiMetricsDetailResponseAdapter.adaptFirst(searchResponse).orElseThrow();

            assertThat(result.getCustomMetrics()).containsExactlyInAnyOrderEntriesOf(
                Map.of("customer.tier", "gold", "order.channel", "web")
            );
            assertThat(result.getAdditionalMetrics()).containsOnlyKeys("keyword_fraud-check_tier", "long_failover_count");
        }
    }
}
