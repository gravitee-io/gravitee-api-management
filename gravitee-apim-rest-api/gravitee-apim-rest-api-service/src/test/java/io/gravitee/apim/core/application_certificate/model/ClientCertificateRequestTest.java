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
package io.gravitee.apim.core.application_certificate.model;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.common.utils.TimeProvider;
import io.gravitee.rest.api.service.common.UuidString;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ClientCertificateRequestTest {

    private static final Instant SUBMITTED_AT = Instant.parse("2026-12-02T10:15:30Z");
    private static final Instant ISSUED_AT = Instant.parse("2026-12-03T09:00:00Z");
    private static final CertificateSigningRequest CSR = new CertificateSigningRequest(
        "-----BEGIN CERTIFICATE REQUEST-----\nMIIB\n-----END CERTIFICATE REQUEST-----\n"
    );

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(SUBMITTED_AT, ZoneOffset.UTC));
        UuidString.overrideGenerator(seed -> "0b44df92-f7c2-4c26-968c-b5d9a97dffe4");
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
        UuidString.reset();
    }

    @Test
    void should_submit_a_pending_request() {
        var request = ClientCertificateRequest.submit("app-id", "DEFAULT", CSR, "user-id");

        assertThat(request).isEqualTo(
            new ClientCertificateRequest(
                "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
                "app-id",
                "DEFAULT",
                CSR,
                ClientCertificateRequestStatus.PENDING,
                "user-id",
                Date.from(SUBMITTED_AT),
                null
            )
        );
    }

    @Test
    void should_mark_a_request_issued_and_keep_everything_else() {
        var request = ClientCertificateRequest.submit("app-id", "DEFAULT", CSR, "user-id");
        TimeProvider.overrideClock(Clock.fixed(ISSUED_AT, ZoneOffset.UTC));

        request.markIssued();

        assertThat(request.getStatus()).isEqualTo(ClientCertificateRequestStatus.ISSUED);
        assertThat(request.getUpdatedAt()).isEqualTo(Date.from(ISSUED_AT));
        assertThat(request.getCreatedAt()).isEqualTo(Date.from(SUBMITTED_AT));
        assertThat(request.getCsr()).isEqualTo(CSR);
    }
}
