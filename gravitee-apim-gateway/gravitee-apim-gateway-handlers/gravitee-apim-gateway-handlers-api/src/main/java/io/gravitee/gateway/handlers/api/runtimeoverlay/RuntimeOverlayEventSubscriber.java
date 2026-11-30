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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.gateway.api.genericevent.GenericEvent;
import io.gravitee.gateway.api.genericevent.GenericEventSubscriber;
import io.gravitee.gateway.api.runtimeoverlay.RuntimeOverlay;
import io.gravitee.runtime.overlay.definition.tracing.TracingPayload;
import lombok.CustomLog;

/**
 * Feeds the {@link DefaultRuntimeOverlayRegistry} from the {@code runtime-overlay} generic events. The payload is read
 * once, on reception, so that no parsing lands on the request path. A copy that cannot be read drops the version held
 * under the same key: the control plane replaced it, and keeping it would extend a session that no longer exists.
 */
@CustomLog
public class RuntimeOverlayEventSubscriber implements GenericEventSubscriber {

    private final DefaultRuntimeOverlayRegistry registry;
    private final ObjectMapper objectMapper;

    public RuntimeOverlayEventSubscriber(DefaultRuntimeOverlayRegistry registry, ObjectMapper objectMapper) {
        this.registry = registry;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onUpsert(GenericEvent event) {
        if (!RuntimeOverlayKinds.TRACING.name().equals(event.kind())) {
            log.debug("Ignoring runtime overlay [{}] of unknown kind [{}]", event.id(), event.kind());
            return;
        }
        try {
            var payload = objectMapper.readValue(event.payload(), TracingPayload.class);
            registry.deploy(
                event.environmentId(),
                payload.apiId(),
                RuntimeOverlayKinds.TRACING,
                new RuntimeOverlay<>(event.id(), payload),
                event.expiresAt()
            );
        } catch (JsonProcessingException e) {
            // Without the cause nor its message: a parsing error quotes the values of the payload.
            log.warn(
                "Unable to read runtime overlay [{}] of kind [{}] in environment [{}]: {}",
                event.id(),
                event.kind(),
                event.environmentId(),
                e.getClass().getSimpleName()
            );
            forgetHeldVersion(event);
        } catch (RuntimeException e) {
            log.error(
                "Unable to deploy runtime overlay [{}] of kind [{}] in environment [{}]",
                event.id(),
                event.kind(),
                event.environmentId(),
                e
            );
            forgetHeldVersion(event);
        }
    }

    private void forgetHeldVersion(GenericEvent event) {
        registry.undeploy(event.environmentId(), event.kind(), event.id());
    }

    @Override
    public void onRemove(GenericEvent event) {
        registry.undeploy(event.environmentId(), event.kind(), event.id());
    }
}
