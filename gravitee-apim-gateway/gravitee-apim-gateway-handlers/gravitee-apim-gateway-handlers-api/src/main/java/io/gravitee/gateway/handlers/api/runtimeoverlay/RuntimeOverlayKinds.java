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

import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The runtime overlay kinds the gateway reads. Readers look overlays up with these constants, so they depend on the
 * {@link io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayRegistry} port and never on its implementation; the
 * reactors read the contributions of the overlays through {@link RuntimeOverlayContributions}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class RuntimeOverlayKinds {

    public static final RuntimeOverlayKind<TracingPayload> TRACING = new RuntimeOverlayKind<>(TracingPayload.KIND, TracingPayload.class);
}
