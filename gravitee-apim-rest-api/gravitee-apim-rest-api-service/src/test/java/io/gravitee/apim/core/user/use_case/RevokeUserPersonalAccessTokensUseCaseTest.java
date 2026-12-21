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
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RevokeUserPersonalAccessTokensUseCaseTest extends AbstractUseCaseTest {

    private static final String TARGET_ID = "target-id";

    private final PersonalAccessTokenServiceInMemory personalAccessTokenService = new PersonalAccessTokenServiceInMemory();
    private RevokeUserPersonalAccessTokensUseCase cut;

    @BeforeEach
    void setUp() {
        userCrudService.reset();
        personalAccessTokenService.reset();
        cut = new RevokeUserPersonalAccessTokensUseCase(userCrudService, personalAccessTokenService);
    }

    @Test
    void should_revoke_the_personal_access_tokens_of_a_suspended_user() {
        givenUser("SUSPENDED", ORG_ID);

        cut.execute(new RevokeUserPersonalAccessTokensUseCase.Input(TARGET_ID, AUDIT_INFO));

        assertThat(personalAccessTokenService.storage()).containsExactly(TARGET_ID);
    }

    @Test
    void should_let_a_revocation_failure_through_for_the_caller_to_report() {
        givenUser("SUSPENDED", ORG_ID);
        personalAccessTokenService.failsFor(TARGET_ID);

        assertThatThrownBy(() -> cut.execute(new RevokeUserPersonalAccessTokensUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            RuntimeException.class
        );
    }

    @ParameterizedTest
    @ValueSource(strings = { "ACTIVE", "PENDING", "ARCHIVED", "REJECTED" })
    void should_refuse_to_revoke_the_tokens_of_a_user_who_is_not_suspended(String status) {
        givenUser(status, ORG_ID);

        assertThatThrownBy(() -> cut.execute(new RevokeUserPersonalAccessTokensUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserStateConflictException.class
        );
        assertThat(personalAccessTokenService.storage()).isEmpty();
    }

    @Test
    void should_throw_when_the_user_belongs_to_another_organization() {
        givenUser("SUSPENDED", "another-org");

        assertThatThrownBy(() -> cut.execute(new RevokeUserPersonalAccessTokensUseCase.Input(TARGET_ID, AUDIT_INFO))).isInstanceOf(
            UserNotFoundException.class
        );
        assertThat(personalAccessTokenService.storage()).isEmpty();
    }

    private void givenUser(String status, String organizationId) {
        userCrudService.initWith(List.of(BaseUserEntity.builder().id(TARGET_ID).organizationId(organizationId).status(status).build()));
    }
}
