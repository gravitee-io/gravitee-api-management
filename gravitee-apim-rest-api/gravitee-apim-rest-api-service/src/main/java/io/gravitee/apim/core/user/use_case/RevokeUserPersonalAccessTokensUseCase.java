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

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.service_provider.PersonalAccessTokenService;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import lombok.RequiredArgsConstructor;

/**
 * Deletes the personal access tokens of a suspended user: refused while the user is suspended, a token would work again
 * after a reactivation, so the user creates new ones. Run after {@link SuspendUserUseCase}, in its own transaction, so
 * that a failure here cannot undo the suspension.
 */
@UseCase
@RequiredArgsConstructor
public class RevokeUserPersonalAccessTokensUseCase {

    private final UserCrudService userCrudService;
    private final PersonalAccessTokenService personalAccessTokenService;

    public void execute(Input input) {
        var organizationId = input.auditInfo().organizationId();
        var user = userCrudService
            .findBaseUserById(input.userId())
            .filter(found -> organizationId.equals(found.getOrganizationId()))
            .orElseThrow(() -> new UserNotFoundException(input.userId()));
        if (!"SUSPENDED".equals(user.getStatus())) {
            throw new UserStateConflictException(
                "User " + user.getId() + " is " + user.getStatus() + ": only the tokens of a suspended user are revoked"
            );
        }

        personalAccessTokenService.revokeAll(user.getId(), input.auditInfo());
    }

    public record Input(String userId, AuditInfo auditInfo) {}
}
