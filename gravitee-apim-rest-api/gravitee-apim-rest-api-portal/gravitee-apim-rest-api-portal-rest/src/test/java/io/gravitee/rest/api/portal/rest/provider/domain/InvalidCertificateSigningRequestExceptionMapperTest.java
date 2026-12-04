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
package io.gravitee.rest.api.portal.rest.provider.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.gravitee.apim.core.application_certificate.exception.InvalidCertificateSigningRequestException;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvalidCertificateSigningRequestExceptionMapperTest {

    private final InvalidCertificateSigningRequestExceptionMapper cut = new InvalidCertificateSigningRequestExceptionMapper();

    @Test
    void should_answer_400_with_the_invalid_request_code() {
        var response = cut.toResponse(InvalidCertificateSigningRequestException.notAValidRequest());

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(((ErrorResponse) response.getEntity()).getErrors())
            .singleElement()
            .satisfies(error -> {
                assertThat(error.getCode()).isEqualTo("errors.clientCertificateRequest.invalid");
                assertThat(error.getStatus()).isEqualTo("400");
                assertThat(error.getMessage()).contains("not a valid certificate signing request");
            });
    }

    @Test
    void should_answer_400_with_the_too_long_code_and_the_limit() {
        var response = cut.toResponse(InvalidCertificateSigningRequestException.tooLong(16_384));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(((ErrorResponse) response.getEntity()).getErrors())
            .singleElement()
            .satisfies(error -> {
                assertThat(error.getCode()).isEqualTo("errors.clientCertificateRequest.tooLong");
                assertThat(error.getParameters()).isEqualTo(Map.of("maxLength", "16384"));
            });
    }
}
