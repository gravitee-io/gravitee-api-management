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
package io.gravitee.apim.core.application;

import static io.gravitee.apim.core.member.model.SystemRole.PRIMARY_OWNER;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import fixtures.core.model.AuditInfoFixtures;
import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationMetadataCrudServiceInMemory;
import inmemory.ApplicationMetadataQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.ClientCertificateCrudServiceInMemory;
import inmemory.GroupQueryServiceInMemory;
import inmemory.ImportApplicationCRDDomainServiceInMemory;
import inmemory.RoleQueryServiceInMemory;
import inmemory.UserDomainServiceInMemory;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationCRDDomainService;
import io.gravitee.apim.core.application.model.crd.ApplicationCRDSpec;
import io.gravitee.apim.core.application.model.crd.ApplicationMetadataCRD;
import io.gravitee.apim.core.application.use_case.ImportApplicationCRDUseCase;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.model.crd.MemberCRD;
import io.gravitee.apim.core.membership.model.Role;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.core.user.model.IdpSource;
<<<<<<< HEAD
=======
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationImagesDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationMetadataDomainServiceImpl;
>>>>>>> 4162c12 (fix(automation): refuse in the dry run the app settings and metadata the import refuses (GKO-3518))
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationSettingsDomainServiceImpl;
import io.gravitee.apim.infra.domain_service.application_certificates.ClientCertificateValidationDomainServiceImpl;
import io.gravitee.common.utils.TimeProvider;
import io.gravitee.definition.model.Origin;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.rest.api.model.ApplicationMetadataEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApplicationClientIdException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import io.gravitee.rest.api.service.impl.configuration.application.ApplicationTypeServiceImpl;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SequencedSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * @author Kamiel Ahmadpour (kamiel.ahmadpour at graviteesource.com)
 * @author GraviteeSource Team
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ImportApplicationCRDUseCaseTest {

    private static final Instant INSTANT_NOW = Instant.parse("2023-10-22T10:15:30Z");
    private static final String ORGANIZATION_ID = "organization-id";
    private static final String ENVIRONMENT_ID = "environment-id";
    private static final String USER_ID = "user-id";
    private static final String ACTOR_USER_ID = "actor-user-id";
    private static final String APP_ID = UuidString.generateRandom();
    private static final String APP_NAME = "test_app";
    private static final String APP_DESCRIPTION = "test_app_description";
    private static final String APP_TYPE = "Linux";
    private static final String TEST_METADATA_NAME = "test_metadata";
    private static final String TEST_METADATA_DEFAULT_VALUE = "test_metadata_default_value";
    private static final String TEST_METADATA_VALUE = "test_metadata_value";
    private static final Date NOW = new Date();
    private static final AuditInfo AUDIT_INFO = AuditInfoFixtures.anAuditInfo(ORGANIZATION_ID, ENVIRONMENT_ID, ACTOR_USER_ID);
    private static final String MEMBER_SOURCE = "test_source";
    private static final String MEMBER_SOURCE_ID_1 = "mem1@email.com";
    private static final String MEMBER_SOURCE_ID_2 = "mem2@email.com";

    // Finds an application only in the environment asked for, as the real store does; one stored without an environment is found in any
    private final ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory() {
        @Override
        public BaseApplicationEntity findById(String applicationId, String environmentId) {
            var application = super.findById(applicationId, environmentId);
            if (environmentId != null && application.getEnvironmentId() != null && !environmentId.equals(application.getEnvironmentId())) {
                throw new ApplicationNotFoundException(applicationId);
            }
            return application;
        }
    };
    private final ImportApplicationCRDDomainServiceInMemory importApplicationCRDDomainService = spy(
        new ImportApplicationCRDDomainServiceInMemory()
    );
    private final ApplicationMetadataCrudServiceInMemory applicationMetadataCrudService = new ApplicationMetadataCrudServiceInMemory();
    private final ApplicationMetadataQueryServiceInMemory applicationMetadataQueryService = new ApplicationMetadataQueryServiceInMemory();
    private final UserDomainServiceInMemory userDomainService = new UserDomainServiceInMemory();
    private final RoleQueryServiceInMemory roleQueryService = new RoleQueryServiceInMemory();
    private final CRDMembersDomainServiceInMemory membersDomainService = new CRDMembersDomainServiceInMemory();
    private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
    private final ParameterService parameterService = mock(ParameterService.class);
    private final ApplicationService applicationService = mock(ApplicationService.class);
    private final MtlsSubscriptionSyncDomainService mtlsSubscriptionSyncDomainService = mock(MtlsSubscriptionSyncDomainService.class);

    private final GroupQueryServiceInMemory groupQueryService = new GroupQueryServiceInMemory();
    // Validation
    private final ValidateApplicationCRDDomainService crdValidator = new ValidateApplicationCRDDomainService(
        new ValidateGroupsDomainService(groupQueryService),
        new ValidateCRDMembersDomainService(userDomainService, roleQueryService),
        new ValidateApplicationSettingsDomainServiceImpl(
            applicationRepository,
            new ApplicationTypeServiceImpl(),
            parameterService,
            new ClientCertificateValidationDomainServiceImpl(new ClientCertificateCrudServiceInMemory()),
            new ClientCertificateCrudServiceInMemory(),
            applicationService
        ),
<<<<<<< HEAD
=======
        new ValidateApplicationImagesDomainServiceImpl(),
        new ValidateApplicationMetadataDomainServiceImpl(new MetadataServiceImpl(), applicationMetadataQueryService),
>>>>>>> 4162c12 (fix(automation): refuse in the dry run the app settings and metadata the import refuses (GKO-3518))
        applicationCrudService,
        membersDomainService
    );

    ImportApplicationCRDUseCase useCase;

    @BeforeEach
    void setUp() {
        importApplicationCRDDomainService.initWith(List.of(anApplicationCRD()));
        userDomainService.initWith(getUsers());
        Mockito.reset(mtlsSubscriptionSyncDomainService);
        useCase = new ImportApplicationCRDUseCase(
            applicationCrudService,
            importApplicationCRDDomainService,
            applicationMetadataCrudService,
            applicationMetadataQueryService,
            membersDomainService,
            crdValidator,
            mtlsSubscriptionSyncDomainService
        );
        roleQueryService.initWith(
            List.of(
                Role.builder()
                    .name(PRIMARY_OWNER.name())
                    .referenceType(Role.ReferenceType.ORGANIZATION)
                    .referenceId(ORGANIZATION_ID)
                    .id("primary_owner_id")
                    .scope(Role.Scope.APPLICATION)
                    .build(),
                Role.builder()
                    .name("USER")
                    .referenceType(Role.ReferenceType.ORGANIZATION)
                    .referenceId(ORGANIZATION_ID)
                    .id("user_role_id")
                    .scope(Role.Scope.APPLICATION)
                    .build(),
                Role.builder()
                    .name("OWNER")
                    .referenceType(Role.ReferenceType.ORGANIZATION)
                    .referenceId(ORGANIZATION_ID)
                    .id("user_role_id")
                    .scope(Role.Scope.APPLICATION)
                    .build()
            )
        );
    }

    @BeforeAll
    static void beforeAll() {
        UuidString.overrideGenerator(() -> "generated-id");
        TimeProvider.overrideClock(Clock.fixed(INSTANT_NOW, ZoneId.systemDefault()));
    }

    @AfterAll
    static void afterAll() {
        UuidString.reset();
        TimeProvider.overrideClock(Clock.systemDefaultZone());
    }

    @Nested
    class Create {

        @Test
        void should_create_new_application() {
            var expected = expectedApplication();
            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setId(UuidString.generateRandom());
            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> soft.assertThat(importApplicationCRDDomainService.storage()).contains(expected));
        }

        @Test
        void should_create_new_application_and_its_metadata() {
            var expectedApp = expectedApplication();
            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setId(UuidString.generateRandom());
            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(importApplicationCRDDomainService.storage()).contains(expectedApp);
                soft.assertThat(applicationMetadataCrudService.storage()).contains(expectedApplicationMetadata());
            });
        }

        @Test
        void should_call_updateActiveMTLSSubscriptions_on_create() {
            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setId(UuidString.generateRandom());
            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            verify(mtlsSubscriptionSyncDomainService).updateActiveMTLSSubscriptions(APP_ID);
        }

        @Test
        void should_create_new_application_and_its_members() {
            var expectedApp = expectedApplication();
            var expectedMembers = applicationMembers()
                .stream()
                .map(member -> member.toBuilder().id(USER_ID).build())
                .collect(Collectors.toSet());

            var crd = anApplicationCRD();

            crd.setMembers(applicationMembers());

            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(importApplicationCRDDomainService.storage()).contains(expectedApp);
                soft.assertThat(Set.copyOf(membersDomainService.getApplicationMembers(APP_ID))).isEqualTo(expectedMembers);
            });
        }
    }

    @Nested
    class Update {

        @BeforeEach
        void setUp() {
            applicationCrudService.initWith(List.of(anApplicationCRD()));
        }

        @Test
        void should_update_existing_application() {
            String appDescriptionUpdated = "new_app_description";

            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setDescription(appDescriptionUpdated);
            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            var expected = expectedApplication();
            expected.setDescription(appDescriptionUpdated);
            SoftAssertions.assertSoftly(soft -> soft.assertThat(importApplicationCRDDomainService.storage()).contains(expected));
        }

        @Test
        void should_keep_existing_groups_when_ignoring_groups() {
            var existing = anApplicationCRD();
            existing.setGroups(Set.of("console-group"));
            applicationCrudService.initWith(List.of(existing));

            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setGroups(Set.of("spec-group"));
            crd.setIgnoreGroups(true);
            var result = useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(importApplicationCRDDomainService.storage())
                    .extracting(BaseApplicationEntity::getGroups)
                    .containsExactly(Set.of("console-group"));
                soft.assertThat(result.status().getErrors().warning()).isEmpty();
            });
        }

        @Test
        void should_apply_spec_groups_when_not_ignoring_groups() {
            var existing = anApplicationCRD();
            existing.setGroups(Set.of("console-group"));
            applicationCrudService.initWith(List.of(existing));

            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setGroups(Set.of("spec-group"));
            var result = useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(importApplicationCRDDomainService.storage())
                    .extracting(BaseApplicationEntity::getGroups)
                    .containsExactly(Set.of());
                soft
                    .assertThat(result.status().getErrors().warning())
                    .containsExactly("Group [spec-group] could not be found in environment [" + ENVIRONMENT_ID + "]");
            });
        }

        @Test
        void should_not_attach_a_group_of_another_environment() {
            groupQueryService.initWith(
                List.of(Group.builder().id("other-environment-group-id").environmentId("other-environment-id").build())
            );

            ApplicationCRDSpec crd = anApplicationCRD();
            crd.setGroups(Set.of("other-environment-group-id"));
            var result = useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft
                    .assertThat(importApplicationCRDDomainService.storage())
                    .extracting(BaseApplicationEntity::getGroups)
                    .containsExactly(Set.of());
                soft
                    .assertThat(result.status().getErrors().warning())
                    .containsExactly("Group [other-environment-group-id] could not be found in environment [" + ENVIRONMENT_ID + "]");
            });
        }

        @Test
        void should_update_existing_application_and_its_metadata() {
            var expectedApp = expectedApplication();
            ApplicationCRDSpec crd = anApplicationCRD();
            ApplicationMetadataCRD applicationMetadataCRD = crd.getMetadata().get(0);
            String newAppMetadataDescription = "new_app_metadata_description";
            applicationMetadataCRD.setValue(newAppMetadataDescription);

            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(importApplicationCRDDomainService.storage()).contains(expectedApp);

                ApplicationMetadataEntity applicationMetadataEntity = expectedApplicationMetadata();
                applicationMetadataEntity.setValue(newAppMetadataDescription);
                soft.assertThat(applicationMetadataCrudService.storage()).contains(applicationMetadataEntity);
            });
        }

        @Test
        void should_write_nothing_when_the_members_update_is_refused() {
            membersDomainService.denyApplicationMembersUpdate(APP_ID);
            var crd = anApplicationCRD();
            crd.setDescription("new_app_description");
            crd.setMembers(applicationMembers());

            assertThatThrownBy(() -> useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd))).isInstanceOf(
                ForbiddenAccessException.class
            );

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(importApplicationCRDDomainService.storage()).extracting("description").containsExactly(APP_DESCRIPTION);
                soft.assertThat(membersDomainService.getApplicationMembers(APP_ID)).isEmpty();
            });
        }

        @Test
        void should_update_existing_application_and_its_members() {
            var expectedApp = expectedApplication();
            var expectedMembers = applicationMembers()
                .stream()
                .map(member -> member.toBuilder().id(USER_ID).build())
                .collect(Collectors.toSet());

            var crd = anApplicationCRD();

            crd.setMembers(applicationMembers());

            useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd));

            SoftAssertions.assertSoftly(soft -> {
                soft.assertThat(importApplicationCRDDomainService.storage()).contains(expectedApp);
                soft.assertThat(Set.copyOf(membersDomainService.getApplicationMembers(APP_ID))).isEqualTo(expectedMembers);
            });
        }
    }

