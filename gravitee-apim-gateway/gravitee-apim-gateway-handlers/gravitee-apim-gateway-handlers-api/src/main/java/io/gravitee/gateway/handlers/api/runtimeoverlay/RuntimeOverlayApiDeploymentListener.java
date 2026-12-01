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

import io.gravitee.common.event.Event;
import io.gravitee.common.event.EventListener;
import io.gravitee.gateway.reactor.Reactable;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.gateway.reactor.ReactorEvent;
import lombok.RequiredArgsConstructor;

/**
 * Tells the registry which APIs this node deploys, so the contributions of their overlays are built with the deployment,
 * never on a request.
 */
@RequiredArgsConstructor
public class RuntimeOverlayApiDeploymentListener implements EventListener<ReactorEvent, Reactable> {

    private final DefaultRuntimeOverlayRegistry registry;

    @Override
    public void onEvent(Event<ReactorEvent, Reactable> event) {
        if (!(event.content() instanceof ReactableApi<?> api)) {
            return;
        }
        switch (event.type()) {
            case DEPLOY, UPDATE -> registry.apiDeployed(api);
            case UNDEPLOY -> registry.apiUndeployed(api.getId());
        }
    }
}
