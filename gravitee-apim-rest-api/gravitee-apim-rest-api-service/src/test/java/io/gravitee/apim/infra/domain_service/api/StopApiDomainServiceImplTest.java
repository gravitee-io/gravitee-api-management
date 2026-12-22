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
package io.gravitee.apim.infra.domain_service.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.domain_service.StopApiDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.rest.api.service.EventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = StopApiDomainServiceImplTest.TestConfiguration.class)
class StopApiDomainServiceImplTest {

    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo("org-id", "env-id", "user-id");

    @Autowired
    private StopApiDomainService cut;

    @Autowired
    private ApiStateDomainService apiStateDomainService;

    @Autowired
    private EventService eventService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        reset(apiStateDomainService, eventService, transactionManager);
        when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    }

    @Test
    void should_stop_an_api_in_a_new_transaction() {
        var api = ApiFixtures.aProxyApiV4();

        assertThat(cut.stop(api, AUDIT_INFO)).isTrue();

        verify(apiStateDomainService).stop(api, AUDIT_INFO);
        verify(transactionManager).getTransaction(
            argThat(definition -> definition.getPropagationBehavior() == TransactionDefinition.PROPAGATION_REQUIRES_NEW)
        );
        verify(transactionManager).commit(any());
    }

    @Test
    void should_leave_an_api_that_kubernetes_feeds_to_the_gateways() {
        assertThat(cut.stop(kubernetesApi("KUBERNETES"), AUDIT_INFO)).isFalse();

        verify(apiStateDomainService, never()).stop(any(), any());
    }

    @Test
    void should_stop_a_kubernetes_api_published_through_the_repository() {
        when(eventService.isApiPublishedToGateways("api-id")).thenReturn(true);

        assertThat(cut.stop(kubernetesApi("KUBERNETES"), AUDIT_INFO)).isTrue();
        verify(apiStateDomainService).stop(any(), any());
    }

    @Test
    void should_stop_a_kubernetes_api_synced_from_management() {
        assertThat(cut.stop(kubernetesApi("MANAGEMENT"), AUDIT_INFO)).isTrue();

        verify(apiStateDomainService).stop(any(), any());
    }

    /** Read from the stored form, so that the origin is the one the adapter gives. */
    private static Api kubernetesApi(String syncFrom) {
        var stored = new io.gravitee.repository.management.model.Api();
        stored.setId("api-id");
        stored.setDefinitionVersion(DefinitionVersion.V4);
        stored.setOrigin("kubernetes");
        stored.setMode("fully_managed");
        stored.setSyncFrom(syncFrom);
        return ApiAdapter.INSTANCE.toCoreModel(stored);
    }

    @Configuration
    @EnableTransactionManagement
    static class TestConfiguration {

        @Bean
        PlatformTransactionManager graviteeTransactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        ApiStateDomainService apiStateDomainService() {
            return mock(ApiStateDomainService.class);
        }

        @Bean
        EventService eventService() {
            return mock(EventService.class);
        }

        @Bean
        StopApiDomainService stopApiDomainService(ApiStateDomainService apiStateDomainService, EventService eventService) {
            return new StopApiDomainServiceImpl(apiStateDomainService, eventService);
        }
    }
}
