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
package io.gravitee.apim.gateway.integration.tests.http.endpointattribute;

import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.gateway.tests.fakes.policies.PathToEndpointAttributePolicy;
import io.gravitee.gateway.tests.fakes.policies.PathToEndpointAttributePolicy.PathToEndpointAttributeConfiguration;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.vertx.core.http.HttpMethod;
import io.vertx.rxjava3.core.http.HttpClient;
import io.vertx.rxjava3.core.http.HttpClientRequest;
import io.vertx.rxjava3.core.http.HttpClientResponse;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * The request paths avoid {@code #}: the server takes what follows it as a fragment, so it never reaches the policy.
 *
 * @author GraviteeSource Team
 */
class RequestEndpointAttributeV4IntegrationTest {

    abstract static class RequestEndpointAttributeTest extends AbstractGatewayTest {

        @Override
        public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
            entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
        }

        @Override
        public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
            endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
        }

        @Override
        public void configurePolicies(Map<String, PolicyPlugin> policies) {
            policies.put(
                "path-to-endpoint-attribute",
                PolicyBuilder.build(
                    "path-to-endpoint-attribute",
                    PathToEndpointAttributePolicy.class,
                    PathToEndpointAttributeConfiguration.class
                )
            );
        }

        protected void assertBackendReceives(final HttpClient httpClient, final String requestPath, final String backendUrl)
            throws InterruptedException {
            wiremock.stubFor(get(anyUrl()).willReturn(ok()));

            final HttpClientResponse response = httpClient
                .rxRequest(HttpMethod.GET, requestPath)
                .flatMap(HttpClientRequest::rxSend)
                .test()
                .await()
                .assertComplete()
                .assertNoErrors()
                .values()
                .get(0);

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(wiremock.getAllServeEvents())
                .singleElement()
                .satisfies(event -> assertThat(event.getRequest().getUrl()).isEqualTo(backendUrl));
        }
    }

    @Nested
    @GatewayTest
    @DeployApi("/apis/v4/http/endpointattribute/api-endpoint-reference-attribute.json")
    class With_an_endpoint_reference extends RequestEndpointAttributeTest {

        @Test
        void should_route_to_the_named_endpoint_with_the_path_set_by_the_policy(HttpClient httpClient) throws InterruptedException {
            assertBackendReceives(httpClient, "/reference/r/plain", "/backend/r/plain");
        }

        @Test
        void should_send_the_endpoint_attribute_to_the_backend_as_written(HttpClient httpClient) throws InterruptedException {
            assertBackendReceives(httpClient, "/reference/r/{(1+1)}", "/backend/r/{(1+1)}");
        }

        @Test
        void should_send_an_attribute_that_is_not_a_valid_template_as_written(HttpClient httpClient) throws InterruptedException {
            assertBackendReceives(httpClient, "/reference/r/{(1+}", "/backend/r/{(1+}");
        }
    }

    @Nested
    @GatewayTest
    @DeployApi("/apis/v4/http/endpointattribute/api-absolute-url-attribute.json")
    class With_an_absolute_url extends RequestEndpointAttributeTest {

        @Test
        void should_route_to_the_url_set_by_the_policy(HttpClient httpClient) throws InterruptedException {
            assertBackendReceives(httpClient, "/absolute/r/plain", "/backend/r/plain");
        }

        @Test
        void should_send_the_endpoint_attribute_to_the_backend_as_written(HttpClient httpClient) throws InterruptedException {
            assertBackendReceives(httpClient, "/absolute/r/{(1+1)}", "/backend/r/{(1+1)}");
        }
    }
}
