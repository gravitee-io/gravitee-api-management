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
package io.gravitee.rest.api.portal.rest.resource.auth;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static jakarta.ws.rs.client.Entity.form;
import static jakarta.ws.rs.client.Entity.text;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.el.exceptions.ExpressionEvaluationException;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.configuration.identity.ClientAuthenticationMethod;
import io.gravitee.rest.api.model.configuration.identity.GroupMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.IdentityProviderType;
import io.gravitee.rest.api.model.configuration.identity.RoleMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.SocialIdentityProviderEntity;
import io.gravitee.rest.api.portal.rest.model.Token;
import io.gravitee.rest.api.portal.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.exceptions.EmailRequiredException;
import jakarta.ws.rs.core.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Christophe LANNOY (chrislannoy.java at gmail.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
class OAuth2AuthenticationResourceTest extends AbstractResourceTest {

    private static final String USER_SOURCE_OAUTH2 = "oauth2";

    private WireMockServer wireMockServer;

    @Override
    protected String contextPath() {
        return "auth/oauth2/" + USER_SOURCE_OAUTH2;
    }

    private SocialIdentityProviderEntity identityProvider = null;

    @BeforeEach
    void init() {
        identityProvider = new SocialIdentityProviderEntity() {
            @Override
            public String getId() {
                return USER_SOURCE_OAUTH2;
            }

            @Override
            public IdentityProviderType getType() {
                return IdentityProviderType.OIDC;
            }

            @Override
            public String getAuthorizationEndpoint() {
                return null;
            }

            @Override
            public String getTokenEndpoint() {
                return "http://localhost:" + wireMockServer.port() + "/token";
            }

            @Override
            public String getUserInfoEndpoint() {
                return "http://localhost:" + wireMockServer.port() + "/userinfo";
            }

            @Override
            public List<String> getRequiredUrlParams() {
                return null;
            }

            @Override
            public List<String> getOptionalUrlParams() {
                return null;
            }

            @Override
            public List<String> getScopes() {
                return null;
            }

            @Override
            public String getDisplay() {
                return null;
            }

            @Override
            public String getColor() {
                return null;
            }

            @Override
            public String getClientSecret() {
                return "the_client_secret";
            }

            private Map<String, String> userProfileMapping = new HashMap<>();

            @Override
            public Map<String, String> getUserProfileMapping() {
                return userProfileMapping;
            }

            private List<GroupMappingEntity> groupMappings = new ArrayList<>();

            @Override
            public List<GroupMappingEntity> getGroupMappings() {
                return groupMappings;
            }

            private List<RoleMappingEntity> roleMappings = new ArrayList<>();

            @Override
            public List<RoleMappingEntity> getRoleMappings() {
                return roleMappings;
            }

            @Override
            public boolean isEmailRequired() {
                return true;
            }

            @Override
            public String getTokenIntrospectionEndpoint() {
                return "http://localhost:" + wireMockServer.port() + "/introspect";
            }

            @Override
            public String getClientId() {
                return "the_client_id";
            }
        };

        when(socialIdentityProviderService.findById(eq(USER_SOURCE_OAUTH2), any())).thenReturn(identityProvider);
        cleanEnvironment();
        cleanRolesGroupMapping();
        reset(userService, groupService, roleService, membershipService);

        wireMockServer = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        wireMockServer.start();
        configureFor("localhost", wireMockServer.port());
    }

    @AfterEach
    void cleanUp() {
        wireMockServer.stop();
    }

    private void cleanEnvironment() {
        identityProvider.getUserProfileMapping().clear();
    }

    private void cleanRolesGroupMapping() {
        identityProvider.getGroupMappings().clear();
        identityProvider.getRoleMappings().clear();
    }

    @Test
    void shouldConnectUser() throws Exception {
        // -- MOCK
        //mock environment
        mockDefaultEnvironment();

        //mock oauth2 exchange authorisation code for access token
        mockExchangeAuthorizationCodeForAccessToken();

        //mock oauth2 user info call
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));

        //mock DB find user by name
        UserEntity userEntity = mockUserEntity();

        when(
            userService.createOrUpdateUserFromSocialIdentityProvider(
                eq(GraviteeContext.getExecutionContext()),
                eq(identityProvider),
                anyString(),
                any(),
                any()
            )
        ).thenReturn(userEntity);

        //mock DB user connect
        when(userService.connect(GraviteeContext.getExecutionContext(), userEntity.getId())).thenReturn(userEntity);

        // -- CALL

        final MultivaluedMap<String, String> payload = createPayload("the_client_id", "http://localhost/callback", "CoDe");

        Response response = target().request().post(form(payload));

        // -- VERIFY
        verify(userService, times(1)).createOrUpdateUserFromSocialIdentityProvider(
            eq(GraviteeContext.getExecutionContext()),
            eq(identityProvider),
            anyString(),
            any(),
            any()
        );
        verify(userService, times(1)).connect(GraviteeContext.getExecutionContext(), userEntity.getSourceId());

        assertEquals(HttpStatusCode.OK_200, response.getStatus());

        // verify response body
        //        verifyUserInResponseBody(response);

        // verify jwt token
        verifyJwtToken(response);
    }

    private void verifyJwtToken(Response response) throws JWTVerificationException {
        Token responseToken = response.readEntity(Token.class);
        assertEquals("BEARER", responseToken.getTokenType().name());

        String token = responseToken.getToken();

        Algorithm algorithm = Algorithm.HMAC256("test-only-jwt-secret-for-rest-resource-tests");
        JWTVerifier jwtVerifier = JWT.require(algorithm)
            .withIssuer("gravitee-management-auth")
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
            .build();

        DecodedJWT jwt = jwtVerifier.verify(token);

        assertEquals("janedoe@example.com", jwt.getSubject());

        assertEquals("Jane", jwt.getClaim("firstname").asString());
        assertEquals("gravitee-management-auth", jwt.getClaim("iss").asString());
        assertEquals("janedoe@example.com", jwt.getClaim("sub").asString());
        assertEquals("janedoe@example.com", jwt.getClaim("email").asString());
        assertEquals("Doe", jwt.getClaim("lastname").asString());
        assertEquals("My-organization", jwt.getClaim("org").asString());
    }

    private void verifyJwtTokenIsNotPresent(Response response) throws JWTVerificationException {
        assertNull(response.getCookies().get(HttpHeaders.AUTHORIZATION));
    }

    private MultivaluedMap<String, String> createPayload(String clientId, String redirectUri, String code) {
        final MultivaluedMap<String, String> payload = new MultivaluedHashMap<>();
        payload.add("client_id", clientId);
        payload.add("redirect_uri", redirectUri);
        payload.add("code", code);
        return payload;
    }

    private UserEntity mockUserEntity() {
        UserEntity createdUser = new UserEntity();
        createdUser.setId("janedoe@example.com");
        createdUser.setSource(USER_SOURCE_OAUTH2);
        createdUser.setSourceId("janedoe@example.com");
        createdUser.setLastname("Doe");
        createdUser.setFirstname("Jane");
        createdUser.setEmail("janedoe@example.com");
        createdUser.setPicture("http://example.com/janedoe/me.jpg");
        createdUser.setOrganizationId("My-organization");
        return createdUser;
    }

    @Test
    void shouldNotConnectUserOn401UserInfo() throws Exception {
        // -- MOCK
        //mock environment
        mockDefaultEnvironment();

        //mock oauth2 exchange authorisation code for access token
        mockExchangeAuthorizationCodeForAccessToken();

        //mock oauth2 user info call
        mockUserInfo(
            WireMock.unauthorized().withBody(
                IOUtils.toString(read("/oauth2/json/user_info_401_response_body.json"), Charset.defaultCharset())
            )
        );

        // -- CALL

        final MultivaluedMap<String, String> payload = createPayload("the_client_id", "http://localhost/callback", "CoDe");

        Response response = target().request().post(form(payload));

        // -- VERIFY
        verify(userService, times(0)).createOrUpdateUserFromSocialIdentityProvider(
            eq(GraviteeContext.getExecutionContext()),
            eq(identityProvider),
            anyString(),
            anyString(),
            anyString()
        );
        verify(userService, times(0)).connect(eq(GraviteeContext.getExecutionContext()), anyString());

        assertEquals(HttpStatusCode.UNAUTHORIZED_401, response.getStatus());

        // verify jwt token not present

        assertFalse(response.getCookies().containsKey(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void shouldNotConnectUserWhenMissingMailInUserInfo() throws Exception {
        // -- MOCK
        //mock environment
        mockWrongEnvironment();

        //mock oauth2 exchange authorisation code for access token
        mockExchangeAuthorizationCodeForAccessToken();

        //mock oauth2 user info call
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));

        when(
            userService.createOrUpdateUserFromSocialIdentityProvider(
                eq(GraviteeContext.getExecutionContext()),
                refEq(identityProvider),
                anyString(),
                any(),
                any()
            )
        ).thenThrow(new EmailRequiredException(USER_NAME));
        // -- CALL

        final MultivaluedMap<String, String> payload = createPayload("the_client_id", "http://localhost/callback", "CoDe");

        Response response = target().request().post(form(payload));

        // -- VERIFY
        verify(userService, times(1)).createOrUpdateUserFromSocialIdentityProvider(
            eq(GraviteeContext.getExecutionContext()),
            eq(identityProvider),
            anyString(),
            any(),
            any()
        );
        verify(userService, times(0)).connect(eq(GraviteeContext.getExecutionContext()), anyString());

        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());

        // verify jwt token not present
        assertFalse(response.getCookies().containsKey(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void should_authenticate_introspection_with_basic_auth_when_no_auth_method_configured() throws Exception {
        mockDefaultEnvironment();
        mockIntrospectionEndpoint();
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())), "MyToken");
        mockConnectedUser();

        Response response = target().path("_exchange").queryParam("token", "MyToken").request().post(text(""));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        WireMock.verify(
            postRequestedFor(urlEqualTo("/introspect"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo(expectedBasicAuthorization()))
                .withRequestBody(notContaining("client_secret"))
        );
    }

    @Test
    void should_send_client_credentials_in_introspection_body_when_configured() throws Exception {
        mockDefaultEnvironment();
        identityProvider.setTokenEndpointAuthMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST);
        mockIntrospectionEndpoint();
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())), "MyToken");
        mockConnectedUser();

        Response response = target().path("_exchange").queryParam("token", "MyToken").request().post(text(""));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        WireMock.verify(
            postRequestedFor(urlEqualTo("/introspect"))
                .withHeader(HttpHeaders.AUTHORIZATION, absent())
                .withRequestBody(containing("client_secret=the_client_secret"))
                .withRequestBody(containing("client_id=the_client_id"))
        );
    }

    @Test
    void should_send_client_credentials_as_basic_auth_in_token_request_when_configured() throws Exception {
        mockDefaultEnvironment();
        identityProvider.setTokenEndpointAuthMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC);
        wireMockServer.stubFor(
            post("/token").willReturn(okJson(IOUtils.toString(read("/oauth2/json/token_response_body.json"), Charset.defaultCharset())))
        );
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));
        mockConnectedUser();

        Response response = target().request().post(form(createPayload("the_client_id", "http://localhost/callback", "CoDe")));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        WireMock.verify(
            postRequestedFor(urlEqualTo("/token"))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo(expectedBasicAuthorization()))
                .withRequestBody(notContaining("client_secret"))
        );
    }

    @Test
    void should_send_client_credentials_in_token_request_body_when_no_auth_method_configured() throws Exception {
        mockDefaultEnvironment();
        wireMockServer.stubFor(
            post("/token").willReturn(okJson(IOUtils.toString(read("/oauth2/json/token_response_body.json"), Charset.defaultCharset())))
        );
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));
        mockConnectedUser();

        Response response = target().request().post(form(createPayload("the_client_id", "http://localhost/callback", "CoDe")));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        // The default this endpoint has always used, and the claim the backwards compatibility argument rests on
        WireMock.verify(
            postRequestedFor(urlEqualTo("/token"))
                .withHeader(HttpHeaders.AUTHORIZATION, absent())
                .withRequestBody(containing("client_secret=the_client_secret"))
        );
    }

    @Test
    void should_omit_the_client_secret_when_the_provider_is_a_public_client() throws Exception {
        mockDefaultEnvironment();
        identityProvider.setClientSecret(null);
        identityProvider.setTokenEndpointAuthMethod(ClientAuthenticationMethod.NONE);
        wireMockServer.stubFor(
            post("/token").willReturn(okJson(IOUtils.toString(read("/oauth2/json/token_response_body.json"), Charset.defaultCharset())))
        );
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));
        mockConnectedUser();

        Response response = target().request().post(form(createPayload("the_client_id", "http://localhost/callback", "CoDe")));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        WireMock.verify(
            postRequestedFor(urlEqualTo("/token"))
                .withHeader(HttpHeaders.AUTHORIZATION, absent())
                .withRequestBody(containing("client_id=the_client_id"))
                .withRequestBody(notContaining("client_secret"))
        );
    }

    @Test
    void should_identify_a_public_client_on_introspection_without_a_secret() throws Exception {
        mockDefaultEnvironment();
        identityProvider.setClientSecret(null);
        identityProvider.setTokenEndpointAuthMethod(ClientAuthenticationMethod.NONE);
        mockIntrospectionEndpoint();
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())), "MyToken");
        mockConnectedUser();

        Response response = target().path("_exchange").queryParam("token", "MyToken").request().post(text(""));

        assertEquals(HttpStatusCode.OK_200, response.getStatus());
        WireMock.verify(
            postRequestedFor(urlEqualTo("/introspect"))
                .withHeader(HttpHeaders.AUTHORIZATION, absent())
                .withRequestBody(containing("client_id=the_client_id"))
                .withRequestBody(notContaining("client_secret"))
        );
    }

    @Test
    void should_report_invalid_client_on_introspection_instead_of_a_server_error() throws Exception {
        mockDefaultEnvironment();
        wireMockServer.stubFor(
            post("/introspect").willReturn(aResponse().withStatus(HttpStatusCode.UNAUTHORIZED_401).withBody(PROVIDER_REJECTION_BODY))
        );

        Response response = target().path("_exchange").queryParam("token", "MyToken").request().post(text(""));

        assertEquals(HttpStatusCode.UNAUTHORIZED_401, response.getStatus());
        String body = response.readEntity(String.class);
        assertRelaysOnlyTheErrorCode(body);
        assertTrue(body.contains("tokenEndpointAuthMethod"), "the likely cause must be named, got: " + body);
    }

    @Test
    void should_report_invalid_client_on_token_request_instead_of_an_empty_unauthorized() throws Exception {
        mockDefaultEnvironment();
        wireMockServer.stubFor(
            post("/token").willReturn(aResponse().withStatus(HttpStatusCode.UNAUTHORIZED_401).withBody(PROVIDER_REJECTION_BODY))
        );

        Response response = target().request().post(form(createPayload("the_client_id", "http://localhost/callback", "CoDe")));

        assertEquals(HttpStatusCode.UNAUTHORIZED_401, response.getStatus());
        String body = response.readEntity(String.class);
        assertRelaysOnlyTheErrorCode(body);
        assertTrue(body.contains("tokenEndpointAuthMethod"), "the likely cause must be named, got: " + body);
    }

    /** Carries detail a caller must never see, so relaying the provider's raw body fails these tests. */
    private static final String PROVIDER_REJECTION_BODY =
        "{\"error\":\"invalid_client\",\"error_description\":\"client not found in realm internal-realm-7\",\"trace\":\"provider-node-3\"}";

    private void assertRelaysOnlyTheErrorCode(String body) {
        assertTrue(body.contains("invalid_client"), "the provider's own error code must reach the caller, got: " + body);
        assertFalse(body.contains("internal-realm-7"), "the provider's response detail must not be relayed, got: " + body);
        assertFalse(body.contains("provider-node-3"), "the provider's response detail must not be relayed, got: " + body);
        assertFalse(body.contains("error_description"), "the provider's response detail must not be relayed, got: " + body);
    }

    private void mockIntrospectionEndpoint() {
        wireMockServer.stubFor(post("/introspect").willReturn(okJson("{\"active\":\"true\"}")));
    }

    private void mockConnectedUser() {
        UserEntity userEntity = mockUserEntity();
        when(
            userService.createOrUpdateUserFromSocialIdentityProvider(
                eq(GraviteeContext.getExecutionContext()),
                eq(identityProvider),
                anyString(),
                any(),
                any()
            )
        ).thenReturn(userEntity);
        when(userService.connect(GraviteeContext.getExecutionContext(), userEntity.getId())).thenReturn(userEntity);
    }

    private static String expectedBasicAuthorization() {
        return "Basic " + Base64.getEncoder().encodeToString("the_client_id:the_client_secret".getBytes(StandardCharsets.UTF_8));
    }

    private void mockUserInfo(ResponseDefinitionBuilder responseDefinitionBuilder, String expectedBearer) {
        wireMockServer.stubFor(
            get("/userinfo")
                .withHeader(HttpHeaders.ACCEPT, equalTo(MediaType.APPLICATION_JSON_TYPE.toString()))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer " + expectedBearer))
                .willReturn(responseDefinitionBuilder)
        );
    }

    private void mockUserInfo(ResponseDefinitionBuilder responseDefinitionBuilder) {
        wireMockServer.stubFor(
            get("/userinfo")
                .withHeader(HttpHeaders.ACCEPT, equalTo(MediaType.APPLICATION_JSON_TYPE.toString()))
                .withHeader(HttpHeaders.AUTHORIZATION, equalTo("Bearer 2YotnFZFEjr1zCsicMWpAA"))
                .willReturn(responseDefinitionBuilder)
        );
    }

    private void mockExchangeAuthorizationCodeForAccessToken() throws IOException {
        String tokenRequestBody =
            "" +
            "code=CoDe&" +
            "grant_type=&" +
            "redirect_uri=http%3A%2F%2Flocalhost%2Fcallback&" +
            "client_secret=the_client_secret&" +
            "client_id=the_client_id&" +
            "code_verifier=";

        wireMockServer.stubFor(
            post("/token")
                .withHeader(HttpHeaders.ACCEPT, equalTo(MediaType.APPLICATION_JSON_TYPE.toString()))
                .withRequestBody(equalTo(tokenRequestBody))
                .willReturn(okJson(IOUtils.toString(read("/oauth2/json/token_response_body.json"), Charset.defaultCharset())))
        );
    }

    private void mockDefaultEnvironment() {
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.ID, "email");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.SUB, "sub");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.FIRSTNAME, "given_name");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.LASTNAME, "family_name");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.EMAIL, "email");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.PICTURE, "picture");
    }

    private void mockWrongEnvironment() {
        mockDefaultEnvironment();
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.EMAIL, "theEmail");
        identityProvider.getUserProfileMapping().put(SocialIdentityProviderEntity.UserProfile.ID, "theEmail");
    }

    private InputStream read(String resource) {
        return this.getClass().getResourceAsStream(resource);
    }

    @Test
    void shouldNotConnectNewUserWhenWrongELGroupsMapping() throws Exception {
        // -- MOCK
        //mock environment
        mockDefaultEnvironment();

        //mock oauth2 exchange authorisation code for access token
        mockExchangeAuthorizationCodeForAccessToken();

        //mock oauth2 user info call
        mockUserInfo(okJson(IOUtils.toString(read("/oauth2/json/user_info_response_body.json"), Charset.defaultCharset())));

        //mock DB find user by name
        when(
            userService.createOrUpdateUserFromSocialIdentityProvider(
                eq(GraviteeContext.getExecutionContext()),
                eq(identityProvider),
                anyString(),
                anyString(),
                anyString()
            )
        ).thenThrow(new ExpressionEvaluationException("cannot convert from java.lang.String to boolean"));

        // -- CALL

        final MultivaluedMap<String, String> payload = createPayload("the_client_id", "http://localhost/callback", "CoDe");

        Response response = target().request().post(form(payload));

        // -- VERIFY
        verify(userService, times(1)).createOrUpdateUserFromSocialIdentityProvider(
            eq(GraviteeContext.getExecutionContext()),
            eq(identityProvider),
            any(),
            any(),
            any()
        );
        verify(userService, times(0)).connect(eq(GraviteeContext.getExecutionContext()), anyString());

        assertEquals(HttpStatusCode.INTERNAL_SERVER_ERROR_500, response.getStatus());

        // verify jwt token
        verifyJwtTokenIsNotPresent(response);
    }
}
