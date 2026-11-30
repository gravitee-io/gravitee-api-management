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
package io.gravitee.apim.integration.tests.fake;

import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry;
import io.gravitee.gateway.reactive.api.context.ContextAttributes;
import io.gravitee.gateway.reactive.api.context.http.HttpPlainExecutionContext;
import io.gravitee.gateway.reactive.api.policy.http.HttpPolicy;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import io.reactivex.rxjava3.core.Completable;
import java.util.stream.Collectors;

/**
 * Writes the ids of the tracing runtime overlays active on the API into the {@link #HEADER_NAME} response header. It
 * reads them as a plugin would: through the {@link RuntimeOverlayRegistry} component, with its own kind, without any
 * APIM gateway class.
 */
public class RuntimeOverlaysToHeaderPolicy implements HttpPolicy {

    public static final String ID = "runtime-overlays-to-header";
    public static final String HEADER_NAME = "X-Runtime-Overlays";

    private static final RuntimeOverlayKind<TracingPayload> TRACING = new RuntimeOverlayKind<>(TracingPayload.KIND, TracingPayload.class);

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Completable onResponse(HttpPlainExecutionContext ctx) {
        return Completable.fromRunnable(() -> {
            var overlays = ctx.getComponent(RuntimeOverlayRegistry.class).findActive(ctx.getAttribute(ContextAttributes.ATTR_API), TRACING);
            if (!overlays.isEmpty()) {
                ctx.response().headers().set(HEADER_NAME, overlays.stream().map(RuntimeOverlay::id).collect(Collectors.joining(",")));
            }
        });
    }
}
