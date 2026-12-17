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
package io.gravitee.rest.api.management.v2.rest.mapper;

import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificate;
import io.gravitee.rest.api.management.v2.rest.model.ApplicationCertificateRequest;
import io.gravitee.rest.api.management.v2.rest.model.CreateApplicationCertificate;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;

@Mapper(uses = { DateMapper.class })
public interface ApplicationCertificateMapper {
    ApplicationCertificateMapper INSTANCE = Mappers.getMapper(ApplicationCertificateMapper.class);

    @BeanMapping(ignoreUnmappedSourceProperties = "daysToExpirationOnLastNotification")
    ApplicationCertificate map(ClientCertificate certificate);

    @Mapping(target = "subject", source = "subject")
    ApplicationCertificateRequest map(ClientCertificateRequest request, String subject);

    /** Only the fields the caller controls; the rest is read from the certificate or set when it is stored. */
    default ClientCertificate toDomain(CreateApplicationCertificate certificate) {
        return new ClientCertificate(
            certificate.getName(),
            certificate.getCertificate(),
            DateMapper.INSTANCE.map(certificate.getStartsAt()),
            DateMapper.INSTANCE.map(certificate.getEndsAt())
        );
    }

    default String toPem(CertificateSigningRequest csr) {
        return csr == null ? null : csr.pem();
    }
}
