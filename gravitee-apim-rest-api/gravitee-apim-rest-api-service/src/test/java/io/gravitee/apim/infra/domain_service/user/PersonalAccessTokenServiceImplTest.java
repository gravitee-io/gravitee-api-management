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
package io.gravitee.apim.infra.domain_service.user;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import fixtures.core.model.AuditInfoFixtures;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import org.junit.jupiter.api.Test;

class PersonalAccessTokenServiceImplTest {

    private final TokenService tokenService = mock(TokenService.class);

    @Test
    void should_revoke_every_token_of_the_user_not_those_of_the_administrator() {
        new PersonalAccessTokenServiceImpl(tokenService).revokeAll(
            "target-id",
            AuditInfoFixtures.anAuditInfo("org-id", "env-id", "admin-id")
        );

        verify(tokenService).revokeByUser(new ExecutionContext("org-id", "env-id"), "target-id");
    }
}
