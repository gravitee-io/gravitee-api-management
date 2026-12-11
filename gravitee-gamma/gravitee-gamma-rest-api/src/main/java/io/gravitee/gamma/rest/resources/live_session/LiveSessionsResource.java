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

import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.plugin.gamma.api.audit.CurrentAuditInfo;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionApiException;
import io.gravitee.gamma.rest.core.live_session.exception.MissingLiveSessionFieldException;
import io.gravitee.gamma.rest.core.live_session.model.LiveSession;
import io.gravitee.gamma.rest.core.live_session.use_case.ListLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.SearchLiveSessionsUseCase;
import io.gravitee.gamma.rest.core.live_session.use_case.StartLiveSessionUseCase;
import io.gravitee.gamma.rest.resources.dto.PaginatedResponseDto;
import io.gravitee.gamma.rest.resources.live_session.dto.LiveSessionDto;
import io.gravitee.gamma.rest.resources.live_session.dto.SearchLiveSessionsRequestDto;
import io.gravitee.gamma.rest.resources.live_session.dto.StartLiveSessionRequestDto;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.UnauthorizedAccessException;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.container.ResourceContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

/**
 * The live sessions of an environment, mounted under
 * {@code /gamma/organizations/{orgId}/environments/{envId}/live-sessions} by {@code GammaRootResource}.
 */
@Produces(MediaType.APPLICATION_JSON)
public class LiveSessionsResource {

    @Context
    private ResourceContext resourceContext;

    @Context
    private UriInfo uriInfo;

    @Inject
    private PermissionService permissionService;

    @Inject
    private StartLiveSessionUseCase startLiveSessionUseCase;

    @Inject
    private ListLiveSessionsUseCase listLiveSessionsUseCase;

    @Inject
    private SearchLiveSessionsUseCase searchLiveSessionsUseCase;

    /**
     * Checks the permission by hand: the API is in the body, where {@code @Permissions} does not look. It would read the
     * one of the query, and let a caller name an API there and start a session on another.
     * <p>
     * Bean validation would run before the method, and answer 400 to a caller the permission refuses: the API is checked
     * here, for the permission, and the rest of the request by the use case.
     */
    @POST
    @Consumes(MediaType.APPLICATION_JSON)
    public Response startLiveSession(StartLiveSessionRequestDto request) {
        var auditInfo = identifiedCaller();
        requireApi(request);
        if (
            !permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_LIVE_SESSION,
                request.apiId(),
                RolePermissionAction.CREATE
            )
        ) {
            throw new ForbiddenAccessException();
        }
        var session = startLiveSessionUseCase
            .execute(new StartLiveSessionUseCase.Input(auditInfo, request.toCommand(UuidString.generateRandom())))
            .session();
        return Response.created(uriInfo.getAbsolutePathBuilder().path(session.session().id()).build())
            .entity(LiveSessionDto.from(session, LiveSession.now()))
            .build();
    }

    /**
     * Checks the permission by hand: {@code @Permissions} reads the API of {@code api} before the one of {@code apiId}, and
     * would let a caller name an API there and list the sessions of another.
     * <p>
     * The bounds of the page are checked by the use case, after the permission, for the reason the start gives.
     */
    @GET
    public PaginatedResponseDto<LiveSessionDto> listLiveSessions(
        @QueryParam("apiId") String apiId,
        @QueryParam("page") @DefaultValue("1") int page,
        @QueryParam("perPage") @DefaultValue("10") int perPage
    ) {
        var environmentId = identifiedCaller().environmentId();
        if (apiId == null || apiId.isBlank()) {
            throw new MissingLiveSessionApiException();
        }
        if (
            !permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_LIVE_SESSION,
                apiId,
                RolePermissionAction.READ
            )
        ) {
            throw new ForbiddenAccessException();
        }
        var sessions = listLiveSessionsUseCase.execute(new ListLiveSessionsUseCase.Input(environmentId, apiId, page, perPage)).page();
        var now = LiveSession.now();
        return PaginatedResponseDto.of(
            sessions
                .getContent()
                .stream()
                .map(session -> LiveSessionDto.from(session, now))
                .toList(),
            sessions.getTotalElements(),
            page,
            perPage
        );
    }

    /**
     * Checks the permission by hand: the API is in the body, where {@code @Permissions} does not look, for the reason the
     * start gives. The page travels in the query string and the filters in the body, so that filters to come land in the
     * body without growing the query string.
     * <p>
     * The bounds of the page and the statuses are checked by the use case, after the permission.
     */
    @POST
    @Path("/_search")
    @Consumes(MediaType.APPLICATION_JSON)
    public PaginatedResponseDto<LiveSessionDto> searchLiveSessions(
        @QueryParam("page") @DefaultValue("1") int page,
        @QueryParam("perPage") @DefaultValue("10") int perPage,
        SearchLiveSessionsRequestDto request
    ) {
        var environmentId = identifiedCaller().environmentId();
        if (request == null || request.apiId() == null || request.apiId().isBlank()) {
            throw new MissingLiveSessionApiException();
        }
        if (
            !permissionService.hasPermission(
                GraviteeContext.getExecutionContext(),
                RolePermission.API_LIVE_SESSION,
                request.apiId(),
                RolePermissionAction.READ
            )
        ) {
            throw new ForbiddenAccessException();
        }
        var found = searchLiveSessionsUseCase.execute(
            SearchLiveSessionsUseCase.Input.builder()
                .environmentId(environmentId)
                .apiId(request.apiId())
                .statuses(request.statuses())
                .q(request.q())
                .createdBy(request.createdBy())
                .stoppedBy(request.stoppedBy())
                .page(page)
                .perPage(perPage)
                .build()
        );
        return PaginatedResponseDto.of(
            found
                .page()
                .getContent()
                .stream()
                .map(session -> LiveSessionDto.from(session, found.now()))
                .toList(),
            found.page().getTotalElements(),
            page,
            perPage
        );
    }

    @Path("/{sessionId}")
    public LiveSessionResource getLiveSessionResource() {
        return resourceContext.getResource(LiveSessionResource.class);
    }

    private static void requireApi(StartLiveSessionRequestDto request) {
        if (request == null || request.apiId() == null || request.apiId().isBlank()) {
            throw new MissingLiveSessionFieldException("apiId");
        }
    }

    // A session keeps the id of its creator, so a caller without one must not get through.
    static AuditInfo identifiedCaller() {
        var auditInfo = CurrentAuditInfo.of();
        if (auditInfo.actor().userId() == null) {
            throw new UnauthorizedAccessException();
        }
        return auditInfo;
    }
}
