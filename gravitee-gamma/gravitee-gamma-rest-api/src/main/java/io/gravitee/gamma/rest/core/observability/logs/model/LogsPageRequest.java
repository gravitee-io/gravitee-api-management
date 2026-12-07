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
package io.gravitee.gamma.rest.core.observability.logs.model;

import io.gravitee.gamma.rest.core.observability.logs.exception.InvalidLogsExportException;

/**
 * Which page of the logs search to read. A search page is clamped silently, as the logs screen has always paged; an
 * export page is refused when it cannot be served, and stops at the export's cap.
 *
 * @param maxRows the row past which an export page is cut, or {@code null} for a search page
 * @author GraviteeSource Team
 */
public record LogsPageRequest(int page, int perPage, Integer maxRows) {
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PER_PAGE = 20;
    private static final int MAX_PER_PAGE = 100;

    public static LogsPageRequest search(Integer page, Integer perPage) {
        return new LogsPageRequest(pageOrDefault(page), positive(perPage) ? Math.min(perPage, MAX_PER_PAGE) : DEFAULT_PER_PAGE, null);
    }

    /**
     * @param page absent reads the first page
     * @param perPage absent reads the export's page size
     * @throws InvalidLogsExportException when the page or its size is zero or less, when the page is larger than the
     *     export's page size, or when it starts at or past the export's cap
     */
    public static LogsPageRequest export(Integer page, Integer perPage, ExportLimits limits) {
        if (page != null && page <= 0) {
            throw InvalidLogsExportException.invalidPage("page", page);
        }
        if (perPage != null && perPage <= 0) {
            throw InvalidLogsExportException.invalidPage("perPage", perPage);
        }
        var resolvedPage = page == null ? DEFAULT_PAGE : page;
        var resolvedPerPage = perPage == null ? limits.pageSize() : perPage;
        if (resolvedPerPage > limits.pageSize()) {
            throw InvalidLogsExportException.pageSizeExceeded(resolvedPerPage, limits.pageSize());
        }
        if ((long) (resolvedPage - 1) * resolvedPerPage >= limits.cap()) {
            throw InvalidLogsExportException.pastCap(resolvedPage, resolvedPerPage, limits.cap());
        }
        return new LogsPageRequest(resolvedPage, resolvedPerPage, limits.cap());
    }

    public boolean export() {
        return maxRows != null;
    }

    private static int pageOrDefault(Integer page) {
        return positive(page) ? page : DEFAULT_PAGE;
    }

    private static boolean positive(Integer value) {
        return value != null && value > 0;
    }
}
