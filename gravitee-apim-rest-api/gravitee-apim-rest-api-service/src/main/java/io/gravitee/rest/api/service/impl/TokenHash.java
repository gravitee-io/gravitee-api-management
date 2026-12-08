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

import java.util.regex.Pattern;
import org.apache.commons.codec.digest.DigestUtils;

/**
 * What the repository stores and indexes to find a token by its value.
 * <p>
 * A deterministic hash is what makes the value searchable; bcrypt is not, because its salt only exists in the row being
 * looked for. What the hash must give is that the value cannot be read back from what is stored, and that holds only
 * while the server is the one drawing the value, with {@link java.util.UUID#randomUUID()}, backed by
 * {@link java.security.SecureRandom}: a value a user could choose would need bcrypt again.
 *
 * @author GraviteeSource Team
 */
final class TokenHash {

    static final int MAX_LENGTH = 128;

    private static final String SHA256 = "sha256";
    private static final String SEPARATOR = ":";

    /**
     * The canonical form of a UUID, the only shape {@code TokenServiceImpl.create} has ever generated. Case-insensitive
     * for the shape only: {@link #of} hashes the value as it was presented, so case has never changed what matches.
     */
    private static final Pattern TOKEN_VALUE = Pattern.compile(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    );

    private TokenHash() {}

    /**
     * @return the hash of the token value, prefixed by the scheme that produced it, so that the scheme of a stored row
     * can be read back. Moving to another scheme would also need the lookup to accept more than the current one, which
     * it does not: today a changed scheme would leave every stored hash unreachable.
     */
    static String of(String token) {
        return SHA256 + SEPARATOR + DigestUtils.sha256Hex(token);
    }

    /**
     * Whether the value can be a token this server generated. Answering costs nothing, and spares the lookup a value
     * no token can have. Call it before {@link #of}, which does not take a null.
     */
    static boolean isTokenValue(String value) {
        return value != null && TOKEN_VALUE.matcher(value).matches();
    }
}
