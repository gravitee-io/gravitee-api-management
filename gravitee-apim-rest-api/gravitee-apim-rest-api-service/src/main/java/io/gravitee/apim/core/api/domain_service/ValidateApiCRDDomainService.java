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

import io.gravitee.apim.core.DomainService;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.crd.ApiCRDSpec;
import io.gravitee.apim.core.api.query_service.ApiQueryService;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.category.domain_service.ValidateCategoryIdsDomainService;
import io.gravitee.apim.core.documentation.domain_service.ValidatePagesDomainService;
import io.gravitee.apim.core.documentation.model.factory.PageModelFactory;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.flow.exception.InvalidFlowException;
import io.gravitee.apim.core.group.domain_service.ValidateGroupsDomainService;
import io.gravitee.apim.core.group.model.Group;
import io.gravitee.apim.core.member.domain_service.CRDMembersDomainService;
import io.gravitee.apim.core.member.domain_service.ValidateCRDMembersDomainService;
import io.gravitee.apim.core.member.model.MembershipReferenceType;
import io.gravitee.apim.core.notification.domain_service.ValidatePortalNotificationDomainService;
import io.gravitee.apim.core.plan.domain_service.ValidatePlanDomainService;
import io.gravitee.apim.core.plan.query_service.PlanQueryService;
import io.gravitee.apim.core.resource.domain_service.ValidateResourceDomainService;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.definition.model.v4.flow.AbstractFlow;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.nativeapi.kafka.KafkaListener;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity.ReferenceType;
import io.gravitee.rest.api.service.common.IdBuilder;
import io.gravitee.rest.api.service.exceptions.ApiNotDeployableException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * @author Antoine CORDIER (antoine.cordier at graviteesource.com)
 * @author GraviteeSource Team
 */
@DomainService
@RequiredArgsConstructor
public class ValidateApiCRDDomainService implements Validator<ValidateApiCRDDomainService.Input> {

    public record Input(AuditInfo auditInfo, ApiCRDSpec spec) implements Validator.Input {}

    private final ValidateCategoryIdsDomainService categoryIdsValidator;

    private final VerifyApiPathDomainService apiPathValidator;

    private final VerifyApiHostsDomainService apiHostValidator;

    private final ValidateCRDMembersDomainService membersValidator;

    private final ValidateGroupsDomainService groupsValidator;

    private final ValidateResourceDomainService resourceValidator;

    private final ValidatePagesDomainService pagesValidator;

    private final ValidatePlanDomainService planValidator;

    private final ValidatePortalNotificationDomainService portalNotificationValidator;

    private final ValidateHealthCheckScheduleDomainService healthCheckScheduleValidator;

    private final ApiQueryService apiQueryService;

    private final CRDMembersDomainService membersDomainService;

    private final PlanQueryService planQueryService;

    private final ApiProductQueryService apiProductQueryService;

