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
package io.gravitee.rest.api.service.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class HttpProxySettingsTest {

    @Test
    void should_have_no_proxy_when_no_proxy_host_is_configured() {
        HttpProxySettings settings = HttpProxySettings.from(environment(Map.of()));

        assertThat(settings.proxyFor("http", "idp.example")).isEmpty();
        assertThat(settings.proxyFor("https", "idp.example")).isEmpty();
    }

    @Test
    void should_use_the_proxy_configured_for_the_target_scheme() {
        HttpProxySettings settings = HttpProxySettings.from(
            environment(
                Map.of(
                    "httpClient.proxy.http.host",
                    "http-proxy",
                    "httpClient.proxy.http.port",
                    "3128",
                    "httpClient.proxy.https.host",
                    "https-proxy",
                    "httpClient.proxy.https.port",
                    "3129"
                )
            )
        );

        assertThat(settings.proxyFor("http", "idp.example")).hasValueSatisfying(proxy -> {
            assertThat(proxy.host()).isEqualTo("http-proxy");
            assertThat(proxy.port()).isEqualTo(3128);
        });
        assertThat(settings.proxyFor("https", "idp.example")).hasValueSatisfying(proxy -> {
            assertThat(proxy.host()).isEqualTo("https-proxy");
            assertThat(proxy.port()).isEqualTo(3129);
        });
    }

    @Test
    void should_connect_directly_when_only_the_other_scheme_has_a_proxy() {
        HttpProxySettings settings = HttpProxySettings.from(environment(Map.of("httpClient.proxy.https.host", "https-proxy")));

        assertThat(settings.proxyFor("http", "idp.example")).isEmpty();
        assertThat(settings.proxyFor("https", "idp.example")).isPresent();
    }

    @Test
    void should_default_the_proxy_port_to_3124() {
        HttpProxySettings settings = HttpProxySettings.from(environment(Map.of("httpClient.proxy.http.host", "http-proxy")));

        assertThat(settings.proxyFor("http", "idp.example")).hasValueSatisfying(proxy -> assertThat(proxy.port()).isEqualTo(3124));
    }

    @Test
    void should_read_proxy_credentials() {
        HttpProxySettings settings = HttpProxySettings.from(
            environment(
                Map.of(
                    "httpClient.proxy.http.host",
                    "http-proxy",
                    "httpClient.proxy.http.username",
                    "user",
                    "httpClient.proxy.http.password",
                    "secret"
                )
            )
        );

        assertThat(settings.proxyFor("http", "idp.example")).hasValueSatisfying(proxy -> {
            assertThat(proxy.username()).isEqualTo("user");
            assertThat(proxy.password()).isEqualTo("secret");
            assertThat(proxy.toString()).doesNotContain("secret");
        });
    }

    @Test
    void should_connect_directly_to_excluded_hosts() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("httpClient.proxy.http.host", "http-proxy");
        properties.put("httpClient.proxy.exclude-hosts[0]", "idp.internal");
        properties.put("httpClient.proxy.exclude-hosts[1]", "*.corp.example");
        HttpProxySettings settings = HttpProxySettings.from(environment(properties));

        assertThat(settings.proxyFor("http", "idp.internal")).isEmpty();
        assertThat(settings.proxyFor("http", "auth.corp.example")).isEmpty();
        assertThat(settings.proxyFor("http", "idp.example")).isPresent();
    }

    @Test
    void should_only_exclude_subdomains_of_a_wildcard_entry() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("httpClient.proxy.http.host", "http-proxy");
        properties.put("httpClient.proxy.exclude-hosts[0]", "*.corp.example");
        HttpProxySettings settings = HttpProxySettings.from(environment(properties));

        assertThat(settings.proxyFor("http", "evilcorp.example")).isPresent();
        assertThat(settings.proxyFor("http", "corp.example")).isPresent();
        assertThat(settings.proxyFor("http", "auth.eu.corp.example")).isEmpty();
    }

    @Test
    void should_match_excluded_hosts_ignoring_case() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("httpClient.proxy.http.host", "http-proxy");
        properties.put("httpClient.proxy.exclude-hosts[0]", "Idp.Internal");
        properties.put("httpClient.proxy.exclude-hosts[1]", "*.Corp.Example");
        HttpProxySettings settings = HttpProxySettings.from(environment(properties));

        assertThat(settings.proxyFor("http", "IDP.INTERNAL")).isEmpty();
        assertThat(settings.proxyFor("http", "auth.CORP.EXAMPLE")).isEmpty();
    }

    @Test
    void should_flag_socks_proxies() {
        HttpProxySettings settings = HttpProxySettings.from(
            environment(Map.of("httpClient.proxy.type", "SOCKS", "httpClient.proxy.http.host", "socks-proxy"))
        );

        assertThat(settings.isSocks()).isTrue();
        assertThat(settings.proxyFor("http", "idp.example")).hasValueSatisfying(proxy -> assertThat(proxy.host()).isEqualTo("socks-proxy"));
    }

    private static ConfigurableEnvironment environment(Map<String, Object> properties) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        return environment;
    }
}
