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

import static io.gravitee.apim.core.api.domain_service.ApiIndexerDomainService.oneShotIndexation;

import io.gravitee.apim.core.UseCase;
import io.gravitee.apim.core.api.crud_service.ApiCrudService;
import io.gravitee.apim.core.api.domain_service.CreateApiDomainService;
import io.gravitee.apim.core.api.domain_service.ValidateApiDomainService;
import io.gravitee.apim.core.api.exception.ApiInvalidTypeException;
import io.gravitee.apim.core.api.model.Api;
import io.gravitee.apim.core.api.model.ApiWithFlows;
import io.gravitee.apim.core.api.model.NewHttpApi;
import io.gravitee.apim.core.api.model.factory.ApiModelFactory;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerFactory;
import io.gravitee.apim.core.user.domain_service.ValidateUserInOrganizationDomainService;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.model.flow.Operator;
import io.gravitee.definition.model.guardrail.GuardrailSteps;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.ConditionSelector;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.rest.api.service.exceptions.ApiAlreadyExistsException;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

@UseCase
public class CreateHttpApiUseCase {

    private static final List<ApiType> SUPPORTED_API_TYPES = List.of(
        ApiType.PROXY,
        ApiType.MESSAGE,
        ApiType.MCP_PROXY,
        ApiType.LLM_PROXY,
        ApiType.A2A_PROXY,
        ApiType.AUTHZ
    );

    private final ValidateApiDomainService validateApiDomainService;
    private final ApiPrimaryOwnerFactory apiPrimaryOwnerFactory;
    private final CreateApiDomainService createApiDomainService;
    private final ApiCrudService apiCrudService;
    private final ValidateUserInOrganizationDomainService validateUserInOrganizationDomainService;

    public CreateHttpApiUseCase(
        ValidateApiDomainService validateApiDomainService,
        ApiPrimaryOwnerFactory apiPrimaryOwnerFactory,
        CreateApiDomainService createApiDomainService,
        ApiCrudService apiCrudService,
        ValidateUserInOrganizationDomainService validateUserInOrganizationDomainService
    ) {
        this.validateApiDomainService = validateApiDomainService;
        this.apiPrimaryOwnerFactory = apiPrimaryOwnerFactory;
        this.createApiDomainService = createApiDomainService;
        this.apiCrudService = apiCrudService;
        this.validateUserInOrganizationDomainService = validateUserInOrganizationDomainService;
    }

    /**
     * @param primaryOwnerId the user the API is created for, who must be an active user of the organization: the primary
     *     owner is the one the environment's primary owner mode gives that user, as for the user of {@code auditInfo}
     *     (in GROUP mode, the first group the user belongs to, in any role, that has a primary owner). The user of
     *     {@code auditInfo} stays the actor of every audit and gets no membership on the API; no notification is sent at
     *     creation. Nothing checks who may be given an API: a caller exposing this parameter must check it.
     *     {@code null} for the user of {@code auditInfo}.
     */
    public record Input(NewHttpApi newHttpApi, AuditInfo auditInfo, @Nullable String primaryOwnerId) {
        public Input {
            if (newHttpApi == null || !SUPPORTED_API_TYPES.contains(newHttpApi.getType())) {
                throw new ApiInvalidTypeException(SUPPORTED_API_TYPES);
            }
        }

        public Input(NewHttpApi newHttpApi, AuditInfo auditInfo) {
            this(newHttpApi, auditInfo, null);
        }
    }

    public record Output(ApiWithFlows api) {}

    public Output execute(Input input) {
        var auditInfo = input.auditInfo;
        ensureSuppliedIdIsFree(input.newHttpApi.getId());
        refuseGuardrailStepsInInternalFlow(input.newHttpApi.getInternalFlow());

        if (input.primaryOwnerId != null) {
            validateUserInOrganizationDomainService.validateActive(input.primaryOwnerId, auditInfo.organizationId());
        }
        var primaryOwner = apiPrimaryOwnerFactory.createForNewApi(
            auditInfo.organizationId(),
            auditInfo.environmentId(),
            input.primaryOwnerId == null ? auditInfo.actor().userId() : input.primaryOwnerId
        );

        Api newApi = ApiModelFactory.fromNewHttpApi(input.newHttpApi, auditInfo.environmentId());
        if (newApi.getType() == ApiType.LLM_PROXY && newApi.getApiDefinitionValue() instanceof io.gravitee.definition.model.v4.Api v4Api) {
            v4Api.setFlows(defaultFlowsLlmProxy());
        }

        var created = createApiDomainService.create(
            newApi,
            primaryOwner,
            auditInfo,
            api ->
                validateApiDomainService.validateAndSanitizeForCreation(
                    api,
                    primaryOwner,
                    auditInfo.environmentId(),
                    auditInfo.organizationId()
                ),
            oneShotIndexation(auditInfo)
        );

        return new Output(created);
    }

    /** A caller-supplied id is created verbatim, so it must be free; a generated id (null here) cannot collide. */
    private void ensureSuppliedIdIsFree(String suppliedId) {
        if (suppliedId != null && apiCrudService.existsById(suppliedId)) {
            throw new ApiAlreadyExistsException(suppliedId);
        }
    }

    /**
     * The Guardrails an API runs are indexed when its definition is updated, not when it is created: a Guardrail run by
     * an internal flow given here would not be known to run, and could be deleted from under the API.
     */
    private static void refuseGuardrailStepsInInternalFlow(@Nullable Flow internalFlow) {
        if (internalFlow == null) {
            return;
        }
        boolean runsGuardrail = Stream.of(internalFlow.getRequest(), internalFlow.getResponse())
            .filter(Objects::nonNull)
            .flatMap(List::stream)
            .anyMatch(step -> step != null && GuardrailSteps.POLICY.equals(step.getPolicy()));
        if (runsGuardrail) {
            throw new ValidationDomainException("An API cannot be created with an internal flow running a Guardrail");
        }
    }

    private static @NonNull List<Flow> defaultFlowsLlmProxy() {
        return List.of(
            Flow.builder()
                .name("Prompt")
                .selectors(
                    List.of(
                        ConditionSelector.builder()
                            .condition(
                                "{#context.attributes['gravitee.attribute.llm.kind'] == 'PROMPT' || #context.attributes['gravitee.attribute.llm.kind'] == 'TOOL_CALL'}"
                            )
                            .build()
                    )
                )
                .build(),
            Flow.builder()
                .name("Embeddings")
                .selectors(
                    List.of(
                        ConditionSelector.builder()
                            .condition("{#context.attributes['gravitee.attribute.llm.kind'] == 'EMBEDDINGS'}")
                            .build()
                    )
                )
                .build(),
            Flow.builder()
                .name("Models")
                .selectors(
                    List.of(HttpSelector.builder().pathOperator(Operator.EQUALS).path("/models").methods(Set.of(HttpMethod.GET)).build())
                )
                .build()
        );
    }
}
