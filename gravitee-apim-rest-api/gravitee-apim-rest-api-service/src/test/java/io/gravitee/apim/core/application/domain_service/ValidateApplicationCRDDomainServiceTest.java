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
package io.gravitee.apim.core.application.domain_service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationMetadataQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import io.gravitee.apim.core.application.model.crd.ApplicationCRDSpec;
import io.gravitee.apim.core.application.model.crd.ApplicationMetadataCRD;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.apim.infra.domain_service.application.ValidateApplicationMetadataDomainServiceImpl;
import io.gravitee.rest.api.model.ApplicationMetadataEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import java.util.Date;
import java.util.List;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ValidateApplicationCRDDomainServiceTest {

    private static final String ORG_ID = "TEST";
    private static final String ENV_ID = "TEST";
    private static final String HRID = "test-hrid";
    private static final String APP_ID = UuidString.generateRandom();
    private static final String APP_NAME = "test_app";
    private static final String APP_DESCRIPTION = "test_app_description";
    private static final String APP_TYPE = "Linux";
    private static final Date NOW = new Date();
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId(ORG_ID).environmentId(ENV_ID).build();

    ValidateGroupsDomainService groupsValidator = mock(ValidateGroupsDomainService.class);
    ValidateCRDMembersDomainService membersValidator = mock(ValidateCRDMembersDomainService.class);
    ValidateApplicationSettingsDomainService settingsValidator = mock(ValidateApplicationSettingsDomainService.class);
    ValidateApplicationImagesDomainService imagesValidator = mock(ValidateApplicationImagesDomainService.class);

    ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    CRDMembersDomainServiceInMemory membersDomainService = new CRDMembersDomainServiceInMemory();
    ApplicationMetadataQueryServiceInMemory applicationMetadataQueryService = new ApplicationMetadataQueryServiceInMemory();

    private ValidateApplicationCRDDomainService cut = new ValidateApplicationCRDDomainService(
        groupsValidator,
        membersValidator,
        settingsValidator,
        imagesValidator,
        new ValidateApplicationMetadataDomainServiceImpl(new MetadataServiceImpl(), applicationMetadataQueryService),
        applicationCrudService,
        membersDomainService
    );

    @BeforeEach
    void setUp() {
        when(imagesValidator.validateAndSanitize(any(ValidateApplicationImagesDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
    }

    @Test
    void should_reject_a_member_change_on_the_existing_application_without_the_member_permission() {
        var existing = new BaseApplicationEntity();
        existing.setId(APP_ID);
        existing.setEnvironmentId(ENV_ID);
        applicationCrudService.initWith(List.of(existing));
        membersDomainService.denyApplicationMembersUpdate(APP_ID);
        givenEveryValidatorAccepts();

        assertThatExceptionOfType(ForbiddenAccessException.class).isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, anApplicationCRD()))
        );
    }

    @Test
    void should_not_check_the_members_of_an_application_to_create() {
        membersDomainService.denyApplicationMembersUpdate(APP_ID);
        givenEveryValidatorAccepts();

        assertThatNoException().isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, anApplicationCRD()))
        );
    }

    @Nested
    class Metadata {

        @Test
        void should_refuse_a_value_that_does_not_match_its_format_with_the_import_message() {
            givenEveryValidatorAccepts();

            var result = validate(aMetadata("m", MetadataFormat.MAIL, "nope"));

            assertThat(severeMessages(result)).containsExactly("Error occurred while trying to validate format MAIL of value nope");
        }

        @Test
        void should_not_check_a_templated_value_that_only_the_write_can_fill() {
            givenEveryValidatorAccepts();

            var result = validate(aMetadata("m", MetadataFormat.MAIL, "${application.primaryOwner.email}"));

            assertThat(result.severe()).isEmpty();
        }

        @Test
        void should_refuse_two_names_equal_ignoring_case_with_the_import_message() {
            givenEveryValidatorAccepts();

            var result = validate(aMetadata("a", MetadataFormat.STRING, "1"), aMetadata("A", MetadataFormat.STRING, "2"));

            assertThat(severeMessages(result)).containsExactly("The metadata 'a' already exists.");
        }

        @Test
        void should_refuse_a_new_name_equal_ignoring_case_to_a_stored_one() {
            givenEveryValidatorAccepts();
            givenStoredMetadata("a");

            var result = validate(aMetadata("A", MetadataFormat.STRING, "2"));

            assertThat(severeMessages(result)).containsExactly("The metadata 'a' already exists.");
        }

        @Test
        void should_accept_metadata_that_update_the_stored_ones() {
            givenEveryValidatorAccepts();
            givenStoredMetadata("a");

            var result = validate(aMetadata("a", MetadataFormat.STRING, "2"));

            assertThat(result.severe()).isEmpty();
        }

        private Validator.Result<ValidateApplicationCRDDomainService.Input> validate(ApplicationMetadataCRD... metadata) {
            var crd = anApplicationCRD();
            crd.setMetadata(List.of(metadata));
            return cut.validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd));
        }

        private void givenStoredMetadata(String name) {
            var application = new BaseApplicationEntity();
            application.setId(APP_ID);
            application.setEnvironmentId(ENV_ID);
            applicationCrudService.initWith(List.of(application));
            var stored = new ApplicationMetadataEntity();
            stored.setApplicationId(APP_ID);
            stored.setKey(name);
            stored.setName(name);
            stored.setFormat(MetadataFormat.STRING);
            stored.setValue("1");
            applicationMetadataQueryService.initWith(new java.util.ArrayList<>(List.of(stored)));
        }

        private static ApplicationMetadataCRD aMetadata(String name, MetadataFormat format, String value) {
            return ApplicationMetadataCRD.builder().name(name).format(format).value(value).build();
        }

        private static List<String> severeMessages(Validator.Result<?> result) {
            return result.severe().orElseGet(List::of).stream().map(Validator.Error::getMessage).toList();
        }
    }

    private void givenEveryValidatorAccepts() {
        when(groupsValidator.validateAndSanitize(any(ValidateGroupsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(membersValidator.validateAndSanitize(any(ValidateCRDMembersDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(settingsValidator.validateAndSanitize(any(ValidateApplicationSettingsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
    }

    @Test
    void should_preserve_pre_set_id() {
        when(groupsValidator.validateAndSanitize(any(ValidateGroupsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(membersValidator.validateAndSanitize(any(ValidateCRDMembersDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(settingsValidator.validateAndSanitize(any(ValidateApplicationSettingsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        ApplicationCRDSpec crd = anApplicationCRD();
        crd.setHrid(HRID);

        cut
            .validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd))
            .peek(
                sanitized -> Assertions.assertThat(sanitized.spec().getId()).isEqualTo(APP_ID),
                errors -> Assertions.assertThat(errors).isEmpty()
            );
    }

    @Test
    void should_set_hrid_when_application_id_is_not_null() {
        when(groupsValidator.validateAndSanitize(any(ValidateGroupsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(membersValidator.validateAndSanitize(any(ValidateCRDMembersDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(settingsValidator.validateAndSanitize(any(ValidateApplicationSettingsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        ApplicationCRDSpec crd = anApplicationCRD();
        crd.setHrid(null);

        cut
            .validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd))
            .peek(
                sanitized -> Assertions.assertThat(sanitized.spec()).isEqualTo(crd.toBuilder().hrid(crd.getId()).build()),
                errors -> Assertions.assertThat(errors).isEmpty()
            );
    }

    @Test
    void should_not_validate_groups_that_are_ignored() {
        when(groupsValidator.validateAndSanitize(any(ValidateGroupsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(membersValidator.validateAndSanitize(any(ValidateCRDMembersDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(settingsValidator.validateAndSanitize(any(ValidateApplicationSettingsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        ApplicationCRDSpec crd = anApplicationCRD();
        crd.setGroups(java.util.Set.of("spec-group"));
        crd.setIgnoreGroups(true);

        cut.validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd));

        var groupsInput = org.mockito.ArgumentCaptor.forClass(ValidateGroupsDomainService.Input.class);
        org.mockito.Mockito.verify(groupsValidator).validateAndSanitize(groupsInput.capture());
        Assertions.assertThat(groupsInput.getValue().groups()).isNull();
    }

    @Test
    void should_return_the_errors_of_the_images_validator() {
        givenEveryValidatorAccepts();
        ApplicationCRDSpec crd = anApplicationCRD();
        crd.setPicture("picture");
        crd.setBackground("background");
        var images = new ValidateApplicationImagesDomainService.Input("picture", "background");
        var error = Validator.Error.severe("Invalid application background");
        when(imagesValidator.validateAndSanitize(images)).thenReturn(Validator.Result.ofBoth(images, List.of(error)));

        var result = cut.validateAndSanitize(new ValidateApplicationCRDDomainService.Input(AUDIT_INFO, crd));

        Assertions.assertThat(result.severe().orElseThrow()).containsExactly(error);
    }

    private static ApplicationCRDSpec anApplicationCRD() {
        return ApplicationCRDSpec.builder()
            .id(APP_ID)
            .name(APP_NAME)
            .description(APP_DESCRIPTION)
            .type(APP_TYPE)
            .createdAt(NOW)
            .updatedAt(NOW)
            .settings(new ApplicationSettings(new SimpleApplicationSettings(APP_TYPE, "junit"), null))
            .build();
    }
}
