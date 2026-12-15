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
package io.gravitee.gateway.reactive.http.vertx;

import io.gravitee.gateway.reactive.api.ExecutionFailure;
import io.gravitee.gateway.reactive.api.context.InternalContextAttributes;
import io.gravitee.gateway.reactive.api.context.base.BaseExecutionContext;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseExecutionContext;
import io.gravitee.gateway.reactive.core.context.ComponentScope;
import io.gravitee.gateway.reactive.core.context.diagnostic.DiagnosticReportHelper;
import io.gravitee.reporter.api.v4.metric.Diagnostic;
import io.gravitee.reporter.api.v4.metric.Metrics;

/**
 * Records a failure that happened while the response was being written onto the in-flight request {@link Metrics}.
 * Such failures are absorbed when the response ends, so they never reach the error processors that normally record
 * them. Goes through {@link DiagnosticReportHelper} — the same path {@code AbstractExecutionContext.interruptWith}
 * uses — so the {@link Diagnostic} is <b>component-attributed</b> via {@link ComponentScope}.
 * <p>
 * The coarse phase-based fallbacks in {@code HttpProxyEndpointConnector} / {@code InvokerAdapter} deliberately set
 * only the flat {@code errorKey}/{@code errorMessage} (they run on the dispose path, where the plugin module has no
 * access to this helper and the component scope is already unwinding); the {@code ReporterProcessor} backfills a
 * Diagnostic from those flat fields at report time, so every key still ends up as a Diagnostic — just with an
 * "Unknown component" rather than the precise attribution this class gives.
 */
final class ResponseFailureRecorder {

    private ResponseFailureRecorder() {}

    /**
     * @return {@code false} when nothing was recorded: no metrics yet, the request already completed, or a more
     * specific failure was already recorded (first-tagger wins).
     */
    static boolean record(HttpBaseExecutionContext ctx, ExecutionFailure failure) {
        Metrics metrics = ctx.metrics();
        if (metrics == null) {
            // MetricsProcessor hasn't run yet (extremely early abort) — nothing to decorate.
            return false;
        }
        if (metrics.isRequestEnded()) {
            // The request already completed and was reported (e.g. a kept-alive connection dying between requests):
            // never rewrite the metrics of a finished request.
            return false;
        }
        if (metrics.getFailure() != null || metrics.getErrorKey() != null) {
            // A more specific classifier (e.g. the upstream connector) or another handler already set it.
            return false;
        }
        ComponentScope.ComponentEntry component = ComponentScope.peek((BaseExecutionContext) ctx);
        Diagnostic diagnostic = DiagnosticReportHelper.fromExecutionFailure(
            component,
            metrics.getErrorKey(),
            metrics.getErrorMessage(),
            failure
        );
        metrics.setFailure(diagnostic);
        // Legacy flat fields kept in sync so dashboards reading error-key/error-message still work.
        metrics.setErrorKey(diagnostic.getKey());
        metrics.setErrorMessage(diagnostic.getMessage());
        if (failure.cause() != null) {
            // The failure is absorbed rather than failing the request chain, so it reaches no doOnError and the
            // dispatcher would close the root span on the response code alone - a 200 for a stream that never
            // completed. Stashing the cause where the dispatcher already looks records it as the exception it was,
            // with the exception event and error.type an APM breaks errors down by.
            ctx.putInternalAttribute(InternalContextAttributes.ATTR_INTERNAL_TRACING_ERROR, failure.cause());
        }
        return true;
    }
}
