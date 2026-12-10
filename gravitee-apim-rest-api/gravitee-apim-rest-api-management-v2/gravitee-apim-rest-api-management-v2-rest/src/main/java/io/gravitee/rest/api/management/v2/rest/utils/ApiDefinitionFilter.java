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
package io.gravitee.rest.api.management.v2.rest.utils;

import static io.gravitee.apim.core.utils.CollectionUtils.isNotEmpty;
import static io.gravitee.apim.core.utils.CollectionUtils.stream;
import static java.util.Collections.singletonList;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api.model.property.EncryptedPropertyMask;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.v4.listener.AbstractListener;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.listener.entrypoint.AbstractEntrypoint;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativeApiEntity;
import java.util.List;
import java.util.Optional;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ApiDefinitionFilter {

    private static final ObjectMapper MAPPER = new GraviteeMapper();
    private static final String LOGGING = "logging";
    private static final String WEBHOOK = "webhook";

    /**
     * Removes the gateway definition details (endpoints, entrypoint configurations, flows, properties, services, resources...) from an API
     * returned to a caller who can see the API but cannot read its definition.
     */
    public static void filterSensitiveData(GenericApiEntity apiEntity) {
        if (apiEntity instanceof ApiEntity asApiEntity) {
            filterSensitiveData(asApiEntity);
        } else if (apiEntity instanceof NativeApiEntity asNativeApiEntity) {
            filterSensitiveData(asNativeApiEntity);
        } else if (apiEntity instanceof io.gravitee.rest.api.model.api.ApiEntity asApiEntityV2) {
            filterSensitiveData(asApiEntityV2);
        }
    }

    /**
     * Replaces the value of every encrypted property with the mask, for a caller who can read the API definition but
     * cannot update it.
     */
    public static void maskEncryptedPropertyValues(GenericApiEntity apiEntity) {
        if (apiEntity instanceof ApiEntity asApiEntity) {
            asApiEntity.setProperties(EncryptedPropertyMask.mask(asApiEntity.getProperties()));
        } else if (apiEntity instanceof NativeApiEntity asNativeApiEntity) {
            asNativeApiEntity.setProperties(EncryptedPropertyMask.mask(asNativeApiEntity.getProperties()));
        } else if (apiEntity instanceof io.gravitee.rest.api.model.api.ApiEntity asApiEntityV2) {
            asApiEntityV2.setProperties(EncryptedPropertyMask.mask(asApiEntityV2.getProperties()));
        }
    }

    /**
     * Same as {@link #filterSensitiveData(GenericApiEntity)}, on the definition of an HTTP API returned by a write that answers with the
     * definition (the API patch).
     */
    public static void filterSensitiveDefinitionData(io.gravitee.definition.model.v4.Api definition) {
        filterHttpListeners(definition.getListeners());
        definition.setEndpointGroups(null);
        definition.setFlows(null);
        definition.setProperties(null);
        definition.setServices(null);
        definition.setResources(null);
        definition.setResponseTemplates(null);
    }

    private static void filterSensitiveData(ApiEntity apiEntity) {
        filterHttpListeners(apiEntity.getListeners());
        apiEntity.setEndpointGroups(null);
        apiEntity.setFlows(null);
        apiEntity.setProperties(null);
        apiEntity.setServices(null);
        apiEntity.setResources(null);
        apiEntity.setResponseTemplates(null);
    }

    private static void filterHttpListeners(List<Listener> listeners) {
        stream(listeners)
            .filter(listener -> ListenerType.HTTP == listener.getType())
            .findFirst()
            .ifPresent(first -> {
                if (first instanceof HttpListener httpListener) {
                    if (isNotEmpty(httpListener.getPaths())) {
                        var path = httpListener.getPaths().getFirst();
                        var filteredPath = new io.gravitee.definition.model.v4.listener.http.Path(path.getPath());
                        httpListener.setPaths(List.of(filteredPath));
                    }
                    httpListener.setPathMappings(null);
                }
            });
        reduceEntrypointConfigurationsToLogging(listeners);
    }

    private static void filterSensitiveData(NativeApiEntity apiEntity) {
        reduceEntrypointConfigurationsToLogging(apiEntity.getListeners());
        apiEntity.setEndpointGroups(null);
        apiEntity.setFlows(null);
        apiEntity.setProperties(null);
        apiEntity.setServices(null);
        apiEntity.setResources(null);
    }

    private static void reduceEntrypointConfigurationsToLogging(List<? extends AbstractListener<?>> listeners) {
        stream(listeners)
            .flatMap(listener -> stream(listener.getEntrypoints()))
            .forEach(entrypoint -> entrypoint.setConfiguration(keepWebhookLoggingOnly(entrypoint)));
    }

    /**
     * Keeps only the logging settings of a webhook entrypoint configuration, read by the webhook logs page; every other setting,
     * and the whole configuration of the other entrypoints, is removed.
     */
    private static String keepWebhookLoggingOnly(AbstractEntrypoint entrypoint) {
        var configuration = entrypoint.getConfiguration();
        if (!WEBHOOK.equals(entrypoint.getType()) || configuration == null) {
            return null;
        }
        try {
            var logging = MAPPER.readTree(configuration).get(LOGGING);
            if (logging == null) {
                return null;
            }
            var filtered = MAPPER.createObjectNode();
            filtered.set(LOGGING, logging);
            return filtered.toString();
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static void filterSensitiveData(io.gravitee.rest.api.model.api.ApiEntity apiEntity) {
        final Proxy filteredProxy = new Proxy();
        Optional.ofNullable(apiEntity.getProxy())
            .map(Proxy::getVirtualHosts)
            .filter(virtualHosts -> !virtualHosts.isEmpty())
            .map(List::getFirst)
            .ifPresent(virtualHost -> {
                virtualHost.setHost(null);
                filteredProxy.setVirtualHosts(singletonList(virtualHost));
            });

        apiEntity.setProxy(filteredProxy);
        apiEntity.setProperties(null);
        apiEntity.setServices(null);
        apiEntity.setResources(null);
        apiEntity.setPathMappings(null);
        apiEntity.setResponseTemplates(null);
        apiEntity.setFlows(null);
    }
}
