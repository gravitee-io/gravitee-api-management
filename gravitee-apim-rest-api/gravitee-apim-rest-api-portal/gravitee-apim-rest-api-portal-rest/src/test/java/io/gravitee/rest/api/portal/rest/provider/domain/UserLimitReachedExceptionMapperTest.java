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

import io.gravitee.apim.core.user.exception.UserLimitReachedException;
import io.gravitee.rest.api.portal.rest.model.ErrorResponse;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

class UserLimitReachedExceptionMapperTest {

    @Test
    void should_answer_403_with_the_user_limit_code() {
        try (Response response = new UserLimitReachedExceptionMapper().toResponse(new UserLimitReachedException(3))) {
            assertThat(response.getStatus()).isEqualTo(403);
            var error = ((ErrorResponse) response.getEntity()).getErrors().getFirst();
            assertThat(error.getCode()).isEqualTo("errors.user.limitReached");
            assertThat(error.getParameters()).containsEntry("limit", "3");
        }
    }
}
