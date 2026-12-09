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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ClientRegistrationService_RegisterTest {

    @InjectMocks
    private ClientRegistrationServiceImpl clientRegistrationService = new ClientRegistrationServiceImpl();

    @Mock
    private ClientRegistrationProviderRepository mockClientRegistrationProviderRepository;

    @Spy
    private ConfigurableEnvironment environment = new StandardEnvironment();

    private final WireMockServer wireMockServer = new WireMockServer(Options.DYNAMIC_PORT);

    @BeforeEach
    public void setup() {
        wireMockServer.start();
    }

    @AfterEach
    public void tearDown() {
        wireMockServer.stop();
    }

    @Test
    public void shouldRegisterProvider() throws TechnicalException {
        NewApplicationEntity application = setupApplicationAndProvider(new OAuthClientSettings(), "{ \"client_name\": \"gravitee\"}");

        ClientRegistrationResponse clientRegistration = clientRegistrationService.register(
            GraviteeContext.getExecutionContext(),
            application,
            null
        );
        assertNotNull(clientRegistration, "Result is null");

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
            application,
            null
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
            application,
            null
        );
        assertNotNull(clientRegistration, "Result is null");

        assertEquals(clientRegistration.getClientName(), "gravitee");
        assertEquals("https://example.com/policy", clientRegistration.getPolicyUri());
    }

    @Test
    public void should_inject_mapped_claims_into_dcr_request_body() throws TechnicalException {
        NewApplicationEntity application = new NewApplicationEntity();
        ApplicationSettings applicationSettings = new ApplicationSettings();
        applicationSettings.setOauth(new OAuthClientSettings());
        application.setSettings(applicationSettings);

        ClientRegistrationProvider provider = new ClientRegistrationProvider();
        provider.setId("CRP_ID");
        provider.setName("name");
        provider.setDiscoveryEndpoint("http://localhost:" + wireMockServer.port() + "/am");
        // 'org_id' is present in the user claims and should be injected at a nested path; 'tenant' is mapped but
        // absent from the user claims and must be skipped.
        provider.setClaimMappings(Map.of("org_id", "metadata.organization", "tenant", "metadata.tenant"));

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
        wireMockServer.stubFor(post(urlEqualTo("/registrationEp")).willReturn(aResponse().withBody("{ \"client_name\": \"gravitee\"}")));

        Map<String, String> idpClaims = Map.of("org_id", "org_acme_12345");

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application, idpClaims);

        // the mapped, present claim is injected at the nested DCR field path
        wireMockServer.verify(
            postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(
                matchingJsonPath("$.metadata.organization", equalTo("org_acme_12345"))
            )
        );
        // the mapped but missing 'tenant' claim is skipped: no request carried metadata.tenant
        wireMockServer.verify(0, postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.metadata.tenant")));
    }

    @Test
    public void should_not_inject_into_a_standard_field() throws TechnicalException {
        NewApplicationEntity application = new NewApplicationEntity();
        ApplicationSettings applicationSettings = new ApplicationSettings();
        OAuthClientSettings oauth = new OAuthClientSettings();
        oauth.setApplicationType("web");
        applicationSettings.setOauth(oauth);
        application.setSettings(applicationSettings);
        application.setName("Original Name");

        ClientRegistrationProvider provider = new ClientRegistrationProvider();
        provider.setId("CRP_ID");
        provider.setName("name");
        provider.setDiscoveryEndpoint("http://localhost:" + wireMockServer.port() + "/am");
        // a mapping onto a standard field (client_name) is not injectable — the allowlist skips it defensively
        provider.setClaimMappings(Map.of("org_id", "client_name"));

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
        wireMockServer.stubFor(post(urlEqualTo("/registrationEp")).willReturn(aResponse().withBody("{ \"client_name\": \"gravitee\"}")));

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application, Map.of("org_id", "Injected Name"));

        // the claim value never reaches the standard client_name field
        wireMockServer.verify(
            0,
            postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.client_name", equalTo("Injected Name")))
        );
    }

    @Test
    public void should_inject_nothing_when_no_claim_mappings_configured() throws TechnicalException {
        NewApplicationEntity application = setupApplicationAndProvider(new OAuthClientSettings(), "{ \"client_name\": \"gravitee\"}");
        // provider has no claimMappings; even with user claims present, nothing is injected
        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application, Map.of("org_id", "org_acme_12345"));

        // no mappings → nothing injected: no request carried a metadata field
        wireMockServer.verify(0, postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.metadata")));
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

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application, null);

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

        clientRegistrationService.register(GraviteeContext.getExecutionContext(), application, null);

        wireMockServer.verify(
            postRequestedFor(urlEqualTo("/registrationEp")).withRequestBody(matchingJsonPath("$.software_id", equalTo("PROVIDER_TEMPLATE")))
        );
    }

    private NewApplicationEntity setupApplicationAndProvider(OAuthClientSettings oAuthClientSettings, String registrationEndpointResponse)
        throws TechnicalException {
        return setupApplicationAndProvider(oAuthClientSettings, registrationEndpointResponse, null);
    }

    private NewApplicationEntity setupApplicationAndProvider(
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
