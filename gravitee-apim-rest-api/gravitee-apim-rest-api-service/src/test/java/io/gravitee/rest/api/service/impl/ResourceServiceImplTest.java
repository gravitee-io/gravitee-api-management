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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import inmemory.CustomPluginQueryServiceInMemory;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.definition.model.plugins.resources.Resource;
import io.gravitee.plugin.core.api.PluginManifest;
import io.gravitee.plugin.resource.ResourcePlugin;
import io.gravitee.plugin.resource.internal.ResourcePluginManagerImpl;
import io.gravitee.rest.api.model.platform.plugin.PlatformPluginEntity;
import io.gravitee.rest.api.service.JsonSchemaService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.PluginNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ResourceServiceImplTest {

    private static final String PLUGIN_ID = "my-test-plugin";
    private static final String CONFIGURATION = "my-test-configuration";
    private static final String VALIDATED_CONFIGURATION = "my-validated-configuration";
    private static final String SCHEMA = "my-test-schema";

    @InjectMocks
    private ResourceServiceImpl resourceService;

    @Mock
    private JsonSchemaService jsonSchemaService;

    @Mock
    private ResourcePluginManagerImpl pluginManager;

    @Mock
    private ResourcePlugin mockPlugin;

    @Mock
    private PluginManifest mockPluginManifest;

    private final CustomPluginQueryServiceInMemory customPluginQueryService = new CustomPluginQueryServiceInMemory();

    @Spy
    private CurrentOrganizationCustomPlugins currentOrganizationCustomPlugins = new CurrentOrganizationCustomPlugins(
        customPluginQueryService
    );

    @BeforeEach
    public void setup() {
        ReflectionTestUtils.setField(resourceService, "pluginManager", pluginManager);
    }

    @Test
    public void shouldValidateConfigurationFromV3resource() throws IOException {
        when(pluginManager.getSchema(PLUGIN_ID, true)).thenReturn(SCHEMA);
        when(jsonSchemaService.validate(SCHEMA, CONFIGURATION)).thenReturn(VALIDATED_CONFIGURATION);

        Resource resource = mock(Resource.class);
        when(resource.getType()).thenReturn(PLUGIN_ID);
        when(resource.getConfiguration()).thenReturn(CONFIGURATION);

        resourceService.validateResourceConfiguration(resource);

        verify(jsonSchemaService).validate(SCHEMA, CONFIGURATION);
        verify(resource).setConfiguration(VALIDATED_CONFIGURATION);
    }

    @Test
    public void shouldValidateConfigurationFromV4resource() throws IOException {
        when(pluginManager.getSchema(PLUGIN_ID, true)).thenReturn(SCHEMA);
        when(jsonSchemaService.validate(SCHEMA, CONFIGURATION)).thenReturn(VALIDATED_CONFIGURATION);

        io.gravitee.definition.model.v4.resource.Resource resource = mock(io.gravitee.definition.model.v4.resource.Resource.class);
        when(resource.getType()).thenReturn(PLUGIN_ID);
        when(resource.getConfiguration()).thenReturn(CONFIGURATION);

        resourceService.validateResourceConfiguration(resource);

        verify(jsonSchemaService).validate(SCHEMA, CONFIGURATION);
        verify(resource).setConfiguration(VALIDATED_CONFIGURATION);
    }

    @Test
    public void shouldNotFailWhenV3ResourceIsNull() {
        resourceService.validateResourceConfiguration((Resource) null);

        verifyNoInteractions(jsonSchemaService);
    }

    @Test
    public void shouldNotFailWhenV4ResourceIsNull() {
        resourceService.validateResourceConfiguration((io.gravitee.definition.model.v4.resource.Resource) null);

        verifyNoInteractions(jsonSchemaService);
    }

    @Test
    public void shouldFindById() throws IOException {
        when(mockPlugin.id()).thenReturn(PLUGIN_ID);
        when(mockPlugin.manifest()).thenReturn(mockPluginManifest);
        when(pluginManager.get(PLUGIN_ID, true)).thenReturn(mockPlugin);
        when(pluginManager.getIcon(PLUGIN_ID, true)).thenReturn("icon");

        PlatformPluginEntity result = resourceService.findById(PLUGIN_ID);

        assertNotNull(result);
        assertEquals(PLUGIN_ID, result.getId());
        assertEquals("icon", result.getIcon());
    }

    @Test
    public void shouldNotFindById() {
        assertThrows(PluginNotFoundException.class, () -> {
            when(pluginManager.get(PLUGIN_ID, true)).thenReturn(null);

            resourceService.findById(PLUGIN_ID);
        });
    }

    @Test
    public void shouldFindAll() throws IOException {
        when(mockPlugin.id()).thenReturn(PLUGIN_ID);
        when(mockPlugin.manifest()).thenReturn(mockPluginManifest);
        when(pluginManager.findAll(true)).thenReturn(List.of(mockPlugin));
        when(pluginManager.getIcon(PLUGIN_ID, true)).thenReturn("icon");

        Set<PlatformPluginEntity> result = resourceService.findAll();

        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals(PLUGIN_ID, result.iterator().next().getId());
        assertEquals("icon", result.iterator().next().getIcon());
    }

    @Nested
    class CustomResources {

        @AfterEach
        void tearDown() {
            GraviteeContext.cleanContext();
        }

        @Test
        void should_list_the_custom_resources_of_the_current_organization() {
            customPluginQueryService.initWith(
                List.of(aCustomResource("DEFAULT", "custom-cache"), aCustomResource("OTHER_ORG", "other-cache"))
            );

            assertThat(resourceService.findAll())
                .singleElement()
                .satisfies(resource -> {
                    assertThat(resource.getId()).isEqualTo("custom-cache");
                    assertThat(resource.getIcon()).isEqualTo("data:image/svg+xml;base64,PHN2Zy8+");
                    assertThat(resource.isDeployed()).isTrue();
                });
        }

        @Test
        void should_find_a_custom_resource_by_id() {
            customPluginQueryService.initWith(List.of(aCustomResource("DEFAULT", "custom-cache")));

            assertThat(resourceService.findById("custom-cache").getName()).isEqualTo("Custom custom-cache");
        }

        @Test
        void should_still_fail_on_an_unknown_resource() {
            assertThatThrownBy(() -> resourceService.findById("unknown")).isInstanceOf(PluginNotFoundException.class);
        }

        @Test
        void should_validate_a_resource_configuration_against_the_custom_schema() {
            customPluginQueryService.initWith(List.of(aCustomResource("DEFAULT", "custom-cache")));
            when(jsonSchemaService.validate("{\"resource\":true}", CONFIGURATION)).thenReturn(VALIDATED_CONFIGURATION);
            var resource = new io.gravitee.definition.model.v4.resource.Resource();
            resource.setType("custom-cache");
            resource.setConfiguration(CONFIGURATION);

            resourceService.validateResourceConfiguration(resource);

            assertThat(resource.getConfiguration()).isEqualTo(VALIDATED_CONFIGURATION);
        }

        private static CustomPlugin aCustomResource(String organizationId, String pluginId) {
            return CustomPlugin.builder()
                .id("id-" + pluginId)
                .organizationId(organizationId)
                .type(CustomPlugin.Type.RESOURCE)
                .pluginId(pluginId)
                .name("Custom " + pluginId)
                .version("1.0.0")
                .properties(Map.of())
                .schemas(Map.of("schema-form.json", "{\"resource\":true}"))
                .documentation(Map.of())
                .icon("data:image/svg+xml;base64,PHN2Zy8+")
                .build();
        }
    }
}
