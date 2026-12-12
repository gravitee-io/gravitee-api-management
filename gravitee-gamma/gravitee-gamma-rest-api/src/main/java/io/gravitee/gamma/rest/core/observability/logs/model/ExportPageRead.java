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

import io.gravitee.gamma.rest.core.observability.filter.model.FilterCondition;
import io.gravitee.gamma.rest.core.observability.filter.model.RecordType;
import java.util.List;

/**
 * One page of an export as its audit entry records it.
 *
 * @param filters the conditions the search applied, the scope ones ({@code API}, {@code API_TYPE}, {@code ENTRYPOINT},
 *     {@code RECORD_TYPE}) included as the caller sent them
 * @param from the start of the time range, ISO-8601
 * @param to the end of the time range, ISO-8601
 * @param rows how many rows the page served
 * @param cap the row past which the export is cut
 */
public record ExportPageRead(
    List<FilterCondition> filters,
    String from,
    String to,
    RecordType recordType,
    int page,
    int perPage,
    int rows,
    int cap
) {
    public ExportPageRead withFilters(List<FilterCondition> filters) {
        return new ExportPageRead(filters, from, to, recordType, page, perPage, rows, cap);
    }
}
