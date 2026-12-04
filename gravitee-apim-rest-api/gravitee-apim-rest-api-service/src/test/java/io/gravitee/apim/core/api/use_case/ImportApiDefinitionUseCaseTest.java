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
package io.gravitee.apim.core.api.use_case;

import static fixtures.core.model.ApiFixtures.aNativeApi;
import static fixtures.core.model.ApiFixtures.aProxyApiV4;
import static io.gravitee.apim.core.utils.EncryptedValueMask.ENCRYPTED_VALUE_MASK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.AuditInfoFixtures;
import fixtures.core.model.MediaFixtures;
import fixtures.core.model.PageFixtures;
import fixtures.core.model.PlanWithFlowsFixtures;
import fixtures.definition.ApiDefinitionFixtures;
import initializers.ImportDefinitionCreateDomainServiceTestInitializer;
import inmemory.ApiCrudServiceInMemory;
import inmemory.InMemoryAlternative;
import io.gravitee.apim.core.api.exception.ApiImportedWithErrorException;
import io.gravitee.apim.core.api.exception.ApiPropertyNotCiphertextException;
import io.gravitee.apim.core.api.exception.MaskedApiPropertyValueException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.NewApiMetadata;
import io.gravitee.apim.core.api.model.import_definition.ApiExport;
import io.gravitee.apim.core.api.model.import_definition.ApiMember;
import io.gravitee.apim.core.api.model.import_definition.ApiMemberRole;
import io.gravitee.apim.core.api.model.import_definition.ImportDefinition;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.documentation.exception.InvalidPageSourceException;
import io.gravitee.apim.core.documentation.model.Page;
import io.gravitee.apim.core.documentation.model.PageSource;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.membership.model.PrimaryOwnerEntity;
import io.gravitee.apim.core.metadata.model.Metadata;
import io.gravitee.apim.core.search.model.IndexableApi;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.ResponseTemplate;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.listener.http.Path;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpoint;
import io.gravitee.definition.model.v4.nativeapi.NativeEndpointGroup;
import io.gravitee.definition.model.v4.nativeapi.NativeEntrypoint;
import io.gravitee.definition.model.v4.nativeapi.NativeListener;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.repository.management.model.Parameter;
import io.gravitee.repository.management.model.ParameterReferenceType;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.settings.ApiPrimaryOwnerMode;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApiAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.ApiDefinitionVersionNotSupportedException;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ImportApiDefinitionUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2024-04-23T11:06:00Z");
    private static final String API_ID = "api-id";
    private static final String API_CROSS_ID = "api-cross-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";
    private static final String USER_EMAIL = "jane.doe@gravitee.io";
    private static final String EXISTING_API_ID = "existing-api-id";
    private static final String ORGANIZATION_ID = "organization-id";
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, USER_ID);
    private static final Set<String> TAGS = Set.of("tag");

    ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();

    ImportApiDefinitionUseCase useCase;
    ImportDefinitionCreateDomainServiceTestInitializer importDefinitionCreateDomainServiceTestInitializer;

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> API_ID);
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @BeforeEach
    void setUp() {
        importDefinitionCreateDomainServiceTestInitializer = new ImportDefinitionCreateDomainServiceTestInitializer(apiCrudService);

        useCase = new ImportApiDefinitionUseCase(apiCrudService, importDefinitionCreateDomainServiceTestInitializer.initialize());

        importDefinitionCreateDomainServiceTestInitializer.parametersQueryService.initWith(
            List.of(
                new Parameter(
                    Key.API_PRIMARY_OWNER_MODE.key(),
                    ENVIRONMENT_ID,
                    ParameterReferenceType.ENVIRONMENT,
                    ApiPrimaryOwnerMode.USER.name()
                ),
                new Parameter(Key.PLAN_SECURITY_APIKEY_ENABLED.key(), ENVIRONMENT_ID, ParameterReferenceType.ENVIRONMENT, "true")
            )
        );
        importDefinitionCreateDomainServiceTestInitializer.userCrudService.initWith(
            List.of(
                BaseUserEntity.builder().id(USER_ID).firstname("Jane").lastname("Doe").email(USER_EMAIL).build(),
                BaseUserEntity.builder().id("NEW-USER-ID").firstname("Jane1").lastname("Doe1").email(USER_EMAIL).build()
            )
        );
    }

    @AfterEach
    void tearDown() {
        Stream.of(
            apiCrudService,
            importDefinitionCreateDomainServiceTestInitializer.auditCrudService,
            importDefinitionCreateDomainServiceTestInitializer.flowCrudService,
            importDefinitionCreateDomainServiceTestInitializer.groupQueryService,
            importDefinitionCreateDomainServiceTestInitializer.membershipCrudService,
            importDefinitionCreateDomainServiceTestInitializer.metadataCrudService,
            importDefinitionCreateDomainServiceTestInitializer.notificationConfigCrudService,
            importDefinitionCreateDomainServiceTestInitializer.pageCrudService,
            importDefinitionCreateDomainServiceTestInitializer.pageRevisionCrudService,
            importDefinitionCreateDomainServiceTestInitializer.parametersQueryService,
            importDefinitionCreateDomainServiceTestInitializer.planCrudService,
            importDefinitionCreateDomainServiceTestInitializer.roleQueryService,
            importDefinitionCreateDomainServiceTestInitializer.userCrudService,
            importDefinitionCreateDomainServiceTestInitializer.workflowCrudService
        ).forEach(InMemoryAlternative::reset);
    }

    @ParameterizedTest(name = "Test for API import with {0} definition version")
    @EnumSource(value = DefinitionVersion.class, names = { "V2" })
    void should_not_allow_import_with_api_definition_version(DefinitionVersion definitionVersion) {
        // Given
        var importDefinition = ImportDefinition.builder()
            .apiExport(ApiExport.builder().definitionVersion(definitionVersion).build())
            .build();

        // When
        var throwable = catchThrowable(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(ApiDefinitionVersionNotSupportedException.class);
    }

    @Test
    void should_not_allow_api_import_if_api_id_exists() {
        // Given
        apiCrudService.initWith(List.of(Api.builder().id(EXISTING_API_ID).build()));
        var importDefinition = ImportDefinition.builder()
            .apiExport(ApiExport.builder().id(EXISTING_API_ID).definitionVersion(DefinitionVersion.V4).build())
            .build();

        // When
        var throwable = catchThrowable(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)));

        // Then
        assertThat(throwable).isInstanceOf(ApiAlreadyExistsException.class);
    }

    @Nested
    class ImportDocumentationOwnership {

        @BeforeEach
        void setUp() {
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenAnswer(invocation -> invocation.getArgument(0));
        }

        @ParameterizedTest
        @CsvSource({ "PROXY,FOLDER", "PROXY,ROOT", "NATIVE,FOLDER", "NATIVE,ROOT" })
        void should_import_child_before_its_batch_parent(ApiType apiType, Page.Type parentType) {
            var parent = page("parent", parentType).toBuilder().referenceId("source-api").build();
            var child = page("child", Page.Type.MARKDOWN).toBuilder().parentId(parent.getId()).build();

            useCase.execute(new ImportApiDefinitionUseCase.Input(definition(apiType, List.of(child, parent)), AUDIT_INFO));

            var pages = importDefinitionCreateDomainServiceTestInitializer.pageCrudService;
            assertThat(pages.storage())
                .hasSize(2)
                .allSatisfy(created -> {
                    assertThat(created.getReferenceType()).isEqualTo(Page.ReferenceType.API);
                    assertThat(created.getReferenceId()).isEqualTo(API_ID);
                });
            assertThat(pages.get(child.getId()).getParentId()).isEqualTo(parent.getId());
        }

        @ParameterizedTest
        @EnumSource(value = ApiType.class, names = { "PROXY", "NATIVE" })
        void should_reject_foreign_parent_before_writing_any_documentation(ApiType apiType) {
            var foreignParent = page("foreign-parent", Page.Type.FOLDER).toBuilder().referenceId("other-api").build();
            var pages = importDefinitionCreateDomainServiceTestInitializer.pageCrudService;
            pages.initWith(List.of(foreignParent));
            var validPage = page("valid-page", Page.Type.MARKDOWN);
            var child = page("child", Page.Type.MARKDOWN).toBuilder().parentId(foreignParent.getId()).build();

            assertThatThrownBy(() ->
                useCase.execute(new ImportApiDefinitionUseCase.Input(definition(apiType, List.of(validPage, child)), AUDIT_INFO))
            ).isInstanceOf(ApiImportedWithErrorException.class);

            assertThat(pages.storage()).containsExactly(foreignParent);
            assertThat(importDefinitionCreateDomainServiceTestInitializer.pageRevisionCrudService.storage()).isEmpty();
            assertThat(apiCrudService.storage()).hasSize(1);
        }

        @ParameterizedTest
        @EnumSource(value = ApiType.class, names = { "PROXY", "NATIVE" })
        void should_reject_parent_missing_from_batch_and_storage(ApiType apiType) {
            var validPage = page("valid-page", Page.Type.MARKDOWN);
            var child = page("child", Page.Type.MARKDOWN).toBuilder().parentId("missing-parent").build();

            assertThatThrownBy(() ->
                useCase.execute(new ImportApiDefinitionUseCase.Input(definition(apiType, List.of(validPage, child)), AUDIT_INFO))
            ).isInstanceOf(ApiImportedWithErrorException.class);

            assertThat(importDefinitionCreateDomainServiceTestInitializer.pageCrudService.storage()).isEmpty();
            assertThat(importDefinitionCreateDomainServiceTestInitializer.pageRevisionCrudService.storage()).isEmpty();
        }

        @ParameterizedTest
        @EnumSource(value = ApiType.class, names = { "PROXY", "NATIVE" })
        void should_not_allow_batch_parent_to_mask_foreign_existing_record(ApiType apiType) {
            var foreignParent = page("parent", Page.Type.FOLDER).toBuilder().referenceId("other-api").build();
            var pages = importDefinitionCreateDomainServiceTestInitializer.pageCrudService;
            pages.initWith(List.of(foreignParent));
            var parent = foreignParent.toBuilder().referenceId(API_ID).build();
            var child = page("child", Page.Type.MARKDOWN).toBuilder().parentId(parent.getId()).build();

            assertThatThrownBy(() ->
                useCase.execute(new ImportApiDefinitionUseCase.Input(definition(apiType, List.of(child, parent)), AUDIT_INFO))
            ).isInstanceOf(ApiImportedWithErrorException.class);

            assertThat(pages.storage()).containsExactly(foreignParent);
            assertThat(importDefinitionCreateDomainServiceTestInitializer.pageRevisionCrudService.storage()).isEmpty();
        }

        private ImportDefinition definition(ApiType apiType, List<Page> pages) {
            var definition = apiType == ApiType.NATIVE ? anApiNativeImportDefinition() : anApiProxyImportDefinition();
            definition.getApiExport().setId(API_ID);
            definition.setPages(pages);
            return definition;
        }

        private Page page(String id, Page.Type type) {
            return PageFixtures.aPage().toBuilder().id(id).name(id).type(type).parentId(null).content("").build();
        }
    }

    @Nested
    class CreateProxyApi {

        @BeforeEach
        void setUp() {
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenAnswer(invocation -> invocation.getArgument(0));
        }

        @Test
        void should_create_a_new_api_resolving_and_auto_creating_groups_by_name() {
            importDefinitionCreateDomainServiceTestInitializer.groupQueryService.initWith(
                List.of(
                    fixtures.core.model.GroupFixtures.aGroup("developers-id")
                        .toBuilder()
                        .name("Developers")
                        .environmentId(ENVIRONMENT_ID)
                        .build()
                )
            );

            var importDefinition = anApiProxyImportDefinition();
            final String customId = "a-custom-id";
            importDefinition.getApiExport().setId(customId);
            importDefinition.getApiExport().setGroups(Set.of("Developers", "Helios"));

            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            var createdApi = apiCrudService.get(customId);
            assertThat(createdApi.getGroups()).hasSize(2).contains("developers-id");
            assertThat(
                importDefinitionCreateDomainServiceTestInitializer.groupQueryService.findByNames(ENVIRONMENT_ID, Set.of("Helios"))
            ).hasSize(1);
        }

        @Test
        void should_reject_an_encrypted_property_whose_value_is_not_ciphertext() throws GeneralSecurityException {
            when(importDefinitionCreateDomainServiceTestInitializer.dataEncryptor.decrypt("not-a-ciphertext")).thenThrow(
                new GeneralSecurityException("bad padding")
            );
            var importDefinition = anApiProxyImportDefinition();
            importDefinition.getApiExport().setProperties(List.of(new Property("unknown", "not-a-ciphertext", true, false)));

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)));

            assertThat(throwable).isInstanceOf(ApiPropertyNotCiphertextException.class);
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_reject_the_mask_of_an_encrypted_property_as_a_new_api_has_no_stored_value() {
            var importDefinition = anApiProxyImportDefinition();
            importDefinition.getApiExport().setProperties(List.of(new Property("pw", ENCRYPTED_VALUE_MASK, true, false)));

            var throwable = catchThrowable(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)));

            assertThat(throwable).isInstanceOf(MaskedApiPropertyValueException.class);
            assertThat(apiCrudService.storage()).isEmpty();
        }

        @Test
        void should_not_create_missing_groups_when_api_validation_fails() {
            // Given: mock validation to throw an exception
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenThrow(new ValidationDomainException("Invalid listener configuration"));

            var importDefinition = anApiProxyImportDefinition();
            importDefinition.getApiExport().setGroups(Set.of("NewGroup1", "NewGroup2"));

            // When: import fails due to validation
            var throwable = catchThrowable(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)));

            // Then: validation error is thrown
            assertThat(throwable).isInstanceOf(ValidationDomainException.class);

            // And: no groups were created (deferred group resolution prevents orphaned groups)
            assertThat(
                importDefinitionCreateDomainServiceTestInitializer.groupQueryService.findByNames(
                    ENVIRONMENT_ID,
                    Set.of("NewGroup1", "NewGroup2")
                )
            ).isEmpty();
        }

        @Test
        void should_preserve_validation_added_groups_when_import_has_no_groups() {
            // Given: validation adds default groups (e.g., API_CREATE groups, primary-owner group)
            var validationAddedGroupId = "default-api-create-group-id";
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenAnswer(invocation -> {
                var api = (io.gravitee.apim.core.api.model.Api) invocation.getArgument(0);
                return api.toBuilder().groups(Set.of(validationAddedGroupId)).build();
            });

            var importDefinition = anApiProxyImportDefinition();
            final String customId = "api-no-groups";
            importDefinition.getApiExport().setId(customId);
            importDefinition.getApiExport().setGroups(null); // No groups in import

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then: validation-added groups are preserved
            var createdApi = apiCrudService.get(customId);
            assertThat(createdApi.getGroups()).containsExactly(validationAddedGroupId);
        }

        @Test
        void should_merge_imported_groups_with_validation_added_groups() {
            // Given: existing group to resolve + validation adds a default group
            var validationAddedGroupId = "primary-owner-group-id";
            importDefinitionCreateDomainServiceTestInitializer.groupQueryService.initWith(
                List.of(
                    fixtures.core.model.GroupFixtures.aGroup("developers-id")
                        .toBuilder()
                        .name("Developers")
                        .environmentId(ENVIRONMENT_ID)
                        .build()
                )
            );
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenAnswer(invocation -> {
                var api = (io.gravitee.apim.core.api.model.Api) invocation.getArgument(0);
                // Validation adds primary-owner group (simulating GROUP type primary owner)
                return api.toBuilder().groups(Set.of(validationAddedGroupId)).build();
            });

            var importDefinition = anApiProxyImportDefinition();
            final String customId = "api-with-merged-groups";
            importDefinition.getApiExport().setId(customId);
            importDefinition.getApiExport().setGroups(Set.of("Developers")); // Import specifies groups

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then: both validation-added and resolved import groups are present
            var createdApi = apiCrudService.get(customId);
            assertThat(createdApi.getGroups()).hasSize(2).contains(validationAddedGroupId, "developers-id");
        }

        @Test
        void should_create_a_new_api_without_sub_entities_with_user_defined_id() {
            // Given
            var importDefinition = anApiProxyImportDefinition();
            // Setting a user defined ID to have the same behavior as legacy import. Might be challenged
            final String customId = "a-custom-id";
            importDefinition.getApiExport().setId(customId);

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expected = expectedProxyApi();
            expected.setId(customId);
            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(customId);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_default_alerts_for_the_imported_api() {
            var importDefinition = anApiProxyImportDefinition();
            importDefinition.getApiExport().setId("a-custom-id");

            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            assertThat(importDefinitionCreateDomainServiceTestInitializer.apiDefaultAlertsDomainService.storage()).containsExactly(
                "a-custom-id"
            );
        }

        @Test
        void should_create_a_new_api_with_primary_owner_as_in_definition() {
            var importDefinition = anApiProxyImportDefinition();
            final String customId = "a-custom-id";
            importDefinition.getApiExport().setId(customId);

            io.gravitee.apim.core.membership.model.PrimaryOwnerEntity primaryOwner = PrimaryOwnerEntity.builder()
                .id(USER_ID)
                .type(PrimaryOwnerEntity.Type.USER)
                .email(USER_EMAIL)
                .displayName("Jane Doe")
                .build();
            importDefinition.getApiExport().setPrimaryOwner(primaryOwner);
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            var expected = expectedProxyApi();
            expected.setId(customId);
            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(customId);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_with_primary_owner_as_importing_user_if_user_doesnt_exist() {
            var importDefinition = anApiProxyImportDefinition();
            final String customId = "a-custom-id";
            importDefinition.getApiExport().setId(customId);

            io.gravitee.apim.core.membership.model.PrimaryOwnerEntity primaryOwner = PrimaryOwnerEntity.builder()
                .id("NEW-USER-ID2")
                .type(PrimaryOwnerEntity.Type.USER)
                .email(USER_EMAIL)
                .displayName("Jane2 Doe2")
                .build();
            importDefinition.getApiExport().setPrimaryOwner(primaryOwner);
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            var expected = expectedProxyApi();
            expected.setId(customId);
            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(customId);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_mark_the_creation_audit_when_the_definition_declares_an_encrypted_property() {
            var definition = anApiProxyImportDefinition();
            var importDefinition = definition
                .toBuilder()
                .apiExport(
                    definition
                        .getApiExport()
                        .toBuilder()
                        .properties(List.of(Property.builder().key("secret").value("ciphertext").encrypted(true).build()))
                        .build()
                )
                .build();

            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            assertThat(importDefinitionCreateDomainServiceTestInitializer.auditCrudService.storage())
                .filteredOn(audit -> audit.getEvent().equals("API_CREATED"))
                .singleElement()
                .satisfies(audit -> assertThat(audit.getProperties()).containsEntry("ENCRYPTED", "true"));
        }

        @Test
        void should_create_a_new_api_without_sub_entities() {
            // Given
            var importDefinition = anApiProxyImportDefinition();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expected = expectedProxyApi();
            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(API_ID);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_with_metadata() {
            // Given
            importDefinitionCreateDomainServiceTestInitializer.metadataCrudService.initWith(
                List.of(
                    Metadata.builder()
                        .key("support-email-key")
                        .format(Metadata.MetadataFormat.MAIL)
                        .name("metadata-name")
                        .value("metadata-value")
                        .referenceId(API_ID)
                        .referenceType(Metadata.ReferenceType.API)
                        .build()
                )
            );
            var metadataToCreate = NewApiMetadata.builder()
                .format(Metadata.MetadataFormat.BOOLEAN)
                .key("metadata-boolean")
                .name("metadata-boolean")
                .value("false")
                .build();
            var metadataToUpdate = NewApiMetadata.builder()
                .format(Metadata.MetadataFormat.MAIL)
                .key("support-email-key")
                .name("metadata-name-updated")
                .value("metadata-value-updated")
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().metadata(Set.of(metadataToCreate, metadataToUpdate)).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedProxyApi();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);
                var apiMetadataCreated = importDefinitionCreateDomainServiceTestInitializer.metadataCrudService
                    .storage()
                    .stream()
                    .filter(metadata -> metadata.getReferenceId().equals(API_ID))
                    .collect(Collectors.toSet());
                soft
                    .assertThat(apiMetadataCreated)
                    .extracting(Metadata::getKey, Metadata::getFormat, Metadata::getName, Metadata::getValue)
                    .contains(
                        tuple(
                            metadataToCreate.getKey(),
                            metadataToCreate.getFormat(),
                            metadataToCreate.getName(),
                            metadataToCreate.getValue()
                        ),
                        tuple(
                            metadataToUpdate.getKey(),
                            metadataToUpdate.getFormat(),
                            metadataToUpdate.getName(),
                            metadataToUpdate.getValue()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_with_a_plan() {
            // Given
            var plan = PlanWithFlowsFixtures.aPlanWithFlows()
                .toBuilder()
                .referenceId(API_ID)
                .environmentId(ENVIRONMENT_ID)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .planDefinitionHttpV4(PlanWithFlowsFixtures.aPlanWithFlows().getPlanDefinitionHttpV4().toBuilder().tags(TAGS).build())
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().plans(Set.of(plan)).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            SoftAssertions.assertSoftly(soft -> {
                var expectedApi = expectedProxyApi();
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);

                var createdPlans = importDefinitionCreateDomainServiceTestInitializer.planCrudService
                    .storage()
                    .stream()
                    .filter(p -> p.getReferenceId().equals(API_ID))
                    .collect(Collectors.toSet());
                var expectedPlan = plan
                    .toBuilder()
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .needRedeployAt(Date.from(INSTANT_NOW))
                    .apiType(ApiType.PROXY)
                    .build();
                soft.assertThat(createdPlans).containsExactly(expectedPlan);
            });
        }

        @Test
        void should_create_a_new_api_with_a_page() {
            // Given
            var page = PageFixtures.aPage().toBuilder().referenceId(null).build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();
            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            SoftAssertions.assertSoftly(soft -> {
                var expectedApi = expectedProxyApi();
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);

                var createPages = importDefinitionCreateDomainServiceTestInitializer.pageCrudService
                    .storage()
                    .stream()
                    .filter(p -> p.getReferenceId().equals(API_ID))
                    .collect(Collectors.toSet());
                var expectedPage = page
                    .toBuilder()
                    .referenceId(API_ID)
                    .crossId(API_ID)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .build();
                soft.assertThat(createPages).containsExactly(expectedPage);
            });
        }

        @ParameterizedTest
        @NullSource
        @EmptySource
        void should_throw_an_error_when_name_is_not_valid(String name) {
            var page = PageFixtures.aPage().toBuilder().name(name).referenceId(null).build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Page name must not be null or empty");
        }

        @Test
        void should_throw_error_if_markdown_content_is_unsafe() {
            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.MARKDOWN)
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage(
                    "API imported with error:\n" + "- (Pages) The page content does not follow security policy: [Tag not allowed: script]"
                );
        }

        @Test
        void should_reject_a_page_source_whose_secret_the_export_masked() {
            var page = PageFixtures.aPage()
                .toBuilder()
                .referenceId(null)
                .source(PageSource.builder().type("github-fetcher").configuration("{\"token\":\"********\"}").build())
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(InvalidPageSourceException.class)
                .hasMessage(
                    "The source configuration field token of page \"parent\" still holds the masked placeholder: provide its actual value."
                );
            assertThat(apiCrudService.storage()).isEmpty();
            assertThat(importDefinitionCreateDomainServiceTestInitializer.planCrudService.storage()).isEmpty();
            assertThat(importDefinitionCreateDomainServiceTestInitializer.pageCrudService.storage()).isEmpty();
        }

        @Test
        void should_throw_error_if_swagger_content_is_unsafe() {
            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.SWAGGER)
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Invalid Open Api content Malformed descriptor");
        }

        @Test
        void should_throw_error_if_parent_is_not_a_folder() {
            var parentId = "parent-id";

            var page = PageFixtures.aPage()
                .toBuilder()
                .name("new name")
                .content("")
                .parentId(parentId)
                .type(Page.Type.MARKDOWN)
                .referenceId(API_ID)
                .referenceType(Page.ReferenceType.API)
                .build();
            var importDefinition = anApiProxyImportDefinition()
                .toBuilder()
                .pages(List.of(page, Page.builder().id(parentId).type(Page.Type.MARKDOWN).name("page name").build()))
                .build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Page parent must be a FOLDER.");
        }

        @Test
        void should_throw_error_when_name_is_not_unique() {
            importDefinitionCreateDomainServiceTestInitializer.pageQueryService.initWith(
                List.of(
                    Page.builder()
                        .name("page name")
                        .type(Page.Type.MARKDOWN)
                        .referenceId("api-id")
                        .referenceType(Page.ReferenceType.API)
                        .build()
                )
            );

            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.SWAGGER)
                .build();
            var importDefinition = anApiProxyImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO))).isInstanceOf(
                ValidationDomainException.class
            );
        }

        @Test
        void should_create_a_new_api_with_a_media() {
            // Given
            var mediaList = List.of(MediaFixtures.aMedia());
            var importDefinition = anApiProxyImportDefinition().toBuilder().apiMedia(mediaList).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedProxyApi();
            assertThat(apiCrudService.storage()).contains(expectedApi);
            verify(importDefinitionCreateDomainServiceTestInitializer.apiImportDomainService, times(1)).createMedias(
                mediaList,
                API_ID,
                new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)
            );
        }

        @Test
        void should_create_a_new_api_with_a_member() {
            // Given
            var members = Set.of(
                ApiMember.builder()
                    .displayName("member")
                    .id("member-id")
                    .roles(List.of(ApiMemberRole.builder().name("role").scope(RoleScope.API).build()))
                    .build()
            );
            var importDefinition = anApiProxyImportDefinition().toBuilder().members(members).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedProxyApi();
            assertThat(apiCrudService.storage()).contains(expectedApi);
            verify(importDefinitionCreateDomainServiceTestInitializer.apiImportDomainService, times(1)).createMembers(members, API_ID);
        }
    }

    @Nested
    class CreateNativeApi {

        @BeforeEach
        void setUp() {
            when(
                importDefinitionCreateDomainServiceTestInitializer.validateApiDomainService.validateAndSanitizeForCreation(
                    any(),
                    any(),
                    any(),
                    any()
                )
            ).thenAnswer(invocation -> invocation.getArgument(0));
        }

        @Test
        void should_create_a_new_api_without_sub_entities_with_user_defined_id() {
            // Given
            var importDefinition = anApiNativeImportDefinition();
            // Setting a user defined ID to have the same behavior as legacy import. Might be challenged
            final String customId = "a-custom-id";
            importDefinition.getApiExport().setId(customId);

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expected = expectedNativeApi();
            expected.setId(customId);
            expected.getApiDefinitionNativeV4().setId(customId);

            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(customId);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_without_sub_entities() {
            // Given
            var importDefinition = anApiNativeImportDefinition();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expected = expectedNativeApi();
            SoftAssertions.assertSoftly(soft -> {
                var createdApi = apiCrudService.get(API_ID);
                soft.assertThat(createdApi).isEqualTo(expected);
                soft.assertThat(createdApi.getCreatedAt()).isNotNull();
                soft.assertThat(createdApi.getUpdatedAt()).isNotNull();

                soft
                    .assertThat(importDefinitionCreateDomainServiceTestInitializer.indexer.storage())
                    .containsExactly(
                        new IndexableApi(
                            expected,
                            new PrimaryOwnerEntity(USER_ID, USER_EMAIL, "Jane Doe", PrimaryOwnerEntity.Type.USER),
                            Map.ofEntries(Map.entry("email-support", USER_EMAIL)),
                            Collections.emptySet()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_with_metadata() {
            // Given
            importDefinitionCreateDomainServiceTestInitializer.metadataCrudService.initWith(
                List.of(
                    Metadata.builder()
                        .key("support-email-key")
                        .format(Metadata.MetadataFormat.MAIL)
                        .name("metadata-name")
                        .value("metadata-value")
                        .referenceId(API_ID)
                        .referenceType(Metadata.ReferenceType.API)
                        .build()
                )
            );
            var metadataToCreate = NewApiMetadata.builder()
                .format(Metadata.MetadataFormat.BOOLEAN)
                .key("metadata-boolean")
                .name("metadata-boolean")
                .value("false")
                .build();
            var metadataToUpdate = NewApiMetadata.builder()
                .format(Metadata.MetadataFormat.MAIL)
                .key("support-email-key")
                .name("metadata-name-updated")
                .value("metadata-value-updated")
                .build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().metadata(Set.of(metadataToCreate, metadataToUpdate)).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedNativeApi();
            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);
                var apiMetadataCreated = importDefinitionCreateDomainServiceTestInitializer.metadataCrudService
                    .storage()
                    .stream()
                    .filter(metadata -> metadata.getReferenceId().equals(API_ID))
                    .collect(Collectors.toSet());
                soft
                    .assertThat(apiMetadataCreated)
                    .extracting(Metadata::getKey, Metadata::getFormat, Metadata::getName, Metadata::getValue)
                    .contains(
                        tuple(
                            metadataToCreate.getKey(),
                            metadataToCreate.getFormat(),
                            metadataToCreate.getName(),
                            metadataToCreate.getValue()
                        ),
                        tuple(
                            metadataToUpdate.getKey(),
                            metadataToUpdate.getFormat(),
                            metadataToUpdate.getName(),
                            metadataToUpdate.getValue()
                        )
                    );
            });
        }

        @Test
        void should_create_a_new_api_with_a_plan() {
            // Given
            var plan = PlanWithFlowsFixtures.aNativePlanWithFlows()
                .toBuilder()
                .referenceId(API_ID)
                .referenceType(GenericPlanEntity.ReferenceType.API)
                .environmentId(ENVIRONMENT_ID)
                .definitionVersion(PlanWithFlowsFixtures.aNativePlanWithFlows().getDefinitionVersion())
                .planDefinitionNativeV4(
                    PlanWithFlowsFixtures.aNativePlanWithFlows().getPlanDefinitionNativeV4().toBuilder().tags(TAGS).build()
                )
                .build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().plans(Set.of(plan)).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            SoftAssertions.assertSoftly(soft -> {
                var expectedApi = expectedNativeApi();
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);

                var createdPlans = importDefinitionCreateDomainServiceTestInitializer.planCrudService
                    .storage()
                    .stream()
                    .filter(p -> p.getApiId().equals(API_ID))
                    .collect(Collectors.toSet());
                var expectedPlan = plan
                    .toBuilder()
                    .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
                    .needRedeployAt(Date.from(INSTANT_NOW))
                    .apiType(ApiType.NATIVE)
                    .build();
                soft.assertThat(createdPlans).containsExactly(expectedPlan);
            });
        }

        @Test
        void should_create_a_new_api_with_a_page() {
            // Given
            var page = PageFixtures.aPage().toBuilder().referenceId(null).crossId(API_CROSS_ID).build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().pages(List.of(page)).build();
            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            SoftAssertions.assertSoftly(soft -> {
                var expectedApi = expectedNativeApi();
                soft.assertThat(apiCrudService.storage()).contains(expectedApi);

                var createPages = importDefinitionCreateDomainServiceTestInitializer.pageCrudService
                    .storage()
                    .stream()
                    .filter(p -> p.getReferenceId().equals(API_ID))
                    .collect(Collectors.toSet());
                var expectedPage = page
                    .toBuilder()
                    .referenceId(API_ID)
                    .crossId(API_CROSS_ID)
                    .createdAt(Date.from(INSTANT_NOW))
                    .updatedAt(Date.from(INSTANT_NOW))
                    .build();
                soft.assertThat(createPages).containsExactly(expectedPage);
            });
        }

        @ParameterizedTest
        @NullSource
        @EmptySource
        void should_throw_an_error_when_name_is_not_valid(String name) {
            var page = PageFixtures.aPage().toBuilder().name(name).referenceId(null).build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Page name must not be null or empty");
        }

        @Test
        void should_throw_error_if_markdown_content_is_unsafe() {
            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.MARKDOWN)
                .build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage(
                    "API imported with error:\n" + "- (Pages) The page content does not follow security policy: [Tag not allowed: script]"
                );
        }

        @Test
        void should_throw_error_if_swagger_content_is_unsafe() {
            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.SWAGGER)
                .build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Invalid Open Api content Malformed descriptor");
        }

        @Test
        void should_throw_error_if_parent_is_not_a_folder() {
            var parentId = "parent-id";

            var page = PageFixtures.aPage()
                .toBuilder()
                .name("new name")
                .content("")
                .parentId(parentId)
                .type(Page.Type.MARKDOWN)
                .referenceId(API_ID)
                .referenceType(Page.ReferenceType.API)
                .build();
            var importDefinition = anApiNativeImportDefinition()
                .toBuilder()
                .pages(List.of(page, Page.builder().id(parentId).type(Page.Type.MARKDOWN).name("page name").build()))
                .build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO)))
                .isInstanceOf(ApiImportedWithErrorException.class)
                .hasMessage("API imported with error:\n" + "- (Pages) Page parent must be a FOLDER.");
        }

        @Test
        void should_throw_error_when_name_is_not_unique() {
            importDefinitionCreateDomainServiceTestInitializer.pageQueryService.initWith(
                List.of(
                    Page.builder()
                        .name("page name")
                        .type(Page.Type.MARKDOWN)
                        .referenceId("api-id")
                        .referenceType(Page.ReferenceType.API)
                        .build()
                )
            );

            var page = PageFixtures.aPage()
                .toBuilder()
                .name("page name")
                .content(getNotSafe())
                .referenceId(null)
                .type(Page.Type.SWAGGER)
                .build();
            var importDefinition = anApiNativeImportDefinition().toBuilder().pages(List.of(page)).build();

            assertThatThrownBy(() -> useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO))).isInstanceOf(
                ValidationDomainException.class
            );
        }

        @Test
        void should_create_a_new_api_with_a_media() {
            // Given
            var mediaList = List.of(MediaFixtures.aMedia());
            var importDefinition = anApiNativeImportDefinition().toBuilder().apiMedia(mediaList).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedNativeApi();
            assertThat(apiCrudService.storage()).contains(expectedApi);
            verify(importDefinitionCreateDomainServiceTestInitializer.apiImportDomainService, times(1)).createMedias(
                mediaList,
                API_ID,
                new ExecutionContext(ORGANIZATION_ID, ENVIRONMENT_ID)
            );
        }

        @Test
        void should_create_a_new_api_with_a_member() {
            // Given
            var members = Set.of(
                ApiMember.builder()
                    .displayName("member")
                    .id("member-id")
                    .roles(List.of(ApiMemberRole.builder().name("role").scope(RoleScope.API).build()))
                    .build()
            );
            var importDefinition = anApiNativeImportDefinition().toBuilder().members(members).build();

            // When
            useCase.execute(new ImportApiDefinitionUseCase.Input(importDefinition, AUDIT_INFO));

            // Then
            var expectedApi = expectedNativeApi();
            assertThat(apiCrudService.storage()).contains(expectedApi);
            verify(importDefinitionCreateDomainServiceTestInitializer.apiImportDomainService, times(1)).createMembers(members, API_ID);
        }
    }

    private static ImportDefinition anApiProxyImportDefinition() {
        return ImportDefinition.builder().apiExport(anApiProxyExport()).build();
    }

    private static ApiExport anApiProxyExport() {
        return ApiExport.builder()
            .id(null)
            .apiVersion("1.0.0")
            .analytics(Analytics.builder().enabled(false).build())
            .allowedInApiProducts(true)
            .background(null)
            .categories(null)
            .crossId(API_CROSS_ID)
            .description("My Api description")
            .definitionVersion(DefinitionVersion.V4)
            .disableMembershipNotifications(false)
            .endpointGroups(anEndpointGroup())
            .groups(null)
            .labels(List.of("label-1"))
            .listeners(List.of(HttpListener.builder().paths(List.of(new Path())).build()))
            .name("My Api")
            .originContext(new OriginContext.Management())
            .picture(null)
            .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
            .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
            .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
            .tags(TAGS)
            .type(ApiType.PROXY)
            .flowExecution(new FlowExecution())
            .build();
    }

    private Api expectedProxyApi() {
        return aProxyApiV4()
            .toBuilder()
            .apiDefinitionHttpV4(
                ApiDefinitionFixtures.anApiV4()
                    .toBuilder()
                    .analytics(Analytics.builder().enabled(false).build())
                    .apiVersion("1.0.0")
                    .endpointGroups(anEndpointGroup())
                    .id(API_ID)
                    .name("My Api")
                    .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
                    .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
                    .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
                    .tags(Set.of("tag"))
                    .flowExecution(new FlowExecution())
                    .allowedInApiProducts(true)
                    .build()
            )
            .apiLifecycleState(Api.ApiLifecycleState.CREATED)
            .background(null)
            .categories(null)
            .crossId(API_CROSS_ID)
            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .deployedAt(null)
            .description("My Api description")
            .disableMembershipNotifications(false)
            .environmentId(ENVIRONMENT_ID)
            .groups(null)
            .id(API_ID)
            .labels(List.of("label-1"))
            .lifecycleState(Api.LifecycleState.STOPPED)
            .originContext(new OriginContext.Management())
            .picture(null)
            .type(ApiType.PROXY)
            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .visibility(Api.Visibility.PRIVATE)
            .build();
    }

    private static List<EndpointGroup> anEndpointGroup() {
        return List.of(
            EndpointGroup.builder()
                .name("default-group")
                .type("http-proxy")
                .sharedConfiguration("{}")
                .endpoints(
                    List.of(
                        Endpoint.builder()
                            .name("default-endpoint")
                            .type("http-proxy")
                            .inheritConfiguration(true)
                            .configuration("{\"target\":\"https://api.gravitee.io/echo\"}")
                            .build()
                    )
                )
                .build()
        );
    }

    private static ImportDefinition anApiNativeImportDefinition() {
        return ImportDefinition.builder().apiExport(anApiNativeExport()).build();
    }

    private static ApiExport anApiNativeExport() {
        return ApiExport.builder()
            .id(null)
            .apiVersion("1.0.0")
            .analytics(Analytics.builder().enabled(false).build())
            .background(null)
            .categories(null)
            .crossId(API_CROSS_ID)
            .description("My Api description")
            .definitionVersion(DefinitionVersion.V4)
            .disableMembershipNotifications(false)
            .endpointGroups(aNativeEndpointGroup())
            .listeners(aNativeListener())
            .groups(null)
            .labels(List.of("label-1"))
            .name("My Api")
            .originContext(new OriginContext.Management())
            .picture(null)
            .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
            .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
            .responseTemplates(Map.of("DEFAULT", Map.of("*.*", ResponseTemplate.builder().statusCode(200).build())))
            .tags(TAGS)
            .type(ApiType.NATIVE)
            .build();
    }

    private Api expectedNativeApi() {
        return aNativeApi()
            .toBuilder()
            .apiDefinitionNativeV4(
                ApiDefinitionFixtures.aNativeApiV4()
                    .toBuilder()
                    .apiVersion("1.0.0")
                    .endpointGroups(aNativeEndpointGroup())
                    .listeners(aNativeListener())
                    .id(API_ID)
                    .name("My Api")
                    .properties(List.of(Property.builder().key("prop-key").value("prop-value").build()))
                    .resources(List.of(Resource.builder().name("resource-name").type("resource-type").enabled(true).build()))
                    .tags(Set.of("tag"))
                    .build()
            )
            .apiLifecycleState(Api.ApiLifecycleState.CREATED)
            .background(null)
            .categories(null)
            .crossId(API_CROSS_ID)
            .createdAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .deployedAt(null)
            .description("My Api description")
            .disableMembershipNotifications(false)
            .environmentId(ENVIRONMENT_ID)
            .groups(null)
            .id(API_ID)
            .labels(List.of("label-1"))
            .lifecycleState(Api.LifecycleState.STOPPED)
            .originContext(new OriginContext.Management())
            .picture(null)
            .type(ApiType.NATIVE)
            .updatedAt(INSTANT_NOW.atZone(ZoneId.systemDefault()))
            .visibility(Api.Visibility.PRIVATE)
            .build();
    }

    private static List<NativeEndpointGroup> aNativeEndpointGroup() {
        return List.of(
            NativeEndpointGroup.builder()
                .name("Kafka")
                .type("kafka")
                .sharedConfiguration("{}")
                .endpoints(
                    List.of(
                        NativeEndpoint.builder()
                            .name("default-endpoint")
                            .type("http-proxy")
                            .inheritConfiguration(true)
                            .configuration("{\"target\":\"https://api.gravitee.io/echo\"}")
                            .build()
                    )
                )
                .build()
        );
    }

    private static List<NativeListener> aNativeListener() {
        return List.of(
            KafkaListener.builder()
                .host("127.0.0.1")
                .port(9092)
                .entrypoints(List.of(NativeEntrypoint.builder().type("kafka").configuration("{}").build()))
                .build()
        );
    }

    private String getNotSafe() {
        String html = "";
        html += "<script src=\"/external.jpg\" />";
        html += "<div onClick=\"alert('test');\" style=\"margin: auto\">onclick alert<div>";

        return html;
    }
}
