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
package io.gravitee.rest.api.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.notNull;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationAlertService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApplicationService_ArchiveTest {

    private static final String APPLICATION_ID = "id-app";

    @InjectMocks
    private ApplicationServiceImpl applicationService = new ApplicationServiceImpl();

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private Application application;

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    @Mock
    private MembershipService membershipService;

    @Mock
    private SubscriptionEntity subscription;

    @Mock
    private ApiKeyService apiKeyService;

    @Mock
    private AuditService auditService;

    @Mock
    private GenericNotificationConfigService genericNotificationConfigService;

    @Mock
    private MembershipRepository membershipRepository;

    @Mock
    private ApplicationAlertService applicationAlertService;

    @Mock
    private io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService clientCertificateCrudService;

    @Mock
    private ClientCertificateRequestCrudService clientCertificateRequestCrudService;

    @BeforeEach
    void noDeletionWarningByDefault() {
        lenient().when(federatedSubscriptionsClosureDomainService.closeAll(any(), any())).thenReturn(DeletionWarning.NONE);
        lenient()
            .when(federatedSubscriptionsClosureDomainService.closeAllOrInGraviteeOnly(any(), anyBoolean(), any()))
            .thenReturn(DeletionWarning.NONE);
        lenient().when(federatedSubscriptionsClosureDomainService.releaseClosedByProvider(any(), any())).thenReturn(DeletionWarning.NONE);
    }

    @Test
    public void should_answer_the_deletion_warnings_of_the_closes_and_releases_merged() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Collections.singleton(subscription)
        );
        when(subscription.getId()).thenReturn("sub");
        when(federatedSubscriptionsClosureDomainService.closeAll(eq(List.of("sub")), notNull(AuditInfo.class))).thenReturn(
            new DeletionWarning(List.of("vpn-b"), true)
        );
        when(federatedSubscriptionsClosureDomainService.releaseClosedByProvider(eq(List.of("sub")), notNull(AuditInfo.class))).thenReturn(
            new DeletionWarning(List.of("vpn-a"), true)
        );

        var warning = applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID, false, false);

        assertEquals(new DeletionWarning(List.of("vpn-a", "vpn-b"), true), warning);
    }

    @Test
    public void shouldArchive() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Collections.singleton(subscription)
        );
        when(subscription.getId()).thenReturn("sub");

        applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);

        verify(membershipService, times(1)).deleteReference(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.APPLICATION,
            APPLICATION_ID
        );
        verify(federatedSubscriptionsClosureDomainService, times(1)).closeAll(eq(List.of("sub")), notNull(AuditInfo.class));
        verify(federatedSubscriptionsClosureDomainService).releaseClosedByProvider(eq(List.of("sub")), notNull(AuditInfo.class));
        verify(application, times(1)).setStatus(ApplicationStatus.ARCHIVED);
        verify(applicationRepository, times(1)).update(application);
        verify(applicationAlertService, times(1)).deleteAll(APPLICATION_ID);
        verify(clientCertificateCrudService).deleteByApplicationId(APPLICATION_ID);
        verify(clientCertificateRequestCrudService).deleteByApplicationId(APPLICATION_ID);
    }

    @Test
    public void should_close_in_gravitee_only_what_the_provider_cannot_confirm_when_asked() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Collections.singleton(subscription)
        );
        when(subscription.getId()).thenReturn("sub");

        applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID, true, true);

        verify(federatedSubscriptionsClosureDomainService).closeAllOrInGraviteeOnly(eq(List.of("sub")), eq(true), notNull(AuditInfo.class));
        verify(federatedSubscriptionsClosureDomainService, never()).closeAll(any(), any());
        verify(federatedSubscriptionsClosureDomainService).releaseClosedByProvider(eq(List.of("sub")), notNull(AuditInfo.class));
        verify(application).setStatus(ApplicationStatus.ARCHIVED);
    }

    @Test
    public void should_archive_nothing_when_a_federated_close_is_refused() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Collections.singleton(subscription)
        );
        when(subscription.getId()).thenReturn("sub");
        doThrow(new ValidationDomainException("The provider could not remove the access"))
            .when(federatedSubscriptionsClosureDomainService)
            .closeAll(eq(List.of("sub")), notNull(AuditInfo.class));

        assertThrows(ValidationDomainException.class, () ->
            applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID)
        );

        verify(applicationRepository, never()).update(any());
        verify(federatedSubscriptionsClosureDomainService, never()).releaseClosedByProvider(any(), any());
        verify(apiKeyService, never()).deleteByApplication(any());
        verify(membershipService, never()).deleteReference(any(), any(), any());
    }

    @Test
    public void shouldReleaseApiKeysOnceSubscriptionsAreClosed() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.of(application));
        when(subscriptionService.findByApplicationAndPlan(GraviteeContext.getExecutionContext(), APPLICATION_ID, null)).thenReturn(
            Collections.singleton(subscription)
        );
        when(subscription.getId()).thenReturn("sub");

        applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);

        InOrder inOrder = inOrder(federatedSubscriptionsClosureDomainService, apiKeyService);
        inOrder.verify(federatedSubscriptionsClosureDomainService).closeAll(eq(List.of("sub")), notNull(AuditInfo.class));
        inOrder.verify(apiKeyService).deleteByApplication(APPLICATION_ID);
    }

    @Test
    public void shouldNotArchiveUnknownApp() throws Exception {
        assertThrows(ApplicationNotFoundException.class, () -> {
            when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.empty());
            applicationService.archive(GraviteeContext.getExecutionContext(), APPLICATION_ID);
            Assertions.fail("should not archive unknown app");
        });
    }
}
