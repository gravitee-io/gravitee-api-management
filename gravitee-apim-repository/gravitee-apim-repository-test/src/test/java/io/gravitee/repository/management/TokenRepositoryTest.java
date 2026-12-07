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
package io.gravitee.repository.management;

import static org.junit.Assert.*;

import io.gravitee.repository.management.model.TagReferenceType;
import io.gravitee.repository.management.model.Token;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.Assert;
import org.junit.Test;

public class TokenRepositoryTest extends AbstractManagementRepositoryTest {

    private static final String TOKEN123_HASH = "sha256:" + "1".repeat(64);
    private static final String TOKEN_MIGRATED_HASH = "sha256:" + "a".repeat(64);

    @Override
    protected String getTestCasesPath() {
        return "/data/token-tests/";
    }

    @Test
    public void shouldFindAll() throws Exception {
        final Set<Token> tokens = tokenRepository.findAll();
        assertNotNull(tokens);
        assertEquals(6, tokens.size());
        final Token token123 = tokens
            .stream()
            .filter(token -> "token123".equals(token.getId()))
            .findAny()
            .get();
        assertToken(token123);
    }

    @Test
    public void shouldFindByReference() throws Exception {
        final List<Token> tokens = tokenRepository.findByReference("USER", "123");
        assertNotNull(tokens);
        assertEquals(2, tokens.size());
        final Token token123 = tokens
            .stream()
            .filter(token -> "token123".equals(token.getId()))
            .findAny()
            .get();
        assertToken(token123);
    }

    private void assertToken(Token tokenProduct) {
        assertEquals("My personal token", tokenProduct.getName());
        assertEquals("USER", tokenProduct.getReferenceType());
        assertEquals("123", tokenProduct.getReferenceId());
        assertEquals("token hash", TOKEN123_HASH, tokenProduct.getTokenHash());
        assertEquals("created at", new Date(1486771200000L), tokenProduct.getCreatedAt());
        assertEquals("expire at", new Date(1486772200000L), tokenProduct.getExpiresAt());
        assertEquals("last use at", new Date(1486773200000L), tokenProduct.getLastUseAt());
    }

    @Test
    public void should_find_by_token_hash() throws Exception {
        final Optional<Token> token = tokenRepository.findByTokenHash(TOKEN123_HASH);

        assertTrue("Token not found by its hash", token.isPresent());
        assertEquals("token123", token.get().getId());
        assertEquals("the bcrypt hash is still readable", "token1", token.get().getToken());
    }

    @Test
    public void should_not_find_by_an_unknown_token_hash() throws Exception {
        assertTrue(tokenRepository.findByTokenHash("sha256:" + "0".repeat(64)).isEmpty());
    }

    @Test
    public void should_find_the_tokens_without_hash() throws Exception {
        final Set<Token> all = tokenRepository.findAll();

        final List<Token> tokens = tokenRepository.findWithoutTokenHash(all.size());

        assertEquals(
            "exactly the tokens of the fixture that have no hash",
            all
                .stream()
                .filter(t -> t.getTokenHash() == null)
                .map(Token::getId)
                .collect(Collectors.toSet()),
            tokens.stream().map(Token::getId).collect(Collectors.toSet())
        );
        assertFalse("the fixture has tokens without hash", tokens.isEmpty());
    }

    @Test
    public void should_return_no_more_tokens_without_hash_than_asked() throws Exception {
        assertEquals(1, tokenRepository.findWithoutTokenHash(1).size());
        assertEquals(2, tokenRepository.findWithoutTokenHash(2).size());
    }

    @Test
    public void should_order_the_tokens_without_hash_by_decreasing_use_the_never_used_last() throws Exception {
        final List<Token> tokens = tokenRepository.findWithoutTokenHash(100);

        // "token_to_delete" is the only unmigrated token of the fixture that carries a usage date.
        assertEquals("the most recently used comes first", "token_to_delete", tokens.get(0).getId());
        assertTrue(
            "the tokens never used come after the ones that were",
            tokens
                .stream()
                .skip(1)
                .allMatch(t -> t.getLastUseAt() == null)
        );
    }

    @Test
    public void should_write_the_token_hash_of_a_token_that_had_none() throws Exception {
        final Token token = tokenRepository.findById("token").orElseThrow();
        token.setTokenHash(TOKEN_MIGRATED_HASH);

        tokenRepository.update(token);

        assertEquals(TOKEN_MIGRATED_HASH, tokenRepository.findById("token").orElseThrow().getTokenHash());
        assertTrue("the migrated token is now searchable", tokenRepository.findByTokenHash(TOKEN_MIGRATED_HASH).isPresent());
        assertFalse(
            "the migrated token is no longer scanned",
            tokenRepository
                .findWithoutTokenHash(100)
                .stream()
                .anyMatch(t -> "token".equals(t.getId()))
        );
    }

