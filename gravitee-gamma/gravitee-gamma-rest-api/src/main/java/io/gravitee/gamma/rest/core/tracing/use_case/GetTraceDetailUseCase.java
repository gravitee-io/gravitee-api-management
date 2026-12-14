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
package io.gravitee.gamma.rest.core.tracing.use_case;

import io.gravitee.apim.core.UseCase;
import io.gravitee.gamma.rest.core.tracing.TraceScopeFilters;
import io.gravitee.gamma.rest.core.tracing.domain_service.AssembleTraceDetailDomainService;
import io.gravitee.gamma.rest.core.tracing.model.Span;
import io.gravitee.gamma.rest.core.tracing.model.TraceDetail;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.OtelLogPort;
import io.gravitee.gamma.rest.core.tracing.port.service_provider.TracingPort;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.AllArgsConstructor;

/**
 * Fetches a trace's spans from the tracing repository, fetches its OTel log records from the log
 * repository, then stitches events / payload logs onto the matching spans by {@code spanId}. Returns
 * an empty Optional if the trace doesn't exist (or the env-scope rejected it).
 *
 * @author GraviteeSource Team
 */
@UseCase
@AllArgsConstructor
public class GetTraceDetailUseCase {

    private final TracingPort tracingPort;
    private final OtelLogPort otelLogPort;
    private final AssembleTraceDetailDomainService assembleTraceDetail;

    public record Input(
        String organizationId,
        String environmentId,
        // Required — same reasoning as SearchTracesUseCase.Input.apiId. Also defends against trace-id
        // guessing: a user with access to API A can't fetch trace details from API B by knowing its id,
        // because the resource-attribute filter on gravitee.api.id rejects spans from the other API
        // server-side (the endpoint returns 404, collapsing "doesn't exist" and "wrong scope").
        String apiId,
        String traceId
    ) {}

    public record Output(Optional<TraceDetail> trace) {}

    public Output execute(Input input) {
        // Same scope envelope (env + api) goes to both signals, but each port interprets it
        // differently — the per-API tracer emits Gravitee attributes on the OTel resource, while
        // gravitee-reporter-otel stamps them on each log record's attributes map (only
        // gravitee.org.id is on the per-org Logger's resource).
        Map<String, String> traceResourceFilters = TraceScopeFilters.forApi(input.environmentId, input.apiId);
        Map<String, String> logAttributeFilters = TraceScopeFilters.forApi(input.environmentId, input.apiId);

        Optional<List<Span>> spansOpt = tracingPort.getTraceSpans(
            input.organizationId,
            input.environmentId,
            input.traceId,
            traceResourceFilters
        );
        if (spansOpt.isEmpty()) {
            return new Output(Optional.empty());
        }
        OtelLogPort.TraceLogs logs = otelLogPort.findLogs(input.organizationId, input.environmentId, input.traceId, logAttributeFilters);
        return new Output(Optional.of(assembleTraceDetail.assemble(input.traceId, spansOpt.get(), logs)));
    }
}
