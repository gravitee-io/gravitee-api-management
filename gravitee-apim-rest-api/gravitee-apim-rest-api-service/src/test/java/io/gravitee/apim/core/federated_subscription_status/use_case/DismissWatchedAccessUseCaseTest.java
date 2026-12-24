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
package io.gravitee.apim.core.federated_subscription_status.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.IntegrationFixture;
import inmemory.ApiCrudServiceInMemory;
import inmemory.AuditCrudServiceInMemory;
import inmemory.IntegrationCrudServiceInMemory;
import inmemory.SubscriptionCrudServiceInMemory;
import inmemory.UserCrudServiceInMemory;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.exception.IntegrationNotFoundException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.subscription.model.SubscriptionEntity;
import io.gravitee.apim.core.subscription.model.SubscriptionReferenceType;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class DismissWatchedAccessUseCaseTest {

    private static final String INTEGRATION_ID = "integration-id";
    private static final String SUBSCRIPTION_ID = "subscription-1";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder()
        .organizationId("DEFAULT")
        .environmentId("my-env")
        .actor(AuditActor.builder().userId("admin-user").build())
        .build();

    private final IntegrationCrudServiceInMemory integrationCrudService = new IntegrationCrudServiceInMemory();
    private final SubscriptionCrudServiceInMemory subscriptionCrudService = new SubscriptionCrudServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final AuditCrudServiceInMemory auditCrudService = new AuditCrudServiceInMemory();

    @Mock
    private PermissionDomainService permissionDomainService;

    private DismissWatchedAccessUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new DismissWatchedAccessUseCase(
            integrationCrudService,
            subscriptionCrudService,
            apiCrudService,
            permissionDomainService,
            new AuditDomainService(auditCrudService, new UserCrudServiceInMemory(), new JacksonJsonDiffProcessor())
        );
        integrationCrudService.initWith(List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID).withEnvironmentId("my-env")));
        givenApiOf(INTEGRATION_ID);
        lenient().when(permissionDomainService.isAdmin("DEFAULT", "my-env", "admin-user")).thenReturn(true);
    }

    @ParameterizedTest
    @ValueSource(strings = { "closedInGraviteeOnly", "closedWithOldAgent" })
    void should_end_the_watch_keep_the_close_mark_and_audit_it(String mark) {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of(mark, "true"));

        useCase.execute(input());

        var stored = subscriptionCrudService.get(SUBSCRIPTION_ID);
        assertThat(stored.getStatus()).isEqualTo(SubscriptionEntity.Status.CLOSED);
        assertThat(stored.getMetadata()).isEqualTo(Map.of(mark, "true", "watchDismissed", "true"));
        assertThat(auditCrudService.storage())
            .singleElement()
            .satisfies(audit -> {
                assertThat(audit.getEvent()).isEqualTo("SUBSCRIPTION_WATCH_DISMISSED");
                assertThat(audit.getReferenceId()).isEqualTo("api-1");
                assertThat(audit.getUser()).isEqualTo("admin-user");
                assertThat(audit.getProperties()).containsEntry("APPLICATION", "application-1");
                assertThat(audit.getPatch()).contains(SUBSCRIPTION_ID);
            });
    }

    @Test
    void should_dismiss_an_access_recorded_without_a_confirmed_identity() {
        givenSubscription(
            SubscriptionEntity.Status.CLOSED,
            Map.of("closedInGraviteeOnly", "true", "registrationId", "registration-1", "identityConfirmed", "false")
        );

        useCase.execute(input());

        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).containsEntry("watchDismissed", "true");
        assertThat(auditCrudService.storage().getFirst().getPatch()).contains("registration-1");
    }

    @Test
    void should_refuse_an_access_whose_identity_is_confirmed() {
        givenSubscription(
            SubscriptionEntity.Status.CLOSED,
            Map.of("closedInGraviteeOnly", "true", "registrationId", "registration-1", "identityConfirmed", "true")
        );

        assertRefused(ValidationDomainException.class);
    }

    @ParameterizedTest
    @EnumSource(value = SubscriptionEntity.Status.class, names = { "ACCEPTED", "PAUSED", "REJECTED" })
    void should_refuse_a_subscription_not_closed(SubscriptionEntity.Status status) {
        givenSubscription(status, Map.of("closedInGraviteeOnly", "true", "registrationId", "registration-1", "identityConfirmed", "false"));

        assertRefused(ValidationDomainException.class);
    }

    @Test
    void should_refuse_a_close_the_provider_confirmed() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of());

        assertRefused(ValidationDomainException.class);
    }

    @Test
    void should_refuse_an_access_already_dismissed() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        useCase.execute(input());

        assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(ValidationDomainException.class);
        assertThat(auditCrudService.storage()).hasSize(1);
    }

    @Test
    void should_refuse_a_caller_who_is_not_an_environment_administrator() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        when(permissionDomainService.isAdmin("DEFAULT", "my-env", "admin-user")).thenReturn(false);

        assertRefused(NotAllowedDomainException.class);
    }

    @Test
    void should_not_find_an_integration_of_another_environment() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        integrationCrudService.initWith(
            List.of(IntegrationFixture.anApiIntegration().withId(INTEGRATION_ID).withEnvironmentId("other-env"))
        );

        assertRefused(IntegrationNotFoundException.class);
    }

    @Test
    void should_not_find_a_subscription_of_another_integration() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        givenApiOf("other-integration");

        assertRefused(SubscriptionNotFoundException.class);
    }

    @Test
    void should_not_find_a_subscription_of_a_deleted_api() {
        givenSubscription(SubscriptionEntity.Status.CLOSED, Map.of("closedInGraviteeOnly", "true"));
        apiCrudService.reset();

        assertRefused(SubscriptionNotFoundException.class);
    }

    private void assertRefused(Class<? extends Exception> expected) {
        assertThatThrownBy(() -> useCase.execute(input())).isInstanceOf(expected);
        assertThat(subscriptionCrudService.get(SUBSCRIPTION_ID).getMetadata()).doesNotContainKey("watchDismissed");
        assertThat(auditCrudService.storage()).isEmpty();
    }

    private void givenApiOf(String integrationId) {
        apiCrudService.initWith(
            List.of(
                ApiFixtures.aFederatedApi()
                    .toBuilder()
                    .id("api-1")
                    .environmentId("my-env")
                    .originContext(new OriginContext.Integration(integrationId))
                    .build()
            )
        );
    }

    private void givenSubscription(SubscriptionEntity.Status status, Map<String, String> metadata) {
        subscriptionCrudService.initWith(
            List.of(
                SubscriptionEntity.builder()
                    .id(SUBSCRIPTION_ID)
                    .apiId("api-1")
                    .referenceId("api-1")
                    .referenceType(SubscriptionReferenceType.API)
                    .applicationId("application-1")
                    .status(status)
                    .metadata(metadata)
                    .build()
            )
        );
    }

    private static DismissWatchedAccessUseCase.Input input() {
        return new DismissWatchedAccessUseCase.Input(INTEGRATION_ID, SUBSCRIPTION_ID, AUDIT_INFO);
    }
}
