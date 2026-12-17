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
package io.gravitee.gateway.reactive.reactor.processor;

import io.gravitee.gateway.env.GatewayConfiguration;
import io.gravitee.gateway.reactive.core.processor.ProcessorChain;
import io.gravitee.gateway.reactive.core.tls.TlsCaptureRegistry;
import io.gravitee.gateway.reactive.reactor.processor.metrics.MetricsProcessor;
import io.gravitee.gateway.reactive.reactor.processor.reporter.ReporterProcessor;
import io.gravitee.gateway.reactive.reactor.processor.responsetime.ResponseTimeProcessor;
import io.gravitee.gateway.report.ReporterService;
import java.util.List;

/**
 * Lightweight platform processor chain factory for TCP proxy connections.
 * Initializes connection metrics (including inbound TLS telemetry) before dispatching
 * and reports them (including outbound TLS telemetry) when the connection completes.
 */
public class TcpPlatformProcessorChainFactory {

    private final ProcessorChain preProcessorChain;
    private final ProcessorChain postProcessorChain;

    public TcpPlatformProcessorChainFactory(
        GatewayConfiguration gatewayConfiguration,
        ReporterService reporterService,
        TlsCaptureRegistry tlsCaptureRegistry
    ) {
        final TlsCaptureRegistry effectiveRegistry = tlsCaptureRegistry != null ? tlsCaptureRegistry : TlsCaptureRegistry.disabled();
        this.preProcessorChain = new ProcessorChain(
            "pre-platform-tcp",
            List.of(new MetricsProcessor(gatewayConfiguration, false, effectiveRegistry))
        );
        this.postProcessorChain = new ProcessorChain(
            "post-platform-tcp",
            List.of(new ResponseTimeProcessor(), new ReporterProcessor(reporterService))
        );
    }

    public ProcessorChain preProcessorChain() {
        return preProcessorChain;
    }

    public ProcessorChain postProcessorChain() {
        return postProcessorChain;
    }
}