    @Override
    public Validator.Result<ValidateApiCRDDomainService.Input> validateAndSanitize(ValidateApiCRDDomainService.Input input) {
        var errors = new ArrayList<Error>();
        IdBuilder idBuilder = null;
        if (input.spec.getCrossId() == null) {
            if (input.spec.getHrid() == null) {
                errors.add(Error.severe("when no hrid is set in the payload a cross ID should be passed to identify the resource"));
                return Result.ofErrors(errors);
            } else {
                idBuilder = IdBuilder.builder(input.auditInfo, input.spec.getHrid());
                input.spec.setCrossId(idBuilder.buildCrossId());
            }
        }

        if (input.spec.getCrossId() != null && input.spec.getHrid() == null) {
            input.spec.setHrid(input.spec.getCrossId());
        }

        if (input.spec.getId() == null && idBuilder != null) {
            input.spec.setId(idBuilder.buildId());
        }

        var existingApi = apiQueryService.findByEnvironmentIdAndCrossId(input.auditInfo().environmentId(), input.spec().getCrossId());
        existingApi.ifPresent(api -> rejectAnotherApiId(api, input.spec()));

        var sanitizedBuilder = input.spec().toBuilder();

        if (input.spec.isNative()) {
            validateAndSanitizeNativeV4ForCreation(input, sanitizedBuilder, errors);
        } else {
            validateAndSanitizeHttpV4ForCreation(input, sanitizedBuilder, errors);
            healthCheckScheduleValidator.validate(input.spec().getEndpointGroups(), errors);
        }

        categoryIdsValidator
            .validateAndSanitize(
                new ValidateCategoryIdsDomainService.Input(input.auditInfo().environmentId(), input.spec().getCategories())
            )
            .peek(sanitized -> sanitizedBuilder.categories(sanitized.idOrKeys()), errors::addAll);

        membersValidator
            .validateAndSanitize(
                new ValidateCRDMembersDomainService.Input(input.auditInfo(), MembershipReferenceType.API, input.spec().getMembers())
            )
            .peek(sanitized -> sanitizedBuilder.members(sanitized.members()), errors::addAll);

        groupsValidator
            .validateAndSanitize(
                new ValidateGroupsDomainService.Input(
                    input.auditInfo.environmentId(),
                    input.spec().getGroups(),
                    input.spec().getDefinitionVersion(),
                    input.spec().getDefinitionContext() != null ? input.spec().getDefinitionContext().getOrigin() : null,
                    Group.GroupEvent.API_CREATE,
                    true
                )
            )
            .peek(sanitized -> sanitizedBuilder.groups(sanitized.groups()), errors::addAll);

        portalNotificationValidator
            .validateAndSanitize(
                new ValidatePortalNotificationDomainService.Input(
                    input.spec().getConsoleNotificationConfiguration(),
                    input.spec().getDefinitionVersion(),
                    input.spec().getDefinitionContext() != null ? input.spec().getDefinitionContext().getOrigin() : null,
                    sanitizedBuilder.build().getGroups(),
                    input.auditInfo()
                )
            )
            .peek(sanitized -> sanitizedBuilder.consoleNotificationConfiguration(sanitized.portalNotificationConfig()), errors::addAll);

        resourceValidator
            .validateAndSanitize(new ValidateResourceDomainService.Input(input.auditInfo.environmentId(), input.spec().getResources()))
            .peek(sanitized -> sanitizedBuilder.resources(sanitized.resources()), errors::addAll);

        pagesValidator
            .validateAndSanitize(
                new ValidatePagesDomainService.Input(
                    input.auditInfo,
                    // A spec naming the API by cross id only carries no id: the pages belong to the API the import updates
                    existingApi.map(Api::getId).orElse(input.spec.getId()),
                    input.spec.getHrid(),
                    input.spec.getPages()
                )
            )
            .peek(sanitized -> sanitizedBuilder.pages(sanitized.pages()), errors::addAll);

        planValidator
            .validateAndSanitize(
                new ValidatePlanDomainService.Input(
                    input.auditInfo,
                    input.spec,
                    existingApi.map(Api::getId).orElse(input.spec.getId()),
                    input.spec.getPlans(),
                    Optional.ofNullable(input.spec().getPages())
                        .orElse(Map.of())
                        .entrySet()
                        .stream()
                        .map(entry -> PageModelFactory.fromCRDSpec(entry.getKey(), entry.getValue()))
                        .toList()
                )
            )
            .peek(sanitized -> sanitizedBuilder.plans(sanitized.plans()), errors::addAll);

        var sanitizedSpec = sanitizedBuilder.build();
        // Checked here, after the members are sanitized, so a dry run refuses what the import would refuse
        existingApi.ifPresent(api ->
            membersDomainService.checkApiMembersUpdate(input.auditInfo(), api.getId(), sanitizedSpec.getMembers())
        );

        if (Api.LifecycleState.STARTED.name().equals(sanitizedSpec.getState())) {
            existingApi
                .filter(api -> api.getLifecycleState() != Api.LifecycleState.STARTED)
                .filter(api -> !canStart(api.getId(), input.auditInfo().environmentId(), sanitizedSpec))
                .ifPresent(api ->
                    errors.add(Error.severe("%s", ApiNotDeployableException.withoutPublishedPlanToStart(api.getId()).getMessage()))
                );
        }

        return Validator.Result.ofBoth(new ValidateApiCRDDomainService.Input(input.auditInfo(), sanitizedSpec), errors);
    }

