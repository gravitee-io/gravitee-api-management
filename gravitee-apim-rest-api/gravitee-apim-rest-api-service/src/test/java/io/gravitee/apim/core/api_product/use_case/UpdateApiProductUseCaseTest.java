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
package io.gravitee.apim.core.api_product.use_case;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import fixtures.core.model.ApiFixtures;
import fixtures.core.model.LicenseFixtures;
import fixtures.core.model.PlanFixtures;
import inmemory.AbstractUseCaseTest;
import inmemory.ApiCrudServiceInMemory;
import inmemory.ApiProductCrudServiceInMemory;
import inmemory.ApiProductQueryServiceInMemory;
import inmemory.ApiQueryServiceInMemory;
import inmemory.CredentialCrudServiceInMemory;
import inmemory.LicenseCrudServiceInMemory;
import inmemory.MembershipDomainServiceInMemory;
import inmemory.PlanCrudServiceInMemory;
import inmemory.PlanQueryServiceInMemory;
import inmemory.TriggerNotificationDomainServiceInMemory;
import io.gravitee.apim.core.api.domain_service.ApiStateDomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api_product.domain_service.ApiProductIndexerDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductResourceValidationDomainService;
import io.gravitee.apim.core.api_product.domain_service.ApiProductTagDomainService;
import io.gravitee.apim.core.api_product.domain_service.DeployApiProductDomainService;
import io.gravitee.apim.core.api_product.domain_service.ValidateApiProductService;
import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.model.UpdateApiProduct;
import io.gravitee.apim.core.audit.domain_service.AuditDomainService;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.license.domain_service.LicenseDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiProductPrimaryOwnerDomainService;
import io.gravitee.apim.core.notification.model.hook.ApiProductUpdatedHookContext;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plan.model.Plan;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.core.secret.exception.SecretReferenceNotAllowedException;
import io.gravitee.apim.infra.adapter.GraviteeJacksonMapper;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.apim.infra.domain_service.api_product.ApiProductResourceValidationDomainServiceImpl;
import io.gravitee.apim.infra.json.jackson.JacksonJsonDiffProcessor;
import io.gravitee.definition.model.v4.flow.execution.FlowExecution;
import io.gravitee.definition.model.v4.flow.execution.FlowMode;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.node.api.license.LicenseManager;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.exceptions.ForbiddenFeatureException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.v4.validation.ResourcesValidationService;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UpdateApiProductUseCaseTest extends AbstractUseCaseTest {

    private final ApiProductCrudServiceInMemory apiProductCrudService = new ApiProductCrudServiceInMemory();
    private final ApiProductQueryServiceInMemory apiProductQueryService = new ApiProductQueryServiceInMemory();
    private final ApiCrudServiceInMemory apiCrudService = new ApiCrudServiceInMemory();
    private final ApiQueryServiceInMemory apiQueryService = new ApiQueryServiceInMemory(apiCrudService);
    private final PlanQueryServiceInMemory planQueryService = new PlanQueryServiceInMemory();
    private final PlanCrudServiceInMemory planCrudService = new PlanCrudServiceInMemory();
    private final LicenseManager licenseManager = mock(LicenseManager.class);
    private final ApiStateDomainService apiStateDomainService = mock(ApiStateDomainService.class);
    private final ApiProductIndexerDomainService apiProductIndexerDomainService = mock(ApiProductIndexerDomainService.class);
    private final ApiProductPrimaryOwnerDomainService apiProductPrimaryOwnerDomainService = mock(ApiProductPrimaryOwnerDomainService.class);
    private final TriggerNotificationDomainServiceInMemory triggerNotificationDomainService =
        new TriggerNotificationDomainServiceInMemory();
    private final ApiProductTagDomainService apiProductTagDomainService = mock(ApiProductTagDomainService.class);
    private final DeployApiProductDomainService deployApiProductDomainService = mock(DeployApiProductDomainService.class);
    private final ApiProductResourceValidationDomainService apiProductResourceValidationDomainService = mock(
        ApiProductResourceValidationDomainService.class
    );

    private final PermissionDomainService permissionDomainService = mock(PermissionDomainService.class);
    private final MembershipDomainServiceInMemory membershipDomainService = new MembershipDomainServiceInMemory();
    private UpdateApiProductUseCase updateApiProductUseCase;

    @BeforeEach
    void setUp() {
        planQueryService.reset();
        planCrudService.reset();
        triggerNotificationDomainService.reset();
        membershipDomainService.reset();
        var auditService = new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor());
        var validateApiProductService = new ValidateApiProductService(
            apiQueryService,
            apiCrudService,
            planQueryService,
            apiProductQueryService
        );
        when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anEnterpriseLicense());
        updateApiProductUseCase = new UpdateApiProductUseCase(
            apiProductCrudService,
            auditService,
            apiProductQueryService,
            validateApiProductService,
            apiStateDomainService,
            new LicenseDomainService(new LicenseCrudServiceInMemory(), licenseManager),
            apiProductIndexerDomainService,
            apiProductPrimaryOwnerDomainService,
            triggerNotificationDomainService,
            planQueryService,
            planCrudService,
            apiProductTagDomainService,
            deployApiProductDomainService,
            apiProductResourceValidationDomainService,
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                permissionDomainService,
                new CredentialCrudServiceInMemory(),
                GraviteeJacksonMapper.getInstance()
            ),
            membershipDomainService
        );
    }

    @Test
    void should_refuse_an_update_adding_a_store_secret_reference_without_the_secret_read_permission_and_store_nothing() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .description("desc")
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));
        var toUpdate = UpdateApiProduct.builder().description("{#secrets.get('/gravitee/db-password:value?envId=env-id')}").build();

        Assertions.assertThatThrownBy(() ->
            updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO))
        ).isInstanceOf(SecretReferenceNotAllowedException.class);

        assertThat(apiProductCrudService.get("api-product-id").getDescription()).isEqualTo("desc");
    }

    @Test
    void should_update_api_product() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("Old Name")
            .version("1.0.0")
            .description("desc")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api2 = createV4ProxyApi("api-2", true);
        apiCrudService.initWith(List.of(api2));

        var toUpdate = UpdateApiProduct.builder().name("New Name").version("2.0.0").description("new desc").apiIds(Set.of("api-2")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var output = updateApiProductUseCase.execute(input);

        assertAll(
            () -> assertThat(output.apiProduct().getId()).isEqualTo("api-product-id"),
            () -> assertThat(output.apiProduct().getName()).isEqualTo("New Name"),
            () -> assertThat(output.apiProduct().getVersion()).isEqualTo("2.0.0"),
            () -> assertThat(output.apiProduct().getDescription()).isEqualTo("new desc"),
            () -> assertThat(output.apiProduct().getApiIds()).containsExactly("api-2") // Replace, not merge
        );

        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
        verify(deployApiProductDomainService).deployApiList(AUDIT_INFO, output.apiProduct());
        verify(deployApiProductDomainService, never()).deploy(any(), any());
    }

    @Test
    void should_refresh_the_cached_member_permissions_when_the_groups_of_the_api_product_change() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .groups(Set.of("group-1", "group-2"))
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().groups(Set.of("group-1")).build(), AUDIT_INFO)
        );

        assertThat(membershipDomainService.permissionCacheInvalidations()).containsExactly(
            new MembershipDomainServiceInMemory.PermissionCacheInvalidation(MembershipReferenceType.API_PRODUCT, "api-product-id")
        );
    }

    @Test
    void should_keep_the_cached_member_permissions_when_the_groups_of_the_api_product_do_not_change() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .groups(Set.of("group-1"))
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input(
                "api-product-id",
                UpdateApiProduct.builder().name("New Name").groups(Set.of("group-1")).build(),
                AUDIT_INFO
            )
        );

        assertThat(membershipDomainService.permissionCacheInvalidations()).isEmpty();
    }

    @Test
    void should_store_resources_when_the_update_sets_them() {
        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build();
        var saved = updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().resources(List.of(cache)).build(), AUDIT_INFO)
        );

        assertThat(saved.apiProduct().getResources()).containsExactly(cache);
        verify(apiProductResourceValidationDomainService).validate(List.of(cache));
    }

    @Test
    void should_replace_resources_when_the_update_sends_a_new_list() {
        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .resources(List.of(cache))
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Resource oauth = Resource.builder().name("oauth").type("oauth2").configuration("{}").build();
        var replaced = updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().resources(List.of(oauth)).build(), AUDIT_INFO)
        );

        assertThat(replaced.apiProduct().getResources()).containsExactly(oauth);
        assertThat(replaced.apiProduct().getName()).isEqualTo("API Product");
        assertThat(replaced.apiProduct().getVersion()).isEqualTo("1.0.0");
    }

    @Test
    void should_keep_resources_when_the_update_omits_them() {
        Resource oauth = Resource.builder().name("oauth").type("oauth2").configuration("{}").build();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .resources(List.of(oauth))
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var kept = updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().build(), AUDIT_INFO)
        );

        assertThat(kept.apiProduct().getResources()).containsExactly(oauth);
        assertThat(kept.apiProduct().getName()).isEqualTo("API Product");
    }

    @Test
    void should_clear_resources_when_update_sends_empty_list() {
        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .resources(List.of(cache))
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var cleared = updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().resources(List.of()).build(), AUDIT_INFO)
        );

        assertThat(cleared.apiProduct().getResources()).isEmpty();
        assertThat(cleared.apiProduct().getName()).isEqualTo("API Product");
    }

    @Test
    void should_keep_flow_execution_when_the_update_sets_resources() {
        var flowExecution = new FlowExecution();
        flowExecution.setMode(FlowMode.BEST_MATCH);
        flowExecution.setMatchRequired(true);
        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .flowExecution(flowExecution)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var saved = updateApiProductUseCase.execute(
            new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().resources(List.of(cache)).build(), AUDIT_INFO)
        );

        assertThat(saved.apiProduct().getResources()).containsExactly(cache);
        assertThat(saved.apiProduct().getFlowExecution()).usingRecursiveComparison().isEqualTo(flowExecution);
    }

    @Test
    void should_reject_the_update_when_resources_are_invalid() {
        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));
        doThrow(new ValidationDomainException("duplicate name")).when(apiProductResourceValidationDomainService).validate(any());

        Assertions.assertThatThrownBy(() ->
            updateApiProductUseCase.execute(
                new UpdateApiProductUseCase.Input("api-product-id", UpdateApiProduct.builder().resources(List.of()).build(), AUDIT_INFO)
            )
        ).isInstanceOf(ValidationDomainException.class);

        assertThat(apiProductCrudService.get("api-product-id").getResources()).isNull();
        assertThat(apiProductCrudService.get("api-product-id").getName()).isEqualTo("API Product");
    }

    @Test
    void should_leave_the_product_unchanged_when_the_resource_schema_is_rejected() {
        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));
        ResourcesValidationService resourcesValidationService = mock(ResourcesValidationService.class);
        doThrow(new InvalidDataException("configuration does not match the schema"))
            .when(resourcesValidationService)
            .validateAndSanitize(any());
        var useCase = new UpdateApiProductUseCase(
            apiProductCrudService,
            new AuditDomainService(auditCrudService, userCrudService, new JacksonJsonDiffProcessor()),
            apiProductQueryService,
            new ValidateApiProductService(apiQueryService, apiCrudService, planQueryService, apiProductQueryService),
            apiStateDomainService,
            new LicenseDomainService(new LicenseCrudServiceInMemory(), licenseManager),
            apiProductIndexerDomainService,
            apiProductPrimaryOwnerDomainService,
            triggerNotificationDomainService,
            planQueryService,
            planCrudService,
            apiProductTagDomainService,
            deployApiProductDomainService,
            new ApiProductResourceValidationDomainServiceImpl(resourcesValidationService),
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                permissionDomainService,
                new CredentialCrudServiceInMemory(),
                GraviteeJacksonMapper.getInstance()
            ),
            membershipDomainService
        );
        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":-1}").enabled(true).build();

        Assertions.assertThatThrownBy(() ->
            useCase.execute(
                new UpdateApiProductUseCase.Input(
                    "api-product-id",
                    UpdateApiProduct.builder().resources(List.of(cache)).build(),
                    AUDIT_INFO
                )
            )
        )
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("configuration is not valid");

        assertThat(apiProductCrudService.get("api-product-id").getResources()).isNull();
        assertThat(apiProductCrudService.get("api-product-id").getName()).isEqualTo("API Product");
    }

    @Test
    void should_trigger_api_product_updated_notification_after_successful_update() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("Old Name")
            .version("1.0.0")
            .description("desc")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api2 = createV4ProxyApi("api-2", true);
        apiCrudService.initWith(List.of(api2));

        var toUpdate = UpdateApiProduct.builder().name("New Name").version("2.0.0").description("new desc").apiIds(Set.of("api-2")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var output = updateApiProductUseCase.execute(input);

        assertThat(triggerNotificationDomainService.getHookNotifications()).containsExactly(
            new ApiProductUpdatedHookContext(output.apiProduct().getId(), USER_ID)
        );
    }

    @Test
    void should_not_trigger_api_product_updated_notification_when_validation_fails_before_persist() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api allowedApi = createV4ProxyApi("api-allowed", true);
        Api notAllowedApi = createV4ProxyApi("api-not-allowed", false);
        apiCrudService.initWith(List.of(allowedApi, notAllowedApi));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-allowed", "api-not-allowed")).build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        Assertions.assertThatThrownBy(() -> updateApiProductUseCase.execute(input)).isInstanceOf(ValidationDomainException.class);
        assertThat(triggerNotificationDomainService.getHookNotifications()).isEmpty();
    }

    @Test
    void should_throw_exception_when_license_does_not_allow_api_product() {
        when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anOssLicense());

        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().name("New Name").build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        Assertions.assertThatThrownBy(() -> updateApiProductUseCase.execute(input)).isInstanceOf(ForbiddenFeatureException.class);
    }

    @Test
    void should_reject_an_update_with_resources_when_the_license_does_not_allow_api_products() {
        when(licenseManager.getOrganizationLicenseOrPlatform(any())).thenReturn(LicenseFixtures.anOssLicense());

        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Resource cache = Resource.builder().name("cache").type("cache").configuration("{\"ttl\":10}").build();
        var input = new UpdateApiProductUseCase.Input(
            "api-product-id",
            UpdateApiProduct.builder().resources(List.of(cache)).build(),
            AUDIT_INFO
        );

        Assertions.assertThatThrownBy(() -> updateApiProductUseCase.execute(input)).isInstanceOf(ForbiddenFeatureException.class);
        assertThat(apiProductCrudService.get("api-product-id").getResources()).isNull();
    }

    @Test
    void should_throw_exception_if_api_product_not_found() {
        var toUpdate = UpdateApiProduct.builder().name("Name").version("1.0.0").build();
        var input = new UpdateApiProductUseCase.Input("missing-id", toUpdate, AUDIT_INFO);
        Assertions.assertThatThrownBy(() -> updateApiProductUseCase.execute(input))
            .isInstanceOf(ApiProductNotFoundException.class)
            .hasMessageContaining("API Product not found");
    }

    @Test
    void should_throw_exception_when_product_belongs_to_different_environment() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId("other-env")
            .build();
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().name("Name").version("1.0.0").build();
        Assertions.assertThatThrownBy(() ->
            updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO))
        ).isInstanceOf(ApiProductNotFoundException.class);
    }

    @Test
    void should_throw_exception_when_api_not_allowed_in_product() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api allowedApi = createV4ProxyApi("api-allowed", true);
        Api notAllowedApi = createV4ProxyApi("api-not-allowed", false);
        Api nullAllowedApi = createV4ProxyApi("api-null-allowed", null);

        apiCrudService.initWith(List.of(allowedApi, notAllowedApi, nullAllowedApi));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-allowed", "api-not-allowed", "api-null-allowed")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var throwable = Assertions.catchThrowable(() -> updateApiProductUseCase.execute(input));
        Assertions.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        Assertions.assertThat(throwable.getMessage()).contains("not allowed in API Products");
    }

    @Test
    void should_throw_exception_when_api_does_not_exist() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api allowedApi = createV4ProxyApi("api-allowed", true);
        apiCrudService.initWith(List.of(allowedApi));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-allowed", "non-existent-1")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var throwable = Assertions.catchThrowable(() -> updateApiProductUseCase.execute(input));
        Assertions.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        Assertions.assertThat(throwable.getMessage()).contains("do not exist");
        Assertions.assertThat(throwable.getMessage()).contains("non-existent-1");
    }

    @Test
    void should_include_all_allowed_apis() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", true);
        Api api2 = createV4ProxyApi("api-2", true);
        Api api3 = createV4ProxyApi("api-3", true);

        apiCrudService.initWith(List.of(api1, api2, api3));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-1", "api-2", "api-3")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var output = updateApiProductUseCase.execute(input);
        assertThat(output.apiProduct().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2", "api-3");
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_update_product_when_api_search_returns_duplicate_records() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of())
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", true);
        apiCrudService.initWith(List.of(api1, api1));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-1")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var output = updateApiProductUseCase.execute(input);

        assertThat(output.apiProduct().getApiIds()).containsExactly("api-1");
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_clear_all_apis_when_empty_apiIds_provided() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1", "api-2", "api-3"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of()).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var output = updateApiProductUseCase.execute(input);

        // Empty apiIds should clear the entire list (replace, not merge)
        assertThat(output.apiProduct().getApiIds()).isEmpty();
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_auto_undeploy_removed_deployed_api_without_plans_then_update_product() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-deployed-no-plans", "api-2"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api deployedApiNoPlans = createV4ProxyApi("api-deployed-no-plans", true);
        deployedApiNoPlans = deployedApiNoPlans.toBuilder().deployedAt(ZonedDateTime.now()).build();
        Api api2 = createV4ProxyApi("api-2", true);
        apiCrudService.initWith(List.of(deployedApiNoPlans, api2));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-2")).build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        var output = updateApiProductUseCase.execute(input);

        assertThat(output.apiProduct().getApiIds()).containsExactly("api-2");
        verify(apiStateDomainService).stop(argThat(api -> "api-deployed-no-plans".equals(api.getId())), eq(AUDIT_INFO));
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_not_call_stop_when_no_apis_removed() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));
        Api api1 = createV4ProxyApi("api-1", true);
        apiCrudService.initWith(List.of(api1));

        var toUpdate = UpdateApiProduct.builder().name("New Name").apiIds(Set.of("api-1")).build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        var output = updateApiProductUseCase.execute(input);

        verify(apiStateDomainService, never()).stop(any(), any());
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_stop_each_removed_deployed_api_without_plan_when_multiple_removed() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1", "api-2", "api-3"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", true).toBuilder().deployedAt(ZonedDateTime.now()).build();
        Api api2 = createV4ProxyApi("api-2", true).toBuilder().deployedAt(ZonedDateTime.now()).build();
        Api api3 = createV4ProxyApi("api-3", true).toBuilder().deployedAt(ZonedDateTime.now()).build();
        apiCrudService.initWith(List.of(api1, api2, api3));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-3")).build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        var output = updateApiProductUseCase.execute(input);

        assertThat(output.apiProduct().getApiIds()).containsExactly("api-3");
        verify(apiStateDomainService, times(2)).stop(any(), eq(AUDIT_INFO));
        verify(apiStateDomainService).stop(argThat(api -> "api-1".equals(api.getId())), eq(AUDIT_INFO));
        verify(apiStateDomainService).stop(argThat(api -> "api-2".equals(api.getId())), eq(AUDIT_INFO));
        verify(apiProductIndexerDomainService).index(any(), eq(output.apiProduct()), any());
    }

    @Test
    void should_throw_exception_when_api_is_not_v4() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api v4Api = createV4ProxyApi("api-v4", true);
        Api v2Api = ApiFixtures.aProxyApiV2().toBuilder().id("api-v2").environmentId(ENV_ID).build();

        apiCrudService.initWith(List.of(v4Api, v2Api));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-v4", "api-v2")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var throwable = Assertions.catchThrowable(() -> updateApiProductUseCase.execute(input));
        Assertions.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        Assertions.assertThat(throwable.getMessage()).contains("Only V4 API definition is supported");
        Assertions.assertThat(throwable.getMessage()).contains("api-v2");
    }

    @Test
    void should_throw_exception_when_all_provided_apis_are_not_allowed() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-existing"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", false);
        Api api2 = createV4ProxyApi("api-2", null);

        apiCrudService.initWith(List.of(api1, api2));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-1", "api-2")).build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var throwable = Assertions.catchThrowable(() -> updateApiProductUseCase.execute(input));
        Assertions.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        Assertions.assertThat(throwable.getMessage()).contains("not allowed in API Products");
    }

    @Test
    void should_throw_exception_with_all_errors_when_multiple_validation_failures() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-existing"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api validApi = createV4ProxyApi("api-valid", true);
        Api notAllowedApi = createV4ProxyApi("api-not-allowed", false);
        Api v2Api = ApiFixtures.aProxyApiV2().toBuilder().id("api-v2").environmentId(ENV_ID).build();

        apiCrudService.initWith(List.of(validApi, notAllowedApi, v2Api));

        var toUpdate = UpdateApiProduct.builder()
            .apiIds(Set.of("api-valid", "api-not-allowed", "api-v2", "non-existent-1", "non-existent-2"))
            .build();

        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);
        var throwable = Assertions.catchThrowable(() -> updateApiProductUseCase.execute(input));
        Assertions.assertThat(throwable).isInstanceOf(ValidationDomainException.class);
        var message = throwable.getMessage();
        // Should contain all error types
        Assertions.assertThat(message).contains("do not exist");
        Assertions.assertThat(message).contains("non-existent-1");
        Assertions.assertThat(message).contains("non-existent-2");
        Assertions.assertThat(message).contains("not V4");
        Assertions.assertThat(message).contains("api-v2");
        Assertions.assertThat(message).contains("not allowed in API Products");
        Assertions.assertThat(message).contains("api-not-allowed");
    }

    @Test
    void should_persist_update_but_not_publish_deploy_when_configuration_is_not_deployable() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", true);
        Api api2 = createV4ProxyApi("api-2", true);
        apiCrudService.initWith(List.of(api1, api2));
        // No API plans and no API Product plan — same rules as DeployApiProductUseCase

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-1", "api-2")).build();
        var input = new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO);

        var output = updateApiProductUseCase.execute(input);

        assertThat(output.apiProduct().getApiIds()).containsExactlyInAnyOrder("api-1", "api-2");
        verify(deployApiProductDomainService, never()).deploy(any(), any());
        verify(deployApiProductDomainService, never()).deployApiList(any(), any());
    }

    @Test
    void should_deploy_to_gateway_when_api_membership_changes() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        Api api1 = createV4ProxyApi("api-1", true);
        Api api2 = createV4ProxyApi("api-2", true);
        apiCrudService.initWith(List.of(api1, api2));

        var toUpdate = UpdateApiProduct.builder().apiIds(Set.of("api-1", "api-2")).build();
        var output = updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        verify(deployApiProductDomainService).deployApiList(AUDIT_INFO, output.apiProduct());
        verify(deployApiProductDomainService, never()).deploy(any(), any());
    }

    @Test
    void should_not_deploy_to_gateway_when_only_tags_change() {
        givenPublishedApiProductPlan();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .tags(Set.of("internal"))
            .apiIds(Set.of("api-1"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().tags(Set.of("internal", "external")).build();
        updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        verify(deployApiProductDomainService, never()).deploy(any(), any());

        verify(deployApiProductDomainService, never()).deployApiList(any(), any());
    }

    @Test
    void should_update_api_product_tags() {
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .tags(Set.of("internal"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().tags(Set.of("internal", "external")).build();
        var output = updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(output.apiProduct().getTags()).containsExactlyInAnyOrder("internal", "external");
    }

    @Test
    void should_remove_orphaned_plan_tags_when_product_tags_are_narrowed() {
        Plan productPlan = productPlanWithTags("product-plan-1", Set.of("internal", "external"));
        planQueryService.initWith(List.of(productPlan));
        planCrudService.initWith(List.of(productPlan));

        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .tags(Set.of("internal", "external"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().tags(Set.of("internal")).build();
        updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(planCrudService.getById("product-plan-1").getPlanDefinitionHttpV4().getTags()).containsExactly("internal");
    }

    @Test
    void should_not_modify_plan_tags_when_product_tags_are_expanded() {
        Plan productPlan = productPlanWithTags("product-plan-1", Set.of("internal"));
        planQueryService.initWith(List.of(productPlan));
        planCrudService.initWith(List.of(productPlan));

        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .tags(Set.of("internal"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().tags(Set.of("internal", "external")).build();
        updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(planCrudService.getById("product-plan-1").getPlanDefinitionHttpV4().getTags()).containsExactly("internal");
    }

    @Test
    void should_clear_all_plan_tags_when_product_tags_are_cleared() {
        Plan productPlan = productPlanWithTags("product-plan-1", Set.of("internal", "external"));
        planQueryService.initWith(List.of(productPlan));
        planCrudService.initWith(List.of(productPlan));

        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .tags(Set.of("internal", "external"))
            .environmentId(ENV_ID)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().tags(Set.of()).build();
        updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(planCrudService.getById("product-plan-1").getPlanDefinitionHttpV4().getTags()).isNull();
    }

    @Test
    void should_set_api_product_analytics() {
        ApiProduct existing = ApiProduct.builder().id("api-product-id").name("API Product").version("1.0.0").environmentId(ENV_ID).build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var analytics = io.gravitee.definition.model.v4.analytics.Analytics.builder().enabled(false).build();
        var toUpdate = UpdateApiProduct.builder().analytics(analytics).build();
        var output = updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(output.apiProduct().getAnalytics()).isEqualTo(analytics);
    }

    @Test
    void should_clear_api_product_analytics_when_explicitly_set_to_null() {
        var analytics = io.gravitee.definition.model.v4.analytics.Analytics.builder().enabled(false).build();
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .analytics(analytics)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        // Same semantics as an API's own analytics field: always applied, so null clears it back to
        // "inherit from each API" rather than being ignored like the other, guarded fields.
        var toUpdate = UpdateApiProduct.builder().name("API Product").analytics(null).build();
        var output = updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(output.apiProduct().getAnalytics()).isNull();
    }

    @Test
    void should_keep_the_stored_flow_mode() {
        var flowExecution = new FlowExecution();
        flowExecution.setMode(FlowMode.BEST_MATCH);
        flowExecution.setMatchRequired(true);
        ApiProduct existing = ApiProduct.builder()
            .id("api-product-id")
            .name("API Product")
            .version("1.0.0")
            .environmentId(ENV_ID)
            .flowExecution(flowExecution)
            .build();
        apiProductCrudService.initWith(List.of(existing));
        apiProductQueryService.initWith(List.of(existing));

        var toUpdate = UpdateApiProduct.builder().name("Renamed").version("2.0.0").description("Updated").build();
        updateApiProductUseCase.execute(new UpdateApiProductUseCase.Input("api-product-id", toUpdate, AUDIT_INFO));

        assertThat(apiProductCrudService.get("api-product-id").getFlowExecution()).usingRecursiveComparison().isEqualTo(flowExecution);
    }

    private Plan productPlanWithTags(String planId, Set<String> tags) {
        var planDefinition = PlanFixtures.aPlanHttpV4()
            .getPlanDefinitionHttpV4()
            .toBuilder()
            .status(PlanStatus.PUBLISHED)
            .tags(tags)
            .build();
        return PlanFixtures.aPlanHttpV4()
            .toBuilder()
            .id(planId)
            .referenceId("api-product-id")
            .referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT)
            .environmentId(ENV_ID)
            .planDefinitionHttpV4(planDefinition)
            .build();
    }

    private void givenPublishedApiProductPlan() {
        Plan productPlan = PlanFixtures.aPlanHttpV4()
            .toBuilder()
            .id("api-product-deploy-plan")
            .referenceId("api-product-id")
            .referenceType(GenericPlanEntity.ReferenceType.API_PRODUCT)
            .environmentId(ENV_ID)
            .planDefinitionHttpV4(PlanFixtures.aPlanHttpV4().getPlanDefinitionHttpV4().toBuilder().status(PlanStatus.PUBLISHED).build())
            .build();
        planQueryService.initWith(List.of(productPlan));
    }

    private Api createV4ProxyApi(String id, Boolean allowedInApiProducts) {
        var apiDefinition = ApiFixtures.aProxyApiV4().getApiDefinitionValue();
        if (apiDefinition instanceof io.gravitee.definition.model.v4.Api v4Api) {
            var updatedApiDefinition = v4Api.toBuilder().id(id).allowedInApiProducts(allowedInApiProducts).build();
            return ApiFixtures.aProxyApiV4().toBuilder().id(id).environmentId(ENV_ID).apiDefinitionValue(updatedApiDefinition).build();
        }
        throw new IllegalStateException("Expected V4 API definition");
    }
}
