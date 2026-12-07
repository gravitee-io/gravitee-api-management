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
package io.gravitee.gamma.rest.core.observability.logs.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;

/**
 * An export page of the logs search that cannot be served. Refused before the logs are read; translated to HTTP 400 by
 * the apim {@code ValidationDomainExceptionMapper}, with a technical code per rule.
 *
 * @author GraviteeSource Team
 */
public class InvalidLogsExportException extends ValidationDomainException {

    /** A page an export never asks for: a silent fallback would hide the caller's paging mistake. */
    public static InvalidLogsExportException invalidPage(String parameter, int value) {
        return new InvalidLogsExportException(
            "'" + parameter + "' must be a positive number in export mode, was " + value,
            "observability.export.invalid_page"
        );
    }

    public static InvalidLogsExportException pageSizeExceeded(int perPage, int pageSize) {
        return new InvalidLogsExportException(
            "'perPage' must be at most " + pageSize + " rows in export mode, was " + perPage,
            "observability.export.page_size_exceeded"
        );
    }

    public static InvalidLogsExportException pastCap(int page, int perPage, int cap) {
        return new InvalidLogsExportException(
            "Page " +
                page +
                " of " +
                perPage +
                " rows starts at row " +
                ((long) (page - 1) * perPage + 1) +
                ", past the " +
                cap +
                " rows an export can hold",
            "observability.export.past_cap"
        );
    }

    public static InvalidLogsExportException requestLogsOnly(String recordType) {
        return new InvalidLogsExportException(
            "Export mode reads request logs only, not RECORD_TYPE=" + recordType,
            "observability.export.request_logs_only"
        );
    }

    public static InvalidLogsExportException payloadNotSupported() {
        return new InvalidLogsExportException(
            "Export mode does not take the 'PAYLOAD' filter: remove it to export the matching logs",
            "observability.export.payload_not_supported"
        );
    }

    private InvalidLogsExportException(String message, String technicalCode) {
        super(message, technicalCode);
    }
}
