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
package io.gravitee.apim.infra.crud_service.user;

import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.user.model.EncodedPassword;
import io.gravitee.apim.infra.adapter.UserAdapter;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@CustomLog
@Service
public class UserCrudServiceImpl implements UserCrudService {

    private final UserRepository userRepository;

    public UserCrudServiceImpl(@Lazy UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Optional<BaseUserEntity> findBaseUserById(String id) {
        try {
            log.debug("Find user [userId={}]", id);
            Optional<User> optionalUser = userRepository.findById(id);
            return optionalUser.map(UserAdapter.INSTANCE::fromUser);
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to find user using [userId={}]", id, ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public Set<BaseUserEntity> findBaseUsersByIds(List<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Set.of();
        }
        try {
            log.debug("Find users [userIds={}]", userIds);
            return userRepository.findByIds(userIds).stream().map(UserAdapter.INSTANCE::fromUser).collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to find user using [userIds={}]", userIds, ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public List<BaseUserEntity> findBaseUsersByEmail(String organizationId, String email) {
        try {
            log.debug("Find users [organizationId={}, email={}]", organizationId, email);
            return userRepository.findByEmail(email, organizationId).stream().map(UserAdapter.INSTANCE::fromUser).toList();
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to find users using [organizationId={}, email={}]", organizationId, email, ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public BaseUserEntity getBaseUser(String id) {
        try {
            log.debug("Find user [userId={}]", id);
            Optional<User> optionalUser = userRepository.findById(id);
            return optionalUser.map(UserAdapter.INSTANCE::fromUser).orElseThrow(() -> new UserNotFoundException(id));
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to get user using [userId={}]", id, ex);
            throw new TechnicalManagementException("An error occurs while trying to get user " + id, ex);
        }
    }

    @Override
    public BaseUserEntity create(BaseUserEntity user) {
        try {
            log.debug("Create user [userId={}]", user.getId());
            User created = userRepository.create(UserAdapter.INSTANCE.toUser(user));
            return UserAdapter.INSTANCE.fromUser(created);
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to create user [userId={}]", user.getId(), ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public BaseUserEntity update(BaseUserEntity user) {
        try {
            log.debug("Update user [userId={}]", user.getId());
            User updated = userRepository.update(UserAdapter.INSTANCE.toUser(user));
            return UserAdapter.INSTANCE.fromUser(updated);
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to update user [userId={}]", user.getId(), ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public BaseUserEntity updateAndSetPassword(BaseUserEntity user, EncodedPassword encodedPassword) {
        try {
            log.debug("Update user with password [userId={}]", user.getId());
            User repoUser = UserAdapter.INSTANCE.toUser(user);
            repoUser.setPassword(encodedPassword.value());
            return UserAdapter.INSTANCE.fromUser(userRepository.update(repoUser));
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to update user with password [userId={}]", user.getId(), ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public BaseUserEntity updateAccess(String userId, String status, Optional<Date> sessionsValidAfter) {
        try {
            log.debug("Update user access [userId={}, status={}]", userId, status);
            return userRepository
                .updateAccess(
                    userId,
                    UserStatus.valueOf(status),
                    sessionsValidAfter.orElse(null),
                    Date.from(TimeProvider.now().toInstant())
                )
                .map(UserAdapter.INSTANCE::fromUser)
                .orElseThrow(() -> new UserStateConflictException("User " + userId + " was deleted in the meantime"));
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to update the access of user [userId={}]", userId, ex);
            throw new TechnicalManagementException(ex);
        }
    }

    @Override
    public boolean isPasswordSet(String userId) {
        try {
            log.debug("Check if password is set [userId={}]", userId);
            return userRepository
                .findById(userId)
                .map(u -> u.getPassword() != null && !u.getPassword().isBlank())
                .orElse(false);
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to check password for user [userId={}]", userId, ex);
            throw new TechnicalManagementException(ex);
        }
    }
}
