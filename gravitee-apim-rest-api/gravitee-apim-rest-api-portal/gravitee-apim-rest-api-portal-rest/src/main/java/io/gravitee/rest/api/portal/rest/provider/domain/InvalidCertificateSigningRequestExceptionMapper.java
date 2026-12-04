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

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.Provider;

/**
 * Answers a refused certificate signing request with its own code ({@code errors.clientCertificateRequest.invalid} or
 * {@code errors.clientCertificateRequest.tooLong}), so that the portal can tell it apart without reading the message.
 * Other validation errors keep {@code errors.validation} from {@link ValidationDomainExceptionMapper}.
 */
@Provider
public class InvalidCertificateSigningRequestExceptionMapper
    extends AbstractDomainExceptionMapper<InvalidCertificateSigningRequestException> {

    @Override
    public Response toResponse(InvalidCertificateSigningRequestException e) {
        return Response.status(Response.Status.BAD_REQUEST)
            .type(MediaType.APPLICATION_JSON_TYPE)
            .entity(convert(e, Response.Status.BAD_REQUEST.getStatusCode(), e.getTechnicalCode(), e.getParameters()))
            .build();
    }
}
