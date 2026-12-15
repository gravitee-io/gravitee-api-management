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
package io.gravitee.rest.api.service.v4.impl;

import static io.gravitee.repository.management.model.Api.AuditEvent.API_ENCRYPTED_PROPERTIES_ACCESSED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_ENCRYPTED_PROPERTIES_REFRESHED;
import static io.gravitee.repository.management.model.Api.AuditEvent.API_UPDATED;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singleton;
import static java.util.Comparator.comparing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.gravitee.apim.core.api.model.property.EncryptedPropertyAuditMarker;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.deployment.service_provider.ApiDeploymentGate;
import io.gravitee.apim.core.event.model.DeploymentNumber;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.apim.infra.json.jackson.EncryptedPropertyAccessPatch;
import io.gravitee.common.event.EventManager;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.Origin;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.definition.model.v4.property.Property;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.EventLatestRepository;
import io.gravitee.repository.management.api.search.EventCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Event;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.rest.api.model.EventEntity;
import io.gravitee.rest.api.model.EventQuery;
import io.gravitee.rest.api.model.EventType;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.api.ApiDeploymentEntity;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.nativeapi.NativeApiEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EventService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.event.ApiEvent;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import io.gravitee.rest.api.service.exceptions.ApiNotDeployableException;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.processor.SynchronizationService;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiNotificationService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.ApiStateService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.PrimaryOwnerService;
import io.gravitee.rest.api.service.v4.mapper.ApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class ApiStateServiceImpl implements ApiStateService {

    private static final String INTERNAL_FLOW = "internalFlow";

    private final ApiSearchService apiSearchService;
    private final ApiRepository apiRepository;
    private final ApiMapper apiMapper;
    private final GenericApiMapper genericApiMapper;
    private final ApiNotificationService apiNotificationService;
    private final PrimaryOwnerService primaryOwnerService;
    private final AuditService auditService;
    private final EventService eventService;
    private final EventLatestRepository eventLatestRepository;
    private final ObjectMapper objectMapper;
    private final ApiMetadataService apiMetadataService;
    private final ApiValidationService apiValidationService;
    private final PlanSearchService planSearchService;
    private final ApiConverter apiConverter;
    private final SynchronizationService synchronizationService;
    private final EventManager eventManager;
    private final SearchEngineService searchEngineService;
    private final ApiDeploymentGate deploymentValidator;
    private final ApiLifecycleNotifier apiLifecycleNotifier;

    public ApiStateServiceImpl(
        @Lazy final ApiSearchService apiSearchService,
        @Lazy final ApiRepository apiRepository,
        final ApiMapper apiMapper,
        final GenericApiMapper genericApiMapper,
        @Lazy final ApiNotificationService apiNotificationService,
        @Lazy final PrimaryOwnerService primaryOwnerService,
        final AuditService auditService,
        @Lazy final EventService eventService,
        @Lazy final EventLatestRepository eventLatestRepository,
        final ObjectMapper objectMapper,
        @Lazy final ApiMetadataService apiMetadataService,
        @Lazy final ApiValidationService apiValidationService,
        final PlanSearchService planSearchService,
        final ApiConverter apiConverter,
        final SynchronizationService synchronizationService,
        final EventManager eventManager,
        final SearchEngineService searchEngineService,
        final ApiDeploymentGate deploymentValidator,
        final ApiLifecycleNotifier apiLifecycleNotifier
    ) {
        this.apiSearchService = apiSearchService;
        this.apiRepository = apiRepository;
        this.apiMapper = apiMapper;
        this.genericApiMapper = genericApiMapper;
        this.apiNotificationService = apiNotificationService;
        this.primaryOwnerService = primaryOwnerService;
        this.auditService = auditService;
        this.eventService = eventService;
        this.eventLatestRepository = eventLatestRepository;
        this.objectMapper = objectMapper;
        this.apiMetadataService = apiMetadataService;
        this.apiValidationService = apiValidationService;
        this.planSearchService = planSearchService;
        this.apiConverter = apiConverter;
        this.synchronizationService = synchronizationService;
        this.eventManager = eventManager;
        this.searchEngineService = searchEngineService;
        this.deploymentValidator = deploymentValidator;
        this.apiLifecycleNotifier = apiLifecycleNotifier;
    }

    @Override
    public GenericApiEntity deploy(
        ExecutionContext executionContext,
        String apiId,
        String authenticatedUser,
        ApiDeploymentEntity apiDeploymentEntity
    ) {
        Api api = apiSearchService.findRepositoryApiById(executionContext, apiId);
        return deployAuditedAs(executionContext, api, api, authenticatedUser, apiDeploymentEntity, API_ENCRYPTED_PROPERTIES_ACCESSED);
    }

    @Override
    public GenericApiEntity deploy(
        ExecutionContext executionContext,
        Api apiToDeploy,
        String authenticatedUser,
        ApiDeploymentEntity apiDeploymentEntity
    ) {
        Api storedApi = apiSearchService.findRepositoryApiById(executionContext, apiToDeploy.getId());
        return deployAuditedAs(
            executionContext,
            storedApi,
            apiToDeploy,
            authenticatedUser,
            apiDeploymentEntity,
            API_ENCRYPTED_PROPERTIES_ACCESSED
        );
    }

    @Override
    public GenericApiEntity redeployWithSyncedDynamicProperties(
        ExecutionContext executionContext,
        Api apiToDeploy,
        String authenticatedUser,
        ApiDeploymentEntity apiDeploymentEntity
    ) {
        Api storedApi = apiSearchService.findRepositoryApiById(executionContext, apiToDeploy.getId());
        return deployAuditedAs(
            executionContext,
            storedApi,
            apiToDeploy,
            authenticatedUser,
            apiDeploymentEntity,
            API_ENCRYPTED_PROPERTIES_REFRESHED
        );
    }

    private GenericApiEntity deployAuditedAs(
        ExecutionContext executionContext,
        Api storedApi,
        Api apiToDeploy,
        String authenticatedUser,
        ApiDeploymentEntity apiDeploymentEntity,
        Api.AuditEvent accessEvent
    ) {
        GenericApiEntity deployedApi = deploy(executionContext, storedApi, apiToDeploy, authenticatedUser, apiDeploymentEntity);
        auditEncryptedPropertiesAccess(executionContext, deployedApi, storedApi.getDeployedAt(), authenticatedUser, accessEvent);
        return notifyDeployment(executionContext, deployedApi);
    }

    /**
     * Deploys an api
     * @param apiFromDb is the api coming from database, on which the deployedAt date will be set
     * @param apiToDeploy is the api to deploy in an Event. It can defer from apiFromDb in case an ApiService is still running in background
     */
    private GenericApiEntity deploy(
        ExecutionContext executionContext,
        Api apiFromDb,
        Api apiToDeploy,
        String authenticatedUser,
        ApiDeploymentEntity apiDeploymentEntity
    ) {
        log.debug("Deploy API: {}", apiToDeploy.getId());

        if (!apiValidationService.canDeploy(executionContext, apiToDeploy)) {
            throw new ApiNotDeployableException(
                "The api {" + apiToDeploy.getId() + "} can not be deployed without at least one published plan"
            );
        }

        validateDeployable(apiToDeploy);

        // FIXME: improvement: what about updating deployedAt only when the user trigger it manually ?
        this.updateDeploymentDate(apiFromDb);
        if (apiToDeploy.getDeployedAt() == null) {
            apiToDeploy.setDeployedAt(apiFromDb.getDeployedAt());
        }
        this.deployApi(executionContext, authenticatedUser, apiDeploymentEntity, apiToDeploy);

        PrimaryOwnerEntity primaryOwner = primaryOwnerService.getPrimaryOwner(executionContext.getOrganizationId(), apiToDeploy.getId());
        return genericApiMapper.toGenericApi(apiToDeploy, primaryOwner);
    }

    private GenericApiEntity notifyDeployment(ExecutionContext executionContext, GenericApiEntity deployedApi) {
        GenericApiEntity apiWithMetadata = apiMetadataService.fetchMetadataForApi(executionContext, deployedApi);
        apiNotificationService.triggerDeployNotification(executionContext, apiWithMetadata);
        return deployedApi;
    }

    private void auditEncryptedPropertiesAccess(
        ExecutionContext executionContext,
        GenericApiEntity deployedApi,
        Date deployedAt,
        String authenticatedUser,
        Api.AuditEvent event
    ) {
        List<Property> properties = v4Properties(deployedApi);
        if (!EncryptedPropertyAuditMarker.holdsEncryptedProperty(properties)) {
            return;
        }
        auditService.createApiAuditLog(
            executionContext,
            AuditService.AuditLogData.builder()
                .properties(emptyMap())
                .event(event)
                .createdAt(deployedAt)
                .patch(EncryptedPropertyAccessPatch.of(EncryptedPropertyAuditMarker.ciphertextByKey(properties)))
                .build(),
            deployedApi.getId(),
            authenticatedUser
        );
    }

    private static List<Property> v4Properties(GenericApiEntity api) {
        return switch (api) {
            case ApiEntity httpApi -> httpApi.getProperties();
            case NativeApiEntity nativeApi -> nativeApi.getProperties();
            default -> null;
        };
    }

    private void updateDeploymentDate(Api api) {
        try {
            // add deployment date
            api.setUpdatedAt(new Date());
            api.setDeployedAt(api.getUpdatedAt());
            apiRepository.update(api);
        } catch (TechnicalException e) {
            log.error("An error occurs while trying to deploy API: {}", api.getId(), e);
            throw new TechnicalManagementException("An error occurs while trying to deploy API: " + api.getId(), e);
        }
    }

    private void deployApi(ExecutionContext executionContext, String authenticatedUser, ApiDeploymentEntity apiDeploymentEntity, Api api) {
        // Clear useless field for history
        api.setPicture(null);

        Map<String, String> properties = new HashMap<>();
        properties.put(Event.EventProperties.USER.getValue(), authenticatedUser);

        addDeploymentLabelToProperties(executionContext, api.getId(), properties, apiDeploymentEntity);

        // And create event
        eventService.createApiEvent(
            executionContext,
            singleton(executionContext.getEnvironmentId()),
            executionContext.getOrganizationId(),
            EventType.PUBLISH_API,
            api,
            properties
        );
    }

    private void addDeploymentLabelToProperties(
        ExecutionContext executionContext,
        String apiId,
        Map<String, String> properties,
        ApiDeploymentEntity apiDeploymentEntity
    ) {
        properties.put(Event.EventProperties.DEPLOYMENT_NUMBER.getValue(), latestDeploymentNumber(apiId).next().asProperty());

        if (apiDeploymentEntity != null && StringUtils.isNotEmpty(apiDeploymentEntity.getDeploymentLabel())) {
            properties.put(Event.EventProperties.DEPLOYMENT_LABEL.getValue(), apiDeploymentEntity.getDeploymentLabel());
        }
    }

    /**
     * Read from the latest event of the API rather than from its last published one, which a Guardrail change
     * republished on a started API leaves behind. A start opens the next number: a gateway that missed the stop, the
     * two falling within one synchronization, sees the start alone and takes it only under another number.
     */
    private DeploymentNumber deploymentNumberOf(EventType eventType, String apiId) {
        var latest = latestDeploymentNumber(apiId);
        return eventType == EventType.START_API ? latest.next() : latest;
    }

    private DeploymentNumber latestDeploymentNumber(String apiId) {
        EventCriteria criteria = EventCriteria.builder()
            .types(
                Set.of(
                    io.gravitee.repository.management.model.EventType.PUBLISH_API,
                    io.gravitee.repository.management.model.EventType.STOP_API,
                    io.gravitee.repository.management.model.EventType.START_API,
                    io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                )
            )
            .property(Event.EventProperties.API_ID.getValue(), apiId)
            .build();

        return eventLatestRepository
            .search(criteria, Event.EventProperties.API_ID, 0L, 1L)
            .stream()
            .findFirst()
            .map(eventEntity -> DeploymentNumber.of(eventEntity.getProperties().get(Event.EventProperties.DEPLOYMENT_NUMBER.getValue())))
            .orElse(DeploymentNumber.NONE);
    }

    @Override
    public GenericApiEntity start(ExecutionContext executionContext, String apiId, String userId) {
        if (!apiValidationService.canDeploy(executionContext, apiSearchService.findRepositoryApiById(executionContext, apiId))) {
            throw new ApiNotDeployableException("The API {" + apiId + "} can not be started without at least one published plan");
        }

        try {
            log.debug("Start API {}", apiId);
            GenericApiEntity api = updateLifecycle(executionContext, apiId, LifecycleState.STARTED, userId);
            GenericApiEntity genericApiEntity = apiMetadataService.fetchMetadataForApi(executionContext, api);
            apiNotificationService.triggerStartNotification(executionContext, genericApiEntity);
            searchEngineService.index(executionContext, genericApiEntity, false);
            return api;
        } catch (TechnicalException ex) {
            log.error("An error occurs while trying to start API {}", apiId, ex);
            throw new TechnicalManagementException("An error occurs while trying to start API " + apiId, ex);
        }
    }

    @Override
    public boolean startV2DynamicProperties(String apiId) {
        try {
            log.debug("Start V2 Dynamic properties for API {}", apiId);
            Api apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));

            eventManager.publishEvent(ApiEvent.START_DYNAMIC_PROPERTY_V2, apiToUpdate);
            return true;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("Fail to start Dynamic properties for API " + apiId, ex);
        }
    }

    @Override
    public boolean startV4DynamicProperties(String apiId) {
        try {
            log.debug("starting V4 Dynamic properties for API {}", apiId);
            Api apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));

            eventManager.publishEvent(ApiEvent.START_DYNAMIC_PROPERTY_V4, apiToUpdate);
            return true;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("Fail to start Dynamic properties for API " + apiId, ex);
        }
    }

    @Override
    public GenericApiEntity stop(ExecutionContext executionContext, String apiId, String userId) {
        return stopApi(executionContext, apiId, userId, true);
    }

    @Override
    public GenericApiEntity stopWithoutNotification(ExecutionContext executionContext, String apiId, String userId) {
        return stopApi(executionContext, apiId, userId, false);
    }

    @Override
    public boolean stopV2DynamicProperties(String apiId) {
        try {
            log.debug("Stopping V2 Dynamic properties for API {}", apiId);
            Api apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));

            eventManager.publishEvent(ApiEvent.STOP_DYNAMIC_PROPERTY_V2, apiToUpdate);
            return true;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("Fail to stop Dynamic properties for API " + apiId, ex);
        }
    }

    @Override
    public boolean stopV4DynamicProperties(String apiId) {
        try {
            log.debug("stopping V4 Dynamic properties for API {}", apiId);
            Api apiToUpdate = apiRepository.findById(apiId).orElseThrow(() -> new ApiNotFoundException(apiId));

            eventManager.publishEvent(ApiEvent.STOP_DYNAMIC_PROPERTY_V4, apiToUpdate);
            return true;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("Fail to stop Dynamic properties for API " + apiId, ex);
        }
    }

    private GenericApiEntity stopApi(ExecutionContext executionContext, String apiId, String userId, boolean sendNotification) {
        try {
            log.debug("Stop API {}", apiId);
            GenericApiEntity apiEntity = updateLifecycle(executionContext, apiId, LifecycleState.STOPPED, userId);
            apiLifecycleNotifier.onApiStopped(
                apiId,
                AuditInfo.builder()
                    .organizationId(executionContext.getOrganizationId())
                    .environmentId(executionContext.getEnvironmentId())
                    .actor(AuditActor.builder().userId(userId).build())
                    .build()
            );
            GenericApiEntity genericApiEntity = apiMetadataService.fetchMetadataForApi(executionContext, apiEntity);
            if (sendNotification) {
                apiNotificationService.triggerStopNotification(executionContext, genericApiEntity);
            }

            searchEngineService.index(executionContext, genericApiEntity, false);

            return apiEntity;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to stop API " + apiId, ex);
        }
    }

    private void validateDeployable(Api api) {
        deploymentValidator.validateDeployable(ApiAdapter.INSTANCE.toCoreModel(api));
    }

    private GenericApiEntity updateLifecycle(
        ExecutionContext executionContext,
        String apiId,
        LifecycleState lifecycleState,
        String username
    ) throws TechnicalException {
        Optional<Api> optApi = apiRepository.findById(apiId);
        if (optApi.isPresent()) {
            Api api = optApi.get();

            if (lifecycleState == LifecycleState.STARTED) {
                validateDeployable(api);
            }

            Api previousApi = new Api(api);
            api.setUpdatedAt(new Date());
            api.setLifecycleState(lifecycleState);
            Api updateApi = apiRepository.update(api);

            // Audit
            auditService.createApiAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(emptyMap())
                    .event(API_UPDATED)
                    .createdAt(api.getUpdatedAt())
                    .oldValue(previousApi)
                    .newValue(api)
                    .build(),
                apiId
            );

            EventType eventType = null;
            switch (lifecycleState) {
                case STARTED:
                    eventType = EventType.START_API;
                    break;
                case STOPPED:
                    eventType = EventType.STOP_API;
                    break;
                default:
                    break;
            }

            if (reachesGatewaysThroughRepository(api)) {
                final GenericApiEntity deployedApi = deployLastPublishedAPI(executionContext, apiId, username, eventType, api);
                if (deployedApi != null) {
                    return deployedApi;
                }
            }

            return genericApiMapper.toGenericApi(
                updateApi,
                primaryOwnerService.getPrimaryOwner(executionContext.getOrganizationId(), api.getId())
            );
        } else {
            throw new ApiNotFoundException(apiId);
        }
    }

    // A ConfigMap feeds the gateways of an API synced from Kubernetes (GKO-195), unless its latest event published it through
    // the repository. A lifecycle event would publish it there, and its delete would then leave an UNPUBLISH_API behind.
    private boolean reachesGatewaysThroughRepository(Api api) {
        return !Origin.KUBERNETES.name().equalsIgnoreCase(api.getSyncFrom()) || eventService.isApiPublishedToGateways(api.getId());
    }

    /**
     * Allows to deploy the last published API
     * @param apiId the API id
     * @param userId the user id
     * @param eventType the event type
     * @param storedApi the API as stored, whose internal flow is the one republished
     * @return The persisted API or null
     * @throws TechnicalException if an exception occurs while saving the API
     */
    private GenericApiEntity deployLastPublishedAPI(
        ExecutionContext executionContext,
        String apiId,
        String userId,
        EventType eventType,
        Api storedApi
    ) throws TechnicalException {
        final EventQuery query = new EventQuery();
        query.setApi(apiId);
        query.setTypes(singleton(EventType.PUBLISH_API));
        if (executionContext.hasOrganizationId()) {
            query.setOrganizationIds(Set.of(executionContext.getOrganizationId()));
        }
        if (executionContext.hasEnvironmentId()) {
            query.setEnvironmentIds(Set.of(executionContext.getEnvironmentId()));
        }

        final Optional<EventEntity> optEvent = eventService
            .search(executionContext, query)
            .stream()
            .max(comparing(EventEntity::getCreatedAt));

        try {
            if (optEvent.isPresent()) {
                EventEntity event = optEvent.get();
                JsonNode node = objectMapper.readTree(event.getPayload());
                Api lastPublishedAPI = objectMapper.convertValue(node, Api.class);
                lastPublishedAPI.setDefinition(withStoredInternalFlow(lastPublishedAPI, storedApi));
                lastPublishedAPI.setLifecycleState(convert(eventType));
                lastPublishedAPI.setUpdatedAt(new Date());
                lastPublishedAPI.setDeployedAt(new Date());
                Map<String, String> properties = new HashMap<>();
                properties.put(Event.EventProperties.USER.getValue(), userId);
                properties.put(Event.EventProperties.DEPLOYMENT_NUMBER.getValue(), deploymentNumberOf(eventType, apiId).asProperty());
                // Clear useless field for history
                lastPublishedAPI.setPicture(null);

                // And create event
                eventService.createApiEvent(
                    executionContext,
                    singleton(executionContext.getEnvironmentId()),
                    executionContext.getOrganizationId(),
                    eventType,
                    lastPublishedAPI,
                    properties
                );
                return null;
            } else {
                // this is the first time we start the api without previously deployed id.
                // let's do it.
                return this.deploy(executionContext, apiId, userId, new ApiDeploymentEntity());
            }
        } catch (AbstractManagementException e) {
            log.info("Unable to deploy last published API {} due to : {}", apiId, e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("An error occurs while trying to deploy last published API {}", apiId, e);
            throw new TechnicalException("An error occurs while trying to deploy last published API " + apiId, e);
        }
    }

    /**
     * The published definition with the internal flow of the stored one. The internal flow reaches the gateways as
     * soon as it is written, without a deployment, so the last published definition may predate it: republishing that
     * one as it is would bring back a Guardrail turned off since, or drop one turned on.
     */
    private String withStoredInternalFlow(Api published, Api stored) throws JsonProcessingException {
        if (
            published.getDefinitionVersion() != DefinitionVersion.V4 || published.getDefinition() == null || stored.getDefinition() == null
        ) {
            return published.getDefinition();
        }
        if (!(objectMapper.readTree(published.getDefinition()) instanceof ObjectNode definition)) {
            return published.getDefinition();
        }
        JsonNode storedInternalFlow = objectMapper.readTree(stored.getDefinition()).get(INTERNAL_FLOW);
        if (storedInternalFlow == null || storedInternalFlow.isNull()) {
            definition.remove(INTERNAL_FLOW);
        } else {
            definition.set(INTERNAL_FLOW, storedInternalFlow);
        }
        return objectMapper.writeValueAsString(definition);
    }

    private LifecycleState convert(EventType eventType) {
        LifecycleState lifecycleState;
        switch (eventType) {
            case START_API:
                lifecycleState = LifecycleState.STARTED;
                break;
            case STOP_API:
                lifecycleState = LifecycleState.STOPPED;
                break;
            default:
                throw new IllegalArgumentException("Unknown EventType " + eventType + " to convert EventType into Lifecycle");
        }
        return lifecycleState;
    }

    @Override
    public boolean isSynchronized(ExecutionContext executionContext, GenericApiEntity genericApiEntity) {
        try {
            // Gateways load an API synced from Kubernetes from its ConfigMap, so no management deployment can bring it in sync.
            if (genericApiEntity.getOriginContext() instanceof OriginContext.Kubernetes kubernetes && kubernetes.syncsFromKubernetes()) {
                return true;
            }

            // 1 - Check if the api definition is sync with last one in events
            List<Event> events = eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), genericApiEntity.getId()))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            );

            if (!events.isEmpty()) {
                // According to page size, we know that we have only one element in the list
                Event lastEvent = events.get(0);
                boolean sync = false;
                if (
                    io.gravitee.repository.management.model.EventType.PUBLISH_API.equals(lastEvent.getType()) ||
                    io.gravitee.repository.management.model.EventType.START_API.equals(lastEvent.getType()) ||
                    io.gravitee.repository.management.model.EventType.STOP_API.equals(lastEvent.getType())
                ) {
                    Api payloadEntity = objectMapper.readValue(lastEvent.getPayload(), Api.class);
                    if (
                        payloadEntity != null &&
                        getOrV2(genericApiEntity::getDefinitionVersion) != getOrV2(payloadEntity::getDefinitionVersion)
                    ) {
                        return false;
                    }

                    if (genericApiEntity.getDefinitionVersion() == DefinitionVersion.V2) {
                        io.gravitee.rest.api.model.api.ApiEntity apiEntity = (io.gravitee.rest.api.model.api.ApiEntity) genericApiEntity;

                        io.gravitee.rest.api.model.api.ApiEntity deployedApiEntity = apiConverter.toApiEntity(payloadEntity, null, false);

                        removePlans(apiEntity, deployedApiEntity);
                        sync = synchronizationService.checkSynchronization(
                            io.gravitee.rest.api.model.api.ApiEntity.class,
                            deployedApiEntity,
                            apiEntity
                        );
                    } else if (genericApiEntity instanceof ApiEntity httpApiEntity) {
                        ApiEntity deployedApiEntity = apiMapper.toEntity(payloadEntity, null);
                        removePlans(httpApiEntity, deployedApiEntity);
                        sync = synchronizationService.checkSynchronization(ApiEntity.class, deployedApiEntity, httpApiEntity);
                    } else if (genericApiEntity instanceof NativeApiEntity nativeApiEntity) {
                        NativeApiEntity deployedApiEntity = apiMapper.toNativeEntity(payloadEntity, null);

                        removePlans(nativeApiEntity, deployedApiEntity);
                        sync = synchronizationService.checkSynchronization(NativeApiEntity.class, deployedApiEntity, nativeApiEntity);
                    }

                    // 2 - If API definition is synchronized, check if there is any modification for API's plans
                    // but only for published or closed plan
                    if (sync) {
                        Set<GenericPlanEntity> plans = planSearchService.findByApi(executionContext, genericApiEntity, false);
                        sync = plans
                            .stream()
                            .noneMatch(
                                plan ->
                                    plan.getPlanStatus() != PlanStatus.STAGING &&
                                    plan.getNeedRedeployAt().after(genericApiEntity.getDeployedAt())
                            );
                    }
                }
                return sync;
            }
        } catch (Exception e) {
            String errorMsg = String.format(
                "An error occurs while trying to check API synchronization state '%s'",
                genericApiEntity.getId()
            );
            log.error(errorMsg, genericApiEntity.getId(), e);
        }

        return false;
    }

    private void removeFlowsIdsFromApiV2(io.gravitee.rest.api.model.api.ApiEntity api) {
        api.getFlows().forEach(flow -> flow.setId(null));
        api.getPlans().forEach(plan -> plan.getFlows().forEach(flow -> flow.setId(null)));
    }

    private DefinitionVersion getOrV2(Supplier<DefinitionVersion> getDefinitionVersion) {
        return getDefinitionVersion.get() != null ? getDefinitionVersion.get() : DefinitionVersion.V2;
    }

    private static void removePlans(GenericApiEntity api, GenericApiEntity deployedApi) {
        if (api instanceof ApiEntity apiEntity) {
            apiEntity.setPlans(null);
            ((ApiEntity) deployedApi).setPlans(null);
        } else if (api instanceof NativeApiEntity nativeApiEntity) {
            (nativeApiEntity).setPlans(null);
            ((NativeApiEntity) deployedApi).setPlans(null);
        } else if (api instanceof io.gravitee.rest.api.model.api.ApiEntity apiV2Entity) {
            (apiV2Entity).setPlans(null);
            ((io.gravitee.rest.api.model.api.ApiEntity) deployedApi).setPlans(null);
        }
    }
}
