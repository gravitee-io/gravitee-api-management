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
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import inmemory.CustomPluginQueryServiceInMemory;
import io.gravitee.apim.core.plugin.model.CustomPlugin;
import io.gravitee.definition.model.Policy;
import io.gravitee.definition.model.flow.Step;
import io.gravitee.plugin.core.api.ConfigurablePluginManager;
import io.gravitee.plugin.core.api.PluginManifest;
import io.gravitee.plugin.policy.PolicyPlugin;
import io.gravitee.policy.api.annotations.OnRequest;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.rest.api.model.PolicyEntity;
import io.gravitee.rest.api.model.platform.plugin.SchemaDisplayFormat;
import io.gravitee.rest.api.service.JsonSchemaService;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Collections;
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

/**
 * @author Azize Elamrani (azize dot elamrani at gmail dot com)
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PolicyServiceTest {

    private static final String POLICY_ID = "myPolicy";

    @InjectMocks
    private PolicyServiceImpl policyService;

    @Mock
    private ConfigurablePluginManager<PolicyPlugin> policyManager;

    @Mock
    private PolicyPlugin policyDefinition;

    @Mock
    private JsonSchemaService jsonSchemaService;

    private final CustomPluginQueryServiceInMemory customPluginQueryService = new CustomPluginQueryServiceInMemory();

    @Spy
    private CurrentOrganizationCustomPlugins currentOrganizationCustomPlugins = new CurrentOrganizationCustomPlugins(
        customPluginQueryService
    );

    class PolicyMock {

        @OnRequest
        public void onRequest() {}
    }

    @BeforeEach
    public void before() {
        when(policyDefinition.path()).thenReturn(mock(Path.class));
        when(policyDefinition.type()).thenReturn("");
        when(policyDefinition.policy()).thenReturn(PolicyMock.class);
    }

    @Mock
    private PluginManifest manifest;

    @Test
    public void shouldFindAll() throws TechnicalException {
        when(policyDefinition.id()).thenReturn(POLICY_ID);
        when(policyManager.findAll(true)).thenReturn(Collections.singletonList(policyDefinition));
        when(policyDefinition.manifest()).thenReturn(manifest);

        final Set<PolicyEntity> policies = policyService.findAll();

        assertNotNull(policies);
        assertEquals(POLICY_ID, policies.iterator().next().getId());
    }

    @Test
    public void shouldFilterMessagePolicies() {
        when(policyManager.findAll(true)).thenReturn(Collections.singletonList(policyDefinition));
        when(policyDefinition.manifest()).thenReturn(manifest);
        when(manifest.properties()).thenReturn(Map.of("message", "MESSAGE_REQUEST,MESSAGE_RESPONSE"));

        final Set<PolicyEntity> policies = policyService.findAll();

        assertThat(policies).isEmpty();
    }

    @Test
    public void shouldNotFilterPoliciesWithoutProxyOrMessageProperty() {
        when(policyDefinition.id()).thenReturn(POLICY_ID);
        when(policyManager.findAll(true)).thenReturn(Collections.singletonList(policyDefinition));
        when(policyDefinition.manifest()).thenReturn(manifest);

        final Set<PolicyEntity> policies = policyService.findAll();

        assertNotNull(policies);
        assertEquals(POLICY_ID, policies.iterator().next().getId());
    }

    @Test
    public void shouldNotFilterProxyPolicies() {
        when(policyDefinition.id()).thenReturn(POLICY_ID);
        when(policyManager.findAll(true)).thenReturn(Collections.singletonList(policyDefinition));
        when(policyDefinition.manifest()).thenReturn(manifest);
        when(manifest.properties()).thenReturn(Map.of("proxy", "REQUEST"));

        final Set<PolicyEntity> policies = policyService.findAll();

        assertNotNull(policies);
        assertEquals(POLICY_ID, policies.iterator().next().getId());
    }

    @Test
    public void shouldRejectInvalidJson() throws Exception {
        assertThrows(InvalidDataException.class, () -> {
            Policy policy = new Policy();
            policy.setName("my-policy");
            policy.setConfiguration("{ Invalid: \"test\", \"valid\": false }");
            when(jsonSchemaService.validate(any(), anyString())).thenThrow(InvalidDataException.class);
            policyService.validatePolicyConfiguration(policy);
        });
    }

    @Test
    public void shouldRejectInvalidJsonStep() throws Exception {
        assertThrows(InvalidDataException.class, () -> {
            Step step = new Step();
            step.setPolicy("my-policy");
            step.setConfiguration("{ Invalid: \"test\", \"valid\": false }");
            when(jsonSchemaService.validate(any(), anyString())).thenThrow(InvalidDataException.class);
            policyService.validatePolicyConfiguration(step);
        });
    }

    @Test
    public void shouldAcceptValidJsonConfigurationWithNoSchema() throws Exception {
        Policy policy = new Policy();
        policy.setName("my-policy");
        policy.setConfiguration("{ \"name\": \"test\", \"valid\": true }");

        when(policyManager.getSchema("my-policy", true)).thenReturn("");
        when(jsonSchemaService.validate(anyString(), anyString())).thenReturn(policy.getConfiguration());

        policyService.validatePolicyConfiguration(policy);
    }

    @Test
    public void shouldAcceptValidJsonConfigurationWithNoSchemaStep() throws Exception {
        Step step = new Step();
        step.setPolicy("my-policy");
        step.setConfiguration("{ \"name\": \"test\", \"valid\": true }");

        when(policyManager.getSchema("my-policy", true)).thenReturn("");
        when(jsonSchemaService.validate(anyString(), anyString())).thenReturn(step.getConfiguration());

        policyService.validatePolicyConfiguration(step);
    }

    @Test
    public void shouldAcceptValidJsonConfigurationWithEmptySchema() throws Exception {
        Policy policy = new Policy();
        policy.setName("my-policy");
        policy.setConfiguration("{ \"name\": \"test\", \"valid\": true }");
        when(policyManager.getSchema("my-policy", true)).thenReturn("");
        when(jsonSchemaService.validate(anyString(), anyString())).thenReturn(policy.getConfiguration());

        policyService.validatePolicyConfiguration(policy);
    }

    @Test
    public void shouldAcceptNoConfiguration() {
        Policy policy = new Policy();
        policy.setName("my-policy");
        policy.setConfiguration(null);

        policyService.validatePolicyConfiguration(policy);
    }

    @Test
    public void shouldAcceptNoConfigurationStep() {
        Step step = new Step();
        step.setPolicy("my-policy");
        step.setConfiguration(null);

        policyService.validatePolicyConfiguration(step);
    }

    @Test
    public void shouldAcceptNullPolicy() {
        policyService.validatePolicyConfiguration((Policy) null);
    }

    @Test
    public void shouldAcceptNullStep() {
        policyService.validatePolicyConfiguration((Step) null);
    }

    @Test
    public void shouldGetGvSchemaForm() throws IOException {
        when(policyManager.getSchema("my-policy", "display-gv-schema-form", true)).thenReturn("gv-schema-form-config");

        String schema = policyService.getSchema("my-policy", SchemaDisplayFormat.GV_SCHEMA_FORM);
        assertEquals("gv-schema-form-config", schema);
    }

    @Test
    public void shouldGetDefaultSchemaFormWhenIOException() throws IOException {
        when(policyManager.getSchema("my-policy", "display-gv-schema-form", true)).thenThrow(new IOException());
        when(policyManager.getSchema("my-policy", true)).thenReturn("default-configuration");

        String schema = policyService.getSchema("my-policy", SchemaDisplayFormat.GV_SCHEMA_FORM);
        assertEquals("default-configuration", schema);
    }

    @Test
    public void shouldGetDefaultSchemaFormWhenNull() throws IOException {
        when(policyManager.getSchema("my-policy", "display-gv-schema-form", true)).thenReturn(null);
        when(policyManager.getSchema("my-policy", true)).thenReturn("default-configuration");

        String schema = policyService.getSchema("my-policy", SchemaDisplayFormat.GV_SCHEMA_FORM);
        assertEquals("default-configuration", schema);
    }

    @Nested
    class CustomPolicies {

        @AfterEach
        void tearDown() {
            GraviteeContext.cleanContext();
        }

        @Test
        void should_list_the_custom_proxy_policies_of_the_current_organization_without_code_information() {
            customPluginQueryService.initWith(
                List.of(
                    aCustomPolicy("DEFAULT", "custom-proxy", Map.of("proxy", "REQUEST")),
                    aCustomPolicy("DEFAULT", "custom-message-only", Map.of("message", "PUBLISH")),
                    aCustomPolicy("OTHER_ORG", "other-proxy", Map.of())
                )
            );

            var policies = policyService.findAll(false);

            assertThat(policies)
                .singleElement()
                .satisfies(policy -> {
                    assertThat(policy.getId()).isEqualTo("custom-proxy");
                    assertThat(policy.getPlugin()).isNull();
                    assertThat(policy.getDevelopment()).isNull();
                });
        }

        @Test
        void should_find_a_custom_policy_by_id() {
            customPluginQueryService.initWith(List.of(aCustomPolicy("DEFAULT", "custom-proxy", Map.of())));

            var policy = policyService.findById("custom-proxy");

            assertThat(policy.getName()).isEqualTo("Custom custom-proxy");
            assertThat(policy.getPlugin()).isNull();
        }

        @Test
        void should_return_the_gv_schema_form_of_a_custom_policy() {
            customPluginQueryService.initWith(List.of(aCustomPolicy("DEFAULT", "custom-proxy", Map.of())));

            assertThat(policyService.getSchema("custom-proxy", SchemaDisplayFormat.GV_SCHEMA_FORM)).isEqualTo("{\"gv\":true}");
            assertThat(policyService.getSchema("custom-proxy", SchemaDisplayFormat.GIO_FORM_JSON_SCHEMA)).isEqualTo("{\"default\":true}");
        }

        private static CustomPlugin aCustomPolicy(String organizationId, String pluginId, Map<String, String> properties) {
            return CustomPlugin.builder()
                .id("id-" + pluginId)
                .organizationId(organizationId)
                .type(CustomPlugin.Type.POLICY)
                .pluginId(pluginId)
                .name("Custom " + pluginId)
                .version("1.0.0")
                .properties(properties)
                .schemas(Map.of("schema-form.json", "{\"default\":true}", "display-gv-schema-form/schema-form.json", "{\"gv\":true}"))
                .documentation(Map.of())
                .build();
        }
    }
}
