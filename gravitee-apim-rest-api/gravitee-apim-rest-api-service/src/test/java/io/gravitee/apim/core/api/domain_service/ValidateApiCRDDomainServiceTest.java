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
package io.gravitee.apim.core.api.domain_service;

import static fixtures.core.model.ApiCRDFixtures.API_CROSS_ID;
import static fixtures.core.model.ApiCRDFixtures.API_HRID;
import static io.gravitee.apim.core.group.model.Group.GroupEvent.API_CREATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiCRDFixtures;
import fixtures.core.model.ApiFixtures;
import fixtures.core.model.AuditInfoFixtures;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.CRDMembersDomainServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import io.gravitee.apim.core.api.domain_service.property.PropertyDomainService;
import io.gravitee.apim.core.api.exception.ApiPropertyEncryptedToPlainException;
import io.gravitee.apim.core.api.exception.ApiPropertyNotCiphertextException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.model.crd.PlanCRD;
import io.gravitee.apim.core.api.model.property.EncryptableProperty;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.category.domain_service.ValidateCategoryIdsDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePagesDomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.exception.InvalidFlowException;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.model.MembershipReferenceType;
import io.gravitee.apim.core.notification.domain_service.ValidatePortalNotificationDomainService;
import io.gravitee.apim.core.plan.domain_service.ValidatePlanDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.resource.domain_service.ValidateResourceDomainService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.common.util.DataEncryptor;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.endpointgroup.service.EndpointGroupServices;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.definition.model.v4.service.Service;
import io.gravitee.rest.api.model.notification.NotificationConfigType;
import io.gravitee.rest.api.model.notification.PortalNotificationConfigEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ValidateApiCRDDomainServiceTest {

    private static final String ORG_ID = "TEST";
    private static final String ENV_ID = "TEST";
    private static final AuditInfo AUDIT_INFO = AuditInfo.builder().organizationId(ORG_ID).environmentId(ENV_ID).build();

    ValidateCategoryIdsDomainService categoryIdsValidator = mock(ValidateCategoryIdsDomainService.class);

    VerifyApiPathDomainService pathValidator = mock(VerifyApiPathDomainService.class);

    VerifyApiHostsDomainService apiHostValidator = mock(VerifyApiHostsDomainService.class);

    ValidateCRDMembersDomainService membersValidator = mock(ValidateCRDMembersDomainService.class);

    ValidateGroupsDomainService groupsValidator = mock(ValidateGroupsDomainService.class);

    ValidateResourceDomainService resourceValidator = mock(ValidateResourceDomainService.class);

    ValidatePagesDomainService pagesValidator = mock(ValidatePagesDomainService.class);

    ValidatePlanDomainService planValidator = mock(ValidatePlanDomainService.class);

    ValidatePortalNotificationDomainService portalNotificationValidator = mock(ValidatePortalNotificationDomainService.class);

    ValidateHealthCheckScheduleDomainService healthCheckScheduleValidator = new ValidateHealthCheckScheduleDomainService(
        new ObjectMapper()
    );

    ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();

    ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory(apiCrudService);

    DataEncryptor dataEncryptor = mock(DataEncryptor.class);

    CRDMembersDomainServiceInMemory membersDomainService = new CRDMembersDomainServiceInMemory();

    PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory();

    ApiProductQueryServiceInMemory apiProductQueryService = new ApiProductQueryServiceInMemory();

    ValidateApiCRDDomainService cut = new ValidateApiCRDDomainService(
        categoryIdsValidator,
        pathValidator,
        apiHostValidator,
        membersValidator,
        groupsValidator,
        resourceValidator,
        pagesValidator,
        planValidator,
        portalNotificationValidator,
        healthCheckScheduleValidator,
        new ApiCRDTargetDomainService(apiQueryService, apiCrudService),
        new PropertyDomainService(dataEncryptor),
        membersDomainService,
        planQueryService,
        apiProductQueryService
    );

    PortalNotificationConfigEntity consoleNotificationConfiguration = new PortalNotificationConfigEntity();

    @BeforeEach
    void setUp() {
        reset(categoryIdsValidator);
        when(pathValidator.validateAndSanitize(any())).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));
        consoleNotificationConfiguration.setConfigType(NotificationConfigType.PORTAL);
    }

    @Test
    void should_reject_making_an_encrypted_property_of_the_existing_api_plain() {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().environmentId(ENV_ID).crossId(API_CROSS_ID).build();
        existingApi
            .getApiDefinitionHttpV4()
            .setProperties(List.of(Property.builder().key("secret").value("ciphertext").encrypted(true).build()));
        apiQueryService.initWith(List.of(existingApi));
        var spec = ApiCRDFixtures.newBaseSpec()
            .id(existingApi.getId())
            .crossId(API_CROSS_ID)
            .properties(List.of(EncryptableProperty.builder().key("secret").value("ciphertext").build()))
            .build();

        assertThatExceptionOfType(ApiPropertyEncryptedToPlainException.class).isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
        );
    }

    @Test
    void should_reject_a_changed_plaintext_flagged_encrypted_on_the_existing_api() throws GeneralSecurityException {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().environmentId(ENV_ID).crossId(API_CROSS_ID).build();
        existingApi
            .getApiDefinitionHttpV4()
            .setProperties(List.of(Property.builder().key("secret").value("ciphertext").encrypted(true).build()));
        apiQueryService.initWith(List.of(existingApi));
        when(dataEncryptor.decrypt("n3w-plaintext")).thenThrow(new GeneralSecurityException("bad padding"));
        var spec = ApiCRDFixtures.newBaseSpec()
            .id(existingApi.getId())
            .crossId(API_CROSS_ID)
            .properties(List.of(EncryptableProperty.builder().key("secret").value("n3w-plaintext").encrypted(true).build()))
            .build();

        assertThatExceptionOfType(ApiPropertyNotCiphertextException.class).isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
        );
    }

    @Test
    void should_reject_an_id_that_differs_from_the_existing_api() {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().id("existing-api-id").environmentId(ENV_ID).crossId(API_CROSS_ID).build();
        apiQueryService.initWith(List.of(existingApi));
        var spec = ApiCRDFixtures.newBaseSpec().id("another-api-id").crossId(API_CROSS_ID).build();

        assertThatExceptionOfType(ValidationDomainException.class).isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
        );
        verifyNoInteractions(categoryIdsValidator, pathValidator, planValidator);
    }

    @Test
    void should_reject_a_member_change_on_the_existing_api_without_the_member_permission() {
        var existingApi = ApiFixtures.aProxyApiV4().toBuilder().environmentId(ENV_ID).crossId(API_CROSS_ID).build();
        apiQueryService.initWith(List.of(existingApi));
        membersDomainService.denyApiMembersUpdate(existingApi.getId());
        givenEveryValidatorAccepts();
        var spec = ApiCRDFixtures.newBaseSpec()
            .id(existingApi.getId())
            .crossId(API_CROSS_ID)
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();

        assertThatExceptionOfType(ForbiddenAccessException.class).isThrownBy(() ->
            cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
        );
    }

    @Test
    void should_not_check_the_members_of_an_api_to_create() {
        membersDomainService.denyApiMembersUpdate("api-to-create");
        givenEveryValidatorAccepts();
        var spec = ApiCRDFixtures.newBaseSpec()
            .id("api-to-create")
            .crossId("api-to-create-cross-id")
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();

        assertThatNoException().isThrownBy(() -> cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec)));
    }

    @Test
    void should_check_the_paths_on_behalf_of_the_actor() {
        givenEveryValidatorAccepts();
        var withActor = AuditInfoFixtures.anAuditInfo(ORG_ID, ENV_ID, "user-id");

        cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(withActor, anApiToCreate()));

        verify(pathValidator).validateAndSanitize(
            argThat(input -> new VerifyApiPathDomainService.Caller(ORG_ID, "user-id").equals(input.caller()))
        );
    }

    @Test
    void should_check_the_paths_without_a_caller_when_there_is_no_actor() {
        givenEveryValidatorAccepts();

        cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, anApiToCreate()));

        verify(pathValidator).validateAndSanitize(argThat(input -> input.caller() == null));
    }

    private ApiCRDSpec anApiToCreate() {
        return ApiCRDFixtures.newBaseSpec()
            .id("api-to-create")
            .crossId("api-to-create-cross-id")
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();
    }

    @Test
    void should_refuse_an_id_that_names_an_api_of_another_environment() {
        var foreignApi = ApiFixtures.aProxyApiV4().toBuilder().environmentId("other-environment").crossId(API_CROSS_ID).build();
        apiQueryService.initWith(List.of(foreignApi));
        givenEveryValidatorAccepts();
        var spec = ApiCRDFixtures.newBaseSpec()
            .id(foreignApi.getId())
            .crossId(API_CROSS_ID)
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();

        assertThatExceptionOfType(ValidationDomainException.class)
            .isThrownBy(() -> cut.validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec)))
            .withMessageContaining(foreignApi.getId())
            .withMessageContaining("another environment");
    }

    @Nested
    class StartWithoutPublishedPlan {

        private static final String NO_PUBLISHED_PLAN = "The API {existing-api-id} can not be started without at least one published plan";

        @BeforeEach
        void givenAStoredStoppedApi() {
            givenEveryValidatorAccepts();
            apiQueryService.initWith(
                List.of(
                    ApiFixtures.aProxyApiV4()
                        .toBuilder()
                        .id("existing-api-id")
                        .environmentId(ENV_ID)
                        .crossId(API_CROSS_ID)
                        .lifecycleState(Api.LifecycleState.STOPPED)
                        .build()
                )
            );
        }

        @Test
        void should_refuse_to_start_a_stopped_api_without_a_published_plan_as_the_start_does() {
            assertThat(severeErrorMessages(aStartedSpecWithAPlan(PlanStatus.STAGING))).contains(NO_PUBLISHED_PLAN);
        }

        @ParameterizedTest
        @EnumSource(value = PlanStatus.class, names = { "PUBLISHED", "DEPRECATED" })
        void should_start_a_stopped_api_with_a_published_or_deprecated_plan(PlanStatus status) {
            assertThat(severeErrorMessages(aStartedSpecWithAPlan(status))).doesNotContain(NO_PUBLISHED_PLAN);
        }

        @Test
        void should_start_a_stopped_api_whose_api_product_publishes_a_plan() {
            apiProductQueryService.initWith(
                List.of(ApiProduct.builder().id("product-id").environmentId(ENV_ID).apiIds(Set.of("existing-api-id")).build())
            );
            planQueryService.initWith(
                List.of(
                    Plan.builder()
                        .id("product-plan")
                        .referenceId("product-id")
                        .referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT)
                        .definitionVersion(DefinitionVersion.V4)
                        .planDefinitionHttpV4(io.gravitee.definition.model.v4.plan.Plan.builder().status(PlanStatus.PUBLISHED).build())
                        .build()
                )
            );

            assertThat(severeErrorMessages(aStartedSpecWithAPlan(PlanStatus.STAGING))).doesNotContain(NO_PUBLISHED_PLAN);
        }

        @Test
        void should_not_check_the_plans_of_an_api_kept_stopped() {
            assertThat(severeErrorMessages(aStartedSpecWithAPlan(PlanStatus.STAGING).toBuilder().state("STOPPED").build())).doesNotContain(
                NO_PUBLISHED_PLAN
            );
        }

        private ApiCRDSpec aStartedSpecWithAPlan(PlanStatus status) {
            var plan = PlanCRD.builder().id("plan-id").name("plan").status(status).build();
            return ApiCRDFixtures.newBaseSpec()
                .id("existing-api-id")
                .crossId(API_CROSS_ID)
                .consoleNotificationConfiguration(consoleNotificationConfiguration)
                .state("STARTED")
                .plans(Map.of("plan", plan))
                .build();
        }
    }

    @Test
    void should_report_a_state_other_than_started_or_stopped() {
        givenEveryValidatorAccepts();

        assertThat(severeErrorMessages(aSpecToCreate().state("PAUSED").build())).anyMatch(message ->
            message.contains("State [PAUSED] is invalid")
        );
    }

    @Test
    void should_accept_a_spec_without_state() {
        givenEveryValidatorAccepts();

        assertThat(severeErrorMessages(aSpecToCreate().state(null).build())).noneMatch(message -> message.contains("State"));
    }

    private ApiCRDSpec.ApiCRDSpecBuilder aSpecToCreate() {
        return ApiCRDFixtures.newBaseSpec()
            .id("api-to-create")
            .crossId("api-to-create-cross-id")
            .consoleNotificationConfiguration(consoleNotificationConfiguration);
    }

    private List<String> severeErrorMessages(ApiCRDSpec spec) {
        return cut
            .validateAndSanitize(new ValidateApiCRDDomainService.Input(AUDIT_INFO, spec))
            .severe()
            .orElseGet(List::of)
            .stream()
            .map(Validator.Error::getMessage)
            .toList();
    }

    private void givenEveryValidatorAccepts() {
        when(categoryIdsValidator.validateAndSanitize(any(ValidateCategoryIdsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(membersValidator.validateAndSanitize(any(ValidateCRDMembersDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(groupsValidator.validateAndSanitize(any(ValidateGroupsDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(resourceValidator.validateAndSanitize(any(ValidateResourceDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(pagesValidator.validateAndSanitize(any(ValidatePagesDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(planValidator.validateAndSanitize(any(ValidatePlanDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
        when(portalNotificationValidator.validateAndSanitize(any(ValidatePortalNotificationDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );
    }

    @Test
    void should_preserve_pre_set_ids() {
        var spec = ApiCRDFixtures.newBaseSpec()
            .id("pre-set-id")
            .crossId("pre-set-cross-id")
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();
        var input = new ValidateApiCRDDomainService.Input(AuditInfo.builder().environmentId(ENV_ID).organizationId(ORG_ID).build(), spec);

        when(categoryIdsValidator.validateAndSanitize(new ValidateCategoryIdsDomainService.Input(ENV_ID, spec.getCategories()))).thenAnswer(
            call -> Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            membersValidator.validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(AUDIT_INFO, MembershipReferenceType.APPLICATION, any())
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(
            groupsValidator.validateAndSanitize(new ValidateGroupsDomainService.Input(ENV_ID, any(), null, null, API_CREATE, true))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(resourceValidator.validateAndSanitize(new ValidateResourceDomainService.Input(ENV_ID, any()))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            pagesValidator.validateAndSanitize(new ValidatePagesDomainService.Input(AUDIT_INFO, spec.getId(), spec.getHrid(), any()))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(planValidator.validateAndSanitize(any(ValidatePlanDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            portalNotificationValidator.validateAndSanitize(
                new ValidatePortalNotificationDomainService.Input(consoleNotificationConfiguration, any(), null, null, AUDIT_INFO)
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        cut
            .validateAndSanitize(input)
            .peek(
                sanitized -> {
                    Assertions.assertThat(sanitized.spec().getId()).isEqualTo("pre-set-id");
                    Assertions.assertThat(sanitized.spec().getCrossId()).isEqualTo("pre-set-cross-id");
                },
                errors -> Assertions.assertThat(errors).isEmpty()
            );
    }

    @Test
    void should_return_input_with_categories_and_no_warnings() {
        var spec = ApiCRDFixtures.newBaseSpec()
            .categories(Set.of("key-1", "id-2"))
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();
        var input = new ValidateApiCRDDomainService.Input(AuditInfo.builder().environmentId(ENV_ID).organizationId(ORG_ID).build(), spec);

        when(categoryIdsValidator.validateAndSanitize(new ValidateCategoryIdsDomainService.Input(ENV_ID, spec.getCategories()))).thenReturn(
            Validator.Result.ofValue(new ValidateCategoryIdsDomainService.Input(ENV_ID, Set.of("id-1", "id-2")))
        );

        when(
            membersValidator.validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(AUDIT_INFO, MembershipReferenceType.APPLICATION, any())
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(
            groupsValidator.validateAndSanitize(new ValidateGroupsDomainService.Input(ENV_ID, any(), null, null, API_CREATE, true))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(resourceValidator.validateAndSanitize(new ValidateResourceDomainService.Input(ENV_ID, any()))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            pagesValidator.validateAndSanitize(new ValidatePagesDomainService.Input(AUDIT_INFO, spec.getId(), spec.getHrid(), any()))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(planValidator.validateAndSanitize(any(ValidatePlanDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            portalNotificationValidator.validateAndSanitize(
                new ValidatePortalNotificationDomainService.Input(consoleNotificationConfiguration, any(), null, null, AUDIT_INFO)
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        cut
            .validateAndSanitize(input)
            .peek(
                sanitized -> {
                    var expected = spec.toBuilder().crossId(API_CROSS_ID).hrid(API_HRID).categories(Set.of("id-1", "id-2")).build();
                    Assertions.assertThat(sanitized.spec()).isEqualTo(expected);
                },
                errors -> Assertions.assertThat(errors).isEmpty()
            );
    }

    @Test
    void should_return_input_with_the_host_no_errors() {
        var spec = ApiCRDFixtures.newBaseNativeSpec().build();
        var input = new ValidateApiCRDDomainService.Input(AuditInfo.builder().environmentId(ENV_ID).build(), spec);

        when(apiHostValidator.checkApiHosts(any(), any(), any(), any())).thenReturn(true);

        when(categoryIdsValidator.validateAndSanitize(new ValidateCategoryIdsDomainService.Input(ENV_ID, spec.getCategories()))).thenAnswer(
            call -> Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            membersValidator.validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(AUDIT_INFO, MembershipReferenceType.APPLICATION, any())
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(
            groupsValidator.validateAndSanitize(new ValidateGroupsDomainService.Input(ENV_ID, any(), null, null, API_CREATE, true))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(resourceValidator.validateAndSanitize(new ValidateResourceDomainService.Input(ENV_ID, any()))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            pagesValidator.validateAndSanitize(new ValidatePagesDomainService.Input(AUDIT_INFO, spec.getId(), spec.getHrid(), any()))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(planValidator.validateAndSanitize(any(ValidatePlanDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            portalNotificationValidator.validateAndSanitize(
                new ValidatePortalNotificationDomainService.Input(consoleNotificationConfiguration, any(), null, null, AUDIT_INFO)
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        var expected = spec.toBuilder().crossId(API_CROSS_ID).hrid(API_HRID).build();

        cut
            .validateAndSanitize(input)
            .peek(
                sanitized -> Assertions.assertThat(sanitized.spec()).isEqualTo(expected),
                errors -> Assertions.assertThat(errors).isEmpty()
            );
    }

    @Test
    void should_return_severe_error_for_invalid_health_check_schedule() {
        var group = (EndpointGroup) ApiCRDFixtures.newBaseSpec().build().getEndpointGroups().getFirst();
        group.setServices(
            EndpointGroupServices.builder()
                .healthCheck(
                    Service.builder()
                        .type(ValidateHealthCheckScheduleDomainService.HTTP_HEALTH_CHECK_TYPE)
                        .enabled(true)
                        .overrideConfiguration(false)
                        .configuration("{\"schedule\":\"*/30 * * * *\"}")
                        .build()
                )
                .build()
        );
        var spec = ApiCRDFixtures.newBaseSpec()
            .endpointGroups(List.of(group))
            .consoleNotificationConfiguration(consoleNotificationConfiguration)
            .build();
        var input = new ValidateApiCRDDomainService.Input(AuditInfo.builder().environmentId(ENV_ID).organizationId(ORG_ID).build(), spec);

        when(categoryIdsValidator.validateAndSanitize(new ValidateCategoryIdsDomainService.Input(ENV_ID, spec.getCategories()))).thenAnswer(
            call -> Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            membersValidator.validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(AUDIT_INFO, MembershipReferenceType.APPLICATION, any())
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(
            groupsValidator.validateAndSanitize(new ValidateGroupsDomainService.Input(ENV_ID, any(), null, null, API_CREATE, true))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(resourceValidator.validateAndSanitize(new ValidateResourceDomainService.Input(ENV_ID, any()))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            pagesValidator.validateAndSanitize(new ValidatePagesDomainService.Input(AUDIT_INFO, spec.getId(), spec.getHrid(), any()))
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        when(planValidator.validateAndSanitize(any(ValidatePlanDomainService.Input.class))).thenAnswer(call ->
            Validator.Result.ofValue(call.getArgument(0))
        );

        when(
            portalNotificationValidator.validateAndSanitize(
                new ValidatePortalNotificationDomainService.Input(consoleNotificationConfiguration, any(), null, null, AUDIT_INFO)
            )
        ).thenAnswer(call -> Validator.Result.ofValue(call.getArgument(0)));

        var severeErrors = cut.validateAndSanitize(input).severe();

        assertThat(severeErrors).isPresent();
        assertThat(severeErrors.get()).hasSize(1);
        assertThat(severeErrors.get().getFirst().isSevere()).isTrue();
        assertThat(severeErrors.get().getFirst().getMessage())
            .contains("*/30 * * * *")
            .contains("6 fields")
            .contains("endpointGroups[default-group].services.healthCheck.configuration.schedule");
    }

    @Test
    void should_reject_api_flow_with_null_path_operator() {
        var corruptFlow = Flow.builder()
            .name("api-flow")
            .selectors(List.of(HttpSelector.builder().path("/calls").pathOperator(null).build()))
            .build();
        var spec = ApiCRDFixtures.newBaseSpec().flows(List.of(corruptFlow)).build();
        var input = new ValidateApiCRDDomainService.Input(AuditInfo.builder().environmentId(ENV_ID).build(), spec);

        var throwable = Assertions.catchThrowable(() -> cut.validateAndSanitize(input));

        Assertions.assertThat(throwable)
            .isInstanceOf(InvalidFlowException.class)
            .hasMessage("The flow [api-flow] contains an HTTP selector with a missing pathOperator");
        Assertions.assertThat(((InvalidFlowException) throwable).getParameters()).containsEntry("flowName", "api-flow");
    }
}
