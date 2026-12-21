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
package io.gravitee.rest.api.service.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

public class AlertTemplateNotAllowedExceptionTest {

    @Test
    public void should_be_a_bad_request_with_its_technical_code() {
        final AlertTemplateNotAllowedException exception = new AlertTemplateNotAllowedException();

        assertThat(exception.getHttpStatusCode()).isEqualTo(400);
        assertThat(exception.getTechnicalCode()).isEqualTo("alert.template.notAllowed");
        assertThat(exception.getMessage()).isEqualTo("An alert template can only be defined on an environment.");
        assertThat(exception.getParameters()).isEmpty();
    }
}
