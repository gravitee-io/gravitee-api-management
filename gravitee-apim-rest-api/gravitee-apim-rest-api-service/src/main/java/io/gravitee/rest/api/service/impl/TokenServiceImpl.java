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

import io.gravitee.common.utils.UUID;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.TokenRepository;
import io.gravitee.repository.management.model.Token;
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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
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
     * How many tokens without a hash one pass may try, which bounds how long that pass holds {@link #legacyScan}. The
     * set drains on its own: a token left out of one window moves into it as the ones ahead are presented and get
     * their hash.
     */
    static final int LEGACY_SCAN_LIMIT = 100;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final Semaphore legacyScan = new Semaphore(1);

    /**
     * How long an authentication waits for its turn. Waiting rather than refusing straight away is what keeps two
     * ordinary requests carrying the same unmigrated token from being answered 401; the bound is what keeps a burst
     * from holding threads for as long as it likes.
     */
    private long legacyScanWaitMs = 2_000;

    @Lazy
    @Autowired
    private TokenRepository tokenRepository;

    @Autowired
    private AuditService auditService;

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
            final List<TokenEntity> tokens = findByUser(user);
            if (tokens.size() >= MAX_TOKENS_PER_USER) {
                throw new TooManyTokensException(MAX_TOKENS_PER_USER);
            }
            // check if name already exists
            final boolean nameAlreadyExists = tokens.stream().anyMatch(token -> newToken.getName().equalsIgnoreCase(token.getName()));
            if (nameAlreadyExists) {
                throw new TokenNameAlreadyExistsException(newToken.getName());
            }

            final String decodedToken = UUID.toString(UUID.random());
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
            throw tokenNotFound();
        }
        final String tokenHash = TokenHash.of(token);
        try {
            Optional<Token> byHash = tokenRepository.findByTokenHash(tokenHash);
            if (byHash.isPresent()) {
                return markAsUsed(byHash.get());
            }
            Token matched = matchLegacyToken(token);
            matched.setTokenHash(tokenHash);
            Token used = markAsUsed(matched);
            log.info("Token [{}] has been given its hash and will be found by the indexed lookup from now on", used.getId());
            return used;
        } catch (TechnicalException ex) {
            final String error = "An error occurs while trying to find token entity for a given token value";
            throw new TechnicalManagementException(error, ex);
        }
    }

    /**
     * Matches the value against the tokens created before {@link Token#getTokenHash()} existed — the only ones whose
     * hash cannot be derived from what is stored. The caller is the one that writes the hash, together with the usage
     * date, so a match costs a single update.
     * <p>
     * One pass at a time per node, because a pass runs bcrypt once per candidate. Callers wait their turn for a bounded
     * delay instead of being refused immediately: two ordinary requests carrying the same unmigrated token overlap
     * routinely, and refusing the second would answer 401 on a valid credential. Past that delay the answer is the same
     * 401 as an unknown token, so that no caller learns the state of the node from it.
     */
    private Token matchLegacyToken(String token) throws TechnicalException {
        if (!acquireScan()) {
            log.warn("Gave up waiting for a turn to match a token against the tokens that have no hash yet");
            throw tokenNotFound();
        }
        try {
            return tokenRepository
                .findWithoutTokenHash(null, LEGACY_SCAN_LIMIT)
                .stream()
                .filter(t -> matches(token, t))
                .findFirst()
                .orElseThrow(TokenServiceImpl::tokenNotFound);
        } finally {
            legacyScan.release();
        }
    }

    private boolean acquireScan() {
        try {
            return legacyScan.tryAcquire(legacyScanWaitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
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
     * No identifier to name, and the presented value must not be the one that stands in for it: this message reaches
     * the logs through the authentication filter.
     */
    private static TokenNotFoundException tokenNotFound() {
        return TokenNotFoundException.forPresentedValue();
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
