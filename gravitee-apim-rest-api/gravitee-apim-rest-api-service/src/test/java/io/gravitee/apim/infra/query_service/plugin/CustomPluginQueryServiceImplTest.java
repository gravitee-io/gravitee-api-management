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
package io.gravitee.apim.infra.query_service.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.CustomPluginRepository;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CustomPluginQueryServiceImplTest {

    private static final io.gravitee.repository.management.model.CustomPlugin.Type REPOSITORY_POLICY =
        io.gravitee.repository.management.model.CustomPlugin.Type.POLICY;

    CustomPluginRepository repository;
    CustomPluginQueryServiceImpl service;

    @BeforeEach
    void setup() {
        repository = mock(CustomPluginRepository.class);
        service = new CustomPluginQueryServiceImpl(repository);
    }

    @Test
    void should_list_the_plugins_of_an_organization() throws Exception {
        when(repository.findByOrganizationIdAndType("DEFAULT", REPOSITORY_POLICY)).thenReturn(List.of(stored("a"), stored("b")));

        assertThat(service.findAll("DEFAULT", CustomPlugin.Type.POLICY)).extracting(CustomPlugin::getPluginId).containsExactly("a", "b");
    }

    @Test
    void should_find_a_plugin_by_its_plugin_id() throws Exception {
        when(repository.findByOrganizationIdAndTypeAndPluginId("DEFAULT", REPOSITORY_POLICY, "a")).thenReturn(Optional.of(stored("a")));

        assertThat(service.findByPluginId("DEFAULT", CustomPlugin.Type.POLICY, "a"))
            .get()
            .extracting(CustomPlugin::getId)
            .isEqualTo("id-a");
    }

    @Test
    void should_wrap_a_repository_failure() throws Exception {
        when(repository.findByOrganizationIdAndType("DEFAULT", REPOSITORY_POLICY)).thenThrow(new TechnicalException("boom"));

        assertThatThrownBy(() -> service.findAll("DEFAULT", CustomPlugin.Type.POLICY)).isInstanceOf(TechnicalManagementException.class);
    }

    private static io.gravitee.repository.management.model.CustomPlugin stored(String pluginId) {
        return io.gravitee.repository.management.model.CustomPlugin.builder()
            .id("id-" + pluginId)
            .organizationId("DEFAULT")
            .type(REPOSITORY_POLICY)
            .pluginId(pluginId)
            .definition("{}")
            .build();
    }
}
