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
package inmemory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApplicationCrudServiceInMemoryTest {

    private static final String APP_ID = "app-id";

    private final ApplicationCrudServiceInMemory service = new ApplicationCrudServiceInMemory();

    @Test
    void should_find_an_application_in_its_environment() {
        var application = givenAnApplicationIn("env-a");

        assertThat(service.findById(APP_ID, "env-a")).isSameAs(application);
    }

    @Test
    void should_not_find_an_application_of_another_environment() {
        givenAnApplicationIn("env-b");

        assertThatThrownBy(() -> service.findById(APP_ID, "env-a")).isInstanceOf(ApplicationNotFoundException.class);
    }

    @Test
    void should_not_find_an_application_of_another_environment_with_an_execution_context() {
        givenAnApplicationIn("env-b");
        var executionContext = new ExecutionContext("org", "env-a");

        assertThatThrownBy(() -> service.findById(executionContext, APP_ID)).isInstanceOf(ApplicationNotFoundException.class);
    }

    @Test
    void should_find_an_application_of_any_environment_when_none_is_asked_for() {
        var application = givenAnApplicationIn("env-b");

        assertThat(service.findById(APP_ID, null)).isSameAs(application);
    }

    @Test
    void should_find_an_application_stored_without_an_environment() {
        var application = givenAnApplicationIn(null);

        assertThat(service.findById(APP_ID, "env-a")).isSameAs(application);
    }

    private BaseApplicationEntity givenAnApplicationIn(String environmentId) {
        var application = BaseApplicationEntity.builder().id(APP_ID).environmentId(environmentId).build();
        service.initWith(List.of(application));
        return application;
    }
}
