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

import static io.gravitee.repository.management.model.Audit.AuditProperties.TOKEN;
import static io.gravitee.repository.management.model.Token.AuditEvent.TOKEN_CREATED;
import static io.gravitee.repository.management.model.Token.AuditEvent.TOKEN_DELETED;
import static java.util.stream.Collectors.toList;

import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import io.gravitee.common.utils.UUID;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.TokenRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.Token;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.model.NewTokenEntity;
import io.gravitee.rest.api.model.TokenEntity;
import io.gravitee.rest.api.model.TokenReferenceType;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.TokenNameAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.TokenNotFoundException;
import io.gravitee.rest.api.service.exceptions.TooManyTokensException;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import java.time.Duration;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * @author Azize ELAMRANI (azize at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class TokenServiceImpl extends AbstractService implements TokenService {

    /**
     * How many personal tokens a user may hold at once. Read before the insert, so two creations racing at the limit
     * both pass: the cap bounds growth over time, it is not an invariant. Same window as the name check below.
     */
    static final int MAX_TOKENS_PER_USER = 20;

    /**
     * How many tokens without a hash one read of the repository returns. A pass reads page after page until it finds
     * a match or runs out of tokens, so this bounds the memory of a pass, not its length.
     */
    static final int LEGACY_SCAN_PAGE_SIZE = 100;

    static final int UNMATCHED_VALUES_MAX_SIZE = 10_000;

    static final Duration UNMATCHED_VALUES_TTL = Duration.ofMinutes(5);

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /**
     * One pass over the tokens without a hash at a time on this node; see {@link #matchLegacyToken}.
     */
    private final Semaphore legacyScan = new Semaphore(1);

    /**
     * The hashes of the values a full pass matched against no token, refused from then on without another pass. Never
     * invalidated: a token created later carries its hash and is found by the indexed lookup, which comes first.
     * Bounded in size and age so that a stream of random values cannot grow it without bound.
     */
    private final Cache<String, Boolean> unmatchedValues;

    @Lazy
    @Autowired
    private TokenRepository tokenRepository;

    @Autowired
    private AuditService auditService;

    @Lazy
    @Autowired
    private UserRepository userRepository;

    public TokenServiceImpl() {
        this(Ticker.systemTicker());
    }

    /**
     * @param ticker the clock of {@link #unmatchedValues}, for the tests to move
     */
    TokenServiceImpl(Ticker ticker) {
        this.unmatchedValues = CacheBuilder.newBuilder()
            .maximumSize(UNMATCHED_VALUES_MAX_SIZE)
            .expireAfterWrite(UNMATCHED_VALUES_TTL)
            .ticker(ticker)
            .build();
    }

    @Override
    public List<TokenEntity> findByUser(final String userId) {
        try {
            log.debug("Find all tokens for user '{}'", userId);
            return tokenRepository.findByReference(TokenReferenceType.USER.name(), userId).stream().map(this::convert).collect(toList());
        } catch (TechnicalException ex) {
            final String error = "An error occurs while trying to find all tokens";
            throw new TechnicalManagementException(error, ex);
        }
    }

    @Override
    public TokenEntity create(final ExecutionContext executionContext, NewTokenEntity newToken, String user) {
        try {
            final User owner = userRepository.findById(user).orElseThrow(() -> new UserNotFoundException(user));
            if (owner.getStatus() != UserStatus.ACTIVE) {
                throw new UserNotActiveException(user);
            }
            final List<TokenEntity> tokens = findByUser(user);
            if (tokens.size() >= MAX_TOKENS_PER_USER) {
                throw new TooManyTokensException(MAX_TOKENS_PER_USER);
            }
            final boolean nameAlreadyExists = tokens.stream().anyMatch(token -> newToken.getName().equalsIgnoreCase(token.getName()));
            if (nameAlreadyExists) {
                throw new TokenNameAlreadyExistsException(newToken.getName());
            }

            // The value is the credential: drawn from SecureRandom, which backs java.util.UUID.randomUUID().
            final String decodedToken = java.util.UUID.randomUUID().toString();
            final Token token = convert(newToken, TokenReferenceType.USER, user, decodedToken);
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(TOKEN, token.getId()))
                    .event(TOKEN_CREATED)
                    .createdAt(token.getCreatedAt())
                    .oldValue(null)
                    .newValue(withoutAuthenticators(token))
                    .build()
            );
            return convert(tokenRepository.create(token), decodedToken);
        } catch (TechnicalException e) {
            final String error = "An error occurs while trying to create a token " + newToken;
            throw new TechnicalManagementException(error, e);
        }
    }

    @Override
    public void revokeByUser(final ExecutionContext executionContext, String userId) {
        final List<TokenEntity> tokens = findByUser(userId);
        tokens.forEach(token -> revoke(executionContext, token.getId()));
    }

    @Override
    public void revoke(final ExecutionContext executionContext, String tokenId) {
        try {
            Optional<Token> tokenOptional = tokenRepository.findById(tokenId);
            if (tokenOptional.isPresent()) {
                tokenRepository.delete(tokenId);
                auditService.createOrganizationAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(Collections.singletonMap(TOKEN, tokenId))
                        .event(TOKEN_DELETED)
                        .createdAt(new Date())
                        .oldValue(null)
                        .newValue(withoutAuthenticators(tokenOptional.get()))
                        .build()
                );
            }
        } catch (TechnicalException ex) {
            final String error = "An error occurs while trying to delete token " + tokenId;
            throw new TechnicalManagementException(error, ex);
        }
    }

    @Override
    public Token findByToken(String token) {
        log.debug("Find token entity by token value");

        if (!TokenHash.isTokenValue(token)) {
            log.debug("The presented value does not have the shape of a token: refused without being looked up");
            throw TokenNotFoundException.forPresentedValue();
        }
        final String tokenHash = TokenHash.of(token);
        try {
            Optional<Token> byHash = tokenRepository.findByTokenHash(tokenHash);
            if (byHash.isPresent()) {
                return markAsUsed(byHash.get());
            }
            if (unmatchedValues.getIfPresent(tokenHash) != null) {
                log.debug("The presented value matched no token on a recent pass: refused without another one");
                throw TokenNotFoundException.forPresentedValue();
            }
            return matchLegacyToken(token, tokenHash);
        } catch (TechnicalException ex) {
            final String error = "An error occurs while trying to find token entity for a given token value";
            throw new TechnicalManagementException(error, ex);
        }
    }

    /**
     * Matches the value against the tokens created before {@link Token#getTokenHash()} existed — the only ones whose
     * hash cannot be derived from what is stored — and writes the hash of the one it matches, together with the usage
     * date, so a match costs a single update.
     * <p>
     * One pass at a time per node, because a pass runs bcrypt once per candidate. A call that finds a pass running is
     * refused at once rather than queued, with the same answer as an unknown token so that no caller learns the state
     * of the node from it. The cost: while a pass runs, another unmigrated token presented on the node is answered 401
     * once and works on retry.
     * <p>
     * The hash is written before the permit is released, so a concurrent call for the same value either finds it by
     * the index or runs after it; another request or node may also have written it while this one waited for the
     * permit, hence the second lookup. A full pass that matches nothing records the value as unmatched; a call refused
     * because a pass was running does not, since it has not looked.
     */
    private Token matchLegacyToken(String token, String tokenHash) throws TechnicalException {
        if (!legacyScan.tryAcquire()) {
            log.warn("Refused a token: another pass over the tokens that have no hash yet is running on this node");
            throw TokenNotFoundException.forPresentedValue();
        }
        try {
            Optional<Token> migrated = tokenRepository.findByTokenHash(tokenHash);
            if (migrated.isPresent()) {
                return markAsUsed(migrated.get());
            }
            Optional<Token> matched = findLegacyToken(token);
            if (matched.isEmpty()) {
                unmatchedValues.put(tokenHash, Boolean.TRUE);
                throw TokenNotFoundException.forPresentedValue();
            }
            matched.get().setTokenHash(tokenHash);
            Token used = markAsUsed(matched.get());
            log.info("Token [{}] has been given its hash and will be found by the indexed lookup from now on", used.getId());
            return used;
        } finally {
            legacyScan.release();
        }
    }

    /**
     * Reads the tokens without a hash page by page, by increasing id, until one matches or a page comes back short.
     */
    private Optional<Token> findLegacyToken(String token) throws TechnicalException {
        String afterId = null;
        List<Token> page;
        do {
            page = tokenRepository.findWithoutTokenHash(afterId, LEGACY_SCAN_PAGE_SIZE);
            for (Token candidate : page) {
                if (matches(token, candidate)) {
                    return Optional.of(candidate);
                }
            }
            if (!page.isEmpty()) {
                afterId = page.getLast().getId();
            }
        } while (page.size() == LEGACY_SCAN_PAGE_SIZE);
        return Optional.empty();
    }

    private boolean matches(String token, Token candidate) {
        try {
            return passwordEncoder.matches(token, candidate.getToken());
        } catch (Exception e) {
            log.error("Failed to match token with password encoder (token id: {})", candidate.getId());
            log.debug("Failed to match token with password encoder (token id: {})", candidate.getId(), e);
            return false;
        }
    }

    private Token markAsUsed(Token token) throws TechnicalException {
        token.setLastUseAt(new Date());
        return tokenRepository.update(token);
    }

    /**
     * {@code AuditLogData.pathsToAnonymize} would mask these fields in the emitted patch, but only after they have been
     * serialised; dropping them means the value never reaches the serialiser, and the service's own tests can prove it.
     */
    private static Token withoutAuthenticators(Token token) {
        return token.toBuilder().token(null).tokenHash(null).build();
    }

    @Override
    public boolean tokenExistsForUser(String tokenId, String userId) {
        try {
            Optional<Token> byId = tokenRepository.findById(tokenId);
            return byId
                .map(Token::getReferenceId)
                .filter(ref -> ref.equals(userId))
                .isPresent();
        } catch (TechnicalException ex) {
            final String error = "An error occurs while trying to check if token exists";
            throw new TechnicalManagementException(error, ex);
        }
    }

    private Token convert(
        final NewTokenEntity tokenEntity,
        final TokenReferenceType referenceType,
        final String referenceId,
        final String decodedToken
    ) {
        if (!TokenHash.isTokenValue(decodedToken)) {
            // The lookup refuses anything else, so a generator the lookup cannot read would silently make every new
            // token unusable. Fail here rather than on the holder's first authentication.
            throw new IllegalStateException("The generated token does not have the shape the token lookup accepts");
        }
        final Token token = new Token();
        token.setId(UUID.toString(UUID.random()));
        // Still written next to the hash: a node of a previous version, mid rolling upgrade or after a rollback, only
        // knows how to match this one.
        token.setToken(passwordEncoder.encode(decodedToken));
        token.setTokenHash(TokenHash.of(decodedToken));
        token.setName(tokenEntity.getName());
        token.setCreatedAt(new Date());
        token.setReferenceType(referenceType.name());
        token.setReferenceId(referenceId);
        return token;
    }

    private TokenEntity convert(final Token token) {
        return convert(token, null);
    }

    private TokenEntity convert(final Token token, final String decodedToken) {
        final TokenEntity tokenEntity = new TokenEntity();
        tokenEntity.setId(token.getId());
        tokenEntity.setToken(decodedToken);
        tokenEntity.setName(token.getName());
        tokenEntity.setCreatedAt(token.getCreatedAt());
        tokenEntity.setExpiresAt(token.getExpiresAt());
        tokenEntity.setLastUseAt(token.getLastUseAt());
        return tokenEntity;
    }
}