    // The import starts a stored API once the spec's plans are written, and the start refuses an API without a published plan
    // of its own or of an API product: refuse it here, or a failure leaves the API saved but not started
    private boolean canStart(String apiId, String environmentId, ApiCRDSpec spec) {
        var specPublishesAPlan = Optional.ofNullable(spec.getPlans())
            .orElse(Map.of())
            .values()
            .stream()
            .anyMatch(plan -> isPublishedOrDeprecated(plan.getStatus()));
        return specPublishesAPlan || anApiProductPublishesAPlan(apiId, environmentId);
    }

    private boolean anApiProductPublishesAPlan(String apiId, String environmentId) {
        return apiProductQueryService
            .findByApiId(apiId)
            .stream()
            .filter(product -> Objects.equals(product.getEnvironmentId(), environmentId))
            .flatMap(product -> planQueryService.findAllByReferenceIdAndReferenceType(product.getId(), ReferenceType.API_PRODUCT).stream())
            .anyMatch(plan -> isPublishedOrDeprecated(plan.getPlanStatus()));
    }

    private static boolean isPublishedOrDeprecated(PlanStatus status) {
        return status == PlanStatus.PUBLISHED || status == PlanStatus.DEPRECATED;
    }

    // An import updates the API found by cross id: every write must target that same API
    private static void rejectAnotherApiId(Api existingApi, ApiCRDSpec spec) {
        if (spec.getId() != null && !spec.getId().equals(existingApi.getId())) {
            throw new ValidationDomainException(
                String.format("API id [%s] does not match the API with cross id [%s]", spec.getId(), spec.getCrossId())
            );
        }
    }

    private void validateAndSanitizeHttpV4ForCreation(Input input, ApiCRDSpec.ApiCRDSpecBuilder sanitizedBuilder, ArrayList<Error> errors) {
        apiPathValidator
            .validateAndSanitize(
                new VerifyApiPathDomainService.Input(
                    input.auditInfo.environmentId(),
                    input.spec.getId(),
                    input.spec.getPaths(),
                    pathCaller(input.auditInfo)
                )
            )
            .peek(sanitized -> sanitizedBuilder.paths(sanitized.paths()), errors::addAll);

        checkApiFlowsPathOperator(input.spec.getFlows());
    }

    // No actor, as for a system call: no overlap across host is allowed
    private static VerifyApiPathDomainService.Caller pathCaller(AuditInfo auditInfo) {
        return auditInfo.actor() == null
            ? null
            : new VerifyApiPathDomainService.Caller(auditInfo.organizationId(), auditInfo.actor().userId());
    }

    private void checkApiFlowsPathOperator(List<? extends AbstractFlow> flows) {
        if (flows == null) {
            return;
        }
        flows
            .stream()
            .filter(Flow.class::isInstance)
            .map(Flow.class::cast)
            .filter(flow -> flow.getSelectors() != null)
            .forEach(flow -> {
                boolean hasNullPathOperator = flow
                    .getSelectors()
                    .stream()
                    .anyMatch(FlowValidationDomainService.HTTP_SELECTOR_WITH_NULL_PATH_OPERATOR);
                if (hasNullPathOperator) {
                    throw InvalidFlowException.missingPathOperator(flow.getName());
                }
                flow
                    .getSelectors()
                    .stream()
                    .filter(FlowValidationDomainService.HTTP_SELECTOR_WITH_INVALID_WILDCARD_PATH)
                    .findFirst()
                    .ifPresent(selector -> {
                        if (selector instanceof HttpSelector httpSelector) {
                            throw InvalidFlowException.invalidWildcardPath(flow.getName(), httpSelector.getPath());
                        }
                    });
            });
    }

    private void validateAndSanitizeNativeV4ForCreation(
        Input input,
        ApiCRDSpec.ApiCRDSpecBuilder sanitizedBuilder,
        ArrayList<Error> errors
    ) {
        var listeners = new ArrayList<KafkaListener>();

        input.spec
            .getListeners()
            .forEach(listener -> {
                try {
                    KafkaListener kafkaListener = (KafkaListener) listener;
                    if (
                        apiHostValidator.checkApiHosts(
                            input.auditInfo.environmentId(),
                            input.spec.getId(),
                            List.of(kafkaListener.getHost()),
                            ListenerType.KAFKA
                        )
                    ) {
                        listeners.add((KafkaListener) listener);
                    }
                } catch (Exception e) {
                    errors.add(Error.severe(e.getMessage()));
                }
            });

        sanitizedBuilder.listeners(listeners);
    }
}
