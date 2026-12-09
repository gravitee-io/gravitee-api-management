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
package io.gravitee.rest.api.service.impl;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.when;
import static org.mockito.internal.util.collections.Sets.newSet;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.Options;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ClientRegistrationProviderRepository;
import io.gravitee.repository.management.model.ClientRegistrationProvider;
import io.gravitee.repository.management.model.ClientRegistrationProvider.InitialAccessTokenType;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.impl.configuration.application.registration.ClientRegistrationServiceImpl;
import io.gravitee.rest.api.service.impl.configuration.application.registration.client.register.ClientRegistrationResponse;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * @author GraviteeSource Team
 */
@RunWith(MockitoJUnitRunner.class)
public class ClientRegistrationService_RegisterTest {

    @InjectMocks
    private ClientRegistrationServiceImpl clientRegistrationService = new ClientRegistrationServiceImpl();

    @Mock
    private ClientRegistrationProviderRepository mockClientRegistrationProviderRepository;

    @Spy
    private ConfigurableEnvironment environment = new StandardEnvironment();

    private final WireMockServer wireMockServer = new WireMockServer(Options.DYNAMIC_PORT);

    @Before
    public void setup() {
        wireMockServer.start();
    }

    @After
    public void tearDown() {
        wireMockServer.stop();
    }

    @Test
    public void shouldRegisterProvider() throws TechnicalException {
        NewApplicationEntity application = setupApplicationAndProvider(new OAuthClientSettings(), "{ \"client_name\": \"gravitee\"}");

        ClientRegistrationResponse clientRegistration = clientRegistrationService.register(
            GraviteeContext.getExecutionContext(),
            application
        );
        assertNotNull("Result is null", clientRegistration);

        assertEquals(clientRegistration.getClientName(), "gravitee");
    }

    @Test
    public void should_send_discovery_token_and_registration_requests_through_the_configured_http_proxy() throws TechnicalException {
        environment
            .getPropertySources()
            .addFirst(
                new MapPropertySource(
                    "proxy",
                    Map.of("httpClient.proxy.http.host", "localhost", "httpClient.proxy.http.port", String.valueOf(wireMockServer.port()))
                )
            );
        NewApplicationEntity application = new NewApplicationEntity();
        ApplicationSettings applicationSettings = new ApplicationSettings();
        applicationSettings.setOauth(new OAuthClientSettings());
        application.setSettings(applicationSettings);

        ClientRegistrationProvider provider = new ClientRegistrationProvider();
        provider.setId("CRP_ID");
        provider.setName("name");
        provider.setDiscoveryEndpoint("http://idp.example/am");
        provider.setInitialAccessTokenType(InitialAccessTokenType.CLIENT_CREDENTIALS);
        provider.setClientId("dcr-client");
        provider.setClientSecret("dcr-secret");
        when(
            mockClientRegistrationProviderRepository.findAllByEnvironment(eq(GraviteeContext.getExecutionContext().getEnvironmentId()))
        ).thenReturn(newSet(provider));

        wireMockServer.stubFor(
            get(urlEqualTo("/am"))
                .withHeader("Host", equalTo("idp.example"))
                .willReturn(
                    aResponse().withBody(
                        "{\"token_endpoint\": \"http://idp.example/tokenEp\",\"registration_endpoint\": \"http://idp.example/registrationEp\"}"
                    )
                )
        );
        wireMockServer.stubFor(
            post(urlEqualTo("/tokenEp"))
                .withHeader("Host", equalTo("idp.example"))
                .willReturn(aResponse().withBody("{\"access_token\": \"myToken\"}"))
        );
        wireMockServer.stubFor(
            post(urlEqualTo("/registrationEp"))
                .withHeader("Host", equalTo("idp.example"))
                .willReturn(aResponse().withBody("{ \"client_name\": \"gravitee\"}"))
        );

        ClientRegistrationResponse clientRegistration = clientRegistrationService.register(
            GraviteeContext.getExecutionContext(),
            application
        );

        assertEquals("gravitee", clientRegistration.getClientName());
        wireMockServer.verify(getRequestedFor(urlEqualTo("/am")).withHeader("Host", equalTo("idp.example")));
        wireMockServer.verify(postRequestedFor(urlEqualTo("/tokenEp")).withHeader("Host", equalTo("idp.example")));
        wireMockServer.verify(postRequestedFor(urlEqualTo("/registrationEp")).withHeader("Host", equalTo("idp.example")));
    }

