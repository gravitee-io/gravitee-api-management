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

import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.security.utils.AuthoritiesProvider;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.Set;
import javax.inject.Singleton;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@Singleton
@Slf4j
public class ConsoleAuthenticationResource extends AbstractAuthenticationResource {

    private static final String PORTAL_NEXT_VERSION = "next";
    private static final String PORTAL_NEXT_PATH = "/next";

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    private AuthoritiesProvider authoritiesProvider;

    @GET
    public Response redirectTo(
        @QueryParam("version") String version,
        @QueryParam("token") String token,
        @Context final HttpServletResponse httpResponse
    ) {
        try {
            final DecodedJWT jwt = JWT.require(Algorithm.HMAC256(environment.getProperty("jwt.secret")))
                .withIssuer(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER))
                .withClaim(JWTHelper.Claims.TOKEN_TYPE, JWTHelper.TokenType.CONSOLE_REDIRECT)
                .build()
                .verify(token);

            // Initialize execution context from management API token.
            final String organizationId = jwt.getClaim(JWTHelper.Claims.ORG).asString();
            final String environmentId = GraviteeContext.getCurrentEnvironment() != null
                ? GraviteeContext.getCurrentEnvironment()
                : GraviteeContext.getDefaultEnvironment();

            ExecutionContext executionContext = new ExecutionContext(organizationId, environmentId);
            GraviteeContext.fromExecutionContext(executionContext);

            // Retrieve the user.
            final UserEntity user = userService.findById(executionContext, jwt.getSubject());
            if (!"ACTIVE".equals(user.getStatus())) {
                throw new UserNotActiveException(user.getId());
            }

            //set user to Authentication Context
            final Set<GrantedAuthority> authorities = authoritiesProvider.retrieveAuthorities(user.getId(), organizationId, environmentId);

            UserDetails userDetails = new UserDetails(user.getId(), "", authorities);
            userDetails.setOrganizationId(user.getOrganizationId());
            userDetails.setEmail(user.getEmail());
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(userDetails, null, authorities));

            // connect the user
            super.connectUser(jwt.getSubject(), httpResponse);
            String url = installationAccessQueryService.getPortalUrl(environmentId);
            var versionQueryParam = version != null && version.equals(PORTAL_NEXT_VERSION) ? PORTAL_NEXT_PATH : "";
            url += versionQueryParam;
            // Redirect the user.
            return Response.temporaryRedirect(new URI(url)).build();
        } catch (JWTDecodeException e) {
            log.warn("Console authentication rejected: the token is missing or is not a valid JWT");
            return Response.status(Response.Status.BAD_REQUEST).build();
        } catch (JWTVerificationException e) {
            log.warn("Console authentication rejected: the token failed verification: {}", e.getMessage());
            return Response.status(Response.Status.UNAUTHORIZED).build();
        } catch (UserNotActiveException e) {
            log.warn("Console authentication rejected: the user {} is not active", e.getParameters().get("user"));
            return Response.status(Response.Status.UNAUTHORIZED).build();
        } catch (UserNotFoundException e) {
            log.error("Authentication failed", e);
            return Response.status(Response.Status.FORBIDDEN).build();
        } catch (Exception e) {
            log.error("Error occurred when trying to log user using external authentication provider.", e);
            return Response.serverError().build();
        } finally {
            GraviteeContext.cleanContext();
        }
    }
}
