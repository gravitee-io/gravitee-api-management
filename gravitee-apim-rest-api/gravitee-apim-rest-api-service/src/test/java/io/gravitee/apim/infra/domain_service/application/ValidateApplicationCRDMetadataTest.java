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
package io.gravitee.apim.infra.domain_service.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import inmemory.ApplicationCrudServiceInMemory;
import inmemory.ApplicationMetadataQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationCRDDomainService;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationSettingsDomainService;
import io.gravitee.apim.core.application.model.crd.ApplicationCRDSpec;
import io.gravitee.apim.core.application.model.crd.ApplicationMetadataCRD;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.rest.api.model.ApplicationMetadataEntity;
import io.gravitee.rest.api.model.BaseApplicationEntity;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.impl.MetadataServiceImpl;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The metadata checks of the application CRD validation, with the metadata validator the import uses.
 */
class ValidateApplicationCRDMetadataTest {

    private static final String ENV_ID = "TEST";
    private static final String APP_ID = UuidString.generateRandom();
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId("TEST").environmentId(ENV_ID).build();

    ValidateGroupsDomainService groupsValidator = mock(ValidateGroupsDomainService.class);
    ValidateCRDMembersDomainService membersValidator = mock(ValidateCRDMembersDomainService.class);
    ValidateApplicationSettingsDomainService settingsValidator = mock(ValidateApplicationSettingsDomainService.class);

    ApplicationCrudServiceInMemory applicationCrudService = new ApplicationCrudServiceInMemory();
    ApplicationMetadataQueryServiceInMemory applicationMetadataQueryService = new ApplicationMetadataQueryServiceInMemory();

    private final ValidateApplicationCRDDomainService cut = new ValidateApplicationCRDDomainService(
        groupsValidator,
        membersValidator,
        settingsValidator,
        new ValidateApplicationImagesDomainServiceImpl(),
        new ValidateApplicationMetadataDomainServiceImpl(new MetadataServiceImpl(), applicationMetadataQueryService),
        applicationCrudService,
        new CRDMembersDomainServiceInMemory()
    );

    @BeforeEach
    void givenEveryOtherValidatorAccepts() {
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
    void should_refuse_a_value_that_does_not_match_its_format_with_the_import_message() {
        var result = validate(aMetadata("m", MetadataFormat.MAIL, "nope"));

        assertThat(severeMessages(result)).containsExactly("Error occurred while trying to validate format MAIL of value nope");
    }

    @Test
    void should_not_check_a_templated_value_that_only_the_write_can_fill() {
        var result = validate(aMetadata("m", MetadataFormat.MAIL, "${application.primaryOwner.email}"));

        assertThat(result.severe()).isEmpty();
    }

    @Test
    void should_refuse_two_names_equal_ignoring_case_with_the_import_message() {
        var result = validate(aMetadata("a", MetadataFormat.STRING, "1"), aMetadata("A", MetadataFormat.STRING, "2"));

        assertThat(severeMessages(result)).containsExactly("The metadata 'a' already exists.");
    }

    @Test
    void should_refuse_a_new_name_equal_ignoring_case_to_a_stored_one() {
        givenStoredMetadata("a");

        var result = validate(aMetadata("A", MetadataFormat.STRING, "2"));

        assertThat(severeMessages(result)).containsExactly("The metadata 'a' already exists.");
    }

    @Test
    void should_accept_metadata_that_update_the_stored_ones() {
        givenStoredMetadata("a");

        var result = validate(aMetadata("a", MetadataFormat.STRING, "2"));

        assertThat(result.severe()).isEmpty();
    }

    private Validator.Result<ValidateApplicationCRDDomainService.Input> validate(ApplicationMetadataCRD... metadata) {
        var crd = ApplicationCRDSpec.builder()
            .id(APP_ID)
            .name("test_app")
            .description("test_app_description")
            .type("Linux")
            .settings(new ApplicationSettings(new SimpleApplicationSettings("Linux", "junit"), null))
            .metadata(List.of(metadata))
            .build();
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
        applicationMetadataQueryService.initWith(new ArrayList<>(List.of(stored)));
    }

    private static ApplicationMetadataCRD aMetadata(String name, MetadataFormat format, String value) {
        return ApplicationMetadataCRD.builder().name(name).format(format).value(value).build();
    }

    private static List<String> severeMessages(Validator.Result<?> result) {
        return result.severe().orElseGet(List::of).stream().map(Validator.Error::getMessage).toList();
    }
}