    @Test
    public void shouldCreate() throws Exception {
        final Token token = new Token();
        token.setId("new-token");
        token.setToken("token0");
        token.setName("Token name");
        token.setCreatedAt(new Date(1486771200000L));
        token.setExpiresAt(new Date(1486772200000L));
        token.setLastUseAt(new Date(1486773200000L));
        token.setReferenceType("USER");
        token.setReferenceId("456");

        int nbTokensBeforeCreation = tokenRepository.findByReference("USER", "456").size();
        tokenRepository.create(token);
        int nbTokensAfterCreation = tokenRepository.findByReference("USER", "456").size();

        Assert.assertEquals(nbTokensBeforeCreation + 1, nbTokensAfterCreation);

        Optional<Token> optional = tokenRepository.findById("new-token");
        Assert.assertTrue("Token saved not found", optional.isPresent());

        final Token tokenSaved = optional.get();
        Assert.assertEquals("Invalid saved token.", token.getToken(), tokenSaved.getToken());
        Assert.assertEquals("Invalid saved token name.", token.getName(), tokenSaved.getName());
        Assert.assertEquals("Invalid token ref type.", token.getReferenceType(), tokenSaved.getReferenceType());
        Assert.assertEquals("Invalid token ref id.", token.getReferenceId(), tokenSaved.getReferenceId());
        Assert.assertEquals("Invalid token created date.", token.getCreatedAt(), tokenSaved.getCreatedAt());
        Assert.assertEquals("Invalid token expire date.", token.getExpiresAt(), tokenSaved.getExpiresAt());
        Assert.assertEquals("Invalid token last use date.", token.getLastUseAt(), tokenSaved.getLastUseAt());
    }

    @Test
    public void shouldUpdate() throws Exception {
        Optional<Token> optional = tokenRepository.findById("token123");
        Assert.assertTrue("Token to update not found", optional.isPresent());
        Assert.assertEquals("Invalid saved token name.", "My personal token", optional.get().getName());

        final Token token = optional.get();
        token.setToken("new_token");
        token.setName("New token name");
        token.setReferenceType("New ref type");
        token.setReferenceId("New ref id");
        token.setCreatedAt(new Date(1486774200000L));
        token.setExpiresAt(new Date(1486775200000L));
        token.setLastUseAt(new Date(1486776200000L));

        int nbTokensBeforeUpdate = tokenRepository.findByReference("USER", "token123").size();
        tokenRepository.update(token);
        int nbTokensAfterUpdate = tokenRepository.findByReference("USER", "token123").size();

        Assert.assertEquals(nbTokensBeforeUpdate, nbTokensAfterUpdate);

        Optional<Token> optionalUpdated = tokenRepository.findById("token123");
        Assert.assertTrue("Token to update not found", optionalUpdated.isPresent());

        final Token tokenUpdated = optionalUpdated.get();
        Assert.assertEquals("Invalid saved token.", "new_token", tokenUpdated.getToken());
        Assert.assertEquals("Invalid saved token name.", "New token name", tokenUpdated.getName());
        Assert.assertEquals("Invalid token ref type.", "New ref type", tokenUpdated.getReferenceType());
        Assert.assertEquals("Invalid token ref id.", "New ref id", tokenUpdated.getReferenceId());
        Assert.assertEquals("Invalid token created date.", new Date(1486774200000L), tokenUpdated.getCreatedAt());
        Assert.assertEquals("Invalid token expire date.", new Date(1486775200000L), tokenUpdated.getExpiresAt());
        Assert.assertEquals("Invalid token expire date.", new Date(1486776200000L), tokenUpdated.getLastUseAt());
    }

    @Test
    public void shouldDelete() throws Exception {
        int nbTokensBeforeDeletion = tokenRepository.findByReference("USER", "123").size();
        tokenRepository.delete("token_to_delete");
        int nbTokensAfterDeletion = tokenRepository.findByReference("USER", "123").size();

        Assert.assertEquals(nbTokensBeforeDeletion - 1, nbTokensAfterDeletion);
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateUnknownToken() throws Exception {
        Token unknownToken = new Token();
        unknownToken.setToken("unknown");
        tokenRepository.update(unknownToken);
        fail("An unknown token should not be updated");
    }

    @Test(expected = IllegalStateException.class)
    public void shouldNotUpdateNull() throws Exception {
        tokenRepository.update(null);
        fail("A null token should not be updated");
    }

    @Test
    public void should_delete_by_reference_id_and_reference_type() throws Exception {
        final var nbBeforeDeletion = tokenRepository.findByReference("USER", "ToBeDeleted").size();
        final var deleted = tokenRepository.deleteByReferenceIdAndReferenceType("ToBeDeleted", "USER").size();
        final var nbAfterDeletion = tokenRepository.findByReference("USER", "ToBeDeleted").size();

        assertEquals(2, nbBeforeDeletion);
        assertEquals(2, deleted);
        assertEquals(0, nbAfterDeletion);
    }
}
