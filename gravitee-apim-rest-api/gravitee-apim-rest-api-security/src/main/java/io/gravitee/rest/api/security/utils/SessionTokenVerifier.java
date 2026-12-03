/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.rest.api.security.utils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import io.gravitee.rest.api.service.common.JWTHelper.Claims;
import io.gravitee.rest.api.service.common.JWTHelper.TokenType;

/**
 * Verifies the JWTs that authenticate a Console or Portal session.
 *
 * <p>Registration, invitation and password-reset tokens are signed with the same secret and issuer, so a session token
 * is told apart by its {@link Claims#TOKEN_TYPE} claim and by the absence of an {@link Claims#ACTION} claim.</p>
 */
public class SessionTokenVerifier {

    private final JWTVerifier verifier;

    public SessionTokenVerifier(String jwtSecret, String jwtIssuer) {
        this.verifier = JWT.require(Algorithm.HMAC256(jwtSecret))
            .withIssuer(jwtIssuer)
            .withClaim(Claims.TOKEN_TYPE, TokenType.SESSION)
            .build();
    }

    /**
     * @throws JWTVerificationException when the token is not a valid session token
     */
    public DecodedJWT verify(String token) {
        DecodedJWT jwt = verifier.verify(token);
        if (!jwt.getClaim(Claims.ACTION).isMissing()) {
            throw new JWTVerificationException("A session token must not carry an action claim");
        }
        return jwt;
    }
}
