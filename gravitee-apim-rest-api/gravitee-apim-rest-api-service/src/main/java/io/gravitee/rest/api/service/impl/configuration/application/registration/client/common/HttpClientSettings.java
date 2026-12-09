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
package io.gravitee.rest.api.service.impl.configuration.application.registration.client.common;

import io.gravitee.rest.api.service.builder.HttpProxySettings;
import lombok.CustomLog;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * Proxy and timeout applied to the dynamic client registration HTTP clients, read from the {@code httpClient} configuration.
 */
@CustomLog
public final class HttpClientSettings {

    private static final int DEFAULT_TIMEOUT_MILLIS = 10000;

    public static final HttpClientSettings DEFAULT = new HttpClientSettings(HttpProxySettings.NONE, DEFAULT_TIMEOUT_MILLIS);

    private final HttpProxySettings proxy;
    private final int timeoutMillis;

    private HttpClientSettings(HttpProxySettings proxy, int timeoutMillis) {
        this.proxy = proxy;
        this.timeoutMillis = timeoutMillis;
    }

    public static HttpClientSettings from(ConfigurableEnvironment environment) {
        HttpProxySettings proxy = HttpProxySettings.from(environment);
        if (proxy.isSocks()) {
            // Apache HttpClient 4 resolves the target host locally before a SOCKS connect, which defeats proxy-only DNS
            log.warn("SOCKS proxies are not supported for dynamic client registration, its requests connect directly to the provider");
            proxy = HttpProxySettings.NONE;
        }
        return new HttpClientSettings(proxy, environment.getProperty("httpClient.timeout", Integer.class, DEFAULT_TIMEOUT_MILLIS));
    }

    HttpProxySettings proxy() {
        return proxy;
    }

    int timeoutMillis() {
        return timeoutMillis;
    }
}
