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
package io.gravitee.rest.api.portal.rest.resource.bootstrap;

import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.apim.core.portal.use_case.ResolvePortalBootstrapUseCase;
import io.gravitee.common.http.MediaType;
import io.gravitee.rest.api.model.bootstrap.PortalUIBootstrapEntity;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@Tag(name = "Bootstrap Portal UI")
@Path("/ui/bootstrap")
@CustomLog
public class PortalUIBootstrapResource {

    private static final String PROPERTY_HTTP_API_PORTAL_PROXY_PATH = "installation.api.proxyPath.portal";
    private static final String PROPERTY_HTTP_API_PORTAL_ENTRYPOINT = "http.api.portal.entrypoint";

    @Autowired
    protected InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    protected EnvironmentService environmentService;

    @Autowired
    protected DefaultPortalDomainService defaultPortalDomainService;

    @Autowired
    protected PortalAddressDomainService portalAddressDomainService;

    @Autowired
    protected ResolvePortalBootstrapUseCase resolveBootstrap;

    @Autowired
    private Environment environment;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Operation(summary = "Get the portal bootstrap", description = "Every users can use this service")
    @ApiResponse(
        responseCode = "200",
        description = "Portal UI bootstrap information",
        content = @Content(mediaType = MediaType.APPLICATION_JSON, schema = @Schema(implementation = PortalUIBootstrapEntity.class))
    )
    @ApiResponse(responseCode = "404", description = "Missing or inconsistent portal context")
    @ApiResponse(responseCode = "500", description = "Internal server error")
    public Response bootstrap(
        @Context final HttpServletRequest httpServletRequest,
        @Context final HttpHeaders headers,
        @QueryParam("environmentId") final String enforceEnvironmentId,
        @QueryParam("host") final String host
    ) {
        var request = GraviteeContext.getExecutionContext();
        var scope = PortalHost.parse(headers.getHeaderString(HttpHeaders.HOST)).flatMap(address ->
            resolveBootstrap.execute(address, request, enforceEnvironmentId, host)
        );
        if (scope.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).header(HttpHeaders.CACHE_CONTROL, "private, no-store").build();
        }
        var addressedPortal = scope.get().portal();
        var context = scope.get().context();
        String environmentId = context.hasEnvironmentId() ? context.getEnvironmentId() : GraviteeContext.getDefaultEnvironment();
        String organizationId = context.hasOrganizationId()
            ? context.getOrganizationId()
            : context.hasEnvironmentId()
                ? environmentService.findById(environmentId).getOrganizationId()
                : GraviteeContext.getDefaultOrganization();

        String portalId = addressedPortal
            .or(() -> defaultPortalDomainService.findDefaultOrOnly(environmentId))
            .map(portal -> portal.getId().toString())
            .orElse(null);
        // On its own host, the portal calls the Portal API there: the browser does not send back a login cookie set by
        // the Portal API of another site.
        String baseUrl = addressedPortal
            .flatMap(portalAddressDomainService::ownOrigin)
            .map(origin -> origin + getPortalProxyPath())
            .orElseGet(() -> {
                String portalApiUrl = installationAccessQueryService.getPortalAPIUrl(environmentId);
                return portalApiUrl != null ? portalApiUrl : portalApiUrlFromRequest(httpServletRequest);
            });
        return Response.ok(
            PortalUIBootstrapEntity.builder()
                .organizationId(organizationId)
                .environmentId(environmentId)
                .portalId(portalId)
                .baseURL(baseUrl)
                .build()
        )
            .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
            .build();
    }

    private String portalApiUrlFromRequest(HttpServletRequest httpServletRequest) {
        ServerHttpRequest request = new ServletServerHttpRequest(httpServletRequest);
        UriComponents uriComponents = UriComponentsBuilder.fromHttpRequest(request)
            .replacePath(getPortalProxyPath())
            .replaceQuery(null)
            .build();
        return uriComponents.toUriString();
    }

    private String getPortalProxyPath() {
        String entrypoint = environment.getProperty(PROPERTY_HTTP_API_PORTAL_ENTRYPOINT, "/portal");
        return environment.getProperty(PROPERTY_HTTP_API_PORTAL_PROXY_PATH, entrypoint);
    }
}
