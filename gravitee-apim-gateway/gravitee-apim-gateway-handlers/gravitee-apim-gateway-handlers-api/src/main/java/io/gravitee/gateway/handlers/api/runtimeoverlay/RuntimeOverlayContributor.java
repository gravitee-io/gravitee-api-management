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

import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlayKind;
import io.gravitee.gateway.reactor.ReactableApi;
import java.util.Optional;

/**
 * Builds what the runtime overlays of one kind add to the requests of the API they target, and frees it. Stateless:
 * the registry holds each contribution for as long as its overlay is held.
 *
 * @param <T> the payload type of the overlay kind
 * @param <A> the type of deployed API the contributor applies to; the registry asks it for no other
 */
public interface RuntimeOverlayContributor<T, A extends ReactableApi<?>> {
    RuntimeOverlayKind<T> kind();

    Class<A> apiType();

    /**
     * The contribution of the overlay to the requests of the given deployed API, or empty when the overlay does not
     * apply to it.
     */
    Optional<RuntimeOverlayContribution> contribute(RuntimeOverlay<T> overlay, A api);

    /**
     * Frees the contribution. May block: the registry calls it off the request path.
     */
    void release(RuntimeOverlayContribution contribution);
}
