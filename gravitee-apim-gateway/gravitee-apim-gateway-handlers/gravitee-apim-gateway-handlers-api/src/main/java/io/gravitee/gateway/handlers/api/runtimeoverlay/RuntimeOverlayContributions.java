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

import java.util.List;

/**
 * The read side of the contributions of runtime overlays, for the reactors. Contributions hold APIM gateway types (a
 * tracing context, internal attributes), so they are read here rather than through the gateway API registry, which only
 * gives the overlays.
 */
public interface RuntimeOverlayContributions {
    /**
     * The contributions of the overlays active on the API, built with its deployment on this node. Never builds anything.
     */
    List<RuntimeOverlayContribution> activeFor(String apiId);
}
