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
package io.gravitee.rest.api.service.impl.upgrade.upgrader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.EnvironmentRepository;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Environment;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ApplicationHRIDUpgraderTest {

    private static final String APPLICATION_ID = "app-1";

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @InjectMocks
    private ApplicationHRIDUpgrader upgrader;

    @BeforeEach
    void setUp() throws TechnicalException {
        when(environmentRepository.findAll()).thenReturn(Set.of(Environment.DEFAULT));
        when(applicationRepository.findAllByEnvironment(Environment.DEFAULT.getId())).thenReturn(
            Set.of(Application.builder().id(APPLICATION_ID).name("App 1").build())
        );
    }

    @Test
    void should_set_hrid_to_id_and_keep_the_fields_left_out_by_the_listing() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(
            Optional.of(
                Application.builder()
                    .id(APPLICATION_ID)
                    .name("App 1")
                    .domain("https://app-1.example.com")
                    .picture("picture")
                    .background("background")
                    .build()
            )
        );

        assertThat(upgrader.upgrade()).isTrue();

        var updated = ArgumentCaptor.forClass(Application.class);
        verify(applicationRepository).update(updated.capture());
        assertThat(updated.getValue())
            .extracting(Application::getHrid, Application::getDomain, Application::getPicture, Application::getBackground)
            .containsExactly(APPLICATION_ID, "https://app-1.example.com", "picture", "background");
    }

    @Test
    void should_skip_an_application_deleted_since_the_listing() throws TechnicalException {
        when(applicationRepository.findById(APPLICATION_ID)).thenReturn(Optional.empty());

        assertThat(upgrader.upgrade()).isTrue();

        verify(applicationRepository, never()).update(any());
    }
}
