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
package io.gravitee.apim.core.user.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import inmemory.AbstractUseCaseTest;
import inmemory.PersonalAccessTokenServiceInMemory;
import inmemory.UserAccessServiceInMemory;
import inmemory.UserAccessServiceInMemory.Invalidation;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.audit.model.AuditEntity;
import io.gravitee.apim.core.audit.model.AuditProperties;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ReactivateUserUseCaseTest extends AbstractUseCaseTest {

    private static final String TARGET_ID = "target-id";
    private static final Date CUT_OFF = new Date(1_600_000_000_000L);

    private final UserAccessServiceInMemory userAccessService = new UserAccessServiceInMemory();
    private final PersonalAccessTokenServiceInMemory personalAccessTokenService = new PersonalAccessTokenServiceInMemory();
    private ReactivateUserUseCase cut;

    @BeforeEach
    void setUp() {
        userCrudService.reset();
        auditCrudService.reset();
        userAccessService.reset();
        cut = new ReactivateUserUseCase(
            userCrudService,
            userAccessService,
            personalAccessTokenService,
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor())
        );
    }

    @Test
    void should_reactivate_a_suspended_user_and_revoke_every_session_issued_before() {
        givenUser("SUSPENDED", ORG_ID);

        cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO));

        var user = userCrudService.getBaseUser(TARGET_ID);
        assertThat(user.getStatus()).isEqualTo("ACTIVE");
        // Moved to the reactivation: a session issued during the suspension does not come back either.
        assertThat(userCrudService.getSessionsValidAfter(TARGET_ID)).contains(Date.from(INSTANT_NOW));
        assertThat(userAccessService.storage()).containsExactly(new Invalidation(ORG_ID, TARGET_ID));
    }

    @Test
    void should_revoke_the_personal_access_tokens_the_suspension_left_behind() {
        givenUser("SUSPENDED", ORG_ID);

        cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(personalAccessTokenService.storage()).containsExactly(TARGET_ID);
    }

    @Test
    void should_keep_the_user_suspended_when_its_personal_access_tokens_cannot_be_revoked() {
        givenUser("SUSPENDED", ORG_ID);
        personalAccessTokenService.failsFor(TARGET_ID);

        assertThatThrownBy(() -> cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            IllegalStateException.class
        );

        assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
        assertThat(userAccessService.storage()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_record_the_reactivation_in_the_organization_audit() {
        givenUser("SUSPENDED", ORG_ID);

        cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(auditCrudService.storage())
            .usingRecursiveFieldByFieldElementComparatorIgnoringFields("patch")
            .containsExactly(
                AuditEntity.builder()
                    .id(GENERATED_UUID)
                    .organizationId(ORG_ID)
                    .referenceType(AuditEntity.AuditReferenceType.ORGANIZATION)
                    .referenceId(ORG_ID)
                    .user(USER_ID)
                    .properties(Map.of(AuditProperties.USER.name(), TARGET_ID))
                    .event("USER_REACTIVATED")
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .build()
            );
    }

    @Test
    void should_leave_an_active_user_as_it_is() {
        givenUser("ACTIVE", ORG_ID);

        cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("ACTIVE");
        assertThat(personalAccessTokenService.storage()).isEmpty();
        assertThat(userAccessService.storage()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "PENDING", "ARCHIVED", "REJECTED" })
    void should_refuse_to_reactivate_a_user_who_is_neither_active_nor_suspended(String status) {
        givenUser(status, ORG_ID);

        assertThatThrownBy(() -> cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserStateConflictException.class
        );

        assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo(status);
        assertThat(personalAccessTokenService.storage()).isEmpty();
        assertThat(userAccessService.storage()).isEmpty();
        assertThat(auditCrudService.storage()).isEmpty();
    }

    @Test
    void should_throw_when_the_user_does_not_exist() {
        assertThatThrownBy(() -> cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserNotFoundException.class
        );
    }

    @Test
    void should_throw_when_the_user_belongs_to_another_organization() {
        givenUser("SUSPENDED", "another-org");

        assertThatThrownBy(() -> cut.execute(new ReactivateUserUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserNotFoundException.class
        );

        assertThat(userCrudService.getBaseUser(TARGET_ID).getStatus()).isEqualTo("SUSPENDED");
    }

    private void givenUser(String status, String organizationId) {
        userCrudService.initWith(List.of(BaseUserEntity.builder().id(TARGET_ID).organizationId(organizationId).status(status).build()));
        if ("SUSPENDED".equals(status)) {
            userCrudService.updateAccess(TARGET_ID, status, Optional.of(CUT_OFF));
        }
    }
}
