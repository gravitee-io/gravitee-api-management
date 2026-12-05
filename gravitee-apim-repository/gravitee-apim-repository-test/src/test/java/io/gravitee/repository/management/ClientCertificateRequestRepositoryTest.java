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
package io.gravitee.repository.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.model.ClientCertificateRequest;
import io.gravitee.repository.management.model.ClientCertificateRequestStatus;
import java.util.Base64;
import java.util.Date;
import java.util.Random;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ClientCertificateRequestRepositoryTest extends AbstractManagementRepositoryTest {

    private static final String PENDING_ID = "0b44df92-f7c2-4c26-968c-b5d9a97dffe4";
    private static final String PENDING_APPLICATION_ID = "e4a51f6b-bc82-451a-b088-627405d113b1";
    private static final String ISSUED_ID = "c6d79b77-e210-4b31-b3fe-2ecdd16a834b";
    private static final String ISSUED_APPLICATION_ID = "6a97d46b-3ab0-4fc1-94bb-e7cdacdb1a9c";
    private static final String NEW_ID = "61d62242-f70f-436d-aa36-af451d5018a0";
    private static final String NEW_APPLICATION_ID = "5f0e6b55-8a7b-4f5e-9d39-0c2d2f8b6a11";
    private static final String USER_ID = "addb3147-47c7-4d84-992d-6cd7d6b7e9f0";

    @Override
    protected String getTestCasesPath() {
        return "/data/clientcertificaterequest-tests/";
    }

    @Nested
    class Create {

        @Test
        void should_create_a_request_with_every_field() throws Exception {
            var request = aRequest(NEW_ID, NEW_APPLICATION_ID, aCsr(20));

            var created = clientCertificateRequestRepository.create(request);

            assertThat(created).isEqualTo(request);
            assertThat(clientCertificateRequestRepository.findById(NEW_ID)).hasValue(request);
        }

        @Test
        void should_keep_a_csr_longer_than_4000_characters_unchanged() throws Exception {
            var csr = aCsr(4500);
            assertThat(csr.length()).isGreaterThan(4000);

            clientCertificateRequestRepository.create(aRequest(NEW_ID, NEW_APPLICATION_ID, csr));

            assertThat(clientCertificateRequestRepository.findById(NEW_ID))
                .get()
                .extracting(ClientCertificateRequest::getCsr)
                .isEqualTo(csr);
        }

        @Test
        void should_refuse_a_second_request_for_the_same_application_and_keep_the_first() throws Exception {
            var failure = catchThrowable(() ->
                clientCertificateRequestRepository.create(aRequest(NEW_ID, PENDING_APPLICATION_ID, aCsr(20)))
            );

            assertThat(failure).isInstanceOf(TechnicalException.class);
            assertThat(clientCertificateRequestRepository.findByApplicationId(PENDING_APPLICATION_ID))
                .get()
                .extracting(ClientCertificateRequest::getId)
                .isEqualTo(PENDING_ID);
            assertThat(clientCertificateRequestRepository.findById(NEW_ID)).isEmpty();
        }
    }

    @Nested
    class FindByApplicationId {

        @Test
        void should_read_every_field_of_the_request_of_an_application() throws Exception {
            var found = clientCertificateRequestRepository.findByApplicationId(ISSUED_APPLICATION_ID);

            assertThat(found).hasValue(
                ClientCertificateRequest.builder()
                    .id(ISSUED_ID)
                    .applicationId(ISSUED_APPLICATION_ID)
                    .environmentId("DEFAULT")
                    .csr(
                        "-----BEGIN CERTIFICATE REQUEST-----\nMIIBgzCB7QIBADBEMQswCQYDVQQGEwJDSDETMBEGA1UECgwKR3Jhdml0ZWUxIDAe\n-----END CERTIFICATE REQUEST-----\n"
                    )
                    .status(ClientCertificateRequestStatus.ISSUED)
                    .createdBy(USER_ID)
                    .createdAt(new Date(1764547200000L))
                    .updatedAt(new Date(1764633600000L))
                    .build()
            );
        }

        @Test
        void should_find_nothing_for_an_application_without_request() throws Exception {
            assertThat(clientCertificateRequestRepository.findByApplicationId(NEW_APPLICATION_ID)).isEmpty();
        }
    }

    @Nested
    class DeleteByApplicationId {

        @Test
        void should_delete_only_the_request_of_the_application() throws Exception {
            clientCertificateRequestRepository.deleteByApplicationId(PENDING_APPLICATION_ID);

            assertThat(clientCertificateRequestRepository.findById(PENDING_ID)).isEmpty();
            assertThat(clientCertificateRequestRepository.findById(ISSUED_ID)).isPresent();
        }

        @Test
        void should_let_a_new_request_replace_the_deleted_one() throws Exception {
            var replacement = aRequest(NEW_ID, PENDING_APPLICATION_ID, aCsr(4500));

            clientCertificateRequestRepository.deleteByApplicationId(PENDING_APPLICATION_ID);
            clientCertificateRequestRepository.create(replacement);

            assertThat(clientCertificateRequestRepository.findByApplicationId(PENDING_APPLICATION_ID)).hasValue(replacement);
            assertThat(clientCertificateRequestRepository.findAll())
                .filteredOn(request -> PENDING_APPLICATION_ID.equals(request.getApplicationId()))
                .containsExactly(replacement);
        }
    }

    @Test
    void should_update_the_status_of_a_request() throws Exception {
        var issued = clientCertificateRequestRepository
            .findById(PENDING_ID)
            .orElseThrow()
            .toBuilder()
            .status(ClientCertificateRequestStatus.ISSUED)
            .updatedAt(new Date(1764720000000L))
            .build();

        var updated = clientCertificateRequestRepository.update(issued);

        assertThat(updated).isEqualTo(issued);
        assertThat(clientCertificateRequestRepository.findById(PENDING_ID)).hasValue(issued);
    }

    @Test
    void should_delete_a_request() throws Exception {
        clientCertificateRequestRepository.delete(PENDING_ID);

        assertThat(clientCertificateRequestRepository.findById(PENDING_ID)).isEmpty();
    }

    private static ClientCertificateRequest aRequest(String id, String applicationId, String csr) {
        return ClientCertificateRequest.builder()
            .id(id)
            .applicationId(applicationId)
            .environmentId("DEFAULT")
            .csr(csr)
            .status(ClientCertificateRequestStatus.PENDING)
            .createdBy(USER_ID)
            .createdAt(new Date(1764720000123L))
            .build();
    }

    /** PEM-shaped text of about {@code length} characters: the repository stores the CSR without reading it. */
    private static String aCsr(int length) {
        var bytes = new byte[(length * 3) / 4];
        new Random(42).nextBytes(bytes);
        var body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(bytes);
        return "-----BEGIN CERTIFICATE REQUEST-----\n" + body + "\n-----END CERTIFICATE REQUEST-----\n";
    }
}
