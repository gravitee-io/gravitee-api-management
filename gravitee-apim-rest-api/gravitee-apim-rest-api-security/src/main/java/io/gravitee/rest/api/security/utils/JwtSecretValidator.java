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
package io.gravitee.rest.api.security.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Checks the {@code jwt.secret} the Management API signs its tokens with before the API starts.
 */
public final class JwtSecretValidator {

    /** HS256 needs a key of at least 256 bits. */
    public static final int MIN_SECRET_BYTES = 32;

    // SHA-256 of the value shipped in gravitee.yml and the Helm chart until 4.15, so the value itself is not repeated
    // here. It is shorter than MIN_SECRET_BYTES, but is named explicitly so the error says why it is refused.
    private static final String FORMER_DEFAULT_SECRET_SHA256 = "5adaf00cdabeb6c85ab536d47baf660c834f59df71052467b5a5042781bbc617";

    private static final String HOW_TO_FIX =
        "Set jwt.secret in gravitee.yml (or the GRAVITEE_JWT_SECRET environment variable, or jwtSecret in the Helm chart) to a unique, " +
        "secret value of at least " +
        MIN_SECRET_BYTES +
        " bytes (256 bits), for example the output of: openssl rand -base64 48";

    private JwtSecretValidator() {}

    /**
     * @param secret the configured {@code jwt.secret}
     * @throws IllegalStateException when the secret is missing, blank, the former default value or shorter than
     *     {@value #MIN_SECRET_BYTES} bytes; the message never contains the secret
     */
    public static void validate(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("jwt.secret is not set. " + HOW_TO_FIX);
        }
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (FORMER_DEFAULT_SECRET_SHA256.equals(sha256Hex(secretBytes))) {
            throw new IllegalStateException("jwt.secret still has the default value of previous versions. " + HOW_TO_FIX);
        }
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("jwt.secret is shorter than " + MIN_SECRET_BYTES + " bytes. " + HOW_TO_FIX);
        }
    }

    private static String sha256Hex(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available to check jwt.secret", e);
        }
    }
}