    @Test
    public void shouldRegisterProvider_withAdditionalClientMetadata() throws TechnicalException {
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        Map<String, String> additionalClientMetadata = new HashMap<>();
        additionalClientMetadata.put("policy_uri", "https://example.com/policy");
        oAuthClientSettings.setAdditionalClientMetadata(additionalClientMetadata);

        NewApplicationEntity application = setupApplicationAndProvider(
            oAuthClientSettings,
            "{ \"client_name\": \"gravitee\", \"policy_uri\": \"https://example.com/policy\"}"
        );

        ClientRegistrationResponse clientRegistration = clientRegistrationService.register(
            GraviteeContext.getExecutionContext(),
            application
        );
        assertNotNull("Result is null", clientRegistration);

        assertEquals(clientRegistration.getClientName(), "gravitee");
        assertEquals("https://example.com/policy", clientRegistration.getPolicyUri());
    }

    @Test
    public void should_prefer_the_application_software_id_over_the_provider_one() throws TechnicalException {
        OAuthClientSettings oAuthClientSettings = new OAuthClientSettings();
        oAuthClientSettings.setAdditionalClientMetadata(Map.of("software_id", "APP_TEMPLATE"));

        NewApplicationEntity application = setupApplicationAndProvider(
            oAuthClientSettings,
            "{ \"client_name\": \"gravitee\"}",
            "PROVIDER_TEMPLATE"
        );

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application);

        wireMockServer.verify(
            postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.software_id", equalTo("APP_TEMPLATE")))
        );
    }

    @Test
    public void should_fall_back_on_the_provider_software_id_when_the_application_has_none() throws TechnicalException {
        NewApplicationEntity application = setupApplicationAndProvider(
            new OAuthClientSettings(),
            "{ \"client_name\": \"gravitee\"}",
            "PROVIDER_TEMPLATE"
        );

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application);

        wireMockServer.verify(
            postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.software_id", equalTo("PROVIDER_TEMPLATE")))
        );
    }

    private @NotNull NewApplicationEntity setupApplicationAndProvider(
        OAuthClientSettings oAuthClientSettings,
        String registrationEndpointResponse
    ) throws TechnicalException {
        return setupApplicationAndProvider(oAuthClientSettings, registrationEndpointResponse, null);
    }

    private @NotNull NewApplicationEntity setupApplicationAndProvider(
        OAuthClientSettings oAuthClientSettings,
        String registrationEndpointResponse,
        String providerSoftwareId
    ) throws TechnicalException {
        NewApplicationEntity application = new NewApplicationEntity();

        ApplicationSettings applicationSettings = new ApplicationSettings();
        applicationSettings.setOauth(oAuthClientSettings);
        application.setSettings(applicationSettings);

        ClientRegistrationProvider provider = new ClientRegistrationProvider();
        provider.setId("CRP_ID");
        provider.setName("name");
        provider.setDiscoveryEndpoint("http://localhost:" + wireMockServer.port() + "/am");
        provider.setSoftwareId(providerSoftwareId);

        when(
            mockClientRegistrationProviderRepository.findAllByEnvironment(eq(GraviteeContext.getExecutionContext().getEnvironmentId()))
        ).thenReturn(newSet(provider));

        wireMockServer.stubFor(
            get(urlEqualTo("/am")).willReturn(
                aResponse().withBody(
                    "{\"token_endpoint\": \"http://localhost:" +
                        wireMockServer.port() +
                        "/tokenEp\",\"registration_endpoint\": \"http://localhost:" +
                        wireMockServer.port() +
                        "/registrationEp\"}"
                )
            )
        );
        wireMockServer.stubFor(
            post(urlEqualTo("/tokenEp")).willReturn(aResponse().withBody("{\"access_token\": \"myToken\",\"scope\": \"scope\"}"))
        );
        wireMockServer.stubFor(post(urlEqualTo("/registrationEp")).willReturn(aResponse().withBody(registrationEndpointResponse)));
        return application;
    }
}
