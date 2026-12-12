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

import io.gravitee.apim.core.exception.NotAllowedDomainException;
import lombok.Getter;

/**
 * An export page refused to its caller before anything is read. Translated to HTTP 403, with its technical code, by
 * {@code LogsExportForbiddenExceptionMapper}.
 */
@Getter
public class LogsExportForbiddenException extends NotAllowedDomainException {

    private final String technicalCode;

    /** The caller reads the requests of no API of the environment: the {@code logsRead} capability is off. */
    public static LogsExportForbiddenException noLogAccess() {
        return new LogsExportForbiddenException(
            "Export mode needs read access to the logs of at least one API of this environment",
            "observability.export.no_log_access"
        );
    }

    private LogsExportForbiddenException(String message, String technicalCode) {
        super(message);
        this.technicalCode = technicalCode;
    }
}
