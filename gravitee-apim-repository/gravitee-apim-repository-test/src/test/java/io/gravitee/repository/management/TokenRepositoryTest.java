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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

import io.gravitee.repository.management.model.TagReferenceType;
import io.gravitee.repository.management.model.Token;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class TokenRepositoryTest extends AbstractManagementRepositoryTest {

    private static final String TOKEN123_HASH = "sha256:" + "1".repeat(64);
    private static final String TOKEN_MIGRATED_HASH = "sha256:" + "a".repeat(64);
    /**
     * The tokens of the fixture without hash. Their order is left to the database: "order by id" and "id > ?" follow the
     * collation of the column, which differs between engines (MySQL and MariaDB compare "token" and "to_be_deleted_1"
     * case-insensitively, so "token" comes first), so the paging tests check the pages against the full listing instead.
     */
    private static final String[] TOKENS_WITHOUT_HASH = { "to_be_deleted_1", "to_be_deleted_2", "token", "token_to_delete" };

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
        assertEquals(TOKEN123_HASH, tokenProduct.getTokenHash(), "token hash");
        assertEquals(new Date(1486771200000L), tokenProduct.getCreatedAt(), "created at");
        assertEquals(new Date(1486772200000L), tokenProduct.getExpiresAt(), "expire at");
        assertEquals(new Date(1486773200000L), tokenProduct.getLastUseAt(), "last use at");
    }

    @Test
    public void should_find_by_token_hash() throws Exception {
        final Optional<Token> token = tokenRepository.findByTokenHash(TOKEN123_HASH);

        assertTrue(token.isPresent(), "Token not found by its hash");
        assertEquals("token123", token.get().getId());
        assertEquals("token1", token.get().getToken(), "the bcrypt hash is still readable");
    }

    @Test
    public void should_not_find_by_an_unknown_token_hash() throws Exception {
        assertTrue(tokenRepository.findByTokenHash("sha256:" + "0".repeat(64)).isEmpty());
    }

    @Test
    public void should_find_every_token_without_hash() throws Exception {
        assertThat(idsWithoutHashAfter(null, 100))
            .as("the tokens of the fixture that have no hash, each once")
            .containsExactlyInAnyOrder(TOKENS_WITHOUT_HASH);
    }

    @Test
    public void should_return_the_first_page_of_tokens_without_hash() throws Exception {
        final List<String> all = idsWithoutHashAfter(null, 100);

        assertThat(idsWithoutHashAfter(null, 2)).as("the first page starts the listing").containsExactlyElementsOf(all.subList(0, 2));
    }

    @Test
    public void should_return_the_page_after_an_id() throws Exception {
        final List<String> all = idsWithoutHashAfter(null, 100);

        assertThat(idsWithoutHashAfter(all.get(1), 2))
            .as("the page resumes right after the given id")
            .containsExactlyElementsOf(all.subList(2, 4));
    }

    @Test
    public void should_return_only_the_tokens_without_hash_after_each_id() throws Exception {
        // "token123" and "token_group" carry a hash and sort among the tokens without hash on every engine.
        final List<String> all = idsWithoutHashAfter(null, 100);

        final SoftAssertions softly = new SoftAssertions();
        for (int i = 0; i < all.size(); i++) {
            softly
                .assertThat(idsWithoutHashAfter(all.get(i), 100))
                .as("the tokens without hash after %s", all.get(i))
                .containsExactlyElementsOf(all.subList(i + 1, all.size()));
        }
        softly.assertAll();
    }

    @Test
    public void should_return_an_empty_page_after_the_last_token_without_hash() throws Exception {
        final List<String> all = idsWithoutHashAfter(null, 100);

        assertThat(tokenRepository.findWithoutTokenHash(all.getLast(), 2)).as("the page after the last one").isEmpty();
    }

    @Test
    public void should_return_no_more_tokens_without_hash_than_asked() throws Exception {
        final List<Token> pageOfOne = tokenRepository.findWithoutTokenHash(null, 1);
        final List<Token> pageOfThree = tokenRepository.findWithoutTokenHash(null, 3);

        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(pageOfOne).as("a page of one").hasSize(1);
            softly.assertThat(pageOfThree).as("a page of three").hasSize(3);
        });
    }

    @Test
    public void should_reach_every_token_without_hash_page_by_page() throws Exception {
        final List<String> ids = new ArrayList<>();
        String afterId = null;
        List<Token> page;
        while (!(page = tokenRepository.findWithoutTokenHash(afterId, 1)).isEmpty()) {
            assertThat(ids).as("pages read so far").hasSizeLessThan(TOKENS_WITHOUT_HASH.length);
            afterId = page.getLast().getId();
            ids.add(afterId);
        }

        assertThat(ids)
            .as("every token without hash, once, in the order of the full listing")
            .containsExactlyElementsOf(idsWithoutHashAfter(null, 100));
    }

    private List<String> idsWithoutHashAfter(String afterId, int limit) throws Exception {
        return tokenRepository.findWithoutTokenHash(afterId, limit).stream().map(Token::getId).toList();
    }

    @Test
    public void should_write_the_token_hash_of_a_token_that_had_none() throws Exception {
        final Token token = tokenRepository.findById("token").orElseThrow();
        token.setTokenHash(TOKEN_MIGRATED_HASH);

        tokenRepository.update(token);

        assertEquals(TOKEN_MIGRATED_HASH, tokenRepository.findById("token").orElseThrow().getTokenHash());
        assertTrue(tokenRepository.findByTokenHash(TOKEN_MIGRATED_HASH).isPresent(), "the migrated token is now searchable");
        assertThat(tokenRepository.findWithoutTokenHash(null, 100))
            .as("the migrated token is no longer scanned")
            .extracting(Token::getId)
            .doesNotContain("token");
    }

    @Test
    public void shouldCreate() throws Exception {
        final Token token = new Token();
        token.setId("new-token");
        token.setToken("token0");
        token.setTokenHash(TOKEN_MIGRATED_HASH);
        token.setName("Token name");
        token.setCreatedAt(new Date(1486771200000L));
        token.setExpiresAt(new Date(1486772200000L));
        token.setLastUseAt(new Date(1486773200000L));
        token.setReferenceType("USER");
        token.setReferenceId("456");

        int nbTokensBeforeCreation = tokenRepository.findByReference("USER", "456").size();
        tokenRepository.create(token);
        int nbTokensAfterCreation = tokenRepository.findByReference("USER", "456").size();

        Assertions.assertEquals(nbTokensBeforeCreation + 1, nbTokensAfterCreation);

        Optional<Token> optional = tokenRepository.findById("new-token");
        Assertions.assertTrue(optional.isPresent(), "Token saved not found");

        final Token tokenSaved = optional.get();
        Assertions.assertEquals(token.getToken(), tokenSaved.getToken(), "Invalid saved token.");
        Assertions.assertEquals(token.getTokenHash(), tokenSaved.getTokenHash(), "Invalid saved token hash.");
        Assertions.assertEquals(token.getName(), tokenSaved.getName(), "Invalid saved token name.");
        Assertions.assertEquals(token.getReferenceType(), tokenSaved.getReferenceType(), "Invalid token ref type.");
        Assertions.assertEquals(token.getReferenceId(), tokenSaved.getReferenceId(), "Invalid token ref id.");
        Assertions.assertEquals(token.getCreatedAt(), tokenSaved.getCreatedAt(), "Invalid token created date.");
        Assertions.assertEquals(token.getExpiresAt(), tokenSaved.getExpiresAt(), "Invalid token expire date.");
        Assertions.assertEquals(token.getLastUseAt(), tokenSaved.getLastUseAt(), "Invalid token last use date.");
    }

    @Test
    public void shouldUpdate() throws Exception {
        Optional<Token> optional = tokenRepository.findById("token123");
        Assertions.assertTrue(optional.isPresent(), "Token to update not found");
        Assertions.assertEquals("My personal token", optional.get().getName(), "Invalid saved token name.");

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

        Assertions.assertEquals(nbTokensBeforeUpdate, nbTokensAfterUpdate);

        Optional<Token> optionalUpdated = tokenRepository.findById("token123");
        Assertions.assertTrue(optionalUpdated.isPresent(), "Token to update not found");

        final Token tokenUpdated = optionalUpdated.get();
        Assertions.assertEquals("new_token", tokenUpdated.getToken(), "Invalid saved token.");
        Assertions.assertEquals("New token name", tokenUpdated.getName(), "Invalid saved token name.");
        Assertions.assertEquals("New ref type", tokenUpdated.getReferenceType(), "Invalid token ref type.");
        Assertions.assertEquals("New ref id", tokenUpdated.getReferenceId(), "Invalid token ref id.");
        Assertions.assertEquals(new Date(1486774200000L), tokenUpdated.getCreatedAt(), "Invalid token created date.");
        Assertions.assertEquals(new Date(1486775200000L), tokenUpdated.getExpiresAt(), "Invalid token expire date.");
        Assertions.assertEquals(new Date(1486776200000L), tokenUpdated.getLastUseAt(), "Invalid token expire date.");
    }

    @Test
    public void shouldDelete() throws Exception {
        int nbTokensBeforeDeletion = tokenRepository.findByReference("USER", "123").size();
        tokenRepository.delete("token_to_delete");
        int nbTokensAfterDeletion = tokenRepository.findByReference("USER", "123").size();

        Assertions.assertEquals(nbTokensBeforeDeletion - 1, nbTokensAfterDeletion);
    }

    @Test
    public void shouldNotUpdateUnknownToken() throws Exception {
        assertThrows(IllegalStateException.class, () -> {
            Token unknownToken = new Token();
            unknownToken.setToken("unknown");
            tokenRepository.update(unknownToken);
            fail("An unknown token should not be updated");
        });
    }

    @Test
    public void shouldNotUpdateNull() throws Exception {
        assertThrows(IllegalStateException.class, () -> {
            tokenRepository.update(null);
            fail("A null token should not be updated");
        });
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
