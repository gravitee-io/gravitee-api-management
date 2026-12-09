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

import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import jakarta.ws.rs.client.Client;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class JerseyClientBuilderTest {

    @RegisterExtension
    static WireMockExtension proxy = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @RegisterExtension
    static WireMockExtension directTarget = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void should_send_requests_through_the_proxy_with_its_credentials() {
        String expectedCredentials = "Basic " + Base64.getEncoder().encodeToString("user:secret".getBytes(StandardCharsets.UTF_8));
        proxy.stubFor(get(urlEqualTo("/userinfo")).willReturn(ok()));
        Map<String, Object> properties = proxyProperties();
        properties.put("httpClient.proxy.http.username", "user");
        properties.put("httpClient.proxy.http.password", "secret");

        int status = statusOf(properties, "http://idp.example/userinfo");

        assertThat(status).isEqualTo(200);
        proxy.verify(
            getRequestedFor(urlEqualTo("/userinfo"))
                .withHeader("Host", equalTo("idp.example"))
                .withHeader("Proxy-Authorization", equalTo(expectedCredentials))
        );
    }

    @Test
    void should_connect_directly_to_an_excluded_host() {
        directTarget.stubFor(get(urlEqualTo("/userinfo")).willReturn(ok()));
        Map<String, Object> properties = proxyProperties();
        properties.put("httpClient.proxy.exclude-hosts[0]", "LOCALHOST");

        int status = statusOf(properties, directTarget.baseUrl() + "/userinfo");

        assertThat(status).isEqualTo(200);
        proxy.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void should_proxy_a_look_alike_of_a_wildcard_excluded_domain() {
        proxy.stubFor(get(urlEqualTo("/userinfo")).willReturn(ok()));
        Map<String, Object> properties = proxyProperties();
        properties.put("httpClient.proxy.exclude-hosts[0]", "*.corp.example");

        int status = statusOf(properties, "http://evilcorp.example/userinfo");

        assertThat(status).isEqualTo(200);
        proxy.verify(getRequestedFor(urlEqualTo("/userinfo")).withHeader("Host", equalTo("evilcorp.example")));
    }

    private static Map<String, Object> proxyProperties() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("httpClient.proxy.http.host", "localhost");
        properties.put("httpClient.proxy.http.port", String.valueOf(proxy.getPort()));
        return properties;
    }

    private static int statusOf(Map<String, Object> properties, String url) {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
        Client client = JerseyClientBuilder.newBuilder(environment).build();
        try {
            return client.target(url).request().get().getStatus();
        } finally {
            client.close();
        }
    }
}
