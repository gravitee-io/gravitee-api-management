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
package io.gravitee.gamma.rest.resources.live_session;

import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StopLiveSessionUseCase;
import io.gravitee.gamma.rest.resources.live_session.dto.LiveSessionDto;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/** One live session of an environment, reached through {@link LiveSessionsResource}. */
@Produces(MediaType.APPLICATION_JSON)
public class LiveSessionResource {

    @Inject
    private PermissionService permissionService;

    @Inject
    private GetLiveSessionUseCase getLiveSessionUseCase;

    @Inject
    private StopLiveSessionUseCase stopLiveSessionUseCase;

    /**
     * Checks the permission by hand, once the session is read: the URL does not name its API. {@code @Permissions} would
     * take the one of the query, and let a caller name an API there and read a session of another.
     * <p>
     * The check does not find a deleted API for a caller who is not an organization administrator: its 404 would give
     * the id of the API, so the session answers the 404 of an unknown session instead.
     */
    @GET
    public LiveSessionDto getLiveSession(@PathParam("sessionId") String sessionId) {
        var environmentId = LiveSessionsResource.identifiedCaller().environmentId();
        var session = getLiveSessionUseCase.execute(new GetLiveSessionUseCase.Input(environmentId, sessionId)).session();
        if (!hasPermission(session.session(), RolePermissionAction.READ)) {
            throw new ForbiddenAccessException();
        }
        return LiveSessionDto.from(session);
    }

    /**
     * Checks the permission by hand, once the session is read: the URL does not name its API. {@code @Permissions} would
     * take the one of the query, and let a caller name an API there and stop a session of another. As for the read, a
     * deleted API answers the 404 of an unknown session.
     * <p>
     * A session already stopped or expired is left as it is, with the same answer.
     */
    @POST
    @Path("_stop")
    public Response stopLiveSession(@PathParam("sessionId") String sessionId) {
        var auditInfo = LiveSessionsResource.identifiedCaller();
        var session = getLiveSessionUseCase.execute(new GetLiveSessionUseCase.Input(auditInfo.environmentId(), sessionId)).session();
        if (!hasPermission(session.session(), RolePermissionAction.UPDATE)) {
            throw new ForbiddenAccessException();
        }
        stopLiveSessionUseCase.execute(new StopLiveSessionUseCase.Input(auditInfo, sessionId));
        return Response.noContent().build();
    }

    private boolean hasPermission(LiveSession session, RolePermissionAction action) {
        try {
            return permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_LIVE_SESSION,
                session.apiId(),
                action
            );
        } catch (ApiNotFoundException e) {
            throw new LiveSessionNotFoundException(session.id());
        }
    }
}
