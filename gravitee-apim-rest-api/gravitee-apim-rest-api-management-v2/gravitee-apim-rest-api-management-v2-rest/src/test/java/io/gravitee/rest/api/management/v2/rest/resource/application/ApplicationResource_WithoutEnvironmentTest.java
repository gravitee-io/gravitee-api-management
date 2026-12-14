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
package io.gravitee.rest.api.management.v2.rest.resource.application;

import static fixtures.core.model.CertificateSigningRequestFixtures.anRsaCsr;
import static io.gravitee.common.http.HttpStatusCode.NOT_FOUND_404;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ClientCertificateRequestCrudServiceInMemory;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateDomainService;
import io.gravitee.apim.core.application_certificate.model.CertificateSigningRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequest;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateRequestStatus;
import io.gravitee.rest.api.management.v2.rest.model.CreateApplicationCertificate;
import io.gravitee.rest.api.management.v2.rest.resource.AbstractResourceTest;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.common.GraviteeContext;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import java.util.Date;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link ApplicationsResource} is also registered at the root of the API, without an environment in the path. */
class ApplicationResource_WithoutEnvironmentTest extends AbstractResourceTest {

    private static final String APPLICATION_ID = "c3b7f1e2-5a0d-4d8e-9f61-2b7e4a9c0d13";

    @Inject
    private ApplicationCrudServiceInMemory applicationCrudService;

    @Inject
    private ClientCertificateRequestCrudServiceInMemory clientCertificateRequestCrudService;

    @Inject
    private ClientCertificateDomainService clientCertificateDomainService;

    @Override
    protected String contextPath() {
        return "/applications/" + APPLICATION_ID;
    }

    @BeforeEach
    void init() {
        super.setUp();
        GraviteeContext.cleanContext();
        GraviteeContext.setCurrentOrganization(ORGANIZATION);
        applicationCrudService.initWith(
            List.of(BaseApplicationEntity.builder().id(APPLICATION_ID).name("Payments").environmentId("my-env").status("ACTIVE").build())
        );
        clientCertificateRequestCrudService.initWith(
            List.of(
                new ClientCertificateRequest(
                    "0b44df92-f7c2-4c26-968c-b5d9a97dffe4",
                    APPLICATION_ID,
                    "my-env",
                    new CertificateSigningRequest(anRsaCsr()),
                    ClientCertificateRequestStatus.PENDING,
                    "addb3147-47c7-4d84-992d-6cd7d6b7e9f0",
                    new Date(1764670530000L),
                    null
                )
            )
        );
    }

    @AfterEach
    public void tearDown() {
        super.tearDown();
        GraviteeContext.cleanContext();
        applicationCrudService.reset();
        clientCertificateRequestCrudService.reset();
    }

    @Test
    void should_not_serve_the_certificate_request() {
        assertThat(rootTarget("certificate-request").request().get().getStatus()).isEqualTo(NOT_FOUND_404);
    }

    @Test
    void should_not_add_a_certificate() {
        var certificate = new CreateApplicationCertificate().name("Issued by the signing service").certificate("PEM");

        assertThat(rootTarget("certificates").request().post(Entity.json(certificate)).getStatus()).isEqualTo(NOT_FOUND_404);
        verifyNoInteractions(clientCertificateDomainService);
    }
}
