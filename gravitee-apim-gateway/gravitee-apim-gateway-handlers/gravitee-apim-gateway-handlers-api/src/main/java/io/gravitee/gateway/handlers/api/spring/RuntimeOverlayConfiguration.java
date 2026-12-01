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
package io.gravitee.gateway.handlers.api.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.event.EventManager;
import io.gravitee.gateway.api.genericevent.GenericEventRegistry;
import io.gravitee.gateway.handlers.api.manager.ApiManager;
import io.gravitee.gateway.handlers.api.runtimeoverlay.DefaultRuntimeOverlayRegistry;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayApiDeploymentListener;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayContributor;
import io.gravitee.gateway.handlers.api.runtimeoverlay.RuntimeOverlayEventSubscriber;
import io.gravitee.gateway.reactor.ReactorEvent;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The runtime overlay registry the reactors read, in the gateway's root context, fed by the {@code runtime-overlay}
 * generic events of the control plane.
 */
@Configuration
public class RuntimeOverlayConfiguration {

    private static final String RUNTIME_OVERLAY_KIND_PREFIX = "runtime-overlay";

    @Bean(destroyMethod = "close")
    public DefaultRuntimeOverlayRegistry runtimeOverlayRegistry(
        ObjectProvider<RuntimeOverlayContributor<?, ?>> contributors,
        ApiManager apiManager
    ) {
        return new DefaultRuntimeOverlayRegistry(Clock.systemUTC(), contributors.orderedStream().toList(), apiManager::get);
    }

    @Bean
    public RuntimeOverlayApiDeploymentListener runtimeOverlayApiDeploymentListener(
        EventManager eventManager,
        DefaultRuntimeOverlayRegistry runtimeOverlayRegistry
    ) {
        var listener = new RuntimeOverlayApiDeploymentListener(runtimeOverlayRegistry);
        eventManager.subscribeForEvents(listener, ReactorEvent.class);
        return listener;
    }

    @Bean(destroyMethod = "cancel")
    public GenericEventRegistry.Subscription runtimeOverlaySubscription(
        GenericEventRegistry genericEventRegistry,
        DefaultRuntimeOverlayRegistry runtimeOverlayRegistry,
        ObjectMapper objectMapper
    ) {
        return genericEventRegistry.subscribe(
            RUNTIME_OVERLAY_KIND_PREFIX,
            new RuntimeOverlayEventSubscriber(runtimeOverlayRegistry, objectMapper)
        );
    }
}
