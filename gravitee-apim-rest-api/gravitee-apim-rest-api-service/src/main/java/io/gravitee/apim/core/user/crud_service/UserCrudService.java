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
package io.gravitee.apim.core.user.crud_service;

import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.user.model.EncodedPassword;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface UserCrudService {
    Optional<BaseUserEntity> findBaseUserById(String id);
    Set<BaseUserEntity> findBaseUsersByIds(List<String> userIds);
    List<BaseUserEntity> findBaseUsersByEmail(String organizationId, String email);
    BaseUserEntity getBaseUser(String id);

    default BaseUserEntity create(BaseUserEntity user) {
        throw new UnsupportedOperationException("create not implemented");
    }

    default BaseUserEntity update(BaseUserEntity user) {
        throw new UnsupportedOperationException("update not implemented");
    }

    default BaseUserEntity updateAndSetPassword(BaseUserEntity user, EncodedPassword encodedPassword) {
        throw new UnsupportedOperationException("updateAndSetPassword not implemented");
    }

    /**
     * Writes the status, and the session cut-off when one is given, leaving every other attribute of the user as it is.
     * Sessions issued before the cut-off are refused, even once the user is active again.
     *
     * @throws io.gravitee.rest.api.service.exceptions.UserStateConflictException when the user was deleted in the meantime
     */
    default BaseUserEntity updateAccess(String userId, String status, Optional<Date> sessionsValidAfter) {
        throw new UnsupportedOperationException("updateAccess not implemented");
    }

    default boolean isPasswordSet(String userId) {
        throw new UnsupportedOperationException("isPasswordSet not implemented");
    }
}
