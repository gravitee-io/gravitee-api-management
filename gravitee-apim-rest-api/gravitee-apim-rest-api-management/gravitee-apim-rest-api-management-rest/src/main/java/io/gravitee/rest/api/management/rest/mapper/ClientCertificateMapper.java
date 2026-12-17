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
package io.gravitee.rest.api.management.rest.mapper;

import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.common.data.domain.Page;
import io.gravitee.rest.api.model.clientcertificate.ClientCertificateRequest;
import io.gravitee.rest.api.model.clientcertificate.ClientCertificateRequestStatus;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.clientcertificate.UpdateClientCertificate;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

/**
 * Mapper for converting between domain model and DTOs for client certificates.
 *
 * @author GraviteeSource Team
 */
@Mapper
public interface ClientCertificateMapper {
    ClientCertificateMapper INSTANCE = Mappers.getMapper(ClientCertificateMapper.class);

    @BeanMapping(ignoreUnmappedSourceProperties = "daysToExpirationOnLastNotification")
    io.gravitee.rest.api.model.clientcertificate.ClientCertificate toDto(ClientCertificate domain);

    @Mapping(target = "daysToExpirationOnLastNotification", ignore = true)
    ClientCertificate toDomain(CreateClientCertificate dto);

    @Mapping(target = "daysToExpirationOnLastNotification", ignore = true)
    ClientCertificate toDomain(UpdateClientCertificate dto);

    Page<io.gravitee.rest.api.model.clientcertificate.ClientCertificate> map(Page<ClientCertificate> clientCertificatePage);

    default ClientCertificateRequest toRequestDto(
        io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest request,
        String subject
    ) {
        if (request == null) {
            return null;
        }
        return new ClientCertificateRequest(
            request.getId(),
            request.getCsr() == null ? null : request.getCsr().pem(),
            subject,
            request.getStatus() == null ? null : ClientCertificateRequestStatus.valueOf(request.getStatus().name()),
            request.getCreatedAt()
        );
    }
}
