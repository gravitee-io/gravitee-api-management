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
package io.gravitee.apim.rest.api.automation.resource;

import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static io.gravitee.rest.api.model.permissions.RolePermission.ENVIRONMENT_DICTIONARY;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.CREATE;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.READ;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.dictionary.domain_service.DictionaryAutomationDomainService;
import io.gravitee.apim.core.dictionary.domain_service.ValidateDictionaryDomainService;
import io.gravitee.apim.core.dictionary.model.Dictionary;
import io.gravitee.apim.core.dictionary.use_case.CreateOrUpdateDictionaryUseCase;
import io.gravitee.apim.core.dictionary.use_case.ValidateDictionaryUseCase;
import io.gravitee.apim.rest.api.automation.model.DictionaryState;
import io.gravitee.apim.rest.api.automation.resource.base.AbstractResourceTest;
import io.gravitee.common.component.Lifecycle;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.rest.api.model.configuration.dictionary.DictionaryEntity;
import io.gravitee.rest.api.model.configuration.dictionary.DictionaryPropertyOptions;
import io.gravitee.rest.api.model.configuration.dictionary.DictionaryType;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.HRIDToUUID;
import io.gravitee.rest.api.service.impl.configuration.dictionary.DictionaryPropertyMaskedValueException;
import jakarta.inject.Inject;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.core.MediaType;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class DictionariesResourceTest extends AbstractResourceTest {

    private static final ObjectMapper MAPPER = new GraviteeMapper();

    @Inject
    private CreateOrUpdateDictionaryUseCase createOrUpdateDictionaryUseCase;

    @Inject
    private ValidateDictionaryDomainService validateDictionaryDomainService;

    @Inject
    private ValidateDictionaryUseCase validateDictionaryUseCase;

    @Inject
    private DictionaryAutomationDomainService dictionaryAutomationDomainService;

    @AfterEach
    void tearDown() {
        reset(
            createOrUpdateDictionaryUseCase,
            validateDictionaryDomainService,
            dictionaryAutomationDomainService,
            validateDictionaryUseCase
        );
    }

    @Override
    protected String contextPath() {
        return "/organizations/" + ORGANIZATION + "/environments/" + ENVIRONMENT + "/dictionaries";
    }

    @Nested
    class DryRun {

        @Test
        void should_return_spec_without_calling_use_case() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }

        @Test
        void should_not_echo_a_submitted_secret_value() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("mixed-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                assertThat(response.readEntity(String.class)).doesNotContain("my secret API key");
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }

        @Test
        void should_reject_a_masked_value_the_apply_would_reject() {
            doThrow(new DictionaryPropertyMaskedValueException("apiKey")).when(validateDictionaryUseCase).execute(any());

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("masked-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).contains("dictionary.property.maskedValue");
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }

        @Test
        void should_return_400_when_a_key_is_declared_in_both_property_maps() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("both-maps-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                assertThat(response.readEntity(String.class)).contains("dictionary.propertyOptions.invalid");
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }

        @Test
        void should_run_the_same_property_checks_as_the_apply() {
            var mixedDictId = HRIDToUUID.dictionary().context(new ExecutionContext(ORGANIZATION, ENVIRONMENT)).hrid("mixed-dict").id();

            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("masked-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(validateDictionaryUseCase).execute(
                    argThat(
                        (CreateOrUpdateDictionaryUseCase.Input validated) ->
                            mixedDictId.equals(validated.dictionary().getId()) &&
                            validated
                                .dictionary()
                                .getProperties()
                                .stream()
                                .anyMatch(
                                    property -> "apiKey".equals(property.getKey()) && ENCRYPTED_VALUE_MASK.equals(property.getValue())
                                )
                    )
                );
            }
        }

        @Test
        void should_return_400_when_dictionary_is_invalid() {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", true)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("invalid-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }
    }

    @Nested
    class Run {

        @Test
        void should_create_or_update_manual_dictionary() throws Exception {
            var entity = DictionaryEntity.builder()
                .id("dict-id")
                .name("My Dictionary")
                .key("my-dict")
                .type(DictionaryType.MANUAL)
                .state(Lifecycle.State.STOPPED)
                .properties(Map.of("key1", "value1"))
                .createdAt(new Date())
                .updatedAt(new Date())
                .deployedAt(new Date())
                .build();
            givenWritten(entity);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(validateDictionaryDomainService).validate(any());
                verify(createOrUpdateDictionaryUseCase).execute(any(CreateOrUpdateDictionaryUseCase.Input.class));

                var body = response.readEntity(String.class);
                assertThat(body).doesNotContain("encryptedProperties");

                var state = MAPPER.readValue(body, DictionaryState.class);
                SoftAssertions.assertSoftly(soft -> {
                    soft.assertThat(state.getId()).isEqualTo("dict-id");
                    soft.assertThat(state.getHrid()).isEqualTo("my-dict");
                    soft.assertThat(state.getOrganizationId()).isEqualTo(ORGANIZATION);
                    soft.assertThat(state.getEnvironmentId()).isEqualTo(ENVIRONMENT);
                    soft.assertThat(state.getDeployed()).isTrue();
                    soft.assertThat(state.getManual()).isNotNull();
                    soft.assertThat(state.getManual().getProperties()).containsExactlyEntriesOf(Map.of("key1", "value1"));
                });
            }
        }

        @Test
        void should_send_a_key_under_properties_as_plain() {
            var entity = DictionaryEntity.builder()
                .id("dict-id")
                .name("My Dictionary")
                .key("my-dict")
                .type(DictionaryType.MANUAL)
                .state(Lifecycle.State.STOPPED)
                .properties(Map.of("key1", "value1"))
                .createdAt(new Date())
                .updatedAt(new Date())
                .build();
            givenWritten(entity);

            // manual-dictionary.json is the 4.12.0 shape: `manual.properties` as a key/value object.
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdateDictionaryUseCase).execute(
                    argThat(input ->
                        input
                            .dictionary()
                            .getProperties()
                            .stream()
                            .anyMatch(
                                property ->
                                    "key1".equals(property.getKey()) &&
                                    "value1".equals(property.getValue()) &&
                                    Boolean.FALSE.equals(property.getEncrypted()) &&
                                    property.getEncryptable() == null
                            )
                    )
                );
            }
        }

        @Test
        void should_apply_a_manifest_mixing_plain_and_encrypted_properties() throws Exception {
            var entity = DictionaryEntity.builder()
                .id("dict-id")
                .name("Mixed Dictionary")
                .key("mixed-dict")
                .type(DictionaryType.MANUAL)
                .state(Lifecycle.State.STOPPED)
                .properties(Map.of("url", "https://backend", "apiKey", "cipher"))
                .propertyOptions(Map.of("apiKey", DictionaryPropertyOptions.builder().encrypted(true).build()))
                .createdAt(new Date())
                .updatedAt(new Date())
                .build();
            givenWritten(entity);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("mixed-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdateDictionaryUseCase).execute(
                    argThat(input -> {
                        var properties = input.dictionary().getProperties();
                        var plain = properties
                            .stream()
                            .filter(property -> "url".equals(property.getKey()))
                            .findFirst()
                            .orElseThrow();
                        var encrypted = properties
                            .stream()
                            .filter(property -> "apiKey".equals(property.getKey()))
                            .findFirst()
                            .orElseThrow();
                        return (
                            Boolean.FALSE.equals(plain.getEncrypted()) &&
                            plain.getEncryptable() == null &&
                            "https://backend".equals(plain.getValue()) &&
                            Boolean.TRUE.equals(encrypted.getEncryptable()) &&
                            "my secret API key".equals(encrypted.getValue())
                        );
                    })
                );

                var body = response.readEntity(String.class);
                assertThat(body).doesNotContain("my secret API key").doesNotContain("cipher");

                var state = MAPPER.readValue(body, DictionaryState.class);
                assertThat(state.getManual().getProperties()).containsOnlyKeys("url");
                assertThat(state.getManual().getEncryptedProperties()).containsOnlyKeys("apiKey");
                assertThat(state.getManual().getEncryptedProperties().get("apiKey").getValue()).isEqualTo(ENCRYPTED_VALUE_MASK);
            }
        }

        @Test
        void should_create_or_update_dynamic_dictionary() {
            var entity = DictionaryEntity.builder()
                .id("dyn-dict-id")
                .name("My Dynamic Dictionary")
                .key("my-dynamic-dict")
                .type(DictionaryType.DYNAMIC)
                .state(Lifecycle.State.STOPPED)
                .createdAt(new Date())
                .updatedAt(new Date())
                .build();
            givenWritten(entity);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("dynamic-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdateDictionaryUseCase).execute(any(CreateOrUpdateDictionaryUseCase.Input.class));
            }
        }

        @Test
        void should_create_or_update_a_dictionary_with_only_encrypted_properties() {
            var entity = DictionaryEntity.builder()
                .id("dict-id")
                .name("Encrypted-only Dictionary")
                .key("encrypted-only-dict")
                .type(DictionaryType.MANUAL)
                .state(Lifecycle.State.STOPPED)
                .properties(Map.of("secret-key", "cipher"))
                .propertyOptions(Map.of("secret-key", DictionaryPropertyOptions.builder().encrypted(true).build()))
                .createdAt(new Date())
                .updatedAt(new Date())
                .build();
            givenWritten(entity);

            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("encrypted-only-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                verify(createOrUpdateDictionaryUseCase).execute(
                    argThat(input ->
                        input
                            .dictionary()
                            .getProperties()
                            .stream()
                            .anyMatch(
                                property ->
                                    "secret-key".equals(property.getKey()) &&
                                    Boolean.TRUE.equals(property.getEncryptable()) &&
                                    "my secret API key".equals(property.getValue())
                            )
                    )
                );
            }
        }

        @Test
        void should_return_400_when_a_key_is_declared_in_both_property_maps() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("both-maps-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }

        @Test
        void should_return_400_when_an_encrypted_property_has_no_value() {
            try (
                var response = rootTarget()
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("valueless-encrypted-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(400);
                verifyNoInteractions(createOrUpdateDictionaryUseCase);
            }
        }
    }

    @Nested
    class StoredAnswer {

        private final String dictionaryId = HRIDToUUID.dictionary()
            .context(new ExecutionContext(ORGANIZATION, ENVIRONMENT))
            .hrid("mixed-dict")
            .id();

        @AfterEach
        void tearDown() {
            reset(permissionService);
        }

        @Test
        void should_answer_what_a_get_answers() throws Exception {
            var stored = mixedDictionary("Mixed Dictionary").deployedAt(new Date()).build();
            when(dictionaryAutomationDomainService.findById(any(), eq(dictionaryId))).thenReturn(Optional.of(stored));
            when(createOrUpdateDictionaryUseCase.execute(any())).thenReturn(
                new CreateOrUpdateDictionaryUseCase.Output(mixedDictionary("Answer of the write").build())
            );

            var put = putMixedDictionary(false);
            String get;
            try (var response = rootTarget("mixed-dict").request().accept(MediaType.APPLICATION_JSON_TYPE).get()) {
                assertThat(response.getStatus()).isEqualTo(200);
                get = response.readEntity(String.class);
            }

            assertThat(put.storedState()).isEqualTo("true");
            assertThat(MAPPER.readTree(put.body())).isEqualTo(MAPPER.readTree(get));
            assertThat(MAPPER.readValue(put.body(), DictionaryState.class).getName()).isEqualTo("Mixed Dictionary");
            assertThat(put.body()).doesNotContain("cipher");
        }

        @Test
        void should_answer_its_write_to_a_caller_who_cannot_read_dictionaries() throws Exception {
            when(dictionaryAutomationDomainService.findById(any(), eq(dictionaryId))).thenReturn(
                Optional.of(mixedDictionary("Mixed Dictionary").build())
            );
            when(createOrUpdateDictionaryUseCase.execute(any())).thenReturn(
                new CreateOrUpdateDictionaryUseCase.Output(mixedDictionary("Answer of the write").build())
            );
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_DICTIONARY), eq(ENVIRONMENT), eq(READ))).thenReturn(false);

            var put = putMixedDictionary(false);

            assertThat(MAPPER.readValue(put.body(), DictionaryState.class).getName()).isEqualTo("Answer of the write");
            assertThat(put.storedState()).isNull();
        }

        @Test
        void should_not_mark_a_dry_run_answer_as_the_stored_state() {
            assertThat(putMixedDictionary(true).storedState()).isNull();
        }

        private DictionaryEntity.DictionaryEntityBuilder mixedDictionary(String name) {
            return DictionaryEntity.builder()
                .id(dictionaryId)
                .name(name)
                .key("mixed-dict")
                .type(DictionaryType.MANUAL)
                .state(Lifecycle.State.STOPPED)
                .properties(Map.of("url", "https://backend", "apiKey", "cipher"))
                .propertyOptions(Map.of("apiKey", DictionaryPropertyOptions.builder().encrypted(true).build()));
        }

        private record Answer(String body, String storedState) {}

        private Answer putMixedDictionary(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("mixed-manual-dictionary.json")))
            ) {
                assertThat(response.getStatus()).isEqualTo(200);
                return new Answer(response.readEntity(String.class), response.getHeaderString(AbstractResource.STORED_STATE_HEADER));
            }
        }
    }

    @Nested
    class Authorization {

        private final String dictionaryId = HRIDToUUID.dictionary()
            .context(new ExecutionContext(ORGANIZATION, ENVIRONMENT))
            .hrid("my-dict")
            .id();

        @BeforeEach
        void setUp() {
            var written = DictionaryEntity.builder().id(dictionaryId).key("my-dict").type(DictionaryType.MANUAL).build();
            // Not found before the write, found when the PUT reads it back.
            when(dictionaryAutomationDomainService.findById(any(), any())).thenReturn(Optional.empty(), Optional.of(written));
            when(createOrUpdateDictionaryUseCase.execute(any())).thenReturn(new CreateOrUpdateDictionaryUseCase.Output(written));
        }

        @AfterEach
        void tearDown() {
            reset(permissionService, dictionaryAutomationDomainService);
        }

        @Test
        void should_return_403_when_the_caller_cannot_update_the_existing_dictionary() {
            givenDictionary();
            denyDictionaryPermission(UPDATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdateDictionaryUseCase, never()).execute(any());
        }

        @Test
        void should_return_403_on_dry_run_when_the_caller_cannot_update_the_existing_dictionary() {
            givenDictionary();
            denyDictionaryPermission(UPDATE);

            assertThat(put(true)).isEqualTo(403);
        }

        @Test
        void should_update_the_existing_dictionary_with_update_and_no_create() {
            givenDictionary();
            denyDictionaryPermission(CREATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdateDictionaryUseCase).execute(any());
        }

        @Test
        void should_create_a_new_dictionary_with_create_and_no_update() {
            denyDictionaryPermission(UPDATE);

            assertThat(put(false)).isEqualTo(200);
            verify(createOrUpdateDictionaryUseCase).execute(any());
        }

        @Test
        void should_return_403_when_the_caller_cannot_create_a_new_dictionary() {
            denyDictionaryPermission(CREATE);

            assertThat(put(false)).isEqualTo(403);
            verify(createOrUpdateDictionaryUseCase, never()).execute(any());
        }

        private void givenDictionary() {
            when(dictionaryAutomationDomainService.findById(any(), eq(dictionaryId))).thenReturn(
                Optional.of(DictionaryEntity.builder().id(dictionaryId).build())
            );
        }

        private void denyDictionaryPermission(RolePermissionAction action) {
            when(permissionService.hasPermission(any(), eq(ENVIRONMENT_DICTIONARY), eq(ENVIRONMENT), eq(action))).thenReturn(false);
        }

        private int put(boolean dryRun) {
            try (
                var response = rootTarget()
                    .queryParam("dryRun", dryRun)
                    .request()
                    .accept(MediaType.APPLICATION_JSON_TYPE)
                    .put(Entity.json(readJSON("manual-dictionary.json")))
            ) {
                return response.getStatus();
            }
        }
    }

    /** The use case answers entity, and the PUT reads entity back after the write. */
    private void givenWritten(DictionaryEntity entity) {
        when(createOrUpdateDictionaryUseCase.execute(any())).thenReturn(new CreateOrUpdateDictionaryUseCase.Output(entity));
        when(dictionaryAutomationDomainService.findById(any(), eq(entity.getId()))).thenReturn(Optional.of(entity));
    }
}
