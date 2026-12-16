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
package io.gravitee.apim.infra.crud_service.application_certificates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.apim.core.exception.TechnicalDomainException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import java.util.Date;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ClientCertificateRequestCrudServiceImplTest {

    private static final String APPLICATION_ID = "5f0e6b55-8a7b-4f5e-9d39-0c2d2f8b6a11";
    private static final String PEM = "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n";
    private static final ClientCertificateRequest REQUEST = new ClientCertificateRequest(
        "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
        APPLICATION_ID,
        "DEFAULT",
        new CertificateSigningRequest(PEM),
        ClientCertificateRequestStatus.PENDING,
        "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
        new Date(1764670530000L),
        null
    );

    @Mock
    ClientCertificateRequestRepository repository;

    ClientCertificateRequestCrudServiceImpl cut;

    @BeforeEach
    void setUp() {
        cut = new ClientCertificateRequestCrudServiceImpl(repository);
    }

    @Nested
    class Create {

        @Test
        void should_store_every_field() throws TechnicalException {
            when(repository.create(any())).thenAnswer(invocation -> invocation.getArgument(0));

            var created = cut.create(REQUEST);

            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.ClientCertificateRequest.class);
            verify(repository).create(captor.capture());
            assertThat(captor.getValue()).isEqualTo(
                io.gravitee.repository.management.model.ClientCertificateRequest.builder()
                    .id(REQUEST.getId())
                    .applicationId(APPLICATION_ID)
                    .environmentId("DEFAULT")
                    .csr(PEM)
                    .status(io.gravitee.repository.management.model.ClientCertificateRequestStatus.PENDING)
                    .createdBy(REQUEST.getCreatedBy())
                    .createdAt(REQUEST.getCreatedAt())
                    .build()
            );
            assertThat(created).isEqualTo(REQUEST);
        }

        @Test
        void should_wrap_a_storage_failure() throws TechnicalException {
            when(repository.create(any())).thenThrow(new TechnicalException("duplicate key"));

            assertThatThrownBy(() -> cut.create(REQUEST))
                .isInstanceOf(TechnicalDomainException.class)
                .hasMessageContaining(APPLICATION_ID)
                .hasCauseInstanceOf(TechnicalException.class);
        }
    }

    @Nested
    class Update {

        @Test
        void should_store_the_new_status() throws TechnicalException {
            when(repository.update(any())).thenAnswer(invocation -> invocation.getArgument(0));
            var issued = new ClientCertificateRequest(
                REQUEST.getId(),
                APPLICATION_ID,
                "DEFAULT",
                new CertificateSigningRequest(PEM),
                ClientCertificateRequestStatus.ISSUED,
                REQUEST.getCreatedBy(),
                REQUEST.getCreatedAt(),
                new Date(1764670600000L)
            );

            var updated = cut.update(issued);

            var captor = ArgumentCaptor.forClass(io.gravitee.repository.management.model.ClientCertificateRequest.class);
            verify(repository).update(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(
                io.gravitee.repository.management.model.ClientCertificateRequestStatus.ISSUED
            );
            assertThat(captor.getValue().getUpdatedAt()).isEqualTo(new Date(1764670600000L));
            assertThat(captor.getValue().getCsr()).isEqualTo(PEM);
            assertThat(updated).isEqualTo(issued);
        }

        @Test
        void should_wrap_a_storage_failure() throws TechnicalException {
            when(repository.update(any())).thenThrow(new TechnicalException("down"));

            assertThatThrownBy(() -> cut.update(REQUEST))
                .isInstanceOf(TechnicalDomainException.class)
                .hasMessageContaining(APPLICATION_ID)
                .hasCauseInstanceOf(TechnicalException.class);
        }
    }

    @Test
    void should_delete_the_request_of_an_application() throws TechnicalException {
        cut.deleteByApplicationId(APPLICATION_ID);

        verify(repository).deleteByApplicationId(APPLICATION_ID);
    }

    @Nested
    class FindByApplicationId {

        @Test
        void should_return_the_request_of_the_application() throws TechnicalException {
            when(repository.findByApplicationId(APPLICATION_ID)).thenReturn(
                Optional.of(
                    io.gravitee.repository.management.model.ClientCertificateRequest.builder()
                        .id(REQUEST.getId())
                        .applicationId(APPLICATION_ID)
                        .environmentId("DEFAULT")
                        .csr(PEM)
                        .status(io.gravitee.repository.management.model.ClientCertificateRequestStatus.PENDING)
                        .createdBy(REQUEST.getCreatedBy())
                        .createdAt(REQUEST.getCreatedAt())
                        .build()
                )
            );

            assertThat(cut.findByApplicationId(APPLICATION_ID)).contains(REQUEST);
        }

        @Test
        void should_return_nothing_when_the_application_has_no_request() throws TechnicalException {
            when(repository.findByApplicationId(APPLICATION_ID)).thenReturn(Optional.empty());

            assertThat(cut.findByApplicationId(APPLICATION_ID)).isEmpty();
        }

        @Test
        void should_wrap_a_storage_failure() throws TechnicalException {
            when(repository.findByApplicationId(APPLICATION_ID)).thenThrow(new TechnicalException("connection lost"));

            assertThatThrownBy(() -> cut.findByApplicationId(APPLICATION_ID))
                .isInstanceOf(TechnicalDomainException.class)
                .hasMessageContaining(APPLICATION_ID)
                .hasCauseInstanceOf(TechnicalException.class);
        }
    }
}
