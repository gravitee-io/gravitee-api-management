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
package io.gravitee.repository.noop.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ClientCertificateRequestRepository;
import io.gravitee.repository.noop.AbstractNoOpRepositoryTest;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoOpClientCertificateRequestRepositoryTest extends AbstractNoOpRepositoryTest {

    @Autowired
    private ClientCertificateRequestRepository cut;

    @Test
    void should_find_no_request_by_id() throws TechnicalException {
        assertThat(cut.findById("request-1")).isEmpty();
    }

    @Test
    void should_find_no_request_for_an_application() throws TechnicalException {
        assertThat(cut.findByApplicationId("application-1")).isEmpty();
    }

    @Test
    void should_find_no_request_at_all() throws TechnicalException {
        assertThat(cut.findAll()).isEmpty();
    }

    @Test
    void should_delete_by_application_without_error() {
        assertThat(catchThrowable(() -> cut.deleteByApplicationId("application-1"))).isNull();
    }
}
