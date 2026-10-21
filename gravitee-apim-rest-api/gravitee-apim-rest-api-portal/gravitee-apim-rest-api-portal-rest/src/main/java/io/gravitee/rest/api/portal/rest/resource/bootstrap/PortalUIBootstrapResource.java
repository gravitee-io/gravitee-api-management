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

import io.gravitee.apim.core.installation.domain_service.InstallationTypeDomainService;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.portal.domain_service.DefaultPortalDomainService;
import io.gravitee.apim.core.portal.domain_service.PortalAddressDomainService;
import io.gravitee.apim.core.portal.model.Portal;
import io.gravitee.apim.core.portal.model.PortalHost;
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
import jakarta.ws.rs.core.Response;
import java.util.Optional;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.util.ForwardedHeaderUtils;
import org.springframework.web.util.UriComponents;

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
    protected InstallationTypeDomainService installationTypeDomainService;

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
    @ApiResponse(responseCode = "500", description = "Internal server error")
    public Response bootstrap(
        @Context final HttpServletRequest httpServletRequest,
        @QueryParam("environmentId") final String enforceEnvironmentId,
        @QueryParam("host") final String host
    ) {
        var addressedPortal = findAddressedPortal(host, enforceEnvironmentId);
        String environmentId;
        String organizationId;
        if (addressedPortal.isPresent()) {
            environmentId = addressedPortal.get().getEnvironmentId();
            organizationId = addressedPortal.get().getOrganizationId();
        } else if (enforceEnvironmentId != null) {
            environmentId = enforceEnvironmentId;
            organizationId = environmentService.findById(environmentId).getOrganizationId();
        } else {
            environmentId = GraviteeContext.getCurrentEnvironment() != null
                ? GraviteeContext.getCurrentEnvironment()
                : GraviteeContext.getDefaultEnvironment();
            organizationId = GraviteeContext.getCurrentOrganization() != null
                ? GraviteeContext.getCurrentOrganization()
                : GraviteeContext.getDefaultOrganization();
        }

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
        ).build();
    }

    private Optional<Portal> findAddressedPortal(String rawHost, String enforceEnvironmentId) {
        if (rawHost == null) {
            return Optional.empty();
        }
        // The host is a hint from the browser: one that cannot be parsed, such as a container name, finds no portal.
        var parsed = PortalHost.parse(rawHost);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        var host = parsed.get();
        var scopeEnvironmentId = enforceEnvironmentId != null ? enforceEnvironmentId : GraviteeContext.getCurrentEnvironment();
        // This endpoint is public: without a resolved environment, a multi-tenant lookup would reveal other tenants' portals.
        if (scopeEnvironmentId == null && installationTypeDomainService.isMultiTenant()) {
            return Optional.empty();
        }
        return portalAddressDomainService.findByAddress(host, scopeEnvironmentId);
    }

    private String portalApiUrlFromRequest(HttpServletRequest httpServletRequest) {
        ServerHttpRequest request = new ServletServerHttpRequest(httpServletRequest);
        UriComponents uriComponents = ForwardedHeaderUtils.adaptFromForwardedHeaders(request.getURI(), request.getHeaders())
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
