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
package io.gravitee.rest.api.management.rest.resource.auth;

import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.API_CLAIM;
import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.APPLICATION_CLAIM;
import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.ENVIRONMENT_CLAIM;
import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.MODULE_CLAIM;
import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.ORG_CLAIM;
import static io.gravitee.rest.api.management.rest.resource.auth.CockpitAuthenticationResource.REDIRECT_URI_CLAIM;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.common.http.HttpStatusCode;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.common.utils.UUID;
import io.gravitee.rest.api.management.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.security.cookies.CookieGenerator;
import io.gravitee.rest.api.security.filter.TokenAuthenticationFilter;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.Response;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.CertificateException;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.http.client.utils.URLEncodedUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

/**
 * @author Guillaume Cusnieux (guillaume.cusnieux at graviteesource.com)
 * @author GraviteeSource Team
 */
public abstract class AbstractCloudAuthenticationResourceTest extends AbstractResourceTest {

    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String PATH = "auth/cockpit";
    private static final String JWT_ISSUER = "test-issuer";
    private static final String JWT_SUBJECT = "test-user-id";
    private static final String ISSUER = "https://gravitee.cockpit";
    private static final String KID = "cockpit";
    private static final String ALGORITHM = "RS512";
    private static final int TTL_SECONDS = 10;

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    private ApiSearchService apiSearchService;

    @Autowired
    protected Environment environment;

    @Autowired
    private CookieGenerator cookieGenerator;

    @Autowired
    private UserAccessGuard userAccessGuard;

    @Override
    protected String contextPath() {
        return "";
    }

    @Override
    protected boolean followRedirect() {
        return false;
    }

    protected abstract String getPropertyPrefix();

    protected abstract String getKeystorePropertyPrefix();

    @BeforeEach
    public void init() {
        System.setProperty(getPropertyPrefix() + ".enabled", "true");
        configureKeystore();
        reset(userService, cookieGenerator, userAccessGuard);
    }

    @AfterEach
    public void teardown() {
        System.clearProperty(getPropertyPrefix() + ".enabled");
        clearKeystore();
    }

    protected void configureKeystore() {
        System.setProperty(
            getKeystorePropertyPrefix() + ".keystore.path",
            new File(getClass().getClassLoader().getResource("auth/keystore.p12").getFile()).getAbsolutePath()
        );
        System.setProperty(getKeystorePropertyPrefix() + ".keystore.password", "keystore-secret");
        System.setProperty(getKeystorePropertyPrefix() + ".keystore.type", "PKCS12");
        System.setProperty(getKeystorePropertyPrefix() + ".keystore.key.alias", "cockpit-ca");
        System.setProperty(getPropertyPrefix() + ".connector.ws.ssl.keystore.type", "PKCS12");
    }

    protected void clearKeystore() {
        System.clearProperty(getKeystorePropertyPrefix() + ".keystore.path");
        System.clearProperty(getKeystorePropertyPrefix() + ".keystore.password");
        System.clearProperty(getKeystorePropertyPrefix() + ".keystore.type");
        System.clearProperty(getKeystorePropertyPrefix() + ".keystore.key.alias");
        System.clearProperty(getPropertyPrefix() + ".connector.ws.ssl.keystore.type");
    }

    @Test
    public void shouldNotAuthenticateIfCockpitIsNotEnabled() {
        System.clearProperty(getPropertyPrefix() + ".enabled");
        final Response response = rootTarget(PATH).queryParam("token", "test").request().get();
        assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
    }

