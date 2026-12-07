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
package io.gravitee.gamma.rest.resources.observability.logs.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.gravitee.gamma.rest.core.observability.logs.model.LogsPage;
import io.gravitee.gamma.rest.core.observability.logs.use_case.SearchObservabilityLogsUseCase;
import io.gravitee.gamma.rest.resources.dto.PaginatedResponseDto;
import java.util.List;

/**
 * Response of the logs search: the paginated envelope every Gamma list shares ({@code data} + {@code pagination}),
 * plus the export limits and the end-user setting the logs explorer reads before it offers an export.
 *
 * <p>An export page is not counted: its {@code pagination.totalCount}, {@code pagination.pageCount} and
 * {@code exportLimits.capReached} are left out rather than sent with a value nobody computed. Its
 * {@code pagination.totalCountIsLowerBound} is sent only when true: a payload export that reached only the newest
 * body matches stops before the older ones, and a short page would otherwise read as the last of them all.
 *
 * @author GraviteeSource Team
 */
public record LogsSearchResponseDto(List<LogEntryDto> data, Pagination pagination, ExportLimitsDto exportLimits, boolean endUserDisplayed) {
    /** @param totalCountIsLowerBound whether more logs may match than {@code totalCount} says */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Pagination(
        Long totalCount,
        int page,
        int perPage,
        Integer pageCount,
        int pageItemsCount,
        Boolean totalCountIsLowerBound
    ) {}

    /**
     * @param cap the most rows one export holds
     * @param pageSize the largest {@code perPage} an export page takes
     * @param capReached whether the matches fill an export
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ExportLimitsDto(int cap, int pageSize, Boolean capReached) {}

    public static LogsSearchResponseDto from(SearchObservabilityLogsUseCase.Output output) {
        var data = output.data().data().stream().map(LogEntryDto::from).toList();
        var totalCount = output.data().totalCount();
        var pagination = new Pagination(
            totalCount.isPresent() ? totalCount.getAsLong() : null,
            output.page(),
            output.perPage(),
            totalCount.isPresent() ? PaginatedResponseDto.pageCount(totalCount.getAsLong(), output.perPage()) : null,
            data.size(),
            totalCountIsLowerBound(output.data())
        );
        var limits = output.exportLimits();
        return new LogsSearchResponseDto(
            data,
            pagination,
            new ExportLimitsDto(limits.cap(), limits.pageSize(), output.capReached().orElse(null)),
            output.endUserDisplayed()
        );
    }

    private static Boolean totalCountIsLowerBound(LogsPage page) {
        if (page.totalCount().isPresent()) {
            return page.totalCountIsLowerBound();
        }
        return page.totalCountIsLowerBound() ? true : null;
    }
}
