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

import io.gravitee.apim.plugin.gamma.api.audit.CurrentAuditInfo;
import io.gravitee.gamma.rest.core.live_session.exception.LiveSessionNotFoundException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.model.UpdateLiveSessionCommand;
import io.gravitee.gamma.rest.core.live_session.use_case.DeleteLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.FindLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionCallUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.GetLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionCallsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StopLiveSessionUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.UpdateLiveSessionUseCase;
import io.gravitee.gamma.rest.resources.live_session.dto.LiveSessionCallDetailDto;
import io.gravitee.gamma.rest.resources.live_session.dto.LiveSessionCallsResponseDto;
import io.gravitee.gamma.rest.resources.live_session.dto.LiveSessionDto;
import io.gravitee.gamma.rest.resources.live_session.dto.UpdateLiveSessionRequestDto;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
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
    private FindLiveSessionUseCase findLiveSessionUseCase;

    @Inject
    private StopLiveSessionUseCase stopLiveSessionUseCase;

    @Inject
    private UpdateLiveSessionUseCase updateLiveSessionUseCase;

    @Inject
    private DeleteLiveSessionUseCase deleteLiveSessionUseCase;

    @Inject
    private ListLiveSessionCallsUseCase listLiveSessionCallsUseCase;

    @Inject
    private GetLiveSessionCallUseCase getLiveSessionCallUseCase;

    @GET
    public LiveSessionDto getLiveSession(@PathParam("sessionId") String sessionId) {
        var environmentId = CurrentAuditInfo.identifiedCaller().environmentId();
        var session = getLiveSessionUseCase.execute(new GetLiveSessionUseCase.Input(environmentId, sessionId)).session();
        checkPermission(session.session(), RolePermissionAction.READ);
        return LiveSessionDto.from(session, LiveSession.now());
    }

    /**
     * The calls the session captured, read from the traces: {@code API_LIVE_SESSION[READ]} on the API of the session is
     * enough, without {@code API_LOG[READ]}. A page size out of bounds and the positions are checked after the
     * permission.
     */
    @GET
    @Path("calls")
    public LiveSessionCallsResponseDto listLiveSessionCalls(
        @PathParam("sessionId") String sessionId,
        @QueryParam("perPage") @DefaultValue("100") int perPage,
        @QueryParam("from") String from,
        @QueryParam("before") String before
    ) {
        var caller = CurrentAuditInfo.identifiedCaller();
        checkPermission(caller.environmentId(), sessionId, RolePermissionAction.READ);
        var page = listLiveSessionCallsUseCase.execute(
            new ListLiveSessionCallsUseCase.Input(caller.organizationId(), caller.environmentId(), sessionId, from, before, perPage)
        );
        return LiveSessionCallsResponseDto.from(page);
    }

    /** One call the session captured, read from the traces, with the permission of the list. The call is looked up after it. */
    @GET
    @Path("calls/{callId}")
    public LiveSessionCallDetailDto getLiveSessionCall(@PathParam("sessionId") String sessionId, @PathParam("callId") String callId) {
        var caller = CurrentAuditInfo.identifiedCaller();
        checkPermission(caller.environmentId(), sessionId, RolePermissionAction.READ);
        var call = getLiveSessionCallUseCase.execute(
            new GetLiveSessionCallUseCase.Input(caller.organizationId(), caller.environmentId(), sessionId, callId)
        );
        return LiveSessionCallDetailDto.from(call);
    }

    /** A session already stopped or expired is left as it is, with the same answer. */
    @POST
    @Path("_stop")
    public Response stopLiveSession(@PathParam("sessionId") String sessionId) {
        var auditInfo = CurrentAuditInfo.identifiedCaller();
        checkPermission(auditInfo.environmentId(), sessionId, RolePermissionAction.UPDATE);
        stopLiveSessionUseCase.execute(new StopLiveSessionUseCase.Input(auditInfo, sessionId));
        return Response.noContent().build();
    }

    /**
     * Bean validation would run before the method, and answer 400 to a caller the permission refuses: the name is checked
     * by the use case, after the permission. A request without a body carries no name.
     */
    @PUT
    @Consumes(MediaType.APPLICATION_JSON)
    public Response updateLiveSession(@PathParam("sessionId") String sessionId, UpdateLiveSessionRequestDto request) {
        var auditInfo = CurrentAuditInfo.identifiedCaller();
        checkPermission(auditInfo.environmentId(), sessionId, RolePermissionAction.UPDATE);
        var command = request == null ? new UpdateLiveSessionCommand(null) : request.toCommand();
        var updated = updateLiveSessionUseCase.execute(new UpdateLiveSessionUseCase.Input(auditInfo, sessionId, command)).session();
        return Response.ok(LiveSessionDto.from(updated, LiveSession.now())).build();
    }

    /** A running session is refused: it has to be stopped first. */
    @DELETE
    public Response deleteLiveSession(@PathParam("sessionId") String sessionId) {
        var auditInfo = CurrentAuditInfo.identifiedCaller();
        checkPermission(auditInfo.environmentId(), sessionId, RolePermissionAction.DELETE);
        deleteLiveSessionUseCase.execute(new DeleteLiveSessionUseCase.Input(auditInfo, sessionId));
        return Response.noContent().build();
    }

    /** The check needs only the API of the session: its users are not looked up. */
    private void checkPermission(String environmentId, String sessionId, RolePermissionAction action) {
        checkPermission(findLiveSessionUseCase.execute(new FindLiveSessionUseCase.Input(environmentId, sessionId)).session(), action);
    }

    /**
     * Checks the permission by hand, once the session is read: the URL does not name its API. {@code @Permissions} would
     * take the one of the query, and let a caller name an API there and reach a session of another.
     */
    private void checkPermission(LiveSession session, RolePermissionAction action) {
        if (!hasPermission(session, action)) {
            throw new ForbiddenAccessException();
        }
    }

    /**
     * The check does not find a deleted API for a caller who is not an organization administrator: its 404 would give
     * the id of the API, so the session answers the 404 of an unknown session instead.
     */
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
