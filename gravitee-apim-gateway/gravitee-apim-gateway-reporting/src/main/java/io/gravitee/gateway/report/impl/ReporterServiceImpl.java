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

import io.gravitee.gateway.report.ReporterService;
import io.gravitee.reporter.api.Reportable;
import io.gravitee.reporter.api.common.Request;
import io.gravitee.reporter.api.http.Metrics;
import io.gravitee.reporter.api.log.Log;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
public class ReporterServiceImpl implements ReporterService {

    private final io.gravitee.node.reporter.ReporterService reporterService;
    private final QueryParameterMasker apiKeyMasker;

    public ReporterServiceImpl(io.gravitee.node.reporter.ReporterService reporterService, QueryParameterMasker apiKeyMasker) {
        this.reporterService = reporterService;
        this.apiKeyMasker = apiKeyMasker;
    }

    @Override
    public void report(Reportable reportable) {
        maskApiKey(reportable);
        reporterService.report(reportable);
    }

    private void maskApiKey(Reportable reportable) {
        switch (reportable) {
            case Metrics metrics -> {
                metrics.setUri(apiKeyMasker.mask(metrics.getUri()));
                metrics.setEndpoint(apiKeyMasker.mask(metrics.getEndpoint()));
                maskApiKey(metrics.getLog());
            }
            case Log log -> {
                maskApiKey(log.getClientRequest());
                maskApiKey(log.getProxyRequest());
            }
            case io.gravitee.reporter.api.v4.metric.Metrics metrics -> {
                metrics.setUri(apiKeyMasker.mask(metrics.getUri()));
                metrics.setEndpoint(apiKeyMasker.mask(metrics.getEndpoint()));
                maskApiKey(metrics.getLog());
            }
            case io.gravitee.reporter.api.v4.log.Log log -> {
                maskApiKey(log.getEntrypointRequest());
                maskApiKey(log.getEndpointRequest());
            }
            case null, default -> {
                // carries no request URI
            }
        }
    }

    private void maskApiKey(Request request) {
        if (request != null) {
            request.setUri(apiKeyMasker.mask(request.getUri()));
        }
    }
}
