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
package io.gravitee.apim.integration.tests.reporting;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.PLAN_APIKEY_ID;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.configurePlans;
import static io.gravitee.apim.integration.tests.plan.PlanHelper.createSubscription;
import static io.gravitee.definition.model.ExecutionMode.V3;
import static io.gravitee.gateway.reactive.api.policy.SecurityToken.TokenType.API_KEY;
import static io.vertx.core.http.HttpMethod.GET;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import io.gravitee.apim.gateway.tests.sdk.AbstractGatewayTest;
import io.gravitee.apim.gateway.tests.sdk.annotations.DeployApi;
import io.gravitee.apim.gateway.tests.sdk.annotations.GatewayTest;
import io.gravitee.apim.gateway.tests.sdk.connector.EndpointBuilder;
import io.gravitee.apim.gateway.tests.sdk.connector.EntrypointBuilder;
import io.gravitee.apim.gateway.tests.sdk.policy.PolicyBuilder;
import io.gravitee.apim.gateway.tests.sdk.reporter.FakeReporter;
import io.gravitee.definition.model.Api;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.gateway.api.service.ApiKey;
import io.gravitee.gateway.api.service.ApiKeyService;
import io.gravitee.gateway.api.service.SubscriptionService;
import io.gravitee.gateway.reactor.ReactableApi;
import io.gravitee.plugin.endpoint.EndpointConnectorPlugin;
import io.gravitee.plugin.endpoint.http.proxy.HttpProxyEndpointConnectorFactory;
import io.gravitee.plugin.entrypoint.EntrypointConnectorPlugin;
import io.gravitee.plugin.entrypoint.http.proxy.HttpProxyEntrypointConnectorFactory;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.apikey.ApiKeyPolicy;
import io.gravitee.policy.apikey.ApiKeyPolicyInitializer;
import io.gravitee.policy.apikey.configuration.ApiKeyPolicyConfiguration;
import io.gravitee.reporter.api.http.Metrics;
import io.reactivex.rxjava3.subjects.ReplaySubject;
import io.vertx.rxjava3.core.http.HttpClient;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApiKeyQueryParameterReportingIntegrationTest {

    private static final String PROPAGATE_API_KEY = "{\"propagateApiKey\":true}";

    abstract static class ReportedUriTest extends AbstractGatewayTest {

        record ReportedRequest(String uri, String endpoint) {}

        ReplaySubject<ReportedRequest> reportedRequests;

        abstract String apiPath();

        abstract String apiId();

        boolean propagateApiKey() {
            return false;
        }

        @BeforeEach
        void captureReportedRequests() {
            reportedRequests = ReplaySubject.create();
            getBean(FakeReporter.class).setReportableHandler(reportable -> {
                switch (reportable) {
                    case Metrics metrics -> reportedRequests.onNext(new ReportedRequest(metrics.getUri(), metrics.getEndpoint()));
                    case io.gravitee.reporter.api.v4.metric.Metrics metrics -> reportedRequests.onNext(
                        new ReportedRequest(metrics.getUri(), metrics.getEndpoint())
                    );
                    default -> {
                        // not a request metric
                    }
                }
            });
        }

        @Override
        public void configurePolicies(Map<String, PolicyPlugin> policies) {
            policies.put(
                "api-key",
                PolicyBuilder.build("api-key", ApiKeyPolicy.class, ApiKeyPolicyConfiguration.class, ApiKeyPolicyInitializer.class)
            );
        }

        @Test
        void should_report_the_uri_with_the_api_key_query_parameter_masked(HttpClient client) {
            assertThat(sendWithApiKeyQueryParameter(client).uri()).isEqualTo(apiPath() + "?api-key=***&other=1");
        }

        @Test
        void should_report_the_endpoint_with_the_api_key_query_parameter_masked_or_removed(HttpClient client) {
            String expectedQuery = propagateApiKey() ? "?api-key=***&other=1" : "?other=1";

            assertThat(sendWithApiKeyQueryParameter(client).endpoint()).endsWith("/endpoint" + expectedQuery);
        }

        private ReportedRequest sendWithApiKeyQueryParameter(HttpClient client) {
            ApiKey apiKey = givenAValidApiKey();
            wiremock.stubFor(get(urlPathEqualTo("/endpoint")).willReturn(ok("endpoint response")));

            int status = client
                .rxRequest(GET, apiPath() + "?api-key=" + apiKey.getKey() + "&other=1")
                .flatMap(request -> request.rxSend())
                .flatMap(response -> response.rxBody().map(body -> response.statusCode()))
                .timeout(10, SECONDS)
                .blockingGet();

            assertThat(status).isEqualTo(200);
            return reportedRequests
                .filter(reported -> reported.uri() != null && reported.uri().startsWith(apiPath() + "?"))
                .firstOrError()
                .timeout(10, SECONDS)
                .blockingGet();
        }

        private ApiKey givenAValidApiKey() {
            ApiKey apiKey = new ApiKey();
            apiKey.setApi(apiId());
            apiKey.setApplication("application-id");
            apiKey.setSubscription("subscription-id");
            apiKey.setPlan(PLAN_APIKEY_ID);
            apiKey.setKey("reported-uri-api-key");
            when(getBean(ApiKeyService.class).getByApiAndKey(any(), any())).thenReturn(Optional.of(apiKey));
            when(
                getBean(SubscriptionService.class).getByApiAndSecurityToken(
                    eq(apiId()),
                    argThat(token -> token.getTokenType().equals(API_KEY.name()) && token.getTokenValue().equals(apiKey.getKey())),
                    eq(PLAN_APIKEY_ID)
                )
            ).thenReturn(Optional.of(createSubscription(apiId(), PLAN_APIKEY_ID, false)));
            return apiKey;
        }
    }

    abstract static class V2ApiReportedUriTest extends ReportedUriTest {

        @Override
        String apiPath() {
            return "/v2-api";
        }

        @Override
        String apiId() {
            return "v2-api";
        }

        @Override
        public void configureApi(Api api) {
            configurePlans(api, Set.of("API_KEY"));
            if (propagateApiKey()) {
                api
                    .getPlans()
                    .stream()
                    .filter(plan -> PLAN_APIKEY_ID.equals(plan.getId()))
                    .forEach(plan -> plan.setSecurityDefinition(PROPAGATE_API_KEY));
            }
        }
    }

    abstract static class V4ProxyApiReportedUriTest extends ReportedUriTest {

        @Override
        String apiPath() {
            return "/v4-proxy-api";
        }

        @Override
        String apiId() {
            return "v4-proxy-api";
        }

        @Override
        public void configureApi(ReactableApi<?> api, Class<?> definitionClass) {
            if (isV4Api(definitionClass)) {
                io.gravitee.definition.model.v4.Api definition = (io.gravitee.definition.model.v4.Api) api.getDefinition();
                configurePlans(definition, Set.of("api-key"));
                if (propagateApiKey()) {
                    definition
                        .getPlans()
                        .stream()
                        .filter(plan -> PLAN_APIKEY_ID.equals(plan.getId()))
                        .forEach(plan -> plan.getSecurity().setConfiguration(PROPAGATE_API_KEY));
                }
                Analytics analytics = new Analytics();
                analytics.setEnabled(true);
                definition.setAnalytics(analytics);
            }
        }

        @Override
        public void configureEntrypoints(Map<String, EntrypointConnectorPlugin<?, ?>> entrypoints) {
            entrypoints.putIfAbsent("http-proxy", EntrypointBuilder.build("http-proxy", HttpProxyEntrypointConnectorFactory.class));
        }

        @Override
        public void configureEndpoints(Map<String, EndpointConnectorPlugin<?, ?>> endpoints) {
            endpoints.putIfAbsent("http-proxy", EndpointBuilder.build("http-proxy", HttpProxyEndpointConnectorFactory.class));
        }
    }

    @Nested
    @GatewayTest(v2ExecutionMode = V3)
    @DeployApi("/apis/plan/v2-api.json")
    class V2ApiOnV3Engine extends V2ApiReportedUriTest {}

    @Nested
    @GatewayTest(v2ExecutionMode = V3)
    @DeployApi("/apis/plan/v2-api.json")
    class V2ApiOnV3EnginePropagatingTheApiKey extends V2ApiReportedUriTest {

        @Override
        boolean propagateApiKey() {
            return true;
        }
    }

    @Nested
    @GatewayTest
    @DeployApi("/apis/plan/v2-api.json")
    class V2ApiOnV4EmulationEngine extends V2ApiReportedUriTest {}

    @Nested
    @GatewayTest
    @DeployApi("/apis/plan/v2-api.json")
    class V2ApiOnV4EmulationEnginePropagatingTheApiKey extends V2ApiReportedUriTest {

        @Override
        boolean propagateApiKey() {
            return true;
        }
    }

    @Nested
    @GatewayTest
    @DeployApi("/apis/plan/v4-proxy-api.json")
    class V4ProxyApi extends V4ProxyApiReportedUriTest {}

    @Nested
    @GatewayTest
    @DeployApi("/apis/plan/v4-proxy-api.json")
    class V4ProxyApiPropagatingTheApiKey extends V4ProxyApiReportedUriTest {

        @Override
        boolean propagateApiKey() {
            return true;
        }
    }
}
