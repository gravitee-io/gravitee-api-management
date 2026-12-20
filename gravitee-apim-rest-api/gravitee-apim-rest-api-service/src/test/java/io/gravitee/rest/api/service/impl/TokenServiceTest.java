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

import static io.gravitee.repository.management.model.Token.AuditEvent.TOKEN_CREATED;
import static io.gravitee.repository.management.model.Token.AuditEvent.TOKEN_DELETED;
import static io.gravitee.rest.api.model.TokenReferenceType.USER;
import static java.util.Optional.of;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.Mockito.*;
import static org.springframework.test.util.ReflectionTestUtils.setField;

import com.google.common.base.Ticker;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.TokenRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.Token;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.NewTokenEntity;
import io.gravitee.rest.api.model.TokenEntity;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.TokenNameAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.TokenNotFoundException;
import io.gravitee.rest.api.service.exceptions.TooManyTokensException;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.assertj.core.api.Condition;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * @author Azize ELAMRANI (azize at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@ExtendWith(MockitoExtension.class)
public class TokenServiceTest {

    private static final String USER_ID = "user123";
    private static final String TOKEN_ID = "1";
    private static final String CURRENT_ENVIRONMENT = "test";
    private static final String CURRENT_ORGANIZATION = "gravitee";

    /**
     * The shape {@code TokenServiceImpl.create} generates, the only one the lookup accepts.
     */
    private static final String TOKEN_VALUE = "7ac8d0ea-6b1a-4a0d-8f2b-1c4e9d3a5b60";

    private static final String TOKEN_VALUE_HASH = TokenHash.of(TOKEN_VALUE);

    private static final String OTHER_TOKEN_VALUE = "0f1e2d3c-4b5a-4968-8776-a5b4c3d2e1f0";

    private final FakeTicker ticker = new FakeTicker();

    @InjectMocks
    private final TokenService tokenService = new TokenServiceImpl(ticker);

    @Mock
    private TokenRepository tokenRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private UserRepository userRepository;

    Token token = Token.builder()
        .id(TOKEN_ID)
        .name("name")
        .token("token")
        .createdAt(new Date(1486771200000L))
        .expiresAt(new Date(1486772200000L))
        .lastUseAt(new Date(1486773200000L))
        .referenceId(USER_ID)
        .build();

    @Mock
    private PasswordEncoder passwordEncoder;

    @AfterAll
    public static void cleanSecurityContextHolder() {
        // reset authentication to avoid side effect during test executions.
        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(Authentication authentication) {}
            }
        );
        GraviteeContext.cleanContext();
    }

    @BeforeEach
    public void init() throws TechnicalException {
        setField(tokenService, "passwordEncoder", passwordEncoder);
        lenient().when(passwordEncoder.matches(any(), any())).thenReturn(true);

        lenient().when(tokenRepository.findById(TOKEN_ID)).thenReturn(of(token));
        lenient().when(userRepository.findById(USER_ID)).thenReturn(of(userWithStatus(UserStatus.ACTIVE)));

        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return new Authentication() {
                        @Override
                        public Collection<? extends GrantedAuthority> getAuthorities() {
                            return null;
                        }

                        @Override
                        public Object getCredentials() {
                            return null;
                        }

                        @Override
                        public Object getDetails() {
                            return null;
                        }

                        @Override
                        public Object getPrincipal() {
                            return new UserDetails(USER_ID, "", Collections.emptyList());
                        }

                        @Override
                        public boolean isAuthenticated() {
                            return false;
                        }

                        @Override
                        public void setAuthenticated(boolean isAuthenticated) throws IllegalArgumentException {}

                        @Override
                        public String getName() {
                            return null;
                        }
                    };
                }

                @Override
                public void setAuthentication(Authentication authentication) {}
            }
        );
        GraviteeContext.setCurrentOrganization(CURRENT_ORGANIZATION);
        GraviteeContext.setCurrentEnvironment(CURRENT_ENVIRONMENT);
    }

    @Test
    public void should_find_by_user() throws TechnicalException {
        final Token token2 = Token.builder().id("2").build();

        when(tokenRepository.findByReference(eq(USER.name()), eq(USER_ID))).thenReturn(List.of(token, token2));

        final List<TokenEntity> tokens = tokenService.findByUser(USER_ID);

        assertThat(tokens.getFirst().getId()).isEqualTo(TOKEN_ID);
        assertThat(tokens.getFirst().getName()).isEqualTo("name");
        assertThat(tokens.getFirst().getToken()).as("Token cannot be read after creation").isNull();
        assertThat(tokens.getFirst().getCreatedAt()).isEqualTo(new Date(1486771200000L));
        assertThat(tokens.getFirst().getExpiresAt()).isEqualTo(new Date(1486772200000L));
        assertThat(tokens.getFirst().getLastUseAt()).isEqualTo(new Date(1486773200000L));
        assertThat(tokens.get(1).getId()).isEqualTo("2");
    }

    @Test
    public void should_find_a_migrated_token_by_its_hash_without_running_bcrypt() throws TechnicalException {
        final Token migrated = token.toBuilder().tokenHash(TOKEN_VALUE_HASH).build();
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(of(migrated));
        when(tokenRepository.update(migrated)).thenReturn(migrated);

        final Token t = tokenService.findByToken(TOKEN_VALUE);

        assertThat(t.getId()).isEqualTo(TOKEN_ID);
        verify(passwordEncoder, never()).matches(any(), any());
        verify(tokenRepository, never()).findWithoutTokenHash(any(), anyInt());
    }

    @Test
    public void should_write_the_hash_of_a_legacy_token_on_first_use() throws TechnicalException {
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(any(), anyInt())).thenReturn(List.of(token));
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        final Token t = tokenService.findByToken(TOKEN_VALUE);

        assertThat(t.getTokenHash()).as("the next call takes the fast path").isEqualTo(TOKEN_VALUE_HASH);
        verify(tokenRepository).update(argThat(updated -> TOKEN_VALUE_HASH.equals(updated.getTokenHash())));
    }

    @Test
    public void should_refuse_a_value_the_server_cannot_have_generated_without_reading_the_repository() {
        final Throwable throwable = catchThrowable(() -> tokenService.findByToken("not-a-token"));

        assertThat(throwable).isInstanceOf(TokenNotFoundException.class);
        verifyNoInteractions(tokenRepository);
        verify(passwordEncoder, never()).matches(any(), any());
    }

    @Test
    public void should_not_run_bcrypt_when_every_token_is_migrated() throws TechnicalException {
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(any(), anyInt())).thenReturn(List.of());

        final Throwable throwable = catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));

        assertThat(throwable).isInstanceOf(TokenNotFoundException.class);
        verify(passwordEncoder, never()).matches(any(), any());
    }

    @Test
    public void should_find_a_legacy_token_on_a_later_page() throws TechnicalException {
        final List<Token> firstPage = legacyTokens(TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE);
        final String lastIdOfFirstPage = firstPage.getLast().getId();
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(firstPage);
        when(tokenRepository.findWithoutTokenHash(lastIdOfFirstPage, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(List.of(token));
        when(passwordEncoder.matches(any(), any())).thenReturn(false);
        when(passwordEncoder.matches(TOKEN_VALUE, token.getToken())).thenReturn(true);
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        final Token found = tokenService.findByToken(TOKEN_VALUE);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(found.getId()).as("the token of the second page").isEqualTo(TOKEN_ID);
            softly.assertThat(found.getTokenHash()).as("migrated").isEqualTo(TOKEN_VALUE_HASH);
        });
        final InOrder pages = inOrder(tokenRepository);
        pages.verify(tokenRepository).findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE);
        pages.verify(tokenRepository).findWithoutTokenHash(lastIdOfFirstPage, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE);
        assertThat(TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE).as("the size of a page").isEqualTo(100);
    }

    @Test
    public void should_refuse_a_concurrent_pass_at_once_without_running_bcrypt() throws Exception {
        final CountDownLatch passStarted = new CountDownLatch(1);
        final CountDownLatch passMayFinish = new CountDownLatch(1);
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenAnswer(invocation -> {
            passStarted.countDown();
            passMayFinish.await(10, TimeUnit.SECONDS);
            return List.of(token);
        });
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final Future<Token> held = executor.submit(() -> tokenService.findByToken(TOKEN_VALUE));
            assertThat(passStarted.await(10, TimeUnit.SECONDS)).as("the first pass holds the permit").isTrue();

            // Waiting for the permit would block until the first pass gives up its latch, well past this delay.
            final Throwable refused = assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE))
            );
            passMayFinish.countDown();

            assertThat(refused).as("refused with the same answer as an unknown token").isInstanceOf(TokenNotFoundException.class);
            assertThat(held.get(10, TimeUnit.SECONDS).getId()).as("the running pass still answers").isEqualTo(TOKEN_ID);
            verify(tokenRepository, times(1)).findWithoutTokenHash(any(), anyInt());
            verify(passwordEncoder, times(1)).matches(any(), any());
        } finally {
            passMayFinish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void should_run_the_pass_for_a_value_refused_because_another_pass_was_running() throws Exception {
        final CountDownLatch passStarted = new CountDownLatch(1);
        final CountDownLatch passMayFinish = new CountDownLatch(1);
        when(tokenRepository.findByTokenHash(any())).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenAnswer(invocation -> {
            if (passStarted.getCount() > 0) {
                passStarted.countDown();
                passMayFinish.await(10, TimeUnit.SECONDS);
            }
            return List.of(token);
        });
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            final Future<Token> held = executor.submit(() -> tokenService.findByToken(TOKEN_VALUE));
            assertThat(passStarted.await(10, TimeUnit.SECONDS)).as("the first pass holds the permit").isTrue();
            final Throwable refused = catchThrowable(() -> tokenService.findByToken(OTHER_TOKEN_VALUE));
            passMayFinish.countDown();
            held.get(10, TimeUnit.SECONDS);

            final Token retried = tokenService.findByToken(OTHER_TOKEN_VALUE);

            assertThat(refused).as("refused while the other pass runs").isInstanceOf(TokenNotFoundException.class);
            assertThat(retried.getId()).as("the retry runs its own pass").isEqualTo(TOKEN_ID);
            verify(passwordEncoder).matches(eq(OTHER_TOKEN_VALUE), any());
        } finally {
            passMayFinish.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    public void should_return_a_token_another_request_migrated_without_running_bcrypt() throws TechnicalException {
        final Token migrated = token.toBuilder().tokenHash(TOKEN_VALUE_HASH).build();
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty(), of(migrated));
        when(tokenRepository.update(migrated)).thenReturn(migrated);

        final Token found = tokenService.findByToken(TOKEN_VALUE);

        assertThat(found.getId()).as("the token another request migrated").isEqualTo(TOKEN_ID);
        verify(tokenRepository, never()).findWithoutTokenHash(any(), anyInt());
        verify(passwordEncoder, never()).matches(any(), any());
    }

    @Test
    public void should_write_the_hash_before_releasing_the_permit() throws TechnicalException {
        final AtomicReference<Throwable> passDuringWrite = new AtomicReference<>();
        when(tokenRepository.findByTokenHash(any())).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(List.of(token));
        when(tokenRepository.update(any())).thenAnswer(invocation -> {
            passDuringWrite.set(catchThrowable(() -> tokenService.findByToken(OTHER_TOKEN_VALUE)));
            return invocation.getArgument(0);
        });

        final Token found = tokenService.findByToken(TOKEN_VALUE);

        assertThat(found.getTokenHash()).as("migrated").isEqualTo(TOKEN_VALUE_HASH);
        assertThat(passDuringWrite.get())
            .as("a pass started while the hash is written is refused: the permit is still held")
            .isInstanceOf(TokenNotFoundException.class);
        verify(tokenRepository, times(1)).findWithoutTokenHash(any(), anyInt());
    }

    @Test
    public void should_refuse_a_value_that_matched_nothing_without_another_pass() throws TechnicalException {
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(List.of(token));
        when(passwordEncoder.matches(any(), any())).thenReturn(false);

        final Throwable first = catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));
        final Throwable second = catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(first).as("after a full pass").isInstanceOf(TokenNotFoundException.class);
            softly.assertThat(second).as("from the refused values").isInstanceOf(TokenNotFoundException.class);
        });
        verify(tokenRepository, times(1)).findWithoutTokenHash(any(), anyInt());
        verify(passwordEncoder, times(1)).matches(any(), any());
    }

    @Test
    public void should_run_the_pass_again_once_a_refusal_has_expired() throws TechnicalException {
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(List.of(token));
        when(passwordEncoder.matches(any(), any())).thenReturn(false);

        catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));
        ticker.advance(TokenServiceImpl.UNMATCHED_VALUES_TTL);
        final Throwable afterExpiry = catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));

        assertThat(afterExpiry).isInstanceOf(TokenNotFoundException.class);
        verify(tokenRepository, times(2)).findWithoutTokenHash(any(), anyInt());
    }

    @Test
    public void should_release_the_permit_when_no_token_matches() throws TechnicalException {
        when(tokenRepository.findByTokenHash(any())).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE)).thenReturn(List.of(token));
        when(passwordEncoder.matches(eq(OTHER_TOKEN_VALUE), any())).thenReturn(false);
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        assertThat(catchThrowable(() -> tokenService.findByToken(OTHER_TOKEN_VALUE))).isInstanceOf(TokenNotFoundException.class);

        assertThat(tokenService.findByToken(TOKEN_VALUE).getId())
            .as("a pass that matched nothing must not keep the permit")
            .isEqualTo(TOKEN_ID);
    }

    @Test
    public void should_release_the_permit_when_the_repository_fails() throws TechnicalException {
        when(tokenRepository.findByTokenHash(TOKEN_VALUE_HASH)).thenReturn(Optional.empty());
        when(tokenRepository.findWithoutTokenHash(null, TokenServiceImpl.LEGACY_SCAN_PAGE_SIZE))
            .thenThrow(new TechnicalException("Mocked failure"))
            .thenReturn(List.of(token));
        when(tokenRepository.update(any())).thenAnswer(returnsFirstArg());

        assertThat(catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE))).isInstanceOf(TechnicalManagementException.class);

        assertThat(tokenService.findByToken(TOKEN_VALUE).getId())
            .as("a failed pass neither keeps the permit nor refuses the value afterwards")
            .isEqualTo(TOKEN_ID);
    }

    private static List<Token> legacyTokens(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> Token.builder().id("legacy-%03d".formatted(i)).token("bcrypt-%03d".formatted(i)).build())
            .toList();
    }

    /**
     * Lets a test move the clock of the refused values instead of waiting for them to expire.
     */
    private static final class FakeTicker extends Ticker {

        private long nanos;

        @Override
        public long read() {
            return nanos;
        }

        void advance(Duration duration) {
            nanos += duration.toNanos();
        }
    }

    @Test
    public void should_create() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("name");

        when(passwordEncoder.encode(anyString())).thenReturn("bcrypt-hash");
        when(tokenRepository.create(any())).thenReturn(token);

        final TokenEntity created = tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID);

        assertAuditedWithoutAuthenticators(TOKEN_CREATED);
        final ArgumentCaptor<Token> stored = ArgumentCaptor.forClass(Token.class);
        verify(tokenRepository).create(stored.capture());
        assertThat(stored.getValue()).satisfies(
            t -> assertThat(t.getTokenHash()).as("searchable hash").isEqualTo(TokenHash.of(created.getToken())),
            t -> assertThat(t.getToken()).as("bcrypt hash, still written").isEqualTo("bcrypt-hash")
        );
        verify(tokenRepository).findByReference(eq(USER.name()), eq(USER_ID));
    }

    @Test
    public void should_create_a_token_the_lookup_accepts() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("name");
        when(passwordEncoder.encode(anyString())).thenReturn("bcrypt-hash");
        when(tokenRepository.create(any())).thenReturn(token);

        final TokenEntity created = tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID);

        assertThat(TokenHash.isTokenValue(created.getToken()))
            .as("a generated token the lookup would refuse makes every new token unusable")
            .isTrue();
    }

    @Test
    public void should_create_a_token_value_that_is_a_random_uuid() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("name");
        when(passwordEncoder.encode(anyString())).thenReturn("bcrypt-hash");
        when(tokenRepository.create(any())).thenReturn(token);

        final UUID value = UUID.fromString(tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID).getToken());

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(value.version()).as("a randomly generated UUID").isEqualTo(4);
            softly.assertThat(value.variant()).as("the IETF variant").isEqualTo(2);
        });
    }

    @Test
    public void should_not_create_above_the_number_of_tokens_a_user_may_hold() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("one more");
        when(tokenRepository.findByReference(eq(USER.name()), eq(USER_ID))).thenReturn(tokensHeld(TokenServiceImpl.MAX_TOKENS_PER_USER));

        final Throwable throwable = catchThrowable(() -> tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID));

        assertThat(throwable).isInstanceOf(TooManyTokensException.class);
        verify(tokenRepository, never()).create(any());
    }

    @Test
    public void should_create_up_to_the_number_of_tokens_a_user_may_hold() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("the last one");
        when(tokenRepository.findByReference(eq(USER.name()), eq(USER_ID))).thenReturn(
            tokensHeld(TokenServiceImpl.MAX_TOKENS_PER_USER - 1)
        );
        when(tokenRepository.create(any())).thenReturn(token);

        tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID);

        verify(tokenRepository).create(any());
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = { "ARCHIVED", "PENDING", "REJECTED" })
    public void should_not_create_a_token_for_a_user_who_is_not_active(UserStatus status) throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("name");
        when(userRepository.findById(USER_ID)).thenReturn(of(userWithStatus(status)));

        final Throwable throwable = catchThrowable(() -> tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID));

        assertThat(throwable).isInstanceOf(UserNotActiveException.class);
        verify(tokenRepository, never()).create(any());
        verify(auditService, never()).createOrganizationAuditLog(any(), any());
    }

    private static User userWithStatus(UserStatus status) {
        User user = new User();
        user.setId(USER_ID);
        user.setStatus(status);
        return user;
    }

    @Test
    public void should_not_create_if_name_already_exists() throws TechnicalException {
        final NewTokenEntity newToken = new NewTokenEntity();
        newToken.setName("name");

        when(tokenRepository.findByReference(eq(USER.name()), eq(USER_ID))).thenReturn(List.of(token));

        Throwable throwable = catchThrowable(() -> tokenService.create(GraviteeContext.getExecutionContext(), newToken, USER_ID));

        assertThat(throwable).isInstanceOf(TokenNameAlreadyExistsException.class);
    }

    @Test
    public void should_revoke() throws TechnicalException {
        tokenService.revoke(GraviteeContext.getExecutionContext(), TOKEN_ID);

        assertAuditedWithoutAuthenticators(TOKEN_DELETED);
        verify(tokenRepository).delete(TOKEN_ID);
    }

    @Test
    public void should_revoke_by_user() throws TechnicalException {
        when(tokenRepository.findByReference(eq(USER.name()), eq(USER_ID))).thenReturn(List.of(token));

        tokenService.revokeByUser(GraviteeContext.getExecutionContext(), USER_ID);

        assertAuditedWithoutAuthenticators(TOKEN_DELETED);
        verify(tokenRepository).delete(TOKEN_ID);
    }

    @Test
    public void should_audit_the_token_without_its_authenticators() throws TechnicalException {
        final Token audited = Token.builder()
            .id(TOKEN_ID)
            .name("name")
            .token("bcrypt-hash")
            .tokenHash(TOKEN_VALUE_HASH)
            .referenceId(USER_ID)
            .build();
        when(tokenRepository.findById(TOKEN_ID)).thenReturn(of(audited));

        tokenService.revoke(GraviteeContext.getExecutionContext(), TOKEN_ID);

        final Token auditedToken = assertAuditedWithoutAuthenticators(TOKEN_DELETED);
        assertThat(auditedToken)
            .as("an audit log reader learns what was revoked, not what authenticated it")
            .satisfies(
                t -> assertThat(t.getId()).isEqualTo(TOKEN_ID),
                t -> assertThat(t.getName()).isEqualTo("name"),
                t -> assertThat(t.getReferenceId()).isEqualTo(USER_ID)
            );
    }

    /**
     * Asserts the single audit log the call wrote: the event, no old value, and a token carrying neither of the hashes
     * that authenticate it.
     *
     * @return the audited token, for the assertions specific to a test
     */
    private Token assertAuditedWithoutAuthenticators(Audit.AuditEvent event) {
        final ArgumentCaptor<AuditService.AuditLogData> auditLog = ArgumentCaptor.forClass(AuditService.AuditLogData.class);
        verify(auditService).createOrganizationAuditLog(eq(GraviteeContext.getExecutionContext()), auditLog.capture());
        assertThat(auditLog.getValue()).satisfies(
            data -> assertThat(data.getEvent()).as("event").isEqualTo(event),
            data -> assertThat(data.getOldValue()).as("old value").isNull(),
            data -> assertThat((Token) data.getNewValue()).as("new value").is(withoutAuthenticators())
        );
        return (Token) auditLog.getValue().getNewValue();
    }

    private static List<Token> tokensHeld(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> Token.builder().id(String.valueOf(i)).name("token " + i).build())
            .toList();
    }

    private static Condition<Token> withoutAuthenticators() {
        return new Condition<>(
            t -> t.getToken() == null && t.getTokenHash() == null,
            "a token carrying neither its bcrypt hash nor its searchable hash"
        );
    }

    /**
     * Which candidate comes first is the repository's job — it pushes the order into the query, and its own tests pin
     * it. What this one pins is that the service tries them in the order it was given and stops at the first match,
     * since every candidate costs a bcrypt call.
     */
    @Test
    public void findByToken_should_try_the_candidates_in_order_and_stop_at_the_first_match() throws TechnicalException {
        List<Token> tokens = List.of(
            Token.builder().id("a").token("encodedToken2").build(),
            Token.builder().id("next").token("encodedToken1").build(),
            Token.builder().id("z").token("encodedToken0").build()
        );

        when(tokenRepository.findWithoutTokenHash(any(), anyInt())).thenReturn(tokens);
        doAnswer(returnsFirstArg()).when(tokenRepository).update(any());

        when(passwordEncoder.matches(TOKEN_VALUE, "encodedToken2")).thenReturn(false);
        when(passwordEncoder.matches(TOKEN_VALUE, "encodedToken1")).thenReturn(true);

        Token resultToken = tokenService.findByToken(TOKEN_VALUE);

        assertThat(resultToken.getId()).isEqualTo("next");

        InOrder inOrder = inOrder(passwordEncoder);
        inOrder.verify(passwordEncoder, times(1)).matches(TOKEN_VALUE, "encodedToken2");
        inOrder.verify(passwordEncoder, times(1)).matches(TOKEN_VALUE, "encodedToken1");
        inOrder.verifyNoMoreInteractions();
    }

    @Test
    public void findByToken_should_not_failed_if_matcher_failed() throws TechnicalException {
        // Given
        when(tokenRepository.findWithoutTokenHash(any(), anyInt())).thenReturn(
            List.of(Token.builder().id("failed").lastUseAt(new Date()).token("a").build(), Token.builder().token("b").build())
        );
        doAnswer(returnsFirstArg()).when(tokenRepository).update(any());

        when(passwordEncoder.matches(anyString(), eq("a"))).thenThrow(new RuntimeException("Mocked exception"));
        when(passwordEncoder.matches(anyString(), eq("b"))).thenReturn(true);

        // When
        Token resultToken = tokenService.findByToken(TOKEN_VALUE);

        // Then
        assertThat(resultToken.getToken()).isEqualTo("b");
    }

    @Test
    public void findByToken_should_throw_TokenNotFound_when_no_token_matches() throws TechnicalException {
        var tokens = List.of(
            Token.builder().id(UUID.randomUUID().toString()).build(),
            Token.builder().id(UUID.randomUUID().toString()).build(),
            Token.builder().id(UUID.randomUUID().toString()).build(),
            Token.builder().id(UUID.randomUUID().toString()).build()
        );
        when(tokenRepository.findWithoutTokenHash(any(), anyInt())).thenReturn(tokens);
        when(passwordEncoder.matches(any(), any())).thenReturn(false);

        Throwable throwable = catchThrowable(() -> tokenService.findByToken(TOKEN_VALUE));
        // Assert that all 4 tokens have been checked using passwordEncoder
        // And none of them have been updated
        verify(passwordEncoder, times(4)).matches(any(), any());
        verify(tokenRepository, never()).update(any());
        assertThat(throwable).isInstanceOf(TokenNotFoundException.class);
    }

    @Test
    public void should_return_token_does_not_exist() throws TechnicalException {
        when(tokenRepository.findById(TOKEN_ID)).thenReturn(Optional.empty());
        boolean tokenExistsForUser = tokenService.tokenExistsForUser(TOKEN_ID, USER_ID);
        assertThat(tokenExistsForUser).isFalse();
    }

    @Test
    public void should_return_token_does_not_exist_because_does_not_belong_to_user() {
        token.setReferenceId("another_user_id");
        boolean tokenExistsForUser = tokenService.tokenExistsForUser(TOKEN_ID, USER_ID);
        assertThat(tokenExistsForUser).isFalse();
    }

    @Test
    public void should_return_token_exists() {
        boolean tokenExistsForUser = tokenService.tokenExistsForUser(TOKEN_ID, USER_ID);
        assertThat(tokenExistsForUser).isTrue();
    }
}
