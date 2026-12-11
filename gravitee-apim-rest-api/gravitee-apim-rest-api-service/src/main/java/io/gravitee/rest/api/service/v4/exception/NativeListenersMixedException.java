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
package io.gravitee.rest.api.service.v4.exception;

import static java.util.Collections.singletonMap;

import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import java.util.Map;
import java.util.Set;

/**
 * A native API is served by one reactor, chosen by its listener: Kafka and MQTT listeners cannot share an API.
 *
 * @author GraviteeSource Team
 */
public class NativeListenersMixedException extends AbstractManagementException {

    private final Set<String> listenerTypes;

    public NativeListenersMixedException(final Set<String> listenerTypes) {
        this.listenerTypes = listenerTypes;
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.BAD_REQUEST_400;
    }

    @Override
    public String getMessage() {
        return "A native api accepts listeners of a single protocol, found " + listenerTypes + ".";
    }

    @Override
    public String getTechnicalCode() {
        return "api.listeners.native.mixed";
    }

    @Override
    public Map<String, String> getParameters() {
        return singletonMap("api.listeners.native.mixed", listenerTypes.toString());
    }
}
