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
package io.gravitee.rest.api.management.v2.rest.resource.api.log;

import static io.gravitee.rest.api.management.v2.rest.pagination.PaginationInfo.computePaginationInfo;

import io.gravitee.apim.core.log.use_case.NativeApiLogReadUseCase;
import io.gravitee.apim.core.log.use_case.NativeApiLogSearchUseCase;
import io.gravitee.apim.core.log.use_case.NativeApiLogSummaryUseCase;
import io.gravitee.rest.api.management.v2.rest.mapper.NativeApiLogsMapper;
import io.gravitee.rest.api.management.v2.rest.model.NativeApiLog;
import io.gravitee.rest.api.management.v2.rest.model.NativeApiLogsResponse;
import io.gravitee.rest.api.management.v2.rest.model.NativeApiLogsSummary;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResource;
import io.gravitee.rest.api.management.v2.rest.resource.api.log.param.LogsPagination;
import io.gravitee.rest.api.management.v2.rest.resource.api.log.param.SearchNativeLogsParam;
import io.gravitee.rest.api.management.v2.rest.resource.param.PaginationParam;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.log.SearchLogsResponse;
import io.gravitee.rest.api.rest.annotation.Permission;
import io.gravitee.rest.api.rest.annotation.Permissions;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import java.time.Instant;

public class NativeApiLogsResource extends AbstractResource {

    @PathParam("apiId")
    private String apiId;

    @Inject
    private NativeApiLogSummaryUseCase summaryUseCase;

    @Inject
    private NativeApiLogReadUseCase readUseCase;

    @Inject
    private NativeApiLogSearchUseCase searchUseCase;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_NATIVE_LOG, acls = RolePermissionAction.READ) })
    public NativeApiLogsResponse getFilteredLogs(
        @BeanParam @Valid SearchNativeLogsParam searchParam,
        @BeanParam @Valid PaginationParam paginationParam
    ) {
        LogsPagination.requireWithinMaxPerPage(paginationParam);
        var output = searchUseCase.execute(
            new NativeApiLogSearchUseCase.Input(
                GraviteeContext.getExecutionContext(),
                apiId,
                searchParam.getFrom(),
                searchParam.getTo(),
                searchParam.getApplicationIds(),
                searchParam.getPlanIds(),
                searchParam.getConnectionStatuses(),
                paginationParam.getPage(),
                paginationParam.getPerPage()
            )
        );
        var data = NativeApiLogsMapper.INSTANCE.mapList(output.response().logs());
        // The total stays honest — an operator wants to know a busy API had 50 000 connection events in the
        // window. The links do not: Elasticsearch refuses a from/size page past its result window, so a `last`
        // link computed from the real total would point at a page that answers 400. Bounding it here keeps
        // every page the API advertises a page the API can serve.
        long reachable = reachableTotal(output.response(), paginationParam);
        return new NativeApiLogsResponse()
            .data(data)
            .pagination(computePaginationInfo(output.response().total(), data.size(), paginationParam))
            .links(computePaginationLinks(reachable, paginationParam))
            // Only when it bites. Sending it on every response would have every client carry a branch for a
            // case most APIs never reach.
            .reachableCount(reachable < output.response().total() ? reachable : null);
    }

    @GET
    @Path("/summary")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_NATIVE_LOG, acls = RolePermissionAction.READ) })
    public NativeApiLogsSummary summarize(@QueryParam("from") @NotNull @Min(0) Long from, @QueryParam("to") @NotNull @Min(0) Long to) {
        var output = summaryUseCase.execute(
            new NativeApiLogSummaryUseCase.Input(
                GraviteeContext.getExecutionContext(),
                apiId,
                Instant.ofEpochMilli(from),
                Instant.ofEpochMilli(to)
            )
        );
        return NativeApiLogsMapper.INSTANCE.mapSummary(output);
    }

    @GET
    @Path("/{requestId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Permissions({ @Permission(value = RolePermission.API_NATIVE_ANALYTICS, acls = RolePermissionAction.READ) })
    public NativeApiLog getLog(
        @QueryParam("from") @NotNull @Min(0) Long from,
        @QueryParam("to") @NotNull @Min(0) Long to,
        @PathParam("requestId") String requestId
    ) {
        return readUseCase
            .execute(new NativeApiLogReadUseCase.Input(GraviteeContext.getExecutionContext(), apiId, requestId, from, to))
            .nativeApiLog()
            .map(NativeApiLogsMapper.INSTANCE::map)
            .orElseThrow(() -> new NotFoundException("No native log found for api: " + apiId + " and requestId: " + requestId));
    }

    /**
     * How many of the matching logs can actually be paged to, at this page size.
     *
     * <p>Absent means the store imposes no window — the no-op repository, or an implementation that pages
     * without one — and then every matching log is reachable.
     *
     * <p>Rounded down to a whole page, because the last page has to fit entirely inside the window: the store
     * refuses a page that starts inside it and ends past it. With a window of 10 000 and a page size of 30,
     * the honest bound is 9 990 — take 10 000 and the last link points at page 334, whose 9 990 + 30 reaches
     * past the window and answers 400. Page sizes that divide the window are unaffected, which is why the
     * Console never saw it: it offers only 10, 25, 50 and 100.
     */
    private static long reachableTotal(SearchLogsResponse<?> response, PaginationParam paginationParam) {
        Long window = response.maxReachableTotal();
        if (window == null) {
            return response.total();
        }
        long wholePages = (window / paginationParam.getPerPage()) * paginationParam.getPerPage();
        return Math.min(response.total(), wholePages);
    }
}
