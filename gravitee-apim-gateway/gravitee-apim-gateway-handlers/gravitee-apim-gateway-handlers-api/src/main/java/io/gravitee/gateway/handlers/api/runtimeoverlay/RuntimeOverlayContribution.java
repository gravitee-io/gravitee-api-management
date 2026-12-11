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
package io.gravitee.gateway.handlers.api.runtimeoverlay;

import io.gravitee.gateway.opentelemetry.TracingContext;
import io.gravitee.gateway.reactive.api.context.http.HttpBaseRequest;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * What an active runtime overlay applies to a request of its API.
 *
 * @param tracingContext the tracing context of the request in place of the deployed one, {@code null} to keep it
 * @param internalAttributes internal attributes set on the request after the reactor's defaults
 * @param requestFilter the requests the overlay applies to, read before the request is handled: a request it leaves out
 * gets neither the tracing context nor the internal attributes
 */
public record RuntimeOverlayContribution(
    TracingContext tracingContext,
    Map<String, Object> internalAttributes,
    Predicate<HttpBaseRequest> requestFilter
) {
    public RuntimeOverlayContribution {
        internalAttributes = Map.copyOf(internalAttributes);
        Objects.requireNonNull(requestFilter, "requestFilter");
    }

    /**
     * A contribution applying to every request of its API.
     */
    public RuntimeOverlayContribution(final TracingContext tracingContext, final Map<String, Object> internalAttributes) {
        this(tracingContext, internalAttributes, request -> true);
    }

    public boolean appliesTo(final HttpBaseRequest request) {
        return requestFilter.test(request);
    }
}
