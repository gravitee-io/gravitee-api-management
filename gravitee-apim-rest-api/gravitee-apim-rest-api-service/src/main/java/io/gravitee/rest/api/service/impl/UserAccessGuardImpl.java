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

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.gravitee.node.api.Node;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.Command;
import io.gravitee.repository.management.model.MessageRecipient;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.model.InvalidateUserAccessCommandEntity;
import io.gravitee.rest.api.model.command.CommandTags;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserSessionRevokedException;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@CustomLog
@Component
public class UserAccessGuardImpl implements UserAccessGuard {

    /**
     * How long a node trusts what it read about a user. A change made through {@link #invalidate(String, String)}
     * reaches every node sooner; a change written straight in the database waits for this.
     */
    private static final int CACHE_EXPIRE_AFTER_WRITE_SECONDS = 30;

    private static final Set<UserStatus> REFUSED_STATUSES = Set.of(UserStatus.SUSPENDED, UserStatus.ARCHIVED, UserStatus.REJECTED);

    private static final UserAccess UNKNOWN_USER = new UserAccess(false, null);

    private final UserRepository userRepository;
    private final CommandRepository commandRepository;
    private final Node node;
    private final ObjectMapper objectMapper;

    private final Cache<String, UserAccess> cache;

    /** Bumped by every invalidation, so that a read which started before one is not kept. */
    private final AtomicLong invalidations = new AtomicLong();

    @Autowired
    public UserAccessGuardImpl(
        @Lazy UserRepository userRepository,
        @Lazy CommandRepository commandRepository,
        Node node,
        ObjectMapper objectMapper
    ) {
        this(userRepository, commandRepository, node, objectMapper, Ticker.systemTicker());
    }

    UserAccessGuardImpl(
        UserRepository userRepository,
        CommandRepository commandRepository,
        Node node,
        ObjectMapper objectMapper,
        Ticker ticker
    ) {
        this.userRepository = userRepository;
        this.commandRepository = commandRepository;
        this.node = node;
        this.objectMapper = objectMapper;
        this.cache = CacheBuilder.newBuilder().expireAfterWrite(CACHE_EXPIRE_AFTER_WRITE_SECONDS, SECONDS).ticker(ticker).build();
    }

    @Override
    public void assertCanAct(String userId) {
        if (!access(userId).allowed()) {
            throw new UserNotActiveException(userId);
        }
    }

    @Override
    public void assertSessionIsValid(String userId, Date issuedAt) {
        final UserAccess access = access(userId);
        if (!access.allowed()) {
            throw new UserNotActiveException(userId);
        }
        if (access.sessionsValidAfter() != null && !issuedAfter(issuedAt, access.sessionsValidAfter())) {
            throw new UserSessionRevokedException(userId);
        }
    }

    @Override
    public void invalidate(String organizationId, String userId) {
        invalidateLocally(userId);
        // A read made before the change is committed still sees the old state: drop it again once the change is visible.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        invalidateLocally(userId);
                    }
                }
            );
        }

        final Command command = new Command();
        command.setOrganizationId(organizationId);
        command.setFrom(node.id());
        command.setTo(MessageRecipient.MANAGEMENT_APIS.name());
        command.setTags(List.of(CommandTags.USER_ACCESS_UPDATE.name()));
        try {
            command.setContent(objectMapper.writeValueAsString(InvalidateUserAccessCommandEntity.builder().userId(userId).build()));
            commandRepository.create(command);
        } catch (JsonProcessingException | TechnicalException e) {
            // The other nodes still see the change once their cached entry expires.
            log.error("Failed to tell the other nodes that the access of user [{}] changed", userId, e);
        }
    }

    @Override
    public void invalidateLocally(String userId) {
        invalidations.incrementAndGet();
        cache.invalidate(userId);
    }

    private UserAccess access(String userId) {
        final UserAccess cached = cache.getIfPresent(userId);
        if (cached != null) {
            return cached;
        }
        final long invalidationsBeforeRead = invalidations.get();
        final UserAccess loaded;
        try {
            loaded = load(userId);
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("An error occurs while checking the access of user " + userId, e);
        }
        cache.put(userId, loaded);
        // Checked after the put: an invalidation either shows here, or runs after the put and drops the entry itself.
        if (invalidations.get() != invalidationsBeforeRead) {
            cache.invalidate(userId);
        }
        return loaded;
    }

    private UserAccess load(String userId) throws TechnicalException {
        return userRepository
            .findById(userId)
            .map(user -> new UserAccess(!REFUSED_STATUSES.contains(user.getStatus()), user.getSessionsValidAfter()))
            .orElse(UNKNOWN_USER);
    }

    /**
     * A JWT carries its issue time in seconds: a session issued in the same second as the cut-off is refused.
     */
    private static boolean issuedAfter(Date issuedAt, Date cutOff) {
        return issuedAt != null && MILLISECONDS.toSeconds(issuedAt.getTime()) > MILLISECONDS.toSeconds(cutOff.getTime());
    }

    private record UserAccess(boolean allowed, Date sessionsValidAfter) {}
}