<<<<<<< HEAD
=======
    @Nested
    class Images {

        private static final String UNSUPPORTED_IMAGE = "data:image/svg+xml;base64,Y29udGVudA==";
        private static final String ERROR = "Invalid application picture: unsupported image media type";

        private final ValidateApplicationCRDUseCase dryRun = new ValidateApplicationCRDUseCase(crdValidator);

        @Test
        void should_refuse_the_same_image_with_the_same_error_with_and_without_dry_run() {
            var crd = anApplicationCRD();
            crd.setDescription("new_app_description");
            crd.setPicture(UNSUPPORTED_IMAGE);
            var input = new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd);

            assertThat(dryRun.execute(input).status().getErrors().severe()).containsExactly(ERROR);
            assertThatThrownBy(() -> useCase.execute(input))
                .isInstanceOf(ValidationDomainException.class)
                .hasMessage("Unable to import because of errors [" + ERROR + "]");
            assertThat(importApplicationCRDDomainService.storage()).extracting("description").containsExactly(APP_DESCRIPTION);
        }

        @Test
        void should_accept_http_urls_with_and_without_dry_run() {
            var crd = anApplicationCRD();
            crd.setPicture("https://example.test/picture.png");
            crd.setBackground("http://example.test/background.png");
            var input = new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd);

            assertThat(dryRun.execute(input).status().getErrors()).isNull();
            assertThatNoException().isThrownBy(() -> useCase.execute(input));
        }
    }

    @Nested
    class DryRunParity {

        @Test
        void should_refuse_both_app_and_oauth_settings_as_the_import_does() {
            var crd = anApplicationCRD();
            crd.setSettings(
                ApplicationSettings.builder()
                    .app(new SimpleApplicationSettings(APP_TYPE, "junit"))
                    .oauth(OAuthClientSettings.builder().applicationType("BROWSER").build())
                    .build()
            );

            assertRefusedAsByTheImport(crd, "Application is defined with a missing type or multiple types (app / oauth)");
        }

        @Test
        void should_refuse_a_metadata_value_that_does_not_match_its_format_as_the_import_does() {
            var crd = anApplicationCRD();
            crd.setMetadata(List.of(ApplicationMetadataCRD.builder().name("m").format(MetadataFormat.MAIL).value("nope").build()));

            assertRefusedAsByTheImport(crd, "Error occurred while trying to validate format MAIL of value nope");
        }

        @Test
        void should_refuse_two_metadata_names_equal_ignoring_case_as_the_import_does() {
            var crd = anApplicationCRD();
            crd.setMetadata(
                List.of(
                    ApplicationMetadataCRD.builder().name("a").format(MetadataFormat.STRING).value("1").build(),
                    ApplicationMetadataCRD.builder().name("A").format(MetadataFormat.STRING).value("2").build()
                )
            );

            assertRefusedAsByTheImport(crd, "The metadata 'a' already exists.");
        }

        @Test
        void should_refuse_removing_a_client_id_that_subscriptions_use_as_the_import_does() {
            applicationCrudService.initWith(List.of(anApplicationCRD()));
            doThrow(new ApplicationClientIdException("Can't update application because client_id is missing and it has subscriptions"))
                .when(applicationService)
                .refuseClientIdRemovalWithSubscriptions(any(), eq(APP_ID));
            var crd = anApplicationCRD();
            crd.setSettings(new ApplicationSettings(new SimpleApplicationSettings(APP_TYPE, null), null));

            assertRefusedAsByTheImport(crd, "Can't update application because client_id is missing and it has subscriptions");
        }

        @Test
        void should_refuse_leaving_out_the_settings_when_subscriptions_use_the_client_id_as_the_import_does() {
            applicationCrudService.initWith(List.of(anApplicationCRD()));
            doThrow(new ApplicationClientIdException("Can't update application because client_id is missing and it has subscriptions"))
                .when(applicationService)
                .refuseClientIdRemovalWithSubscriptions(any(), eq(APP_ID));
            var crd = anApplicationCRD();
            crd.setSettings(null);

            assertRefusedAsByTheImport(crd, "Can't update application because client_id is missing and it has subscriptions");
        }

        @Test
        void should_refuse_a_metadata_name_a_stored_one_takes_ignoring_case_as_the_import_does() {
            applicationCrudService.initWith(List.of(anApplicationCRD()));
            applicationMetadataQueryService.initWith(List.of(aStoredMetadata("a")));
            var crd = anApplicationCRD();
            crd.setMetadata(List.of(ApplicationMetadataCRD.builder().name("A").format(MetadataFormat.STRING).value("1").build()));

            assertRefusedAsByTheImport(crd, "The metadata 'a' already exists.");
        }

        @Test
        void should_not_check_the_metadata_names_stored_for_an_application_not_found_in_the_environment() {
            applicationMetadataQueryService.initWith(List.of(aStoredMetadata("a")));
            var crd = anApplicationCRD();
            crd.setMetadata(List.of(ApplicationMetadataCRD.builder().name("A").format(MetadataFormat.STRING).value("1").build()));

            assertAcceptedAsByTheImport(crd);
        }

        @Test
        void should_not_check_the_subscriptions_of_an_application_not_found_in_the_environment() {
            doThrow(new ApplicationClientIdException("Can't update application because client_id is missing and it has subscriptions"))
                .when(applicationService)
                .refuseClientIdRemovalWithSubscriptions(any(), eq(APP_ID));
            var crd = anApplicationCRD();
            crd.setSettings(new ApplicationSettings(new SimpleApplicationSettings(APP_TYPE, null), null));

            assertAcceptedAsByTheImport(crd);
        }

        @Test
        void should_accept_a_new_application_without_client_id_as_the_import_does() {
            var crd = anApplicationCRD();
            crd.setSettings(new ApplicationSettings(new SimpleApplicationSettings(APP_TYPE, null), null));

            assertAcceptedAsByTheImport(crd);
        }

        @Test
        void should_refuse_an_application_id_already_used_as_the_import_does() {
            var stored = anApplicationCRD();
            stored.setEnvironmentId("environment-2");
            applicationCrudService.initWith(List.of(stored));

            assertRefusedAsByTheImport(anApplicationCRD(), "Application id [" + APP_ID + "] cannot be used.");
        }

        @Test
        void should_update_an_application_of_the_environment_as_the_import_does() {
            var stored = anApplicationCRD();
            stored.setEnvironmentId(ENVIRONMENT_ID);
            applicationCrudService.initWith(List.of(stored));
            var crd = anApplicationCRD();
            crd.setDescription("updated");

            assertAcceptedAsByTheImport(crd);
            assertThat(importApplicationCRDDomainService.storage()).extracting(BaseApplicationEntity::getDescription).contains("updated");
            verify(importApplicationCRDDomainService).update(eq(APP_ID), any(), any());
            verify(importApplicationCRDDomainService, never()).create(any(), any());
        }

        @Test
        void should_create_an_application_whose_id_is_not_used_as_the_import_does() {
            var crd = anApplicationCRD();
            crd.setId(UuidString.generateRandom());

            assertAcceptedAsByTheImport(crd);
            verify(importApplicationCRDDomainService).create(any(), any());
            verify(importApplicationCRDDomainService, never()).update(any(), any(), any());
        }

        private ApplicationMetadataEntity aStoredMetadata(String name) {
            var metadata = new ApplicationMetadataEntity();
            metadata.setApplicationId(APP_ID);
            metadata.setName(name);
            metadata.setFormat(MetadataFormat.STRING);
            metadata.setValue("stored");
            return metadata;
        }

        private void assertAcceptedAsByTheImport(ApplicationCRDSpec crd) {
            var dryRunErrors = crdValidator
                .validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd))
                .severe()
                .orElseGet(List::of);
            var importError = catchThrowable(() -> useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd)));

            assertThat(dryRunErrors).isEmpty();
            assertThat(importError).isNull();
        }

        private void assertRefusedAsByTheImport(ApplicationCRDSpec crd, String refusal) {
            var dryRunErrors = crdValidator
                .validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd))
                .severe()
                .orElseGet(List::of)
                .stream()
                .map(Validator.Error::getMessage)
                .toList();
            var importError = catchThrowable(() -> useCase.execute(new ImportApplicationCRDUseCase.Input(AUDIT_INFO, crd)));

            assertThat(dryRunErrors).containsExactly(refusal);
            assertThat(importError).isInstanceOf(ValidationDomainException.class).hasMessageContaining(refusal);
        }
    }

