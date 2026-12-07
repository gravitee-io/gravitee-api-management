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
package io.gravitee.apim.core.secret.domain_service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.CredentialCrudServiceInMemory;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.ApiProductFlows;
import io.gravitee.apim.core.api_product.model.UpdateApiProduct;
import io.gravitee.apim.core.credential.model.Credential;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.definition.model.ResponseTemplate;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.guardrail.Guardrail;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.rest.api.model.ApiMetadataEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.api.properties.PropertyEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SecretReferencePermissionDomainServiceTest {

    private static final String ORG_ID = "org-id";
    private static final String ENV_ID = "env-id";
    private static final String USER_ID = "user-id";
    private static final String STORE_REFERENCE = "{#secrets.get('/gravitee/db-password:value?envId=" + ENV_ID + "')}";
    private static final String EXPRESSION_REFERENCE = "{#secrets.get(#context.attributes['tenant-key-uri'])}";
    private static final String PROSE_LOOKUP = "#secrets.get('/vault/secret/db:password')";
    private static final String OTHER_USE = "{# secrets.fromGrant('ctx-1', #secret_field_access_control_var)}";

    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final CredentialCrudServiceInMemory credentialCrudService = new CredentialCrudServiceInMemory();
    private final SecretReferencePermissionDomainService service = new SecretReferencePermissionDomainService(
        new SpelSecretExpressionParser(),
        permissionDomainService,
        credentialCrudService,
        new ObjectMapper()
    );

    @BeforeEach
    void setUp() {
        credentialCrudService.initWith(
            List.of(Credential.builder().id("cred-1").organizationId(ORG_ID).environmentId(ENV_ID).ownerId("owner-id").build())
        );
    }

    @Test
    void should_accept_a_definition_without_secret_references() {
        assertThatCode(() -> validate(null, header("Bearer static"))).doesNotThrowAnyException();

        verifyNoInteractions(permissionDomainService);
    }

    @Test
    void should_accept_a_reference_to_another_secret_provider_without_the_secret_permission() {
        assertThatCode(() -> validate(null, header("{#secrets.get('/vault/secret/db:password')}"))).doesNotThrowAnyException();

        verifyNoInteractions(permissionDomainService);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
            "{#secrets.get('/vault/secret/tenants/' + #context.attributes['tenant'], 'token')}",
            "{#secrets.get('/vault/secret/' + #request.headers['x-secret'][0])}",
            "{#secrets.get(' /vault/' + #context.attributes['tenant'] + ':token')}",
            "{#secrets.get('/kubernetes/backend')}",
        }
    )
    void should_accept_a_reference_whose_fixed_text_names_another_secret_provider_without_the_secret_permission(String reference) {
        assertThatCode(() -> validate(null, header(reference))).doesNotThrowAnyException();

        verifyNoInteractions(permissionDomainService);
    }

    @Nested
    class UnquotedReferenceToAnotherProvider {

        private static final String UNQUOTED = "{#secrets.get(/kubernetes/ldap, username)}";

        @ParameterizedTest
        @ValueSource(strings = { UNQUOTED, "{#secrets.get(/kubernetes/ldap:username)}", "{#secrets.get('/vault/secret/db',)}" })
        void should_accept_a_new_reference_the_gateway_reads_from_another_provider_without_the_secret_permission(String reference) {
            assertThatCode(() -> validate(null, header(reference))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_keep_an_unchanged_unquoted_reference_to_another_provider_whoever_saves_it() {
            assertThatCode(() -> validate(header(UNQUOTED), header(UNQUOTED))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }
    }

    @Nested
    class TextTheGatewayDoesNotEvaluate {

        @ParameterizedTest
        @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
        void should_accept_secrets_mentioned_where_each_kind_of_definition_keeps_text_for_people(String prose) {
            for (var definition : definitionsDescribedAs(prose)) {
                assertThatCode(() -> validate(null, definition))
                    .as(definition.getClass().getName())
                    .doesNotThrowAnyException();
                assertThatCode(() -> validate(definition, definition))
                    .as(definition.getClass().getName())
                    .doesNotThrowAnyException();
            }
        }

        @ParameterizedTest
        @ValueSource(strings = { "name", "description", "version", "tags", "metadata", "labels" })
        void should_refuse_secrets_in_the_body_of_a_response_template_whatever_its_key(String key) {
            var api = new UpdateApiEntity();
            api.setResponseTemplates(new LinkedHashMap<>(Map.of(key, Map.of("*/*", responseTemplate(OTHER_USE, Map.of())))));

            assertThatThrownBy(() -> validate(null, api))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/responseTemplates/" + key + "/*~1*/body");
        }

        @Test
        void should_refuse_secrets_in_a_response_template_header_whose_name_is_a_descriptive_word() {
            var api = new UpdateApiEntity();
            api.setResponseTemplates(
                new LinkedHashMap<>(Map.of("DEFAULT", Map.of("*/*", responseTemplate("{}", Map.of("description", OTHER_USE)))))
            );

            assertThatThrownBy(() -> validate(null, api))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/responseTemplates/DEFAULT/*~1*/headers/description");
        }

        @Test
        void should_refuse_secrets_in_a_property_whose_key_is_a_descriptive_word() {
            var api = new UpdateApiEntity();
            api.setProperties(List.of(new PropertyEntity("description", OTHER_USE)));

            assertThatThrownBy(() -> validate(null, api))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/properties/0/value");
        }

        // Gateways before the failover change evaluate an endpoint's name, so endpoint and group names are checked.
        @ParameterizedTest
        @ValueSource(strings = { "/endpointGroups/0/name", "/endpointGroups/0/endpoints/0/name" })
        void should_refuse_secrets_in_the_name_of_an_endpoint_or_of_its_group(String path) {
            var groupName = path.endsWith("/endpoints/0/name") ? "default" : "Ships the C# secrets client";
            var endpointName = path.endsWith("/endpoints/0/name") ? "Ships the C# secrets client" : "default";
            var api = new UpdateApiEntity();
            api.setEndpointGroups(
                List.of(
                    EndpointGroup.builder()
                        .name(groupName)
                        .type("http-proxy")
                        .endpoints(List.of(Endpoint.builder().name(endpointName).type("http-proxy").build()))
                        .build()
                )
            );

            assertThatThrownBy(() -> validate(null, api))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(path);
        }

        @ParameterizedTest
        @ValueSource(strings = { "name", "description", "metadata", "labels" })
        void should_refuse_secrets_in_a_plugin_configuration_field_named_like_a_descriptive_one(String field) {
            var api = new UpdateApiEntity();
            var step = new Step();
            step.setPolicy("transform-headers");
            step.setConfiguration("{\"" + field + "\":{\"name\":\"" + OTHER_USE + "\"}}");
            var flow = new Flow();
            flow.setRequest(List.of(step));
            api.setFlows(List.of(flow));

            assertThatThrownBy(() -> validate(null, api))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/flows/0/request/0/configuration/" + field + "/name");
        }

        @ParameterizedTest
        @ValueSource(strings = { "/name", "/crossId", "/connections/0/name", "/security/sasl/mechanism/name" })
        void should_refuse_secrets_anywhere_in_a_cluster_configuration(String path) {
            var mechanism = new LinkedHashMap<String, Object>(Map.of("type", "PLAIN"));
            var configuration = new LinkedHashMap<String, Object>(
                Map.of(
                    "security",
                    Map.of("protocol", "SASL_SSL", "sasl", Map.of("mechanism", mechanism)),
                    "connections",
                    List.of(new LinkedHashMap<>(Map.of("crossId", "c-1")))
                )
            );
            switch (path) {
                case "/name" -> configuration.put("name", OTHER_USE);
                case "/crossId" -> configuration.put("crossId", OTHER_USE);
                case "/connections/0/name" -> configuration.put("connections", List.of(Map.of("name", OTHER_USE)));
                default -> mechanism.put("name", OTHER_USE);
            }

            assertThatThrownBy(() -> validate(null, configuration))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining(path);
        }

        @ParameterizedTest
        @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
        void should_refuse_secrets_mentioned_in_a_condition_naming_its_field(String prose) {
            var step = new Step();
            step.setPolicy("transform-headers");
            step.setName("Add a header");
            step.setCondition(prose);
            var flow = new Flow();
            flow.setRequest(List.of(step));

            assertThatThrownBy(() -> validate(null, Map.of("flows", List.of(flow))))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/flows/0/request/0/condition")
                .hasMessageNotContaining("/vault/");
        }

        @Test
        void should_refuse_secrets_mentioned_in_a_plugin_configuration_naming_its_field() {
            var definition = stepWith("{\"addHeaders\":[{\"name\":\"X\",\"value\":\"" + PROSE_LOOKUP + "\"}]}");

            assertThatThrownBy(() -> validate(null, definition))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("/flows/0/request/0/configuration/addHeaders/0/value")
                .hasMessageNotContaining("/vault/");
        }

        @Test
        void should_refuse_secrets_mentioned_in_a_field_a_plugin_configuration_calls_description() {
            var definition = stepWith("{\"description\":\"{# secrets.fromGrant('ctx-1', #secret_field_access_control_var)}\"}");

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_check_a_store_reference_added_to_a_description() {
            assertThatThrownBy(() -> validate(null, Map.of("description", "Reads " + STORE_REFERENCE))).isInstanceOf(
                NotAllowedDomainException.class
            );
        }
    }

    @Nested
    class SecretRead {

        @Test
        void should_refuse_a_store_reference_without_the_secret_read_permission() {
            assertThatThrownBy(() -> validate(null, header(STORE_REFERENCE)))
                .isInstanceOf(NotAllowedDomainException.class)
                .hasMessageContaining("secret read permission");
        }

        @Test
        void should_accept_a_store_reference_with_the_secret_read_permission() {
            givenSecretRead();

            assertThatCode(() -> validate(null, header(STORE_REFERENCE))).doesNotThrowAnyException();
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{#secrets.get(#request.headers['x-secret'][0])}",
                "{#secrets.get('/gravitee/' + #context.attributes['key'] + ':value?envId=env-id')}",
                "{#secrets.get('/vau' + #context.attributes['provider'] + '/db:password')}",
                "{#secrets.get('/' + #context.attributes['provider'] + '/db:password')}",
                "{#secrets.get('/gravitee/db-password')}",
            }
        )
        void should_refuse_a_reference_whose_path_the_gateway_works_out_per_request_without_the_secret_read_permission(String reference) {
            assertThatThrownBy(() -> validate(null, header(reference))).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_find_a_store_reference_inside_a_plugin_configuration() {
            var definition = Map.of(
                "flows",
                List.of(
                    Map.of(
                        "configuration",
                        "{\"headers\":[{\"name\":\"Authorization\",\"value\":\"Bearer " + STORE_REFERENCE.replace("'", "\\\"") + "\"}]}"
                    )
                )
            );

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_find_a_store_reference_inside_the_configuration_of_a_flow_step() {
            var step = new Step();
            step.setPolicy("transform-headers");
            step.setConfiguration("{\"addHeaders\":[{\"name\":\"Authorization\",\"value\":\"Bearer " + STORE_REFERENCE + "\"}]}");
            var flow = new Flow();
            flow.setRequest(List.of(step));

            assertThatThrownBy(() -> validate(null, Map.of("flows", List.of(flow)))).isInstanceOf(NotAllowedDomainException.class);
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{#secrets.get(' /gravitee/db-password:value?envId=env-id')}",
                "{#secrets.get('/gravitee/db-password:value?envId=env-id ')}",
                "{#secrets.get('/ gravitee /db-password:value?envId=env-id')}",
                "{#secrets.get('/GRAVITEE/db-password:value?envId=env-id')}",
                "{#secrets.get('xgravitee/db-password:value?envId=env-id')}",
            }
        )
        void should_refuse_a_store_reference_the_gateway_reads_after_trimming_it_without_the_secret_read_permission(String reference) {
            assertThatThrownBy(() -> validate(null, header(reference))).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_keep_the_store_references_the_previous_definition_had_whoever_saves_it() {
            assertThatCode(() -> validate(header(STORE_REFERENCE), header(STORE_REFERENCE))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_refuse_a_stored_reference_moved_to_another_place_without_the_secret_read_permission() {
            var moved = Map.of("endpoints", List.of(Map.of("password", STORE_REFERENCE)));

            assertThatThrownBy(() -> validate(header(STORE_REFERENCE), moved)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_stored_reference_copied_to_a_second_place_without_the_secret_read_permission() {
            var copied = Map.of(
                "headers",
                List.of(Map.of("name", "Authorization", "value", STORE_REFERENCE), Map.of("name", "X-Copy", "value", STORE_REFERENCE))
            );

            assertThatThrownBy(() -> validate(header(STORE_REFERENCE), copied)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_disabled_step_with_a_stored_reference_that_a_save_enables_without_the_secret_read_permission() {
            assertThatThrownBy(() -> validate(flowWithStep(false, true), flowWithStep(true, true))).isInstanceOf(
                NotAllowedDomainException.class
            );
        }

        @Test
        void should_refuse_a_disabled_flow_with_a_stored_reference_that_a_save_enables_without_the_secret_read_permission() {
            assertThatThrownBy(() -> validate(flowWithStep(true, false), flowWithStep(true, true))).isInstanceOf(
                NotAllowedDomainException.class
            );
        }

        @Test
        void should_accept_a_save_that_disables_the_step_of_a_stored_reference_whoever_saves_it() {
            assertThatCode(() -> validate(flowWithStep(true, true), flowWithStep(false, true))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_keep_the_stored_references_of_elements_with_an_id_whatever_their_order_whoever_saves_it() {
            var withReference = Map.of("id", "plan-1", "security", STORE_REFERENCE);
            var withoutReference = Map.of("id", "plan-2", "name", "Free");

            assertThatCode(() ->
                validate(List.of(withReference, withoutReference), List.of(withoutReference, withReference))
            ).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_keep_the_stored_references_of_a_named_element_when_an_earlier_one_is_removed_whoever_saves_it() {
            var removed = Map.of("name", "first");
            var kept = Map.of("name", "second", "value", STORE_REFERENCE);

            assertThatCode(() -> validate(List.of(removed, kept), List.of(kept))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_refuse_a_stored_reference_moved_between_elements_with_the_same_name_without_the_secret_read_permission() {
            var stored = List.of(Map.of("name", "same", "value", STORE_REFERENCE), Map.of("name", "same"));
            var moved = List.of(Map.of("name", "same"), Map.of("name", "same", "value", STORE_REFERENCE));

            assertThatThrownBy(() -> validate(stored, moved)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_keep_a_stored_reference_inside_a_plugin_configuration_whoever_saves_it() {
            assertThatCode(() ->
                validate(stepWith("{\"value\":\"" + STORE_REFERENCE + "\"}"), stepWith("{\"value\":\"" + STORE_REFERENCE + "\"}"))
            ).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_refuse_a_stored_reference_copied_inside_a_plugin_configuration_without_the_secret_read_permission() {
            var stored = stepWith("{\"headers\":[{\"name\":\"X\",\"value\":\"" + STORE_REFERENCE + "\"}]}");
            var copied = stepWith(
                "{\"headers\":[{\"name\":\"X\",\"value\":\"" +
                    STORE_REFERENCE +
                    "\"},{\"name\":\"X-Copy\",\"value\":\"" +
                    STORE_REFERENCE +
                    "\"}]}"
            );

            assertThatThrownBy(() -> validate(stored, copied)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_stored_reference_moved_inside_a_plugin_configuration_without_the_secret_read_permission() {
            var stored = stepWith("{\"password\":\"" + STORE_REFERENCE + "\"}");
            var moved = stepWith("{\"url\":\"" + STORE_REFERENCE + "\"}");

            assertThatThrownBy(() -> validate(stored, moved)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_stored_reference_moved_to_a_key_that_spells_its_old_place_without_the_secret_read_permission() {
            var stored = stepWith("{\"proxy\":{\"password\":\"" + STORE_REFERENCE + "\"}}");
            var moved = stepWith("{\"proxy/password\":\"" + STORE_REFERENCE + "\"}");

            assertThatThrownBy(() -> validate(stored, moved)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_step_that_a_save_enables_behind_an_enabled_field_of_its_configuration_without_the_secret_read_permission() {
            var header = "{\"name\":\"Authorization\",\"value\":\"" + STORE_REFERENCE + "\"";
            var stored = stepWith(false, "{\"addHeaders\":[" + header + "}]}");
            var enabled = stepWith(true, "{\"addHeaders\":[" + header + ",\"enabled\":false}]}");

            assertThatThrownBy(() -> validate(stored, enabled)).isInstanceOf(NotAllowedDomainException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = { "[1] ", "{} " })
        void should_refuse_a_store_reference_after_a_json_value_in_a_plugin_configuration_without_the_secret_read_permission(
            String prefix
        ) {
            var definition = stepWith("{\"value\":\"" + prefix + STORE_REFERENCE + "\"}");

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_refuse_a_store_reference_after_a_json_value_in_a_text_field_without_the_secret_read_permission() {
            assertThatThrownBy(() -> validate(null, header("[1] " + STORE_REFERENCE))).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_skip_the_permission_check_without_a_user() {
            assertThatCode(() -> service.validate(ORG_ID, ENV_ID, null, null, header(STORE_REFERENCE))).doesNotThrowAnyException();
        }
    }

    @Nested
    class Form {

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{#secrets.get('/gravitee/db-password:value?envId=other-env')}",
                "{#secrets.get('/gravitee/db-password:value')}",
                "{#secrets.get('/gravitee/db-password:token?envId=env-id')}",
            }
        )
        void should_refuse_a_store_reference_the_gateway_cannot_resolve_in_this_environment(String reference) {
            givenSecretRead();

            assertThatThrownBy(() -> validate(null, header(reference))).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_refuse_a_store_reference_of_another_environment_without_a_user() {
            assertThatThrownBy(() ->
                service.validate(ORG_ID, ENV_ID, null, null, header("{#secrets.get('/gravitee/k:value?envId=other-env')}"))
            ).isInstanceOf(ValidationDomainException.class);
        }
    }

    @Nested
    class CredentialSecret {

        private static final String CREDENTIAL_REFERENCE =
            "{#secrets.get('/gravitee/credential.cred-1.token:value?renewable=true&reloadOnChange=true&envId=" + ENV_ID + "')}";

        @BeforeEach
        void setUp() {
            givenSecretRead();
        }

        @Test
        void should_refuse_the_secret_of_a_credential_the_user_does_not_own() {
            assertThatThrownBy(() -> validate(null, header(CREDENTIAL_REFERENCE)))
                .isInstanceOf(NotAllowedDomainException.class)
                .hasMessageContaining("cred-1");
        }

        @Test
        void should_accept_the_secret_of_a_credential_the_user_owns() {
            when(
                permissionDomainService.hasPermission(
                    ORG_ID,
                    "owner-id",
                    RolePermission.ENVIRONMENT_SECRET,
                    ENV_ID,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);

            assertThatCode(() ->
                service.validate(ORG_ID, ENV_ID, "owner-id", null, header(CREDENTIAL_REFERENCE))
            ).doesNotThrowAnyException();
        }

        @Test
        void should_accept_the_secret_of_any_credential_for_an_admin() {
            when(permissionDomainService.isAdmin(ORG_ID, ENV_ID, USER_ID)).thenReturn(true);

            assertThatCode(() -> validate(null, header(CREDENTIAL_REFERENCE))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_the_secret_of_an_unknown_credential() {
            when(permissionDomainService.isAdmin(ORG_ID, ENV_ID, USER_ID)).thenReturn(true);

            assertThatThrownBy(() ->
                validate(null, header("{#secrets.get('/gravitee/credential.unknown.token:value?envId=" + ENV_ID + "')}"))
            ).isInstanceOf(ValidationDomainException.class);
        }

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{#secrets.get('/gravitee/credential.cred-1.token:value?renewable=true&reloadOnChange=true&envId=env-id').concat('')}",
                "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=').concat('')}",
                "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=') + ('')}",
                "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=' + #context.attributes['k'])}",
                "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=', 'y').toString()}",
                "{#secrets.get(/gravitee/credential.cred-1.token:value?envId=env-id)}",
            }
        )
        void should_refuse_the_secret_of_a_credential_the_user_does_not_own_whatever_follows_its_path(String reference) {
            assertThatThrownBy(() -> validate(null, header(reference)))
                .isInstanceOf(NotAllowedDomainException.class)
                .hasMessageContaining("cred-1");
        }

        @Test
        void should_refuse_the_secret_of_a_credential_the_user_does_not_own_with_text_after_the_call_in_a_plugin_configuration() {
            var definition = stepWith(
                "{\"value\":\"{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=').concat('')}\"}"
            );

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_accept_the_secret_of_a_credential_the_user_owns_with_text_after_the_call() {
            when(
                permissionDomainService.hasPermission(
                    ORG_ID,
                    "owner-id",
                    RolePermission.ENVIRONMENT_SECRET,
                    ENV_ID,
                    RolePermissionAction.READ
                )
            ).thenReturn(true);
            var reference = "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=').concat('')}";

            assertThatCode(() -> service.validate(ORG_ID, ENV_ID, "owner-id", null, header(reference))).doesNotThrowAnyException();
        }

        @Test
        void should_accept_the_secret_of_any_credential_with_text_after_the_call_for_an_admin() {
            when(permissionDomainService.isAdmin(ORG_ID, ENV_ID, USER_ID)).thenReturn(true);
            var reference = "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=').concat('')}";

            assertThatCode(() -> validate(null, header(reference))).doesNotThrowAnyException();
        }

        @Test
        void should_keep_the_secret_of_a_credential_the_previous_definition_had_whoever_saves_it() {
            assertThatCode(() -> validate(header(CREDENTIAL_REFERENCE), header(CREDENTIAL_REFERENCE))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }
    }

    @Nested
    class UncheckablePath {

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{#secrets.get('/gravitee/' + #context.attributes['key'] + ':value?envId=env-id')}",
                "{#secrets.get('/gravitee/db-password')}",
                "{#secrets.get('/gravitee/db' + '-password:value?envId=env-id')}",
            }
        )
        void should_refuse_a_store_reference_whose_path_the_gateway_reads_otherwise_than_spel_to_a_user_who_is_not_admin(String reference) {
            givenSecretRead();

            assertThatThrownBy(() -> validate(null, header(reference)))
                .isInstanceOf(NotAllowedDomainException.class)
                .hasMessageContaining("admin");
        }

        @Test
        void should_accept_a_store_reference_whose_path_the_gateway_reads_otherwise_than_spel_for_an_admin() {
            givenSecretRead();
            when(permissionDomainService.isAdmin(ORG_ID, ENV_ID, USER_ID)).thenReturn(true);

            assertThatCode(() ->
                validate(null, header("{#secrets.get('/gravitee/' + #context.attributes['key'] + ':value?envId=env-id')}"))
            ).doesNotThrowAnyException();
        }

        @Test
        void should_accept_a_reference_whose_path_is_worked_out_per_request_with_the_secret_read_permission() {
            givenSecretRead();

            assertThatCode(() -> validate(null, header(EXPRESSION_REFERENCE))).doesNotThrowAnyException();
        }
    }

    @Nested
    class InternalSecretFunction {

        private static final String FROM_GRANT = "{#secrets.fromGrant('ctx-1', #secret_field_access_control_var)}";

        @ParameterizedTest
        @ValueSource(
            strings = {
                FROM_GRANT,
                "{#secrets.fromGrant('ctx-1', 'token', #secret_field_access_control_var)}",
                "{#secrets.fromEL('ctx-1', '/gravitee/credential.cred-1.token:value', #secret_field_access_control_var)}",
                "{#secrets?.fromGrant('ctx-1', #secret_field_access_control_var)}",
                "{#secrets['fromGrant']('ctx-1', #secret_field_access_control_var)}",
                "{#secrets . fromEL ('ctx-1', 'name', #secret_field_access_control_var)}",
                "{#secrets.get('/vault/secret/db:password') + #secrets.fromGrant('ctx-1', #secret_field_access_control_var)}",
            }
        )
        void should_refuse_a_call_to_the_internal_secret_functions_of_the_gateway(String expression) {
            givenSecretRead();

            assertThatThrownBy(() -> validate(null, header(expression)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("#secrets.get");
        }

        @ParameterizedTest
        @ValueSource(strings = { "[1] ", "{} " })
        void should_refuse_an_internal_secret_function_after_a_json_value(String prefix) {
            assertThatThrownBy(() -> validate(null, stepWith("{\"value\":\"" + prefix + FROM_GRANT + "\"}"))).isInstanceOf(
                ValidationDomainException.class
            );
            assertThatThrownBy(() -> validate(null, header(prefix + FROM_GRANT))).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_refuse_an_internal_secret_function_inside_a_plugin_configuration() {
            var definition = Map.of("flows", List.of(Map.of("configuration", "{\"value\":\"" + FROM_GRANT.replace("'", "\\\"") + "\"}")));

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_refuse_an_internal_secret_function_that_a_json_escape_hides() {
            var step = new Step();
            step.setPolicy("transform-headers");
            step.setConfiguration("{\"value\":\"" + FROM_GRANT.replace("#", "\\u0023").replace("'", "\\\"") + "\"}");
            var flow = new Flow();
            flow.setRequest(List.of(step));

            assertThatThrownBy(() -> validate(null, Map.of("flows", List.of(flow)))).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_refuse_an_internal_secret_function_without_a_user() {
            assertThatThrownBy(() -> service.validate(ORG_ID, ENV_ID, null, null, header(FROM_GRANT))).isInstanceOf(
                ValidationDomainException.class
            );
        }

        @Test
        void should_refuse_an_internal_secret_function_the_previous_definition_had() {
            assertThatThrownBy(() -> validate(header(FROM_GRANT), header(FROM_GRANT))).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_accept_a_variable_whose_name_starts_with_secrets() {
            assertThatCode(() -> validate(null, header("{#secretsHeader.value}"))).doesNotThrowAnyException();
        }
    }

    @Nested
    class OtherSecretsUse {

        @ParameterizedTest
        @ValueSource(
            strings = {
                "{ #secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id')}",
                "{# secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id')}",
                "{(#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id'))}",
                "{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id') + ''}",
                "{#\tsecrets.get('/gravitee/db-password:value?envId=env-id')}",
                "#secrets.get('/gravitee/db-password:value?envId=env-id')",
                "{# secrets.fromGrant('ctx-1', #secret_field_access_control_var)}",
                "{(#secrets).fromGrant('ctx-1', #secret_field_access_control_var)}",
                "{#secrets.get(#secrets.get('/gravitee/db-password:value?envId=env-id'))}",
                "{#\u0000secrets.fromGrant('ctx-1', #secret_field_access_control_var)}",
                "{#\r\n\u0000 secrets.fromGrant('ctx-1', #secret_field_access_control_var)}",
                "{#secrets\u0000.get('/gravitee/db-password:value?envId=env-id')}",
            }
        )
        void should_refuse_a_secrets_use_that_is_not_a_plain_reference(String expression) {
            assertThatThrownBy(() -> validate(null, header(expression)))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessageContaining("#secrets.get");
        }

        @Test
        void should_refuse_a_secrets_use_that_is_not_a_plain_reference_whoever_saves_it() {
            givenSecretRead();
            when(permissionDomainService.isAdmin(ORG_ID, ENV_ID, USER_ID)).thenReturn(true);

            assertThatThrownBy(() -> validate(null, header("{ #secrets.get('/gravitee/db-password:value?envId=env-id')}"))).isInstanceOf(
                ValidationDomainException.class
            );
        }

        @Test
        void should_refuse_a_secrets_use_that_a_json_escaped_nul_separates_in_a_plugin_configuration() {
            var definition = stepWith("{\"value\":\"{#\\u0000secrets.fromGrant('ctx-1', #secret_field_access_control_var)}\"}");

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(ValidationDomainException.class);
        }

        @Test
        void should_refuse_a_reference_split_across_the_fields_of_a_plugin_configuration() {
            var definition = stepWith("{\"a\":\"{#secrets.get('/gravitee/credential.cred-1.token:value?envId=env-id&x=\",\"b\":\")}\"}");

            assertThatThrownBy(() -> validate(null, definition)).isInstanceOf(ValidationDomainException.class);
        }
    }

    @Nested
    class ExpressionReference {

        @Test
        void should_refuse_an_unchanged_expression_reference_without_the_secret_read_permission() {
            assertThatThrownBy(() -> validate(header(EXPRESSION_REFERENCE), header(EXPRESSION_REFERENCE)))
                .isInstanceOf(NotAllowedDomainException.class)
                .hasMessageContaining("secret read permission");
        }

        @Test
        void should_accept_an_unchanged_expression_reference_with_the_secret_read_permission() {
            givenSecretRead();

            assertThatCode(() -> validate(header(EXPRESSION_REFERENCE), header(EXPRESSION_REFERENCE))).doesNotThrowAnyException();
        }

        @Test
        void should_refuse_a_save_that_edits_around_an_unchanged_expression_reference_without_the_secret_read_permission() {
            var stored = Map.of(
                "endpoints",
                List.of(Map.of("target", "http://a")),
                "headers",
                List.of(Map.of("value", EXPRESSION_REFERENCE))
            );
            var edited = Map.of(
                "endpoints",
                List.of(Map.of("target", "http://attacker")),
                "headers",
                List.of(Map.of("value", EXPRESSION_REFERENCE))
            );

            assertThatThrownBy(() -> validate(stored, edited)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_accept_a_save_that_disables_the_step_of_an_expression_reference_whoever_saves_it() {
            var stored = stepWith(true, "{\"addHeaders\":[{\"name\":\"X\",\"value\":\"" + EXPRESSION_REFERENCE + "\"}]}");
            var disabled = stepWith(false, "{\"addHeaders\":[{\"name\":\"X\",\"value\":\"" + EXPRESSION_REFERENCE + "\"}]}");

            assertThatCode(() -> validate(stored, disabled)).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }

        @Test
        void should_refuse_a_new_disabled_step_with_an_expression_reference_without_the_secret_read_permission() {
            var disabled = stepWith(false, "{\"addHeaders\":[{\"name\":\"X\",\"value\":\"" + EXPRESSION_REFERENCE + "\"}]}");

            assertThatThrownBy(() -> validate(null, disabled)).isInstanceOf(NotAllowedDomainException.class);
        }

        @Test
        void should_keep_an_unchanged_expression_reference_to_another_provider_whoever_saves_it() {
            var reference = "{#secrets.get('/vault/secret/' + #context.attributes['tenant'] + ':token')}";

            assertThatCode(() -> validate(header(reference), header(reference))).doesNotThrowAnyException();

            verifyNoInteractions(permissionDomainService);
        }
    }

    private void validate(Object previous, Object definition) {
        service.validate(ORG_ID, ENV_ID, USER_ID, previous, definition);
    }

    private void givenSecretRead() {
        when(
            permissionDomainService.hasPermission(ORG_ID, USER_ID, RolePermission.ENVIRONMENT_SECRET, ENV_ID, RolePermissionAction.READ)
        ).thenReturn(true);
    }

    private static Map<String, Object> flowWithStep(boolean stepEnabled, boolean flowEnabled) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setEnabled(stepEnabled);
        step.setConfiguration("{\"addHeaders\":[{\"name\":\"Authorization\",\"value\":\"Bearer " + STORE_REFERENCE + "\"}]}");
        var flow = new Flow();
        flow.setEnabled(flowEnabled);
        flow.setRequest(List.of(step));
        return Map.of("flows", List.of(flow));
    }

    private static Map<String, Object> stepWith(String configuration) {
        return stepWith(true, configuration);
    }

    private static Map<String, Object> stepWith(boolean stepEnabled, String configuration) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setEnabled(stepEnabled);
        step.setConfiguration(configuration);
        var flow = new Flow();
        flow.setRequest(List.of(step));
        return Map.of("flows", List.of(flow));
    }

    private static Map<String, Object> header(String value) {
        return Map.of("headers", List.of(Map.of("name", "Authorization", "value", value)));
    }

    private static ResponseTemplate responseTemplate(String body, Map<String, String> headers) {
        var template = new ResponseTemplate();
        template.setStatusCode(400);
        template.setBody(body);
        template.setHeaders(headers);
        return template;
    }

    /** One definition of each kind the callers pass, with the text in every place kept for people. */
    private static List<Object> definitionsDescribedAs(String prose) {
        var updatedApi = new UpdateApiEntity();
        updatedApi.setName(prose);
        updatedApi.setDescription(prose);
        updatedApi.setApiVersion(prose);
        updatedApi.setCrossId(prose);
        updatedApi.setHrid(prose);
        updatedApi.setPicture(prose);
        updatedApi.setBackground(prose);
        updatedApi.setLabels(List.of(prose));
        updatedApi.setTags(Set.of(prose));
        updatedApi.setCategories(Set.of(prose));
        updatedApi.setGroups(Set.of(prose));
        var metadata = new ApiMetadataEntity();
        metadata.setKey("support");
        metadata.setName(prose);
        metadata.setValue(prose);
        updatedApi.setMetadata(List.of(metadata));
        updatedApi.setPlans(
            Set.of(
                PlanEntity.builder()
                    .id("plan-1")
                    .name(prose)
                    .description(prose)
                    .crossId(prose)
                    .characteristics(List.of(prose))
                    .commentMessage(prose)
                    .generalConditions(prose)
                    .excludedGroups(List.of(prose))
                    .tags(Set.of(prose))
                    .flows(List.of(flowDescribedAs(prose)))
                    .build()
            )
        );
        updatedApi.setFlows(List.of(flowDescribedAs(prose)));
        updatedApi.setResources(List.of(resourceNamed(prose)));

        var importedApi = new ApiEntity();
        importedApi.setName(prose);
        importedApi.setDescription(prose);
        importedApi.setLabels(List.of(prose));
        importedApi.setPrimaryOwner(PrimaryOwnerEntity.builder().id("user-1").displayName(prose).email("team@example.com").build());

        var interaction = stepDescribedAs(prose);
        var nativeApi = NativeApi.builder()
            .name(prose)
            .apiVersion(prose)
            .tags(Set.of(prose))
            .flows(List.of(NativeFlow.builder().name(prose).interact(List.of(interaction)).build()))
            .build();

        var planDefinition = Plan.builder().id("plan-1").name(prose).tags(Set.of(prose)).flows(List.of(flowDescribedAs(prose))).build();

        var product = ApiProduct.builder()
            .name(prose)
            .description(prose)
            .version(prose)
            .groups(Set.of(prose))
            .tags(Set.of(prose))
            .resources(List.of(resourceNamed(prose)))
            .build();

        var productUpdate = UpdateApiProduct.builder()
            .name(prose)
            .description(prose)
            .version(prose)
            .groups(Set.of(prose))
            .tags(Set.of(prose))
            .resources(List.of(resourceNamed(prose)))
            .build();

        var guardrail = Guardrail.builder()
            .name(prose)
            .policies(List.of(stepDescribedAs(prose)))
            .resources(List.of(resourceNamed(prose)))
            .build();

        return List.of(
            updatedApi,
            importedApi,
            nativeApi,
            Arrays.asList(planDefinition, List.of(flowDescribedAs(prose))),
            List.of(List.of("{#request.headers['x'] != null}"), List.of(flowDescribedAs(prose))),
            List.of(stepDescribedAs(prose)),
            List.of(flowDescribedAs(prose)),
            product,
            productUpdate,
            new ApiProductFlows(null, List.of(flowDescribedAs(prose))),
            guardrail
        );
    }

    private static Flow flowDescribedAs(String prose) {
        var flow = new Flow();
        flow.setName(prose);
        flow.setTags(Set.of(prose));
        flow.setRequest(List.of(stepDescribedAs(prose)));
        flow.setResponse(List.of(stepDescribedAs(prose)));
        return flow;
    }

    private static Step stepDescribedAs(String prose) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setName(prose);
        step.setDescription(prose);
        return step;
    }

    private static Resource resourceNamed(String prose) {
        return Resource.builder().name(prose).type("cache").build();
    }
}
