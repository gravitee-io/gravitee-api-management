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
package io.gravitee.rest.api.service.v4.impl.validation;

import static io.gravitee.rest.api.model.WorkflowState.IN_REVIEW;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.ARCHIVED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.CREATED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.DEPRECATED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.PUBLISHED;
import static io.gravitee.rest.api.model.api.ApiLifecycleState.UNPUBLISHED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import inmemory.CredentialCrudServiceInMemory;
import io.gravitee.apim.core.api.domain_service.VerifyApiHostsDomainService;
import io.gravitee.apim.core.api.domain_service.VerifyApiPathDomainService;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBindingPermissionDomainService;
import io.gravitee.apim.core.cluster.domain_service.ClusterBoundApisQueryService.ClusterUse;
import io.gravitee.apim.core.cluster.domain_service.ValidateKafkaClusterBindingDomainService;
import io.gravitee.apim.core.cluster.exception.ClusterBindingNotAllowedException;
import io.gravitee.apim.core.exception.NotAllowedDomainException;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.flow.domain_service.FlowValidationDomainService;
import io.gravitee.apim.core.flow.exception.InvalidFlowException;
import io.gravitee.apim.core.permission.domain_service.PermissionDomainService;
import io.gravitee.apim.core.plugin.query_service.EntrypointPluginQueryService;
import io.gravitee.apim.core.policy.domain_service.PolicyValidationDomainService;
import io.gravitee.apim.core.secret.domain_service.SecretReferencePermissionDomainService;
import io.gravitee.apim.infra.credential.SpelSecretExpressionParser;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.analytics.Analytics;
import io.gravitee.definition.model.v4.analytics.logging.Logging;
import io.gravitee.definition.model.v4.endpointgroup.Endpoint;
import io.gravitee.definition.model.v4.endpointgroup.EndpointGroup;
import io.gravitee.definition.model.v4.failover.Failover;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.flow.selector.Selector;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.listener.Listener;
import io.gravitee.definition.model.v4.listener.http.HttpListener;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.resource.Resource;
import io.gravitee.definition.model.v4.service.Service;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.ApiMetadataEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.api.ApiLifecycleState;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.NewApiEntity;
import io.gravitee.rest.api.model.v4.api.UpdateApiEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.exceptions.DynamicPropertiesInvalidException;
import io.gravitee.rest.api.service.exceptions.InvalidDataException;
import io.gravitee.rest.api.service.exceptions.LifecycleStateChangeNotAllowedException;
import io.gravitee.rest.api.service.v4.ApiServicePluginService;
import io.gravitee.rest.api.service.v4.EndpointConnectorPluginService;
import io.gravitee.rest.api.service.v4.EntrypointConnectorPluginService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.exception.ApiTypeException;
import io.gravitee.rest.api.service.v4.exception.ListenerMissingException;
import io.gravitee.rest.api.service.v4.impl.validation.ListenerValidationServiceImpl;
import io.gravitee.rest.api.service.v4.validation.AnalyticsValidationService;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import io.gravitee.rest.api.service.v4.validation.CorsValidationService;
import io.gravitee.rest.api.service.v4.validation.EndpointGroupsValidationService;
import io.gravitee.rest.api.service.v4.validation.FlowValidationService;
import io.gravitee.rest.api.service.v4.validation.GroupValidationService;
import io.gravitee.rest.api.service.v4.validation.ListenerValidationService;
import io.gravitee.rest.api.service.v4.validation.PlanValidationService;
import io.gravitee.rest.api.service.v4.validation.ResourcesValidationService;
import io.gravitee.rest.api.service.v4.validation.TagsValidationService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * @author Florent CHAMFROY (florent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiValidationServiceImplTest {

    private static final String STORE_REFERENCE = "{#secrets.get('/gravitee/db-password:value?envId=DEFAULT')}";
    private static final String FROM_GRANT = "{#secrets.fromGrant('ctx-1', #secret_field_access_control_var)}";
    private static final String PROSE_LOOKUP = "#secrets.get('/vault/secret/db:password')";

    @Mock
    private TagsValidationService tagsValidationService;

    @Mock
    private GroupValidationService groupValidationService;

    @Mock
    private ListenerValidationService listenerValidationService;

    @Mock
    private EndpointGroupsValidationService endpointGroupsValidationService;

    @Mock
    private FlowValidationService flowValidationService;

    @Mock
    private ResourcesValidationService resourcesValidationService;

    @Mock
    private AnalyticsValidationService loggingValidationService;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private PlanValidationService planValidationService;

    @Mock
    private ApiServicePluginService apiServicePluginService;

    private ApiValidationService apiValidationService;

    @Mock
    private FlowValidationDomainService flowValidationDomainService;

    @Mock
    private ApiProductQueryService apiProductQueryService;

    @Mock
    private ValidateKafkaClusterBindingDomainService validateKafkaClusterBindingDomainService;

    @Mock
    private ClusterBindingPermissionDomainService clusterBindingPermissionDomainService;

    @Mock
    private SecretReferencePermissionDomainService secretReferencePermissionDomainService;

    @BeforeEach
    public void setUp() throws Exception {
        apiValidationService = new ApiValidationServiceImpl(
            tagsValidationService,
            groupValidationService,
            listenerValidationService,
            endpointGroupsValidationService,
            flowValidationService,
            resourcesValidationService,
            loggingValidationService,
            planSearchService,
            planValidationService,
            apiServicePluginService,
            flowValidationDomainService,
            apiProductQueryService,
            validateKafkaClusterBindingDomainService,
            clusterBindingPermissionDomainService,
            secretReferencePermissionDomainService,
            new ObjectMapper()
        );
    }

    @Test
    public void shouldCallOtherServicesWhenValidatingNewApiEntity() {
        PrimaryOwnerEntity primaryOwnerEntity = new PrimaryOwnerEntity();
        NewApiEntity newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.PROXY);
        apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, primaryOwnerEntity);

        verify(tagsValidationService, times(1)).validateAndSanitize(GraviteeContext.getExecutionContext(), null, null);
        verify(groupValidationService, times(1)).validateAndSanitize(
            GraviteeContext.getExecutionContext(),
            null,
            null,
            null,
            primaryOwnerEntity,
            true
        );
        verify(listenerValidationService, times(1)).validateAndSanitizeHttpV4(GraviteeContext.getExecutionContext(), null, null, null);
        verify(endpointGroupsValidationService, times(1)).validateAndSanitizeHttpV4(newApiEntity.getType(), null);
        verify(loggingValidationService, times(1)).validateAndSanitize(GraviteeContext.getExecutionContext(), newApiEntity.getType(), null);
        verify(flowValidationService, times(1)).validateAndSanitize(newApiEntity.getType(), null);
        verify(resourcesValidationService, never()).validateAndSanitize(any());
        verify(planValidationService, never()).validateAndSanitize(any(), any());
        verify(flowValidationDomainService, times(1)).validatePathParameters(any(), any(), any());
        verify(validateKafkaClusterBindingDomainService).validate(
            GraviteeContext.getExecutionContext().getEnvironmentId(),
            newApiEntity.getEndpointGroups()
        );
    }

    @Test
    public void shouldReportAMissingClusterConnectionBeforeTheEndpointPluginSchema() {
        NewApiEntity newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.MESSAGE);
        doThrow(new InvalidDataException("must set the connectionCrossId"))
            .when(validateKafkaClusterBindingDomainService)
            .validateConnectionsAreSet(any());

        assertThatThrownBy(() ->
            apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity())
        )
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("must set the connectionCrossId");
        verify(endpointGroupsValidationService, never()).validateAndSanitizeHttpV4(any(), any());
    }

    @Test
    public void shouldReportAMissingClusterConnectionBeforeTheEndpointPluginSchemaOnUpdate() {
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.MESSAGE);
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.MESSAGE);
        existingApiEntity.setLifecycleState(CREATED);
        doThrow(new InvalidDataException("must set the connectionCrossId"))
            .when(validateKafkaClusterBindingDomainService)
            .validateConnectionsAreSet(any());

        assertThatThrownBy(() ->
            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            )
        )
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("must set the connectionCrossId");
        verify(endpointGroupsValidationService, never()).validateAndSanitizeHttpV4(any(), any());
    }

    @Test
    public void shouldReportAMissingClusterConnectionBeforeTheEndpointPluginSchemaOnImport() {
        var apiEntity = new ApiEntity();
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        apiEntity.setType(ApiType.MESSAGE);
        apiEntity.setListeners(List.of(new HttpListener()));
        doThrow(new InvalidDataException("must set the connectionCrossId"))
            .when(validateKafkaClusterBindingDomainService)
            .validateConnectionsAreSet(any());

        assertThatThrownBy(() ->
            apiValidationService.validateAndSanitizeImportApiForCreation(
                GraviteeContext.getExecutionContext(),
                apiEntity,
                new PrimaryOwnerEntity()
            )
        )
            .isInstanceOf(InvalidDataException.class)
            .hasMessage("must set the connectionCrossId");
        verify(endpointGroupsValidationService, never()).validateAndSanitizeHttpV4(any(), any());
    }

    @Test
    public void shouldCallOtherServicesWhenValidatingImportApiForCreation() {
        PrimaryOwnerEntity primaryOwnerEntity = new PrimaryOwnerEntity();
        var apiEntity = new ApiEntity();
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        apiEntity.setType(ApiType.PROXY);
        apiEntity.setLifecycleState(CREATED);
        List<Listener> listeners = List.of(new HttpListener());
        apiEntity.setListeners(listeners);
        apiValidationService.validateAndSanitizeImportApiForCreation(GraviteeContext.getExecutionContext(), apiEntity, primaryOwnerEntity);

        assertNull(apiEntity.getLifecycleState());

        verify(tagsValidationService, times(1)).validateAndSanitize(GraviteeContext.getExecutionContext(), null, Set.of());
        verify(groupValidationService, times(1)).validateAndSanitize(
            GraviteeContext.getExecutionContext(),
            null,
            null,
            null,
            primaryOwnerEntity,
            true
        );
        verify(listenerValidationService, times(1)).validateAndSanitizeHttpV4(GraviteeContext.getExecutionContext(), null, listeners, null);
        verify(endpointGroupsValidationService, times(1)).validateAndSanitizeHttpV4(apiEntity.getType(), null);
        verify(loggingValidationService, times(1)).validateAndSanitize(GraviteeContext.getExecutionContext(), apiEntity.getType(), null);
        verify(flowValidationService, times(1)).validateAndSanitize(apiEntity.getType(), null, Set.of());
        verify(resourcesValidationService, times(1)).validateAndSanitize(List.of());
        verify(planValidationService, times(1)).validateAndSanitize(apiEntity.getType(), Set.of(), Set.of());
        verify(flowValidationDomainService, times(1)).validatePathParameters(any(), any(), any());
        verify(validateKafkaClusterBindingDomainService).validate(
            GraviteeContext.getExecutionContext().getEnvironmentId(),
            apiEntity.getEndpointGroups()
        );
    }

    @Test
    public void shouldValidateNewApiThrowExceptionWhenDefinitionVersionNull() {
        assertThrows(InvalidDataException.class, () -> {
            NewApiEntity newApiEntity = new NewApiEntity();
            newApiEntity.setDefinitionVersion(null);

            apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity());
        });
    }

    @Test
    public void shouldValidateNewApiThrowExceptionWhenApiTypeNull() {
        assertThrows(InvalidDataException.class, () -> {
            NewApiEntity newApiEntity = new NewApiEntity();
            apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity());
        });
    }

    @Test
    public void shouldThrowExceptionBecauseMustNotSetDefinitionVersionToNull() {
        assertThrows(InvalidDataException.class, () -> {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(null);
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        });
    }

    @Test
    public void shouldThrowExceptionBecauseDefinitionVersionNotV4() {
        assertThrows(InvalidDataException.class, () -> {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V2);
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        });
    }

    @Test
    public void shouldThrowExceptionBecauseMustNotSetApiTypeToNull() {
        assertThrows(InvalidDataException.class, () -> {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            updateApiEntity.setType(null);
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            existingApiEntity.setType(ApiType.MESSAGE);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        });
    }

    @Test
    public void shouldThrowExceptionBecauseMustNotChangeApiType() {
        assertThrows(ApiTypeException.class, () -> {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            updateApiEntity.setType(ApiType.PROXY);
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            existingApiEntity.setType(ApiType.MESSAGE);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        });
    }

    @Test
    public void shouldReUseExistingLifecycleIfNotProvided() {
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.MESSAGE);
        updateApiEntity.setLifecycleState(null);
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.MESSAGE);
        existingApiEntity.setLifecycleState(CREATED);

        apiValidationService.validateAndSanitizeUpdateApi(
            GraviteeContext.getExecutionContext(),
            updateApiEntity,
            new PrimaryOwnerEntity(),
            existingApiEntity
        );
        assertEquals(CREATED, updateApiEntity.getLifecycleState());
    }

    @Test
    public void shouldNotChangeLifecycleStateFromUnpublishedToCreated() {
        assertUpdate(UNPUBLISHED, CREATED, true);
        assertUpdate(UNPUBLISHED, PUBLISHED, false);
        assertUpdate(UNPUBLISHED, UNPUBLISHED, false);
        assertUpdate(UNPUBLISHED, ARCHIVED, false);
    }

    @Test
    public void shouldNotUpdateADeprecatedApiIfNotArchived() {
        assertUpdate(DEPRECATED, CREATED, true);
        assertUpdate(DEPRECATED, PUBLISHED, true);
        assertUpdate(DEPRECATED, UNPUBLISHED, true);
        assertUpdate(DEPRECATED, ARCHIVED, false);
        assertUpdate(DEPRECATED, DEPRECATED, false);
    }

    @Test
    public void shouldNotChangeLifecycleStateFromArchived() {
        assertUpdate(ARCHIVED, CREATED, true);
        assertUpdate(ARCHIVED, PUBLISHED, true);
        assertUpdate(ARCHIVED, UNPUBLISHED, true);
        assertUpdate(ARCHIVED, DEPRECATED, true);
        assertUpdate(ARCHIVED, ARCHIVED, false);
    }

    @Test
    public void shouldAllowCreatedToOtherStatesWhenNotInReview() {
        assertUpdate(CREATED, PUBLISHED, false);
        assertUpdate(CREATED, UNPUBLISHED, false);
        assertUpdate(CREATED, DEPRECATED, false);
        assertUpdate(CREATED, ARCHIVED, false);
        assertUpdate(CREATED, CREATED, false);
    }

    @Test
    public void shouldAllowPublishedToOtherStates() {
        assertUpdate(PUBLISHED, CREATED, false);
        assertUpdate(PUBLISHED, UNPUBLISHED, false);
        assertUpdate(PUBLISHED, DEPRECATED, false);
        assertUpdate(PUBLISHED, ARCHIVED, false);
        assertUpdate(PUBLISHED, PUBLISHED, false);
    }

    @Test
    public void shouldNotChangeLifecycleStateFromCreatedInReview() throws TechnicalException {
        assertThrows(LifecycleStateChangeNotAllowedException.class, () -> {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            updateApiEntity.setType(ApiType.MESSAGE);
            updateApiEntity.setLifecycleState(PUBLISHED);

            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            existingApiEntity.setType(ApiType.MESSAGE);
            existingApiEntity.setLifecycleState(CREATED);
            existingApiEntity.setWorkflowState(IN_REVIEW);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        });
    }

    @Test
    public void canDeployWithOnePublishedPlan() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(
            Set.of(PlanEntity.builder().status(PlanStatus.PUBLISHED).build())
        );
        assertTrue(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void canDeployWithOneDeprecatedPlan() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(
            Set.of(PlanEntity.builder().status(PlanStatus.DEPRECATED).build())
        );
        assertTrue(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void cannotDeployWithNoPlan() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(Set.of());
        when(apiProductQueryService.findByApiId(apiId)).thenReturn(Set.of());
        assertFalse(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void canDeployWithNoPlanWhenPartOfApiProductWithPublishedPlan() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";
        final String environmentId = executionContext.getEnvironmentId();
        final String productId = "product-1";

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(Set.of());
        when(apiProductQueryService.findByApiId(apiId)).thenReturn(
            Set.of(ApiProduct.builder().id(productId).environmentId(environmentId).build())
        );
        when(planSearchService.findByApiProduct(executionContext, productId)).thenReturn(
            Set.of(PlanEntity.builder().status(PlanStatus.PUBLISHED).build())
        );
        assertTrue(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void cannotDeployWithNoPlanWhenPartOfApiProductWithNoPlans() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";
        final String environmentId = executionContext.getEnvironmentId();

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(Set.of());
        when(apiProductQueryService.findByApiId(apiId)).thenReturn(
            Set.of(ApiProduct.builder().id("product-1").environmentId(environmentId).build())
        );
        when(planSearchService.findByApiProduct(executionContext, "product-1")).thenReturn(Set.of());
        assertFalse(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void cannotDeployWithNoActivePlan() {
        final ExecutionContext executionContext = GraviteeContext.getExecutionContext();
        final String apiId = "api-id";

        when(planSearchService.findByApi(executionContext, apiId, false)).thenReturn(
            Set.of(PlanEntity.builder().status(PlanStatus.STAGING).build(), PlanEntity.builder().status(PlanStatus.CLOSED).build())
        );
        when(apiProductQueryService.findByApiId(apiId)).thenReturn(Set.of());
        assertFalse(apiValidationService.canDeploy(executionContext, apiId));
    }

    @Test
    public void shouldSanitizeApiDefinitionOnUpdate() {
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.MESSAGE);
        updateApiEntity.setDescription("\"A<img src=\\\"../../../image.png\\\"> Description\"");

        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDescription("Old description");
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.MESSAGE);
        existingApiEntity.setLifecycleState(CREATED);

        assertEquals("\"A Description\"", updateApiEntity.getDescription());

        apiValidationService.validateAndSanitizeUpdateApi(
            GraviteeContext.getExecutionContext(),
            updateApiEntity,
            new PrimaryOwnerEntity(),
            existingApiEntity
        );
        assertEquals("\"A Description\"", updateApiEntity.getDescription());
        verify(validateKafkaClusterBindingDomainService).validate(
            GraviteeContext.getExecutionContext().getEnvironmentId(),
            existingApiEntity.getEndpointGroups(),
            updateApiEntity.getEndpointGroups()
        );
    }

    @Test
    public void shouldCheckTheClusterBindingsAnUpdateChangesAgainstTheAuthenticatedUser() {
        authenticateAs("user-id");
        try {
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            updateApiEntity.setType(ApiType.MESSAGE);
            updateApiEntity.setEndpointGroups(List.of(kafkaClusterGroup("sasl")));
            when(
                endpointGroupsValidationService.validateAndSanitizeHttpV4(ApiType.MESSAGE, updateApiEntity.getEndpointGroups())
            ).thenReturn(updateApiEntity.getEndpointGroups());
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            existingApiEntity.setType(ApiType.MESSAGE);
            existingApiEntity.setLifecycleState(CREATED);
            existingApiEntity.setEndpointGroups(List.of(kafkaClusterGroup("plain")));

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );

            verify(clusterBindingPermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                List.of(new ClusterUse("prod", "plain")),
                List.of(new ClusterUse("prod", "sasl"))
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_check_the_secret_references_of_a_new_api_against_the_authenticated_user() {
        authenticateAs("user-id");
        try {
            NewApiEntity newApiEntity = new NewApiEntity();
            newApiEntity.setType(ApiType.PROXY);

            apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity());

            verify(secretReferencePermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                null,
                newApiEntity
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_check_the_secret_references_an_update_adds_against_the_authenticated_user() {
        authenticateAs("user-id");
        try {
            ApiEntity existingApiEntity = new ApiEntity();
            existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            existingApiEntity.setType(ApiType.PROXY);
            var existingFlows = List.of(flowReading("before"));
            existingApiEntity.setFlows(existingFlows);
            UpdateApiEntity updateApiEntity = new UpdateApiEntity();
            updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
            updateApiEntity.setType(ApiType.PROXY);
            updateApiEntity.setListeners(List.of(new HttpListener()));
            var updatedFlows = List.of(flowReading("after"));
            updateApiEntity.setFlows(updatedFlows);

            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );

            verify(secretReferencePermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                existingApiEntity,
                updateApiEntity
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_refuse_a_store_reference_an_update_moves_from_a_plan_into_the_api_flows_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var flowWithAReference = flowReading("{#secrets.get('/gravitee/db-password:value?envId=DEFAULT')}");
        var plan = new PlanEntity();
        plan.setFlows(List.of(flowWithAReference));
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.PROXY);
        existingApiEntity.setPlans(Set.of(plan));
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.PROXY);
        updateApiEntity.setListeners(List.of(new HttpListener()));
        updateApiEntity.setPlans(Set.of(plan));
        updateApiEntity.setFlows(List.of(flowWithAReference));
        authenticateAs("user-id");
        try {
            assertThatThrownBy(() ->
                service.validateAndSanitizeUpdateApi(
                    GraviteeContext.getExecutionContext(),
                    updateApiEntity,
                    new PrimaryOwnerEntity(),
                    existingApiEntity
                )
            ).isInstanceOf(NotAllowedDomainException.class);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_keep_the_store_references_an_update_leaves_in_place_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var flowWithAReference = flowReading("{#secrets.get('/gravitee/db-password:value?envId=DEFAULT')}");
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.PROXY);
        existingApiEntity.setFlows(List.of(flowWithAReference));
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.PROXY);
        updateApiEntity.setListeners(List.of(new HttpListener()));
        updateApiEntity.setFlows(List.of(flowWithAReference));
        authenticateAs("user-id");
        try {
            assertThatCode(() ->
                service.validateAndSanitizeUpdateApi(
                    GraviteeContext.getExecutionContext(),
                    updateApiEntity,
                    new PrimaryOwnerEntity(),
                    existingApiEntity
                )
            ).doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_refuse_an_update_that_calls_the_internal_secret_functions_of_the_gateway() {
        var service = withARealSecretReferenceCheck();
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.PROXY);
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.PROXY);
        updateApiEntity.setListeners(List.of(new HttpListener()));
        updateApiEntity.setFlows(List.of(flowReading("{#secrets.fromGrant('ctx-1', #secret_field_access_control_var)}")));
        authenticateAs("user-id");
        try {
            assertThatThrownBy(() ->
                service.validateAndSanitizeUpdateApi(
                    GraviteeContext.getExecutionContext(),
                    updateApiEntity,
                    new PrimaryOwnerEntity(),
                    existingApiEntity
                )
            ).isInstanceOf(ValidationDomainException.class);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_refuse_an_update_that_adds_a_store_reference_to_the_logging_condition_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setAnalytics(loggingWhen(STORE_REFERENCE));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).isInstanceOf(NotAllowedDomainException.class);
    }

    @Test
    public void should_refuse_an_update_that_calls_the_internal_secret_functions_in_the_message_logging_condition() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        var analytics = new Analytics();
        analytics.setLogging(Logging.builder().messageCondition(FROM_GRANT).build());
        updateApiEntity.setAnalytics(analytics);

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    public void should_refuse_an_update_that_calls_the_internal_secret_functions_in_the_failover_condition() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setFailover(Failover.builder().enabled(true).failureCondition(FROM_GRANT).build());

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    public void should_refuse_an_update_that_adds_a_store_reference_to_the_api_name_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setName(STORE_REFERENCE);

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).isInstanceOf(NotAllowedDomainException.class);
    }

    @Test
    public void should_refuse_a_store_reference_an_update_moves_from_the_api_name_into_the_logging_condition_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var existingApiEntity = anExistingApi();
        existingApiEntity.setName(STORE_REFERENCE);
        var updateApiEntity = anUpdate();
        updateApiEntity.setAnalytics(loggingWhen(STORE_REFERENCE));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, existingApiEntity)).isInstanceOf(NotAllowedDomainException.class);
    }

    @Test
    public void should_keep_a_store_reference_an_update_leaves_in_the_logging_condition_without_the_secret_read_permission() {
        var service = withARealSecretReferenceCheck();
        var existingApiEntity = anExistingApi();
        existingApiEntity.setAnalytics(loggingWhen(STORE_REFERENCE));
        var updateApiEntity = anUpdate();
        updateApiEntity.setAnalytics(loggingWhen(STORE_REFERENCE));

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, existingApiEntity)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_update_an_api_whose_description_labels_and_metadata_newly_mention_secrets(String prose) {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setDescription(prose);
        updateApiEntity.setLabels(List.of(prose));
        updateApiEntity.setMetadata(List.of(metadataOf(prose)));

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_update_another_field_of_an_api_whose_description_labels_and_metadata_mention_secrets(String prose) {
        var service = withARealSecretReferenceCheck();
        var existingApiEntity = anExistingApi();
        existingApiEntity.setDescription(prose);
        existingApiEntity.setLabels(List.of(prose));
        var updateApiEntity = anUpdate();
        updateApiEntity.setName("Renamed");
        updateApiEntity.setDescription(prose);
        updateApiEntity.setLabels(List.of(prose));
        updateApiEntity.setMetadata(List.of(metadataOf(prose)));

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, existingApiEntity)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_create_an_api_whose_description_mentions_secrets(String prose) {
        var service = withARealSecretReferenceCheck();
        var newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.PROXY);
        newApiEntity.setDescription(prose);
        authenticateAs("user-id");
        try {
            assertThatCode(() ->
                service.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity())
            ).doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_import_an_api_whose_description_and_labels_mention_secrets(String prose) {
        var service = withARealSecretReferenceCheck();
        var apiEntity = anExistingApi();
        apiEntity.setListeners(List.of(new HttpListener()));
        apiEntity.setDescription(prose);
        apiEntity.setLabels(List.of(prose));
        authenticateAs("user-id");
        try {
            assertThatCode(() ->
                service.validateAndSanitizeImportApiForCreation(GraviteeContext.getExecutionContext(), apiEntity, new PrimaryOwnerEntity())
            ).doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_update_an_api_whose_plans_flows_and_resources_mention_secrets_in_names_and_descriptions(String prose) {
        var service = withARealSecretReferenceCheck();
        var existingApiEntity = anExistingApi();
        existingApiEntity.setFlows(List.of(flowDescribedAs(prose)));
        var updateApiEntity = anUpdate();
        updateApiEntity.setPlans(Set.of(planDescribedAs(prose)));
        updateApiEntity.setFlows(List.of(flowDescribedAs(prose)));
        updateApiEntity.setResources(List.of(resourceNamed(prose)));

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, existingApiEntity)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_import_an_api_whose_plans_flows_and_resources_mention_secrets_in_names_and_descriptions(String prose) {
        var service = withARealSecretReferenceCheck();
        var apiEntity = anExistingApi();
        apiEntity.setListeners(List.of(new HttpListener()));
        apiEntity.setPlans(Set.of(planDescribedAs(prose)));
        apiEntity.setFlows(List.of(flowDescribedAs(prose)));
        apiEntity.setResources(List.of(resourceNamed(prose)));
        authenticateAs("user-id");
        try {
            assertThatCode(() ->
                service.validateAndSanitizeImportApiForCreation(GraviteeContext.getExecutionContext(), apiEntity, new PrimaryOwnerEntity())
            ).doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "Ships the C# secrets client", "## How to\n# secrets\n", "ask in #secrets-team", PROSE_LOOKUP })
    public void should_create_an_api_whose_flows_mention_secrets_in_names_and_descriptions(String prose) {
        var service = withARealSecretReferenceCheck();
        var newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.PROXY);
        newApiEntity.setName(prose);
        newApiEntity.setFlows(List.of(flowDescribedAs(prose)));
        authenticateAs("user-id");
        try {
            assertThatCode(() ->
                service.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity())
            ).doesNotThrowAnyException();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_refuse_an_update_that_uses_secrets_in_an_endpoint_name_naming_the_field() {
        var service = withARealSecretReferenceCheck();
        givenEndpointGroupsKeptAsSent();
        var updateApiEntity = anUpdate();
        updateApiEntity.setEndpointGroups(List.of(endpointGroupNamed(FROM_GRANT)));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi()))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("/endpointGroups/0/name");
    }

    @Test
    public void should_refuse_an_update_that_uses_secrets_in_a_flow_step_condition_naming_the_field() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setFlows(List.of(flowWhen("{#request.headers['x'][0] == '#secrets-team'}")));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi()))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("/flows/0/request/0/condition");
    }

    @Test
    public void should_refuse_an_update_that_uses_secrets_in_a_plugin_configuration_naming_the_field() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setFlows(List.of(flowReading("{ " + PROSE_LOOKUP + "}")));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi()))
            .isInstanceOf(ValidationDomainException.class)
            .hasMessageContaining("/flows/0/request/0/configuration/addHeaders/0/value")
            .hasMessageNotContaining("/vault/");
    }

    @ParameterizedTest
    @ValueSource(
        strings = { "Ships the C# secrets client", "ask in #secrets-team", "https://docs.example.com/guide#secrets", PROSE_LOOKUP }
    )
    public void should_update_an_api_whose_endpoint_names_conditions_and_plugin_configurations_mention_secrets_outside_expressions(
        String prose
    ) {
        var service = withARealSecretReferenceCheck();
        givenEndpointGroupsKeptAsSent();
        var updateApiEntity = anUpdate();
        updateApiEntity.setEndpointGroups(List.of(endpointGroupNamed(prose)));
        updateApiEntity.setFlows(List.of(flowWhen("{#request.headers['x'] != null} " + prose), flowReading(prose)));

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).doesNotThrowAnyException();
    }

    @Test
    public void should_update_another_field_of_an_api_whose_flows_keep_a_secrets_use_an_older_version_accepted() {
        var service = withARealSecretReferenceCheck();
        var flows = List.of(flowReading("{ #secrets.get('/vault/secret/db:password')}"));
        var existingApiEntity = anExistingApi();
        existingApiEntity.setFlows(flows);
        var updateApiEntity = anUpdate();
        updateApiEntity.setName("Renamed");
        updateApiEntity.setFlows(flows);

        assertThatCode(() -> updateAsAUser(service, updateApiEntity, existingApiEntity)).doesNotThrowAnyException();
    }

    @Test
    public void should_refuse_an_update_that_adds_a_secrets_use_an_older_version_accepted() {
        var service = withARealSecretReferenceCheck();
        var updateApiEntity = anUpdate();
        updateApiEntity.setFlows(List.of(flowReading("{ #secrets.get('/vault/secret/db:password')}")));

        assertThatThrownBy(() -> updateAsAUser(service, updateApiEntity, anExistingApi())).isInstanceOf(ValidationDomainException.class);
    }

    @Test
    public void should_check_the_secret_references_of_an_imported_api_against_the_authenticated_user() {
        authenticateAs("user-id");
        try {
            ApiEntity apiEntity = new ApiEntity();
            apiEntity.setDefinitionVersion(DefinitionVersion.V4);
            apiEntity.setType(ApiType.PROXY);
            apiEntity.setListeners(List.of(new HttpListener()));

            apiValidationService.validateAndSanitizeImportApiForCreation(
                GraviteeContext.getExecutionContext(),
                apiEntity,
                new PrimaryOwnerEntity()
            );

            verify(secretReferencePermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                null,
                apiEntity
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void shouldCheckTheClusterBindingsOfANewApiAgainstTheAuthenticatedUser() {
        authenticateAs("user-id");
        try {
            NewApiEntity newApiEntity = new NewApiEntity();
            newApiEntity.setType(ApiType.MESSAGE);
            newApiEntity.setEndpointGroups(List.of(kafkaClusterGroup("plain")));
            when(endpointGroupsValidationService.validateAndSanitizeHttpV4(ApiType.MESSAGE, newApiEntity.getEndpointGroups())).thenReturn(
                newApiEntity.getEndpointGroups()
            );

            apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, new PrimaryOwnerEntity());

            verify(clusterBindingPermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                List.of(),
                List.of(new ClusterUse("prod", "plain"))
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void should_refuse_a_cluster_binding_on_permission_before_checking_the_cluster() {
        authenticateAs("user-id");
        try {
            NewApiEntity newApiEntity = new NewApiEntity();
            newApiEntity.setType(ApiType.MESSAGE);
            newApiEntity.setEndpointGroups(List.of(kafkaClusterGroup("plain")));
            when(endpointGroupsValidationService.validateAndSanitizeHttpV4(ApiType.MESSAGE, newApiEntity.getEndpointGroups())).thenReturn(
                newApiEntity.getEndpointGroups()
            );
            doThrow(new ClusterBindingNotAllowedException("Production"))
                .when(clusterBindingPermissionDomainService)
                .validate(any(), any(), any(), anyCollection(), anyCollection());

            assertThatThrownBy(() ->
                apiValidationService.validateAndSanitizeNewApi(
                    GraviteeContext.getExecutionContext(),
                    newApiEntity,
                    new PrimaryOwnerEntity()
                )
            ).isInstanceOf(ClusterBindingNotAllowedException.class);
            verify(validateKafkaClusterBindingDomainService, never()).validate(any(), any());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    public void shouldCheckTheClusterBindingsOfAnImportedApiAgainstTheAuthenticatedUser() {
        authenticateAs("user-id");
        try {
            ApiEntity apiEntity = new ApiEntity();
            apiEntity.setDefinitionVersion(DefinitionVersion.V4);
            apiEntity.setType(ApiType.MESSAGE);
            apiEntity.setListeners(List.of(new HttpListener()));
            apiEntity.setEndpointGroups(List.of(kafkaClusterGroup("plain")));
            when(endpointGroupsValidationService.validateAndSanitizeHttpV4(ApiType.MESSAGE, apiEntity.getEndpointGroups())).thenReturn(
                apiEntity.getEndpointGroups()
            );

            apiValidationService.validateAndSanitizeImportApiForCreation(
                GraviteeContext.getExecutionContext(),
                apiEntity,
                new PrimaryOwnerEntity()
            );

            verify(clusterBindingPermissionDomainService).validate(
                GraviteeContext.getExecutionContext().getOrganizationId(),
                GraviteeContext.getExecutionContext().getEnvironmentId(),
                "user-id",
                List.of(),
                List.of(new ClusterUse("prod", "plain"))
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private ApiValidationServiceImpl withARealSecretReferenceCheck() {
        return new ApiValidationServiceImpl(
            tagsValidationService,
            groupValidationService,
            listenerValidationService,
            endpointGroupsValidationService,
            flowValidationService,
            resourcesValidationService,
            loggingValidationService,
            planSearchService,
            planValidationService,
            apiServicePluginService,
            flowValidationDomainService,
            apiProductQueryService,
            validateKafkaClusterBindingDomainService,
            clusterBindingPermissionDomainService,
            new SecretReferencePermissionDomainService(
                new SpelSecretExpressionParser(),
                mock(PermissionDomainService.class),
                new CredentialCrudServiceInMemory(),
                new ObjectMapper()
            ),
            new ObjectMapper()
        );
    }

    private static ApiEntity anExistingApi() {
        var existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.PROXY);
        return existingApiEntity;
    }

    private static UpdateApiEntity anUpdate() {
        var updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.PROXY);
        updateApiEntity.setListeners(List.of(new HttpListener()));
        return updateApiEntity;
    }

    private static void updateAsAUser(ApiValidationServiceImpl service, UpdateApiEntity updateApiEntity, ApiEntity existingApiEntity) {
        authenticateAs("user-id");
        try {
            service.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void givenEndpointGroupsKeptAsSent() {
        when(endpointGroupsValidationService.validateAndSanitizeHttpV4(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
    }

    private static PlanEntity planDescribedAs(String prose) {
        return PlanEntity.builder()
            .id("plan-1")
            .name(prose)
            .description(prose)
            .characteristics(List.of(prose))
            .commentMessage(prose)
            .flows(List.of(flowDescribedAs(prose)))
            .build();
    }

    private static Flow flowDescribedAs(String prose) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setName(prose);
        step.setDescription(prose);
        var flow = new Flow();
        flow.setName(prose);
        flow.setRequest(List.of(step));
        return flow;
    }

    private static EndpointGroup endpointGroupNamed(String prose) {
        return EndpointGroup.builder()
            .name(prose)
            .type("http-proxy")
            .endpoints(List.of(Endpoint.builder().name(prose).type("http-proxy").build()))
            .build();
    }

    private static Resource resourceNamed(String prose) {
        return Resource.builder().name(prose).type("cache").build();
    }

    private static ApiMetadataEntity metadataOf(String value) {
        var metadata = new ApiMetadataEntity();
        metadata.setKey("support");
        metadata.setName("Support");
        metadata.setValue(value);
        return metadata;
    }

    private static Analytics loggingWhen(String condition) {
        var analytics = new Analytics();
        analytics.setLogging(Logging.builder().condition(condition).build());
        return analytics;
    }

    private static Flow flowReading(String reference) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setConfiguration("{\"addHeaders\":[{\"name\":\"Authorization\",\"value\":\"" + reference + "\"}]}");
        var flow = new Flow();
        flow.setRequest(List.of(step));
        return flow;
    }

    private static Flow flowWhen(String condition) {
        var step = new Step();
        step.setPolicy("transform-headers");
        step.setCondition(condition);
        var flow = new Flow();
        flow.setRequest(List.of(step));
        return flow;
    }

    private static void authenticateAs(String userId) {
        var authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(new UserDetails(userId, "", List.of()));
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
    }

    private static EndpointGroup kafkaClusterGroup(String connectionCrossId) {
        return EndpointGroup.builder()
            .name("default-group")
            .type("kafka")
            .sharedConfiguration("{\"mode\":\"CLUSTER\",\"clusterCrossId\":\"prod\"}")
            .endpoints(
                List.of(
                    Endpoint.builder()
                        .name("default")
                        .type("kafka")
                        .inheritConfiguration(true)
                        .configuration("{\"connectionCrossId\":\"" + connectionCrossId + "\"}")
                        .build()
                )
            )
            .build();
    }

    @Test
    public void shouldSanitizeApiDefinitionOnCreateFromImport() {
        PrimaryOwnerEntity primaryOwnerEntity = new PrimaryOwnerEntity();
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        apiEntity.setType(ApiType.PROXY);
        apiEntity.setLifecycleState(CREATED);
        apiEntity.setDescription("\"A<img src=\\\"../../../image.png\\\"> Description\"");
        apiEntity.setListeners(List.of(new HttpListener()));

        apiValidationService.validateAndSanitizeImportApiForCreation(GraviteeContext.getExecutionContext(), apiEntity, primaryOwnerEntity);

        assertEquals("\"A Description\"", apiEntity.getDescription());
    }

    @Test
    public void shouldThrowExceptionWhenImportApiForCreationHasNullListeners() {
        var primaryOwnerEntity = new PrimaryOwnerEntity();
        ApiEntity apiEntity = new ApiEntity();
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        apiEntity.setType(ApiType.PROXY);
        apiEntity.setListeners(null);

        assertThrows(ListenerMissingException.class, () ->
            apiValidationService.validateAndSanitizeImportApiForCreation(
                GraviteeContext.getExecutionContext(),
                apiEntity,
                primaryOwnerEntity
            )
        );
    }

    @Test
    public void shouldThrowExceptionWhenNewApiHasEmptyListeners() {
        ApiValidationService sutWithRealListenerValidation = new ApiValidationServiceImpl(
            tagsValidationService,
            groupValidationService,
            new ListenerValidationServiceImpl(
                mock(VerifyApiPathDomainService.class),
                mock(EntrypointConnectorPluginService.class),
                mock(EndpointConnectorPluginService.class),
                mock(CorsValidationService.class),
                mock(VerifyApiHostsDomainService.class)
            ),
            endpointGroupsValidationService,
            flowValidationService,
            resourcesValidationService,
            loggingValidationService,
            planSearchService,
            planValidationService,
            apiServicePluginService,
            flowValidationDomainService,
            apiProductQueryService,
            validateKafkaClusterBindingDomainService,
            clusterBindingPermissionDomainService,
            secretReferencePermissionDomainService,
            new ObjectMapper()
        );

        var primaryOwnerEntity = new PrimaryOwnerEntity();
        NewApiEntity newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.PROXY);
        newApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        newApiEntity.setListeners(List.of());

        assertThatThrownBy(() ->
            sutWithRealListenerValidation.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, primaryOwnerEntity)
        ).isInstanceOf(ListenerMissingException.class);
    }

    @Test
    public void shouldSanitizeApiDefinitionOnCreate() {
        var primaryOwnerEntity = new PrimaryOwnerEntity();
        NewApiEntity newApiEntity = new NewApiEntity();
        newApiEntity.setType(ApiType.PROXY);
        newApiEntity.setDescription("\"A<img src=\\\"../../../image.png\\\"> Description\"");

        apiValidationService.validateAndSanitizeNewApi(GraviteeContext.getExecutionContext(), newApiEntity, primaryOwnerEntity);

        assertEquals("\"A Description\"", newApiEntity.getDescription());
    }

    @Test
    public void shouldThrowWhenUpdateV4HttpFlowHasNullPathOperator() {
        ApiValidationService apiValidationServiceWithRealFlowValidation = new ApiValidationServiceImpl(
            tagsValidationService,
            groupValidationService,
            listenerValidationService,
            endpointGroupsValidationService,
            flowValidationService,
            resourcesValidationService,
            loggingValidationService,
            planSearchService,
            planValidationService,
            apiServicePluginService,
            new FlowValidationDomainService(mock(PolicyValidationDomainService.class), mock(EntrypointPluginQueryService.class)),
            apiProductQueryService,
            validateKafkaClusterBindingDomainService,
            clusterBindingPermissionDomainService,
            secretReferencePermissionDomainService,
            new ObjectMapper()
        );

        HttpSelector httpSelector = new HttpSelector();
        httpSelector.setPath("/");
        httpSelector.setPathOperator(null);

        Flow flow = new Flow();
        flow.setName("my-flow");
        flow.setSelectors(List.<Selector>of(httpSelector));

        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.PROXY);
        updateApiEntity.setLifecycleState(null);
        updateApiEntity.setFlows(List.of(flow));

        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.PROXY);
        existingApiEntity.setLifecycleState(CREATED);

        assertThatThrownBy(() ->
            apiValidationServiceWithRealFlowValidation.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            )
        )
            .isInstanceOf(InvalidFlowException.class)
            .hasMessageContaining("missing pathOperator");
    }

    private void assertUpdate(
        final ApiLifecycleState fromLifecycleState,
        final ApiLifecycleState lifecycleState,
        final boolean shouldFail
    ) {
        UpdateApiEntity updateApiEntity = new UpdateApiEntity();
        updateApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        updateApiEntity.setType(ApiType.MESSAGE);
        updateApiEntity.setLifecycleState(lifecycleState);
        ApiEntity existingApiEntity = new ApiEntity();
        existingApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        existingApiEntity.setType(ApiType.MESSAGE);
        existingApiEntity.setLifecycleState(fromLifecycleState);

        boolean failed = false;
        try {
            apiValidationService.validateAndSanitizeUpdateApi(
                GraviteeContext.getExecutionContext(),
                updateApiEntity,
                new PrimaryOwnerEntity(),
                existingApiEntity
            );
        } catch (final LifecycleStateChangeNotAllowedException ise) {
            failed = true;
        }
        if (!failed && shouldFail) {
            fail("Should not be possible to change the lifecycle state of a " + fromLifecycleState + " API to " + lifecycleState);
        }
        if (failed && !shouldFail) {
            fail("Should be possible to change the lifecycle state of a " + fromLifecycleState + " API to " + lifecycleState);
        }
    }

    @Test
    public void should_not_validate_configuration_when_dynamic_properties_disabled() {
        Service dynamicProperties = Service.builder().enabled(false).type("http-dynamic-properties").configuration("{}").build();

        apiValidationService.validateDynamicProperties(dynamicProperties);

        verify(apiServicePluginService, never()).validateApiServiceConfiguration(any(), any());
    }

    @Test
    public void should_validate_configuration_when_dynamic_properties_enabled() {
        Service dynamicProperties = Service.builder().enabled(true).type("http-dynamic-properties").configuration("{}").build();
        when(apiServicePluginService.validateApiServiceConfiguration("http-dynamic-properties", "{}")).thenReturn("{}");

        apiValidationService.validateDynamicProperties(dynamicProperties);

        verify(apiServicePluginService, times(1)).validateApiServiceConfiguration("http-dynamic-properties", "{}");
    }

    @Test
    public void should_normalize_legacy_ssl_none_values_before_validating_dynamic_properties() {
        String legacyConfiguration = "{\"ssl\":{\"trustStore\":{\"type\":\"\"}}}";
        String normalizedConfiguration = "{\"ssl\":{\"trustStore\":{\"type\":\"NONE\"}}}";
        Service dynamicProperties = Service.builder()
            .enabled(true)
            .type("http-dynamic-properties")
            .configuration(legacyConfiguration)
            .build();
        when(apiServicePluginService.validateApiServiceConfiguration("http-dynamic-properties", normalizedConfiguration)).thenReturn(
            normalizedConfiguration
        );

        apiValidationService.validateDynamicProperties(dynamicProperties);

        verify(apiServicePluginService, times(1)).validateApiServiceConfiguration("http-dynamic-properties", normalizedConfiguration);
        assertThat(dynamicProperties.getConfiguration()).isEqualTo(normalizedConfiguration);
    }

    @Test
    public void should_not_validate_when_dynamic_properties_is_null() {
        apiValidationService.validateDynamicProperties(null);

        verify(apiServicePluginService, never()).validateApiServiceConfiguration(any(), any());
    }

    @Test
    public void should_throw_when_dynamic_properties_type_is_blank() {
        Service dynamicProperties = Service.builder().enabled(true).type("").build();

        assertThatThrownBy(() -> apiValidationService.validateDynamicProperties(dynamicProperties)).isInstanceOf(
            DynamicPropertiesInvalidException.class
        );
    }
}