>>>>>>> 4162c12 (fix(automation): refuse in the dry run the app settings and metadata the import refuses (GKO-3518))
    private static ApplicationCRDSpec anApplicationCRD() {
        return ApplicationCRDSpec.builder()
            .id(APP_ID)
            .name(APP_NAME)
            .description(APP_DESCRIPTION)
            .type(APP_TYPE)
            .createdAt(NOW)
            .updatedAt(NOW)
            .settings(new ApplicationSettings(new SimpleApplicationSettings(APP_TYPE, "junit"), null))
            .metadata(List.of(anApplicationMetadata()))
            .build();
    }

    private static ApplicationMetadataCRD anApplicationMetadata() {
        return ApplicationMetadataCRD.builder()
            .name(TEST_METADATA_NAME)
            .defaultValue(TEST_METADATA_DEFAULT_VALUE)
            .format(MetadataFormat.STRING)
            .value(TEST_METADATA_VALUE)
            .build();
    }

    private SequencedSet<MemberCRD> applicationMembers() {
        return new LinkedHashSet<>(
            Set.of(
                MemberCRD.builder().source(MEMBER_SOURCE).sourceId(MEMBER_SOURCE_ID_2).role("USER").build(),
                MemberCRD.builder().source(MEMBER_SOURCE).sourceId(MEMBER_SOURCE_ID_1).role("OWNER").build()
            )
        );
    }

    private BaseApplicationEntity expectedApplication() {
        var bae = new BaseApplicationEntity();
        bae.setId(APP_ID);
        bae.setName(APP_NAME);
        bae.setDescription(APP_DESCRIPTION);
        bae.setType(APP_TYPE);
        bae.setCreatedAt(NOW);
        bae.setUpdatedAt(NOW);
        bae.setEnvironmentId(ENVIRONMENT_ID);
        bae.setOrigin(Origin.KUBERNETES);

        return bae;
    }

    private ApplicationMetadataEntity expectedApplicationMetadata() {
        var am = new ApplicationMetadataEntity();
        am.setApplicationId(APP_ID);
        am.setName(APP_NAME);
        am.setFormat(MetadataFormat.STRING);
        am.setValue(TEST_METADATA_VALUE);

        return am;
    }

    private List<BaseUserEntity> getUsers() {
        return List.of(
            new BaseUserEntity(
                USER_ID,
                ORGANIZATION_ID,
                "test1",
                "test1",
                MEMBER_SOURCE_ID_1,
                new Date(),
                new Date(),
                IdpSource.of(MEMBER_SOURCE),
                MEMBER_SOURCE_ID_1,
                null
            ),
            new BaseUserEntity(
                USER_ID,
                ORGANIZATION_ID,
                "test2",
                "test2",
                MEMBER_SOURCE_ID_2,
                new Date(),
                new Date(),
                IdpSource.of(MEMBER_SOURCE),
                MEMBER_SOURCE_ID_2,
                null
            )
        );
    }
}
