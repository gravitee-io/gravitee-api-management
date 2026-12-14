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
package io.gravitee.rest.api.portal.rest.resource;

import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.apim.core.portal.model.PortalHost;
import io.gravitee.apim.core.portal.use_case.ResolvePortalUiUseCase;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.EnvironmentNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import jakarta.inject.Inject;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.URISyntaxException;
import lombok.CustomLog;

@Path("/ui/_routing")
@CustomLog
public class PortalUiRoutingResource {

    @Inject
    private ResolvePortalUiUseCase resolvePortalUi;

    @HEAD
    public Response head(@Context HttpHeaders headers) {
        return route(headers);
    }

    @GET
    public Response route(@Context HttpHeaders headers) {
        try {
            var host = parseHost(headers.getHeaderString("Host"));
            var route = PortalUiRoute.parse(headers.getHeaderString("X-Portal-Original-Path"));
            var selection = resolvePortalUi.execute(
                host,
                GraviteeContext.getExecutionContext(),
                route.entry(),
                headers.getHeaderString("X-Portal-Environment-Id")
            );
            return response(Response.Status.NO_CONTENT).header("X-Accel-Redirect", route.destination(selection)).build();
        } catch (BadRequestException e) {
            return response(Response.Status.BAD_REQUEST).build();
        } catch (NotFoundException | EnvironmentNotFoundException e) {
            return response(Response.Status.NOT_FOUND).build();
        } catch (TechnicalManagementException | TechnicalDomainException e) {
            log.error("Unable to resolve the portal UI", e);
            return response(Response.Status.SERVICE_UNAVAILABLE).build();
        }
    }

    private static PortalHost parseHost(String raw) {
        var host = PortalHost.parse(raw).orElseThrow(BadRequestException::new);
        try {
            // Also check DNS labels and IPv6 syntax, which the shared portal host parser treats leniently.
            var authority = new URI("http://" + host.value()).parseServerAuthority();
            if (authority.getPort() == 0) {
                throw new BadRequestException();
            }
            return host;
        } catch (URISyntaxException e) {
            throw new BadRequestException();
        }
    }

    private static Response.ResponseBuilder response(Response.Status status) {
        return Response.status(status).header(HttpHeaders.CACHE_CONTROL, "private, no-store");
    }
}
