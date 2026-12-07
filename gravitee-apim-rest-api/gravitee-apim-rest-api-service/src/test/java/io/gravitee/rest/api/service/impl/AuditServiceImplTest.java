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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.AuditRepository;
import io.gravitee.repository.management.api.DashboardRepository;
import io.gravitee.repository.management.api.EnvironmentRepository;
import io.gravitee.repository.management.api.GuardrailRepository;
import io.gravitee.repository.management.api.search.AuditCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.Dashboard;
import io.gravitee.repository.management.model.Guardrail;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.audit.AuditEntity;
import io.gravitee.rest.api.model.audit.AuditQuery;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.SecurityContextHelper;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.StreamSupport;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class AuditServiceImplTest {

    @Mock
    private AuditRepository auditRepository;

    @Mock
    private DashboardRepository dashboardRepository;

    @Mock
    private EnvironmentRepository environmentRepository;

    @Mock
    private GuardrailRepository guardrailRepository;

    @Mock
    private UserService userService;

    @Mock
    private PermissionService permissionService;

    @Spy
    private ObjectMapper mapper = new ObjectMapper();

    @InjectMocks
    private AuditServiceImpl auditService;

    @Nested
    class EncryptedPropertyValues {

        private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "DEFAULT");

        @Test
        void should_audit_only_the_fingerprint_of_an_encrypted_property_of_a_v4_api() throws Exception {
            var before = anApi(
                """
                {"definitionVersion":"V4","properties":[{"key":"plain","value":"plain-value","encrypted":false},{"key":"secret","value":"OLD-CIPHER","encrypted":true}]}"""
            );
            var after = anApi(
                """
                {"definitionVersion":"V4","properties":[{"key":"plain","value":"new-plain-value","encrypted":false},{"key":"secret","value":"NEW-CIPHER","encrypted":true}]}"""
            );

            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(before, after));

            assertThat(capturedPatch()).doesNotContain("OLD-CIPHER").doesNotContain("NEW-CIPHER");
            assertThat(auditedDefinition().get("properties")).isEqualTo(
                mapper.readTree(
                    """
                    [{"key":"plain","value":"new-plain-value","encrypted":false},{"key":"secret","value":"<sha256:bc66d34feaf1dd7d7ecd90ba7834e5cb554ba533abff6cb0664c6cec6647ad57>","encrypted":true}]"""
                )
            );
        }

        @Test
        void should_audit_only_the_fingerprint_of_an_encrypted_property_of_a_v2_api() throws Exception {
            var created = anApi(
                """
                {"gravitee":"2.0.0","properties":[{"key":"secret","value":"CIPHER","encrypted":true}]}"""
            );

            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(null, created));

            assertThat(capturedPatch()).doesNotContain("CIPHER");
            assertThat(auditedDefinition().get("properties")).isEqualTo(
                mapper.readTree(
                    """
                    [{"key":"secret","value":"<sha256:e555a71f0ce4ab12bc3de31adda7979c753fa3f9edd36e8cd8929d5bd4b7e906>","encrypted":true}]"""
                )
            );
        }

        @Test
        void should_audit_only_the_fingerprint_of_an_encrypted_property_of_any_other_audited_value() throws Exception {
            var created = Map.of("properties", List.of(Map.of("key", "secret", "value", "CIPHER", "encrypted", true)));

            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(null, created));

            assertThat(capturedPatch())
                .doesNotContain("CIPHER")
                .contains("\"key\":\"secret\"")
                .contains("<sha256:e555a71f0ce4ab12bc3de31adda7979c753fa3f9edd36e8cd8929d5bd4b7e906>");
        }

        @Test
        void should_keep_the_ciphertext_in_the_audited_api() throws Exception {
            var created = anApi(
                """
                {"definitionVersion":"V4","properties":[{"key":"secret","value":"CIPHER","encrypted":true}]}"""
            );

            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(null, created));

            assertThat(created.getDefinition()).contains("CIPHER");
        }

        @Test
        void should_audit_an_api_without_definition() throws Exception {
            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(null, anApi(null)));

            assertThat(capturedPatch()).contains("\"path\":\"/id\"");
        }

        @Test
        void should_leave_out_a_definition_that_cannot_be_parsed() throws Exception {
            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit(null, anApi("not-json{\"value\":\"CIPHER\"")));

            assertThat(capturedPatch()).doesNotContain("\"path\":\"/definition\"").doesNotContain("CIPHER").contains("\"path\":\"/id\"");
        }

        private static Api anApi(String definition) {
            var api = new Api();
            api.setId("api-id");
            api.setDefinition(definition);
            return api;
        }

        private static AuditService.AuditLogData anApiAudit(Object oldValue, Object newValue) {
            return AuditService.AuditLogData.builder()
                .referenceType(Audit.AuditReferenceType.API)
                .referenceId("api-id")
                .event(Api.AuditEvent.API_UPDATED)
                .oldValue(oldValue)
                .newValue(newValue)
                .build();
        }

        private JsonNode auditedDefinition() throws Exception {
            var definitionOperation = StreamSupport.stream(mapper.readTree(capturedPatch()).spliterator(), false)
                .filter(operation -> operation.get("path").asText().equals("/definition"))
                .findFirst()
                .orElseThrow();
            return mapper.readTree(definitionOperation.get("value").textValue());
        }
    }

    @Nested
    class ApplicationRegistrationPayload {

        private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "DEFAULT");

        @Test
        void should_audit_a_created_application_with_its_client_id_only() throws Exception {
            var created = anApplication(registration("my-client-id", "my-secret", "my-token"));

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(null, created));

            assertThat(capturedPatch()).contains("my-client-id").doesNotContain("my-secret").doesNotContain("my-token");
        }

        @Test
        void should_audit_an_updated_application_with_its_client_id_only() throws Exception {
            var before = anApplication(registration("old-client-id", "old-secret", "old-token"));
            var after = anApplication(registration("new-client-id", "new-secret", "new-token"));

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(before, after));

            assertThat(capturedPatch())
                .contains("new-client-id")
                .doesNotContain("new-secret")
                .doesNotContain("new-token")
                .doesNotContain("old-secret")
                .doesNotContain("old-token");
        }

        @Test
        void should_keep_the_registration_payload_of_the_audited_application() throws Exception {
            var created = anApplication(registration("my-client-id", "my-secret", "my-token"));

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(null, created));

            assertThat(created.getMetadata().get(Application.METADATA_REGISTRATION_PAYLOAD)).contains("my-secret", "my-token");
        }

        @Test
        void should_leave_out_a_registration_payload_that_cannot_be_parsed() throws Exception {
            var created = anApplication("not-json{\"client_secret\":\"my-secret\"");

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(null, created));

            assertThat(capturedPatch()).contains("application-id").doesNotContain("my-secret");
        }

        @ParameterizedTest
        @ValueSource(strings = { "[]", "null", "", "\"text\"" })
        void should_leave_out_a_registration_payload_that_is_not_an_object(String payload) throws Exception {
            var created = anApplication(payload);

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(null, created));

            assertThat(capturedPatch()).contains("application-id").doesNotContain("registration_payload");
        }

        @ParameterizedTest
        @NullAndEmptySource
        void should_audit_an_application_without_a_registration_payload(Map<String, String> metadata) throws Exception {
            var created = new Application();
            created.setId("application-id");
            created.setMetadata(metadata);

            auditService.createAuditLog(EXECUTION_CONTEXT, anApplicationAudit(null, created));

            assertThat(capturedPatch()).contains("application-id");
        }

        private static String registration(String clientId, String clientSecret, String accessToken) {
            return """
            {"client_id":"%s","client_secret":"%s","registration_access_token":"%s"}""".formatted(clientId, clientSecret, accessToken);
        }

        private static Application anApplication(String registrationPayload) {
            var application = new Application();
            application.setId("application-id");
            application.setMetadata(Map.of(Application.METADATA_REGISTRATION_PAYLOAD, registrationPayload));
            return application;
        }

        private static AuditService.AuditLogData anApplicationAudit(Object oldValue, Object newValue) {
            return AuditService.AuditLogData.builder()
                .referenceType(Audit.AuditReferenceType.APPLICATION)
                .referenceId("application-id")
                .event(Application.AuditEvent.APPLICATION_UPDATED)
                .oldValue(oldValue)
                .newValue(newValue)
                .build();
        }
    }

    @Nested
    class PrebuiltPatch {

        private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "DEFAULT");
        private static final String PATCH = """
            [{"op":"access","path":"/properties/secret","value":{"value":"<sha256:e555a71f0ce4ab12bc3de31adda7979c753fa3f9edd36e8cd8929d5bd4b7e906>","encrypted":true}}]""";

        @Test
        void should_store_a_given_patch_instead_of_a_diff() throws Exception {
            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit().patch(PATCH).build());

            assertThat(capturedPatch()).isEqualTo(PATCH);
        }

        @Test
        void should_reject_a_given_patch_combined_with_a_new_value() throws Exception {
            var audit = anApiAudit().patch(PATCH).newValue(Map.of("key", "value")).build();

            assertThatThrownBy(() -> auditService.createAuditLog(EXECUTION_CONTEXT, audit)).isInstanceOf(IllegalArgumentException.class);
            verify(auditRepository, never()).create(any());
        }

        @Test
        void should_reject_a_given_patch_combined_with_an_old_value() throws Exception {
            var audit = anApiAudit().patch(PATCH).oldValue(Map.of("key", "value")).build();

            assertThatThrownBy(() -> auditService.createAuditLog(EXECUTION_CONTEXT, audit)).isInstanceOf(IllegalArgumentException.class);
            verify(auditRepository, never()).create(any());
        }

        private static AuditService.AuditLogData.AuditLogDataBuilder anApiAudit() {
            return AuditService.AuditLogData.builder()
                .referenceType(Audit.AuditReferenceType.API)
                .referenceId("api-id")
                .event(Api.AuditEvent.API_ENCRYPTED_PROPERTIES_ACCESSED);
        }
    }

    @Nested
    class AuditUser {

        private static final ExecutionContext EXECUTION_CONTEXT = new ExecutionContext("DEFAULT", "DEFAULT");

        @AfterEach
        void clearSecurityContext() {
            SecurityContextHolder.clearContext();
        }

        @Test
        void should_record_the_given_user_when_no_user_is_authenticated() throws Exception {
            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit().build(), "sync-actor");

            assertThat(capturedAudit().getUser()).isEqualTo("sync-actor");
        }

        @Test
        void should_record_the_authenticated_user_over_the_given_user() throws Exception {
            var authenticatedUser = new UserEntity();
            authenticatedUser.setId("console-user");
            SecurityContextHelper.authenticateAs(authenticatedUser);

            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit().build(), "sync-actor");

            assertThat(capturedAudit().getUser()).isEqualTo("console-user");
        }

        @Test
        void should_record_system_when_no_user_is_given_nor_authenticated() throws Exception {
            auditService.createAuditLog(EXECUTION_CONTEXT, anApiAudit().build());

            assertThat(capturedAudit().getUser()).isEqualTo("system");
        }

        @Test
        void should_record_the_given_user_on_an_api_audit_when_no_user_is_authenticated() throws Exception {
            var auditWithoutReference = AuditService.AuditLogData.builder()
                .event(Api.AuditEvent.API_ENCRYPTED_PROPERTIES_REFRESHED)
                .build();

            auditService.createApiAuditLog(EXECUTION_CONTEXT, auditWithoutReference, "api-id", "sync-actor");

            var audit = capturedAudit();
            assertThat(audit.getReferenceType()).isEqualTo(Audit.AuditReferenceType.API);
            assertThat(audit.getReferenceId()).isEqualTo("api-id");
            assertThat(audit.getUser()).isEqualTo("sync-actor");
        }

        private static AuditService.AuditLogData.AuditLogDataBuilder anApiAudit() {
            return AuditService.AuditLogData.builder()
                .referenceType(Audit.AuditReferenceType.API)
                .referenceId("api-id")
                .event(Api.AuditEvent.API_UPDATED);
        }
    }

    private String capturedPatch() throws TechnicalException {
        return capturedAudit().getPatch();
    }

    private Audit capturedAudit() throws TechnicalException {
        var audit = ArgumentCaptor.forClass(Audit.class);
        verify(auditRepository).create(audit.capture());
        return audit.getValue();
    }

    @Nested
    class AnonymizeData {

        @Test
        void no_path_to_anonymize() throws JsonProcessingException {
            String data = """
                [
                    {
                        "op": "remove",
                        "path": "/clientId"
                    },
                    {
                        "op": "remove",
                        "path": "/clientSecret"
                    },
                    {
                        "op": "add",
                        "path": "/initialAccessToken",
                        "value": "123456"
                    },
                    {
                        "op": "replace",
                        "path": "/initialAccessTokenType",
                        "value": "INITIAL_ACCESS_TOKEN"
                    }
                ]
                """;
            JsonNode diff = mapper.readTree(data);

            auditService.anonymizeData(diff, List.of("/otherPath"));

            assertThat(diff).isEqualTo(mapper.readTree(data));
        }

        @Test
        void one_path_to_anonymize() throws JsonProcessingException {
            String data = """
                [
                    {
                        "op": "remove",
                        "path": "/clientId"
                    },
                    {
                        "op": "remove",
                        "path": "/clientSecret"
                    },
                    {
                        "op": "add",
                        "path": "/initialAccessToken",
                        "value": "123456"
                    },
                    {
                        "op": "replace",
                        "path": "/initialAccessTokenType",
                        "value": "INITIAL_ACCESS_TOKEN"
                    }
                ]
                """;
            JsonNode diff = mapper.readTree(data);

            auditService.anonymizeData(diff, List.of("/initialAccessToken"));

            String anonymizedData = """
                [
                    {
                        "op": "remove",
                        "path": "/clientId"
                    },
                    {
                        "op": "remove",
                        "path": "/clientSecret"
                    },
                    {
                        "op": "add",
                        "path": "/initialAccessToken",
                        "value": "*****"
                    },
                    {
                        "op": "replace",
                        "path": "/initialAccessTokenType",
                        "value": "INITIAL_ACCESS_TOKEN"
                    }
                ]
                """;

            assertThat(diff).isEqualTo(mapper.readTree(anonymizedData));
        }

        @Test
        void one_path_to_anonymize_present_without_value_field() throws JsonProcessingException {
            String data = """
                [
                    {
                        "op": "remove",
                        "path": "/clientId"
                    },
                    {
                        "op": "remove",
                        "path": "/clientSecret"
                    },
                    {
                        "op": "add",
                        "path": "/initialAccessToken",
                        "value": "123456"
                    },
                    {
                        "op": "replace",
                        "path": "/initialAccessTokenType",
                        "value": "INITIAL_ACCESS_TOKEN"
                    }
                ]
                """;
            JsonNode diff = mapper.readTree(data);

            auditService.anonymizeData(diff, List.of("/clientId"));

            assertThat(diff).isEqualTo(mapper.readTree(data));
        }
    }

    @Nested
    class PropertiesFilter {

        private final ExecutionContext executionContext = new ExecutionContext("DEFAULT", "DEFAULT");

        @Test
        void should_pass_properties_to_the_search_criteria() {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(), 0, 0, 0));

            AuditQuery query = new AuditQuery();
            query.setPage(1);
            query.setSize(10);
            query.setProperties(Map.of("ENCRYPTED", "true"));

            auditService.search(executionContext, query);

            ArgumentCaptor<AuditCriteria> criteria = ArgumentCaptor.forClass(AuditCriteria.class);
            verify(auditRepository).search(criteria.capture(), any());
            assertThat(criteria.getValue().getProperties()).containsEntry("ENCRYPTED", "true");
        }

        @Test
        void should_not_set_any_property_criteria_when_none_requested() {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(), 0, 0, 0));

            AuditQuery query = new AuditQuery();
            query.setPage(1);
            query.setSize(10);

            auditService.search(executionContext, query);

            ArgumentCaptor<AuditCriteria> criteria = ArgumentCaptor.forClass(AuditCriteria.class);
            verify(auditRepository).search(criteria.capture(), any());
            assertThat(criteria.getValue().getProperties()).isEmpty();
        }
    }

    @Nested
    class Search {

        private static final String ORG_ID = "org-id";
        private static final String ENV_ID = "env-id";
        private static final String DASHBOARD_ID = "dash-id";
        private static final String DASHBOARD_NAME = "My Dashboard";
        private static final String USER_ID = "user-id";
        private static final String GUARDRAIL_ID = "guardrail-id";
        private static final String GUARDRAIL_NAME = "PII Guardrail";

        private final ExecutionContext executionContext = new ExecutionContext(ORG_ID, ENV_ID);

        @BeforeEach
        void setUp() throws UserNotFoundException {
            when(userService.findById(any(), any())).thenThrow(new UserNotFoundException(USER_ID));
        }

        private Audit dashboardAudit() {
            Audit audit = new Audit();
            audit.setId("audit-id");
            audit.setReferenceType(Audit.AuditReferenceType.DASHBOARD);
            audit.setReferenceId(DASHBOARD_ID);
            audit.setUser(USER_ID);
            audit.setEvent("DASHBOARD_CREATED");
            audit.setPatch("[]");
            return audit;
        }

        private Audit guardrailAudit() {
            Audit audit = new Audit();
            audit.setId("guardrail-audit-id");
            audit.setReferenceType(Audit.AuditReferenceType.ENVIRONMENT);
            audit.setReferenceId(ENV_ID);
            audit.setUser(USER_ID);
            audit.setEvent("GUARDRAIL_DEPLOYED");
            audit.setProperties(Map.of("GUARDRAIL", GUARDRAIL_ID));
            audit.setPatch("[]");
            return audit;
        }

        @Test
        void should_list_every_audit_of_a_page_holding_a_guardrail_audit_with_the_guardrail_name() throws TechnicalException {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(dashboardAudit(), guardrailAudit()), 0, 2, 2));
            when(guardrailRepository.findById(GUARDRAIL_ID)).thenReturn(
                Optional.of(Guardrail.builder().id(GUARDRAIL_ID).name(GUARDRAIL_NAME).build())
            );

            var result = auditSearch();

            SoftAssertions.assertSoftly(softly -> {
                softly
                    .assertThat(result.getContent())
                    .as("audits of the page")
                    .extracting(AuditEntity::getId)
                    .containsExactly("audit-id", "guardrail-audit-id");
                softly
                    .assertThat(result.getMetadata())
                    .as("metadata of the guardrail")
                    .containsEntry("GUARDRAIL:" + GUARDRAIL_ID + ":name", GUARDRAIL_NAME);
            });
        }

        @Test
        void should_fallback_to_guardrail_id_when_guardrail_not_found() throws TechnicalException {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(guardrailAudit()), 0, 1, 1));
            when(guardrailRepository.findById(GUARDRAIL_ID)).thenReturn(Optional.empty());

            var result = auditSearch();

            assertThat(result.getMetadata()).containsEntry("GUARDRAIL:" + GUARDRAIL_ID + ":name", GUARDRAIL_ID);
        }

        @Test
        void should_resolve_dashboard_name_in_metadata() throws TechnicalException {
            Dashboard dashboard = Dashboard.builder().id(DASHBOARD_ID).name(DASHBOARD_NAME).build();
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(dashboardAudit()), 0, 1, 1));
            when(dashboardRepository.findById(DASHBOARD_ID)).thenReturn(Optional.of(dashboard));

            var result = auditSearch();

            assertThat(result.getMetadata()).containsEntry("DASHBOARD:" + DASHBOARD_ID + ":name", DASHBOARD_NAME);
        }

        @Test
        void should_fallback_to_reference_id_when_dashboard_not_found() throws TechnicalException {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(dashboardAudit()), 0, 1, 1));
            when(dashboardRepository.findById(DASHBOARD_ID)).thenReturn(Optional.empty());

            var result = auditSearch();

            assertThat(result.getMetadata()).containsEntry("DASHBOARD:" + DASHBOARD_ID + ":name", DASHBOARD_ID);
        }

        @Test
        void should_fallback_to_reference_id_on_technical_exception() throws TechnicalException {
            when(auditRepository.search(any(), any())).thenReturn(new Page<>(List.of(dashboardAudit()), 0, 1, 1));
            when(dashboardRepository.findById(DASHBOARD_ID)).thenThrow(new TechnicalException("db error"));

            var result = auditSearch();

            assertThat(result.getMetadata()).containsEntry("DASHBOARD:" + DASHBOARD_ID + ":name", DASHBOARD_ID);
        }

        private io.gravitee.common.data.domain.MetadataPage<io.gravitee.rest.api.model.audit.AuditEntity> auditSearch() {
            AuditQuery query = new AuditQuery();
            query.setPage(1);
            query.setSize(10);
            return auditService.search(executionContext, query);
        }
    }
}