    @Test
    public void shouldNotAuthenticateIfUserNotFound() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, null);
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenThrow(
            new UserNotFoundException(JWT_SUBJECT)
        );
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "portal", "gamma" })
    public void should_refuse_a_user_who_may_not_act_before_issuing_a_session(String application) {
        UserEntity userEntity = mockUserEntity();
        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, application);
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        doThrow(new UserNotActiveException(userEntity.getId())).when(userAccessGuard).assertCanAct(userEntity.getId());

        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();

        assertEquals(HttpStatusCode.FORBIDDEN_403, response.getStatus());
        verifyNoInteractions(cookieGenerator);
        verify(userService, never()).connect(any(), any());
    }

    @Test
    public void shouldNotAuthenticateWithInvalidToken() throws JOSEException {
        UserEntity userEntity = mockUserEntity();
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getConsoleUrl(ORGANIZATION_ID)).thenReturn(rootTarget("console").getUri().toString());
        final Response response = rootTarget(PATH).queryParam("token", "invalid").request().get();
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void shouldNotAuthenticateWithoutToken() {
        final Response response = rootTarget(PATH).request().get();
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void shouldNotAuthenticateWithTokenNotSignedByCockpit() {
        String jwt = JWT.create()
            .withSubject(JWT_SUBJECT)
            .withClaim(ORG_CLAIM, ORGANIZATION_ID)
            .withClaim(ENVIRONMENT_CLAIM, ENVIRONMENT_ID)
            .sign(Algorithm.HMAC256("not-the-cockpit-key-".repeat(2)));
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.UNAUTHORIZED_401, response.getStatus());
    }

    @Test
    public void shouldAuthenticateToConsole() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, null);
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getConsoleUrl(ORGANIZATION_ID)).thenReturn(rootTarget("console").getUri().toString());
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertTrue(response.getLocation().toString().contains("/console/#!/environment-id/"));
    }

    @Test
    public void shouldAuthenticateToConsoleAndRedirectToApi() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", "apiId", null, null);
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getConsoleUrl(ORGANIZATION_ID)).thenReturn(rootTarget("console").getUri().toString());
        when(apiSearchService.findIdByEnvironmentIdAndCrossId(ENVIRONMENT_ID, "apiId")).thenReturn(Optional.of("apiId"));
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertTrue(response.getLocation().toString().contains("/console/#!/environment-id/apis/apiId"));
    }

    @Test
    public void shouldAuthenticateToPortal() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "portal");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getPortalAPIUrl(ENVIRONMENT_ID)).thenReturn(rootTarget("portal").getUri().toString());
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertTrue(response.getLocation().toString().contains("/portal/environments/environment-id/auth/console?token="));
        assertToken(response, userEntity);
    }

    @Test
    public void shouldAuthenticateToGamma() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "gamma_console");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID, response.getLocation().toString());
    }

    @Test
    public void should_redirect_to_gamma_module_when_module_claim_is_present() {
        final Response response = authenticate("gamma_console", Map.of(MODULE_CLAIM, "aihub"));

        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID + "/aihub", response.getLocation().toString());
    }

    @Test
    public void should_redirect_to_gamma_environment_when_module_claim_is_absent() {
        final Response response = authenticate("gamma_console", Map.of());

        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID, response.getLocation().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = { "", " ", "AIHub", "../login", "aihub/apis", "aihub?x=1", "aihub#x", "//evil.example", "aihub\n" })
    public void should_ignore_invalid_module_claim(String module) {
        final Response response = authenticate("gamma_console", Map.of(MODULE_CLAIM, module));

        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID, response.getLocation().toString());
    }

    @Test
    public void should_ignore_module_claim_that_is_not_a_string() {
        final Response response = authenticate("gamma_console", Map.of(MODULE_CLAIM, 42));

        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID, response.getLocation().toString());
    }

    @Test
    public void should_ignore_module_claim_when_application_is_not_gamma() {
        when(installationAccessQueryService.getConsoleUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4000");

        final Response response = authenticate(null, Map.of(MODULE_CLAIM, "aihub"));

        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4000/#!/" + ENVIRONMENT_ID + "/", response.getLocation().toString());
    }

    @Test
    public void shouldAuthenticateToPortalFromRequest() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "portal");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(httpServletRequest.getRequestURL()).thenReturn(new StringBuffer(rootTarget(PATH).getUri().toString()));

        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertTrue(response.getLocation().toString().contains("/portal/environments/environment-id/auth/console?token="));
        assertToken(response, userEntity);
    }

    @Test
    public void shouldCarryGcatIntoSessionCookie() {
        UserEntity userEntity = mockUserEntity();
        String gcat = "Bearer cockpit-session-token";

        String jwt = this.generateJWT(
            userEntity.getId(),
            ORGANIZATION_ID,
            ENVIRONMENT_ID,
            "audience",
            null,
            null,
            "gamma_console",
            Map.of(JWTHelper.Claims.GCAT, gcat)
        );
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals(gcat, sessionCookieJwt().getClaim(JWTHelper.Claims.GCAT).asString());
    }

    @Test
    public void shouldCarryLogoutUrlIntoSessionCookie() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(
            userEntity.getId(),
            ORGANIZATION_ID,
            ENVIRONMENT_ID,
            "audience",
            null,
            null,
            "gamma_console",
            Map.of(JWTHelper.Claims.GCAT, "Bearer cockpit-session-token", JWTHelper.Claims.LOGOUT_URL, "https://ai-hub.gravitee.io/logout")
        );
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("https://ai-hub.gravitee.io/logout", sessionCookieJwt().getClaim(JWTHelper.Claims.LOGOUT_URL).asString());
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "javascript:alert(document.cookie)", "http://ai-hub.gravitee.io/logout", "https://", "https:///logout", "", " ", "not a url",
        }
    )
    public void shouldLeaveOutALogoutUrlThatIsNotAnHttpsUrl(String logoutUrl) {
        assertLogoutUrlLeftOutOfSessionCookie(logoutUrl);
    }

    @Test
    public void shouldLeaveOutALogoutUrlThatIsNotAString() {
        assertLogoutUrlLeftOutOfSessionCookie(42);
    }

    private void assertLogoutUrlLeftOutOfSessionCookie(Object logoutUrl) {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(
            userEntity.getId(),
            ORGANIZATION_ID,
            ENVIRONMENT_ID,
            "audience",
            null,
            null,
            "gamma_console",
            Map.of(JWTHelper.Claims.GCAT, "Bearer cockpit-session-token", JWTHelper.Claims.LOGOUT_URL, logoutUrl)
        );
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertNull(sessionCookieJwt().getClaim(JWTHelper.Claims.LOGOUT_URL).asString());
        assertEquals("Bearer cockpit-session-token", sessionCookieJwt().getClaim(JWTHelper.Claims.GCAT).asString());
    }

    @Test
    public void shouldNotAddGcatToSessionCookieWhenCockpitTokenHasNone() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "gamma_console");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertNull(sessionCookieJwt().getClaim(JWTHelper.Claims.GCAT).asString());
        assertNull(sessionCookieJwt().getClaim(JWTHelper.Claims.LOGOUT_URL).asString());
    }

    @Test
    public void shouldNotAuthenticateWithFormPostIfCockpitIsNotEnabled() {
        System.clearProperty(getPropertyPrefix() + ".enabled");
        final Response response = postToken("test");
        assertEquals(HttpStatusCode.NOT_FOUND_404, response.getStatus());
    }

    @Test
    public void shouldNotAuthenticateWithInvalidTokenInFormPost() {
        final Response response = postToken("invalid");
        assertEquals(HttpStatusCode.BAD_REQUEST_400, response.getStatus());
    }

    @Test
    public void shouldAuthenticateToGammaWithFormPost() {
        UserEntity userEntity = mockUserEntity();
        String gcat = "Bearer cockpit-session-token";

        String jwt = this.generateJWT(
            userEntity.getId(),
            ORGANIZATION_ID,
            ENVIRONMENT_ID,
            "audience",
            null,
            null,
            "gamma_console",
            Map.of(JWTHelper.Claims.GCAT, gcat)
        );
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = postToken(jwt);
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        assertEquals("http://localhost:4200/environments/" + ENVIRONMENT_ID, response.getLocation().toString());
        assertEquals(gcat, sessionCookieJwt().getClaim(JWTHelper.Claims.GCAT).asString());
    }

    @Test
    public void shouldRecordConnectionWhenAuthenticatingToConsole() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, null);
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getConsoleUrl(ORGANIZATION_ID)).thenReturn(rootTarget("console").getUri().toString());
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        verify(userService).connect(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID), userEntity.getId());
    }

    @Test
    public void shouldRecordConnectionWhenAuthenticatingToGamma() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "gamma_console");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        verify(userService).connect(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID), userEntity.getId());
    }

    @Test
    public void shouldRecordConnectionWhenAuthenticatingToGammaWithFormPost() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "gamma_console");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        final Response response = postToken(jwt);
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        verify(userService).connect(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID), userEntity.getId());
    }

    @Test
    public void shouldLeaveConnectionToPortalWhenAuthenticatingToPortal() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "portal");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getPortalAPIUrl(ENVIRONMENT_ID)).thenReturn(rootTarget("portal").getUri().toString());
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.SEE_OTHER_303, response.getStatus());
        verify(userService, never()).connect(any(), any());
    }

    @Test
    public void shouldNotOpenSessionWhenConnectionCannotBeRecorded() {
        UserEntity userEntity = mockUserEntity();

        String jwt = this.generateJWT(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID, "audience", null, null, "gamma_console");
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(userService.connect(new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID), userEntity.getId())).thenThrow(
            new TechnicalManagementException("connection not recorded")
        );
        final Response response = rootTarget(PATH).queryParam("token", jwt).request().get();
        assertEquals(HttpStatusCode.INTERNAL_SERVER_ERROR_500, response.getStatus());
        verify(cookieGenerator, never()).generate(any(), any());
    }

    private JWTVerifier sessionVerifier() {
        return JWT.require(Algorithm.HMAC256(environment.getProperty("jwt.secret")))
            .withIssuer(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.SESSION)
            .build();
    }

    private JWTVerifier consoleRedirectVerifier() {
        return JWT.require(Algorithm.HMAC256(environment.getProperty("jwt.secret")))
            .withIssuer(JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER)
            .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.CONSOLE_REDIRECT)
            .build();
    }

    private Response authenticate(String application, Map<String, Object> additionalClaims) {
        UserEntity userEntity = mockUserEntity();
        String jwt = this.generateJWT(
            userEntity.getId(),
            ORGANIZATION_ID,
            ENVIRONMENT_ID,
            "audience",
            null,
            null,
            application,
            additionalClaims
        );
        when(userService.findBySource(ORGANIZATION_ID, "cockpit", userEntity.getId(), true)).thenReturn(userEntity);
        when(authoritiesProvider.retrieveAuthorities(userEntity.getId(), ORGANIZATION_ID, ENVIRONMENT_ID)).thenReturn(Set.of());
        when(installationAccessQueryService.getGammaUrl(ORGANIZATION_ID)).thenReturn("http://localhost:4200");
        return rootTarget(PATH).queryParam("token", jwt).request().get();
    }

    private Response postToken(String token) {
        return rootTarget(PATH).request().post(Entity.form(new Form("token", token)));
    }

    /** The cookie generator is a mock in the test context, so the session cookie is read from what the resource asked it to build. */
    private DecodedJWT sessionCookieJwt() {
        ArgumentCaptor<String> cookieValue = ArgumentCaptor.forClass(String.class);
        verify(cookieGenerator).generate(eq(TokenAuthenticationFilter.AUTH_COOKIE_NAME), cookieValue.capture());
        String token = cookieValue.getValue().substring("Bearer%20".length());
        return sessionVerifier().verify(token);
    }

    /** The Portal receives a short-lived redirect token, never a session token it could replay. */
    private void assertToken(Response response, UserEntity userEntity) {
        String token = URLEncodedUtils.parse(response.getLocation(), "UTF-8")
            .stream()
            .filter(pair -> "token".equalsIgnoreCase(pair.getName()))
            .findFirst()
            .get()
            .getValue();
        final DecodedJWT decodedJwt = consoleRedirectVerifier().verify(token);
        assertNotNull(decodedJwt);
        assertNotNull(decodedJwt.getId());
        assertNotNull(decodedJwt.getExpiresAt());
        assertNotNull(decodedJwt.getSubject());
        assertNotNull(decodedJwt.getIssuer());
        assertNotNull(decodedJwt.getIssuedAt());
        assertNotNull(decodedJwt.getClaim(JWTHelper.Claims.PERMISSIONS));
        assertEquals(userEntity.getEmail(), decodedJwt.getClaim(JWTHelper.Claims.EMAIL).asString());
        assertEquals(userEntity.getFirstname(), decodedJwt.getClaim(JWTHelper.Claims.FIRSTNAME).asString());
        assertEquals(userEntity.getLastname(), decodedJwt.getClaim(JWTHelper.Claims.LASTNAME).asString());
        assertEquals(ORGANIZATION_ID, decodedJwt.getClaim(JWTHelper.Claims.ORG).asString());
    }

    protected PrivateKey signingKey() throws GeneralSecurityException, IOException {
        KeyStore keystore = this.loadKeyStore(
            System.getProperty(getKeystorePropertyPrefix() + ".keystore.type"),
            System.getProperty(getKeystorePropertyPrefix() + ".keystore.path"),
            System.getProperty(getKeystorePropertyPrefix() + ".keystore.password")
        );
        return (PrivateKey) keystore.getKey(
            System.getProperty(getKeystorePropertyPrefix() + ".keystore.key.alias"),
            System.getProperty(getKeystorePropertyPrefix() + ".keystore.password").toCharArray()
        );
    }

    private KeyStore loadKeyStore(String type, String path, String password) throws CertificateException {
        if (password == null) {
            throw new CertificateException("keystore password can't be null");
        }
        try (InputStream is = new File(path).toURI().toURL().openStream()) {
            final KeyStore keystore = KeyStore.getInstance(type);
            keystore.load(is, password.toCharArray());
            return keystore;
        } catch (Exception e) {
            throw new CertificateException(String.format("Unable to load keystore %s", path), e);
        }
    }

    private String generateJWT(
        String userId,
        String organizationId,
        String environmentId,
        String audience,
        String apiId,
        String redirectUri,
        String application
    ) {
        return generateJWT(userId, organizationId, environmentId, audience, apiId, redirectUri, application, Map.of());
    }

    private String generateJWT(
        String userId,
        String organizationId,
        String environmentId,
        String audience,
        String apiId,
        String redirectUri,
        String application,
        Map<String, Object> additionalClaims
    ) {
        var issueTime = TimeProvider.now();
        var expirationTime = issueTime.plusSeconds(TTL_SECONDS);
        try {
            PrivateKey privateKey = signingKey();

            JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .jwtID(UUID.random().toString())
                .issuer(ISSUER)
                .issueTime(new Date(issueTime.toInstant().toEpochMilli()))
                .expirationTime(new Date(expirationTime.toInstant().toEpochMilli()))
                .subject(userId)
                .audience(audience)
                .claim(ORG_CLAIM, organizationId)
                .claim(ENVIRONMENT_CLAIM, environmentId)
                .claim(API_CLAIM, apiId)
                .claim(APPLICATION_CLAIM, application)
                .claim(REDIRECT_URI_CLAIM, redirectUri);
            additionalClaims.forEach(claimsBuilder::claim);
            var claims = claimsBuilder.build();

            // Sign then serialize the JWT.
            var signer = new RSASSASigner(privateKey);
            var header = new JWSHeader.Builder(new JWSAlgorithm(ALGORITHM)).keyID(KID).build();
            SignedJWT signedJWT = new SignedJWT(header, claims);
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (GeneralSecurityException | IOException | JOSEException e) {
            throw new RuntimeException(e);
        }
    }

    private UserEntity mockUserEntity() {
        UserEntity createdUser = new UserEntity();
        createdUser.setId(JWT_SUBJECT);
        createdUser.setOrganizationId(ORGANIZATION_ID);
        createdUser.setSource(JWT_ISSUER);
        createdUser.setSourceId(JWT_SUBJECT);
        createdUser.setLastname("Doe");
        createdUser.setFirstname("Jane");
        createdUser.setEmail("janedoe@example.com");
        createdUser.setPicture("http://example.com/janedoe/me.jpg");
        return createdUser;
    }
}
