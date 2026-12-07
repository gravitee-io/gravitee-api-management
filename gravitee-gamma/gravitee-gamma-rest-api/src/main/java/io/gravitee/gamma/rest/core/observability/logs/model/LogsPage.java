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

import java.util.List;
import java.util.OptionalLong;

/**
 * Paginated search result for log entries.
 *
 * @param totalCount how many entries match, absent when the search did not count them (an export page)
 * @param totalCountIsLowerBound whether more entries may match than {@code totalCount} says: a body text search
 *     reached only the newest body matches, or the count stopped at the result window. On an uncounted page, whether
 *     the body text search left older matches out of reach.
 * @author GraviteeSource Team
 */
public record LogsPage(List<LogEntry> data, OptionalLong totalCount, boolean totalCountIsLowerBound) {
    public static final LogsPage EMPTY = new LogsPage(List.of(), 0);
    public static final LogsPage EMPTY_UNCOUNTED = uncounted(List.of());

    public LogsPage(List<LogEntry> data, long totalCount) {
        this(data, OptionalLong.of(totalCount), false);
    }

    public static LogsPage lowerBound(List<LogEntry> data, long totalCount) {
        return new LogsPage(data, OptionalLong.of(totalCount), true);
    }

    public static LogsPage uncounted(List<LogEntry> data) {
        return uncounted(data, false);
    }

    public static LogsPage uncounted(List<LogEntry> data, boolean olderMatchesOutOfReach) {
        return new LogsPage(data, OptionalLong.empty(), olderMatchesOutOfReach);
    }
}
