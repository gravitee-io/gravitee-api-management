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
package io.gravitee.gamma.rest.resources.observability.logs.exception;

import io.gravitee.gamma.rest.core.observability.logs.exception.LogsExportForbiddenException;
import io.gravitee.rest.api.management.rest.provider.AbstractExceptionMapper;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/** Adds the technical code to the {@code 403} the shared {@code NotAllowedDomainExceptionMapper} would answer without it. */
@Provider
public class LogsExportForbiddenExceptionMapper extends AbstractExceptionMapper<LogsExportForbiddenException> {

    @Override
    public Response toResponse(LogsExportForbiddenException exception) {
        var status = Response.Status.FORBIDDEN;
        return Response.status(status)
            .type(MediaType.APPLICATION_JSON_TYPE)
            .entity(convert(exception, status.getStatusCode(), exception.getTechnicalCode(), null))
            .build();
    }
}
