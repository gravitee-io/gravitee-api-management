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
package io.gravitee.rest.api.portal.rest.provider.domain;

import io.gravitee.apim.core.subscription.exception.FederatedCloseRefusedException;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/**
 * Answers a refused close of a federated subscription without the provider's reason: the reason can name provider
 * errors or organizations, and stays in the audit and the Management API.
 */
@Provider
public class FederatedCloseRefusedExceptionMapper extends AbstractDomainExceptionMapper<FederatedCloseRefusedException> {

    @Override
    public Response toResponse(FederatedCloseRefusedException e) {
        ErrorResponse errorResponse = convert(e, Response.Status.BAD_REQUEST.getStatusCode(), "validation", e.getParameters());
        errorResponse.getErrors().forEach(error -> error.setMessage(FederatedCloseRefusedException.MESSAGE));
        return Response.status(Response.Status.BAD_REQUEST).type(MediaType.APPLICATION_JSON_TYPE).entity(errorResponse).build();
    }
}
