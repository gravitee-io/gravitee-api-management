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
package io.gravitee.apim.core.application_certificate.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.ParametersQueryServiceInMemory;
import io.gravitee.apim.core.application_certificate.exception.ClientCertificateDownloadNotAllowedException;
import io.gravitee.apim.core.application_certificate.exception.LatestClientCertificateNotFoundException;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.parameters.domain_service.ParameterGuards;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class GetLatestClientCertificateUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-12-02T10:00:00Z");
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String APPLICATION_ID = "c4f1e2b0-8d4a-4b5e-9f3a-2a1b0c9d8e7f";

    private final ClientCertificateCrudServiceInMemory clientCertificateCrudService = new ClientCertificateCrudServiceInMemory();
    private final ParametersQueryServiceInMemory parametersQueryService = new ParametersQueryServiceInMemory();
    private final EnvironmentScopedApplications applicationCrudService = new EnvironmentScopedApplications();
    private GetLatestClientCertificateUseCase useCase;

    @BeforeEach
    void setUp() {
        TimeProvider.overrideClock(Clock.fixed(NOW, ZoneId.systemDefault()));
        clientCertificateCrudService.reset();
        parametersQueryService.reset();
        applicationCrudService.initWith(List.of(anApplication(ENVIRONMENT_ID)));
        useCase = new GetLatestClientCertificateUseCase(
            new ParameterGuards(parametersQueryService),
            applicationCrudService,
            clientCertificateCrudService
        );
    }

    @AfterEach
    void tearDown() {
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Nested
    class WhenDownloadIsEnabled {

        @BeforeEach
        void enableDownload() {
            setDownloadEnabled(true);
        }

        @Test
        void should_return_the_most_recently_added_certificate_with_its_pem() {
            var older = certificate("older", "PEM-OLDER", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            var latest = certificate("latest", "PEM-LATEST", daysFromNow(-1), null, null, ClientCertificateStatus.ACTIVE);
            clientCertificateCrudService.initWith(List.of(latest, older));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(latest.id());
            assertThat(result.clientCertificate().certificate()).isEqualTo("PEM-LATEST");
        }

        @Test
        void should_skip_a_more_recent_revoked_certificate() {
            var active = certificate("active", "PEM-ACTIVE", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            var revoked = certificate("revoked", "PEM-REVOKED", daysFromNow(-1), null, daysFromNow(-1), ClientCertificateStatus.REVOKED);
            clientCertificateCrudService.initWith(List.of(active, revoked));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(active.id());
        }

        @Test
        void should_skip_a_certificate_whose_end_date_has_passed_before_its_status_was_refreshed() {
            var active = certificate("active", "PEM-ACTIVE", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            var ended = certificate("ended", "PEM-ENDED", daysFromNow(-2), null, daysFromNow(-1), ClientCertificateStatus.ACTIVE_WITH_END);
            clientCertificateCrudService.initWith(List.of(active, ended));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(active.id());
        }

        @Test
        void should_prefer_the_active_certificate_over_a_more_recently_added_scheduled_one() {
            var active = certificate(
                "active",
                "PEM-ACTIVE",
                daysFromNow(-30),
                null,
                daysFromNow(10),
                ClientCertificateStatus.ACTIVE_WITH_END
            );
            var scheduled = certificate(
                "scheduled",
                "PEM-SCHEDULED",
                daysFromNow(-1),
                daysFromNow(10),
                null,
                ClientCertificateStatus.SCHEDULED
            );
            clientCertificateCrudService.initWith(List.of(active, scheduled));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(active.id());
        }

        @Test
        void should_return_the_most_recently_added_scheduled_certificate_when_none_is_active() {
            var older = certificate("older", "PEM-OLDER", daysFromNow(-30), daysFromNow(10), null, ClientCertificateStatus.SCHEDULED);
            var latest = certificate("latest", "PEM-LATEST", daysFromNow(-1), daysFromNow(20), null, ClientCertificateStatus.SCHEDULED);
            clientCertificateCrudService.initWith(List.of(older, latest));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(latest.id());
        }

        @Test
        void should_count_a_scheduled_certificate_whose_start_date_has_passed_before_its_status_was_refreshed_as_active() {
            var active = certificate("active", "PEM-ACTIVE", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            var started = certificate("started", "PEM-STARTED", daysFromNow(-2), daysFromNow(-1), null, ClientCertificateStatus.SCHEDULED);
            clientCertificateCrudService.initWith(List.of(active, started));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(started.id());
        }

        @Test
        void should_rank_a_certificate_without_creation_date_as_the_oldest() {
            var undated = certificate("undated", "PEM-UNDATED", null, null, null, ClientCertificateStatus.ACTIVE);
            var dated = certificate("dated", "PEM-DATED", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            clientCertificateCrudService.initWith(List.of(undated, dated));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(dated.id());
        }

        @Test
        void should_ignore_certificates_of_other_applications() {
            var mine = certificate("mine", "PEM-MINE", daysFromNow(-30), null, null, ClientCertificateStatus.ACTIVE);
            var other = new ClientCertificate(
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(),
                "other-application-id",
                "other",
                null,
                null,
                daysFromNow(-1),
                daysFromNow(-1),
                "PEM-OTHER",
                daysFromNow(365),
                "CN=other",
                "CN=issuer",
                "fingerprint-other",
                ENVIRONMENT_ID,
                ClientCertificateStatus.ACTIVE
            );
            clientCertificateCrudService.initWith(List.of(mine, other));

            var result = useCase.execute(input());

            assertThat(result.clientCertificate().id()).isEqualTo(mine.id());
        }

        @Test
        void should_throw_not_found_when_every_certificate_is_revoked() {
            clientCertificateCrudService.initWith(
                List.of(certificate("revoked", "PEM-REVOKED", daysFromNow(-30), null, daysFromNow(-1), ClientCertificateStatus.REVOKED))
            );

            assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(LatestClientCertificateNotFoundException.class);
        }

        @Test
        void should_throw_not_found_when_the_application_belongs_to_another_environment() {
            applicationCrudService.initWith(List.of(anApplication("other-environment-id")));
            clientCertificateCrudService.initWith(
                List.of(certificate("active", "PEM-ACTIVE", daysFromNow(-1), null, null, ClientCertificateStatus.ACTIVE))
            );

            assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(ApplicationNotFoundException.class);
        }

        @Test
        void should_throw_not_found_when_the_application_has_no_certificate() {
            assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(LatestClientCertificateNotFoundException.class);
        }
    }

    @Nested
    class WhenDownloadIsDisabled {

        @Test
        void should_refuse_when_the_setting_is_off() {
            setDownloadEnabled(false);
            clientCertificateCrudService.initWith(
                List.of(certificate("active", "PEM-ACTIVE", daysFromNow(-1), null, null, ClientCertificateStatus.ACTIVE))
            );

            assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(ClientCertificateDownloadNotAllowedException.class);
        }

        @Test
        void should_refuse_when_the_setting_is_not_defined() {
            clientCertificateCrudService.initWith(
                List.of(certificate("active", "PEM-ACTIVE", daysFromNow(-1), null, null, ClientCertificateStatus.ACTIVE))
            );

            assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(ClientCertificateDownloadNotAllowedException.class);
        }
    }

    private void setDownloadEnabled(boolean enabled) {
        parametersQueryService.initWith(
            List.of(
                new Parameter(
                    Key.PORTAL_NEXT_CERTIFICATE_DOWNLOAD_ENABLED.key(),
                    ENVIRONMENT_ID,
                    ParameterReferenceType.ENVIRONMENT,
                    String.valueOf(enabled)
                )
            )
        );
    }

    private static GetLatestClientCertificateUseCase.Input input() {
        return new GetLatestClientCertificateUseCase.Input(
            APPLICATION_ID,
            AuditInfo.builder()
                .organizationId(ORGANIZATION_ID)
                .environmentId(ENVIRONMENT_ID)
                .actor(AuditActor.builder().userId("user-id").build())
                .build()
        );
    }

    private static BaseApplicationEntity anApplication(String environmentId) {
        return BaseApplicationEntity.builder().id(APPLICATION_ID).environmentId(environmentId).name("Payments").build();
    }

    /** Filters on the environment, as ApplicationCrudServiceImpl does. */
    private static class EnvironmentScopedApplications extends ApplicationCrudServiceInMemory {

        @Override
        public BaseApplicationEntity findById(String applicationId, String environmentId) {
            var application = super.findById(applicationId, environmentId);
            if (!environmentId.equals(application.getEnvironmentId())) {
                throw new ApplicationNotFoundException(applicationId);
            }
            return application;
        }
    }

    private static Date daysFromNow(int days) {
        return Date.from(NOW.plus(days, ChronoUnit.DAYS));
    }

    private static ClientCertificate certificate(
        String name,
        String pem,
        Date createdAt,
        Date startsAt,
        Date endsAt,
        ClientCertificateStatus status
    ) {
        return new ClientCertificate(
            UUID.randomUUID().toString(),
            UUID.randomUUID().toString(),
            APPLICATION_ID,
            name,
            startsAt,
            endsAt,
            createdAt,
            createdAt,
            pem,
            daysFromNow(365),
            "CN=" + name,
            "CN=issuer",
            "fingerprint-" + name,
            ENVIRONMENT_ID,
            status
        );
    }
}
