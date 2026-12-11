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

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class HttpClientSettingsTest {

    @Test
    void should_read_the_proxy_and_the_timeout() {
        HttpClientSettings settings = HttpClientSettings.from(
            environment(Map.of("httpClient.proxy.https.host", "https-proxy", "httpClient.timeout", "2500"))
        );

        assertThat(settings.proxy().proxyFor("https", "idp.example")).isPresent();
        assertThat(settings.timeoutMillis()).isEqualTo(2500);
    }

    @Test
    void should_default_the_timeout_to_ten_seconds() {
        assertThat(HttpClientSettings.from(environment(Map.of())).timeoutMillis()).isEqualTo(10000);
    }

    @Test
    void should_connect_directly_when_the_proxy_is_socks() {
        HttpClientSettings settings = HttpClientSettings.from(
            environment(Map.of("httpClient.proxy.type", "SOCKS", "httpClient.proxy.http.host", "socks-proxy"))
        );

        assertThat(settings.proxy().isEnabled()).isFalse();
    }

    private static ConfigurableEnvironment environment(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }
}
