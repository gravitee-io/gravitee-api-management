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
package io.gravitee.gateway.report.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

import io.gravitee.node.reporter.ReporterService;
import io.gravitee.reporter.api.Reportable;
import io.gravitee.reporter.api.common.Request;
import io.gravitee.reporter.api.http.Metrics;
import io.gravitee.reporter.api.log.Log;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
class ReporterServiceImplTest {

    private static final String URI = "/api?api-key=secret&other=1";
    private static final String MASKED_URI = "/api?api-key=***&other=1";
    private static final String ENDPOINT = "http://backend:8080/endpoint?api-key=secret&other=1";
    private static final String MASKED_ENDPOINT = "http://backend:8080/endpoint?api-key=***&other=1";

    @Mock
    private ReporterService nodeReporterService;

    private ReporterServiceImpl reporterService;

    @BeforeEach
    void setUp() {
        reporterService = new ReporterServiceImpl(nodeReporterService, new QueryParameterMasker("api-key"));
    }

    @Test
    void should_mask_the_uri_of_v2_metrics_and_of_their_log() {
        Metrics metrics = Metrics.on(0).build();
        metrics.setUri(URI);
        Log log = new Log(0);
        log.setClientRequest(request(URI));
        metrics.setLog(log);

        reporterService.report(metrics);

        assertThat(metrics.getUri()).isEqualTo(MASKED_URI);
        assertThat(log.getClientRequest().getUri()).isEqualTo(MASKED_URI);
        verify(nodeReporterService).report(metrics);
    }

    @Test
    void should_mask_the_client_request_uri_of_a_v2_log() {
        Log log = new Log(0);
        log.setClientRequest(request(URI));

        reporterService.report(log);

        assertThat(log.getClientRequest().getUri()).isEqualTo(MASKED_URI);
        verify(nodeReporterService).report(log);
    }

    @Test
    void should_mask_the_uri_of_v4_metrics_and_of_their_log() {
        io.gravitee.reporter.api.v4.log.Log log = io.gravitee.reporter.api.v4.log.Log.builder().entrypointRequest(request(URI)).build();
        io.gravitee.reporter.api.v4.metric.Metrics metrics = io.gravitee.reporter.api.v4.metric.Metrics.builder().uri(URI).log(log).build();

        reporterService.report(metrics);

        assertThat(metrics.getUri()).isEqualTo(MASKED_URI);
        assertThat(log.getEntrypointRequest().getUri()).isEqualTo(MASKED_URI);
        verify(nodeReporterService).report(metrics);
    }

    @Test
    void should_mask_the_entrypoint_request_uri_of_a_v4_log() {
        io.gravitee.reporter.api.v4.log.Log log = io.gravitee.reporter.api.v4.log.Log.builder().entrypointRequest(request(URI)).build();

        reporterService.report(log);

        assertThat(log.getEntrypointRequest().getUri()).isEqualTo(MASKED_URI);
        verify(nodeReporterService).report(log);
    }

    @Test
    void should_mask_the_endpoint_of_v2_metrics_and_the_proxy_request_uri_of_their_log() {
        Metrics metrics = Metrics.on(0).build();
        metrics.setEndpoint(ENDPOINT);
        Log log = new Log(0);
        log.setProxyRequest(request(ENDPOINT));
        metrics.setLog(log);

        reporterService.report(metrics);

        assertThat(metrics.getEndpoint()).isEqualTo(MASKED_ENDPOINT);
        assertThat(log.getProxyRequest().getUri()).isEqualTo(MASKED_ENDPOINT);
        verify(nodeReporterService).report(metrics);
    }

    @Test
    void should_mask_the_endpoint_of_v4_metrics_and_the_endpoint_request_uri_of_their_log() {
        io.gravitee.reporter.api.v4.log.Log log = io.gravitee.reporter.api.v4.log.Log.builder().endpointRequest(request(ENDPOINT)).build();
        io.gravitee.reporter.api.v4.metric.Metrics metrics = io.gravitee.reporter.api.v4.metric.Metrics.builder()
            .endpoint(ENDPOINT)
            .log(log)
            .build();

        reporterService.report(metrics);

        assertThat(metrics.getEndpoint()).isEqualTo(MASKED_ENDPOINT);
        assertThat(log.getEndpointRequest().getUri()).isEqualTo(MASKED_ENDPOINT);
        verify(nodeReporterService).report(metrics);
    }

    @Test
    void should_report_metrics_and_logs_without_uri() {
        Metrics metrics = Metrics.on(0).build();
        metrics.setLog(new Log(0));
        io.gravitee.reporter.api.v4.log.Log log = io.gravitee.reporter.api.v4.log.Log.builder().build();

        reporterService.report(metrics);
        reporterService.report(log);

        assertThat(metrics.getUri()).isNull();
        verify(nodeReporterService).report(metrics);
        verify(nodeReporterService).report(log);
    }

    @Test
    void should_report_other_reportables_untouched() {
        Reportable reportable = Instant::now;

        reporterService.report(reportable);

        verify(nodeReporterService).report(reportable);
    }

    private static Request request(String uri) {
        Request request = new Request();
        request.setUri(uri);
        return request;
    }
}
