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

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ser.PropertyFilter;
import com.fasterxml.jackson.databind.ser.impl.SimpleFilterProvider;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.Proxy;
import io.gravitee.definition.model.VirtualHost;
import io.gravitee.definition.model.flow.Operator;
import io.gravitee.definition.model.v4.flow.Flow;
import io.gravitee.definition.model.v4.flow.selector.HttpSelector;
import io.gravitee.definition.model.v4.flow.step.Step;
import io.gravitee.definition.model.v4.nativeapi.NativeFlow;
import io.gravitee.definition.model.v4.plan.Plan;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.EventLatestRepository;
import io.gravitee.repository.management.api.search.EventCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Event;
import io.gravitee.rest.api.model.context.OriginContext;
import io.gravitee.rest.api.model.v4.api.ApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.plan.PlanEntity;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.jackson.filter.ApiPermissionFilter;
import io.gravitee.rest.api.service.processor.SynchronizationService;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.*;
import io.gravitee.rest.api.service.v4.PlanService;
import io.gravitee.rest.api.service.v4.mapper.ApiMapper;
import io.gravitee.rest.api.service.v4.mapper.GenericApiMapper;
import io.gravitee.rest.api.service.v4.validation.ApiValidationService;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * @author Guillaume LAMIRAND (guillaume.lamirand at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiStateServiceImpl_IsSynchronizedTest {

    private final ObjectMapper objectMapper = new GraviteeMapper();

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private AuditService auditService;

    @Mock
    private SearchEngineService searchEngineService;

    @Mock
    private ParameterService parameterService;

    @Mock
    private CategoryService categoryService;

    @Mock
    private io.gravitee.rest.api.service.PlanService planService;

    @Mock
    private PlanService planServiceV4;

    @Mock
    private EventService eventService;

    @Mock
    private EventLatestRepository eventLatestRepository;

    @Mock
    private io.gravitee.rest.api.service.configuration.flow.FlowService flowService;

    @Mock
    private FlowService flowServiceV4;

    @Mock
    private WorkflowService workflowService;

    @Mock
    private PrimaryOwnerService primaryOwnerService;

    @Mock
    private ApiNotificationService apiNotificationService;

    @Mock
    private ApiSearchService apiSearchService;

    @Mock
    private ApiMetadataService apiMetadataService;

    @Mock
    private ApiValidationService apiValidationService;

    private ApiConverter apiConverter;

    private ApiMapper apiMapper;

    @Mock
    private PlanSearchService planSearchService;

    @Mock
    private EventManager eventManager;

    @InjectMocks
    private SynchronizationService synchronizationService = Mockito.spy(new SynchronizationService(this.objectMapper));

    private ApiStateService apiStateService;

    @AfterAll
    public static void cleanSecurityContextHolder() {
        // reset authentication to avoid side effect during test executions.
        SecurityContextHolder.setContext(
            new SecurityContext() {
                @Override
                public Authentication getAuthentication() {
                    return null;
                }

                @Override
                public void setAuthentication(Authentication authentication) {}
            }
        );
    }

    @BeforeEach
    public void setUp() {
        PropertyFilter apiMembershipTypeFilter = new ApiPermissionFilter();
        objectMapper.setFilterProvider(
            new SimpleFilterProvider(Collections.singletonMap("apiMembershipTypeFilter", apiMembershipTypeFilter))
        );

        apiConverter = new ApiConverter(
            new GraviteeMapper(),
            planService,
            flowService,
            new CategoryMapper(categoryService),
            parameterService,
            workflowService
        );

        apiMapper = new ApiMapper(
            new GraviteeMapper(),
            planServiceV4,
            flowServiceV4,
            parameterService,
            workflowService,
            new CategoryMapper(categoryService)
        );
        GenericApiMapper genericApiMapper = new GenericApiMapper(apiMapper, apiConverter);
        apiStateService = new ApiStateServiceImpl(
            apiSearchService,
            apiRepository,
            apiMapper,
            genericApiMapper,
            apiNotificationService,
            primaryOwnerService,
            auditService,
            eventService,
            eventLatestRepository,
            objectMapper,
            apiMetadataService,
            apiValidationService,
            planSearchService,
            apiConverter,
            synchronizationService,
            eventManager,
            searchEngineService,
            mock(io.gravitee.apim.core.deployment.service_provider.ApiDeploymentGate.class),
            mock(ApiLifecycleNotifier.class)
        );
        reset(searchEngineService);
    }

    @Test
    public void should_return_true_for_V4_http_API() throws JsonProcessingException {
        io.gravitee.definition.model.v4.Api apiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), api, false, false, false);
        apiEntity.setPlans(Set.of(PlanEntity.builder().id("This plan should be ignored").build()));
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isTrue();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_false_for_V4_http_API() throws JsonProcessingException {
        io.gravitee.definition.model.v4.Api apiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), api, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        // Add Flows to make API not synchronized
        List<Flow> apiFlows = List.of(mock(Flow.class), mock(Flow.class));
        apiEntity.setFlows(apiFlows);

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_true_for_V4_native_API() throws JsonProcessingException {
        var apiDefinition = io.gravitee.definition.model.v4.nativeapi.NativeApi.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        var apiEntity = apiMapper.toNativeEntity(GraviteeContext.getExecutionContext(), api, null, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isTrue();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_false_for_V4_native_API_when_analytics_changed() throws JsonProcessingException {
        var apiDefinition = io.gravitee.definition.model.v4.nativeapi.NativeApi.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        var apiEntity = apiMapper.toNativeEntity(GraviteeContext.getExecutionContext(), api, null, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        // Enable per-API tracing on the current entity. Deployed payload has no tracing →
        // isSynchronized must return false so the redeploy banner is shown.
        var analytics = new io.gravitee.definition.model.v4.nativeapi.NativeAnalytics();
        var tracing = new io.gravitee.definition.model.v4.analytics.tracing.Tracing();
        tracing.setEnabled(true);
        analytics.setTracing(tracing);
        apiEntity.setAnalytics(analytics);

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isFalse();
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_false_for_V4_API() throws JsonProcessingException {
        var apiDefinition = io.gravitee.definition.model.v4.nativeapi.NativeApi.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        var apiEntity = apiMapper.toNativeEntity(GraviteeContext.getExecutionContext(), api, null, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);
        // Add Flows to make API not synchronized
        var apiFlows = List.of(mock(NativeFlow.class), mock(NativeFlow.class));
        apiEntity.setFlows(apiFlows);

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_true_for_V2_API() throws JsonProcessingException {
        Proxy proxy = new Proxy();
        proxy.setVirtualHosts(List.of(new VirtualHost("/api")));
        io.gravitee.definition.model.Api apiDefinition = io.gravitee.definition.model.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V2)
            .plans(Map.of())
            .proxy(proxy)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        io.gravitee.rest.api.model.api.ApiEntity apiEntity = apiConverter.toApiEntity(
            GraviteeContext.getExecutionContext(),
            api,
            null,
            false,
            false,
            false
        );
        apiEntity.setGraviteeDefinitionVersion(DefinitionVersion.V2.getLabel());
        apiEntity.setPlans(Set.of(io.gravitee.rest.api.model.PlanEntity.builder().id("This plan should be ignored").build()));
        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isTrue();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_false_for_V2_API() throws JsonProcessingException {
        Proxy proxy = new Proxy();
        proxy.setVirtualHosts(List.of(new VirtualHost("/api")));
        io.gravitee.definition.model.Api apiDefinition = io.gravitee.definition.model.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V2)
            .plans(Map.of())
            .proxy(proxy)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        io.gravitee.rest.api.model.api.ApiEntity apiEntity = apiConverter.toApiEntity(
            GraviteeContext.getExecutionContext(),
            api,
            null,
            false,
            false,
            false
        );
        apiEntity.setGraviteeDefinitionVersion(DefinitionVersion.V2.getLabel());
        // Add Flows to make API not synchronized
        io.gravitee.definition.model.flow.Flow flow = new io.gravitee.definition.model.flow.Flow();
        apiEntity.setFlows(Collections.singletonList(flow));

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_true_when_no_plan_change() throws JsonProcessingException {
        Instant now = Instant.now();
        Date nowDate = Date.from(now);

        io.gravitee.definition.model.v4.Api apiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));
        api.setDeployedAt(nowDate);

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), api, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);

        final PlanEntity planPublished = new PlanEntity();
        planPublished.setStatus(PlanStatus.PUBLISHED);
        // Same date as API -> No redeploy needed
        planPublished.setNeedRedeployAt(nowDate);

        final PlanEntity planStaging = new PlanEntity();
        planStaging.setStatus(PlanStatus.STAGING);
        // Date after API but not published -> No redeploy needed
        planStaging.setNeedRedeployAt(Date.from(now.plus(1, ChronoUnit.DAYS)));

        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            Set.of(planPublished, planStaging)
        );

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isTrue();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
        verify(planSearchService, times(1)).findByApi(any(), any(GenericApiEntity.class), eq(false));
    }

    @Test
    public void should_return_false_when_plan_change() throws JsonProcessingException {
        Instant now = Instant.now();
        Date nowDate = Date.from(now);

        io.gravitee.definition.model.v4.Api apiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();
        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));
        api.setDeployedAt(nowDate);

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), api, false, false, false);
        apiEntity.setDefinitionVersion(DefinitionVersion.V4);

        final PlanEntity planPublished = new PlanEntity();
        planPublished.setStatus(PlanStatus.PUBLISHED);
        // Date after API -> Redeploy needed
        planPublished.setNeedRedeployAt(Date.from(now.plus(1, ChronoUnit.DAYS)));

        when(planSearchService.findByApi(eq(GraviteeContext.getExecutionContext()), any(GenericApiEntity.class), eq(false))).thenReturn(
            Set.of(planPublished)
        );

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);

        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(1)).checkSynchronization(any(), any(), any());
        verify(planSearchService, times(1)).findByApi(any(), any(GenericApiEntity.class), eq(false));
    }

    @Test
    public void should_return_false_for_V4_http_API_with_modified_http_selector() throws JsonProcessingException {
        io.gravitee.definition.model.v4.Api deployedApiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();

        Api deployedApi = new Api();
        deployedApi.setId("apiId");
        deployedApi.setName("Api name");
        deployedApi.setDefinitionVersion(DefinitionVersion.V4);
        deployedApi.setDefinition(objectMapper.writeValueAsString(deployedApiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(deployedApi));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity currentApiEntity = new ApiEntity();
        currentApiEntity.setId("apiId");
        currentApiEntity.setName("Api name");
        currentApiEntity.setDefinitionVersion(DefinitionVersion.V4);

        Flow flow = Flow.builder().build();
        HttpSelector httpSelector = HttpSelector.builder().path("/api").pathOperator(Operator.STARTS_WITH).build();
        flow.setSelectors(List.of(httpSelector));
        currentApiEntity.setFlows(List.of(flow));

        when(synchronizationService.checkSynchronization(any(), any(), any())).thenReturn(false);

        final boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), currentApiEntity);

        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(1)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(2)).checkSynchronization(any(), any(), any());
    }

    @Test
    public void should_return_false_for_V4_http_API_with_changed_http_methods_order() throws JsonProcessingException {
        Flow flow = Flow.builder().build();
        Set<HttpMethod> methods = new LinkedHashSet<>();
        methods.add(HttpMethod.TRACE);
        methods.add(HttpMethod.CONNECT);

        HttpSelector httpSelector = HttpSelector.builder().path("/api").pathOperator(Operator.STARTS_WITH).methods(methods).build();
        flow.setSelectors(List.of(httpSelector));

        io.gravitee.definition.model.v4.Api apiDefinition = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .flows(List.of(flow))
            .build();

        Api api = new Api();
        api.setId("apiId");
        api.setName("Api name");
        api.setDefinitionVersion(DefinitionVersion.V4);
        api.setDefinition(objectMapper.writeValueAsString(apiDefinition));

        Event event = new Event();
        event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
        event.setPayload(objectMapper.writeValueAsString(api));

        when(
            eventLatestRepository.search(
                EventCriteria.builder()
                    .types(
                        List.of(
                            io.gravitee.repository.management.model.EventType.PUBLISH_API,
                            io.gravitee.repository.management.model.EventType.STOP_API,
                            io.gravitee.repository.management.model.EventType.START_API,
                            io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                        )
                    )
                    .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                    .build(),
                Event.EventProperties.API_ID,
                0L,
                1L
            )
        ).thenReturn(List.of(event));

        ApiEntity currentApiEntity = new ApiEntity();
        currentApiEntity.setId("apiId");
        currentApiEntity.setName("Api name");
        currentApiEntity.setDefinitionVersion(DefinitionVersion.V4);
        currentApiEntity.setFlows(List.of(flow));

        when(synchronizationService.checkSynchronization(any(), any(), any())).thenReturn(true);

        boolean isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), currentApiEntity);
        assertThat(isSynchronized).isTrue();

        Flow modifiedFlow = Flow.builder().build();
        Set<HttpMethod> modifiedMethods = new LinkedHashSet<>();
        modifiedMethods.add(HttpMethod.CONNECT);
        modifiedMethods.add(HttpMethod.TRACE);

        HttpSelector modifiedHttpSelector = HttpSelector.builder()
            .path("/api")
            .pathOperator(Operator.STARTS_WITH)
            .methods(modifiedMethods)
            .build();
        modifiedFlow.setSelectors(List.of(modifiedHttpSelector));

        currentApiEntity.setFlows(List.of(modifiedFlow));

        when(synchronizationService.checkSynchronization(any(), any(), any())).thenReturn(false);

        isSynchronized = apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), currentApiEntity);
        assertThat(isSynchronized).isFalse();

        verify(eventLatestRepository, times(2)).search(
            EventCriteria.builder()
                .types(
                    List.of(
                        io.gravitee.repository.management.model.EventType.PUBLISH_API,
                        io.gravitee.repository.management.model.EventType.STOP_API,
                        io.gravitee.repository.management.model.EventType.START_API,
                        io.gravitee.repository.management.model.EventType.UNPUBLISH_API
                    )
                )
                .properties(Map.of(Event.EventProperties.API_ID.getValue(), "apiId"))
                .build(),
            Event.EventProperties.API_ID,
            0L,
            1L
        );
        verify(synchronizationService, times(3)).checkSynchronization(any(), any(), any());
    }

    /**
     * Setting the Guardrails of an API sends that change to the gateways by itself, so the internal flow it stores and
     * the one they run normally match. A difference is the signal that the change was not applied — the API was never
     * deployed, it is stopped, or the event write failed — and the API is then out of sync, like for any other
     * deployment-bearing field.
     */
    @Nested
    class InternalFlow {

        @Test
        void should_return_false_when_the_gateways_were_not_given_an_enabled_guardrail() throws JsonProcessingException {
            givenDeployed(definitionWithInternalFlow(null));

            var isSynchronized = isSynchronized(definitionWithInternalFlow(guardrails("guardrail-1")));

            assertThat(isSynchronized).as("API synchronized while the gateways run no guardrail").isFalse();
        }

        @Test
        void should_return_true_when_the_gateways_run_the_internal_flow_the_api_stores() throws JsonProcessingException {
            givenDeployed(definitionWithInternalFlow(guardrails("guardrail-1", "guardrail-2")));

            var isSynchronized = isSynchronized(definitionWithInternalFlow(guardrails("guardrail-1", "guardrail-2")));

            assertThat(isSynchronized).as("API synchronized with an unchanged internal flow").isTrue();
        }

        @Test
        void should_return_false_when_the_gateways_run_the_guardrails_in_another_order() throws JsonProcessingException {
            givenDeployed(definitionWithInternalFlow(guardrails("guardrail-1", "guardrail-2")));

            var isSynchronized = isSynchronized(definitionWithInternalFlow(guardrails("guardrail-2", "guardrail-1")));

            assertThat(isSynchronized).as("API synchronized while the gateways run another order").isFalse();
        }

        private io.gravitee.definition.model.v4.Api definitionWithInternalFlow(Flow internalFlow) {
            return io.gravitee.definition.model.v4.Api.builder()
                .id("apiId")
                .name("Api name")
                .definitionVersion(DefinitionVersion.V4)
                .internalFlow(internalFlow)
                .build();
        }

        private Flow guardrails(String... guardrailIds) {
            return Flow.builder()
                .request(
                    Arrays.stream(guardrailIds)
                        .map(guardrailId ->
                            Step.builder().policy("guardrail-run").configuration("{\"guardrailId\":\"" + guardrailId + "\"}").build()
                        )
                        .toList()
                )
                .build();
        }

        private void givenDeployed(io.gravitee.definition.model.v4.Api definition) throws JsonProcessingException {
            Event event = new Event();
            event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
            event.setPayload(objectMapper.writeValueAsString(repositoryApi(definition)));
            when(eventLatestRepository.search(any(), eq(Event.EventProperties.API_ID), eq(0L), eq(1L))).thenReturn(List.of(event));
        }

        private boolean isSynchronized(io.gravitee.definition.model.v4.Api definition) throws JsonProcessingException {
            ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), repositoryApi(definition), false, false, false);
            return apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);
        }

        private Api repositoryApi(io.gravitee.definition.model.v4.Api definition) throws JsonProcessingException {
            Api api = new Api();
            api.setId("apiId");
            api.setName("Api name");
            api.setDefinitionVersion(DefinitionVersion.V4);
            api.setDefinition(objectMapper.writeValueAsString(definition));
            return api;
        }
    }

    @Nested
    class KubernetesOrigin {

        private final io.gravitee.definition.model.v4.Api deployed = io.gravitee.definition.model.v4.Api.builder()
            .id("apiId")
            .name("Api name")
            .definitionVersion(DefinitionVersion.V4)
            .build();

        @Test
        void should_return_false_when_an_api_deployed_through_management_was_edited_since_its_deployment() throws JsonProcessingException {
            givenDeployed();

            var isSynchronized = isSynchronizedAfterAddingFlows(OriginContext.Origin.MANAGEMENT.name());

            assertThat(isSynchronized).as("Kubernetes API deployed through management, edited since").isFalse();
        }

        @Test
        void should_return_true_when_an_api_is_deployed_from_a_kubernetes_config_map() throws JsonProcessingException {
            var isSynchronized = isSynchronizedAfterAddingFlows(OriginContext.Origin.KUBERNETES.name());

            assertThat(isSynchronized).as("Kubernetes API deployed from a ConfigMap").isTrue();
            verifyNoInteractions(eventLatestRepository);
        }

        private void givenDeployed() throws JsonProcessingException {
            Event event = new Event();
            event.setType(io.gravitee.repository.management.model.EventType.PUBLISH_API);
            event.setPayload(objectMapper.writeValueAsString(repositoryApi()));
            when(eventLatestRepository.search(any(), eq(Event.EventProperties.API_ID), eq(0L), eq(1L))).thenReturn(List.of(event));
        }

        private boolean isSynchronizedAfterAddingFlows(String syncFrom) throws JsonProcessingException {
            ApiEntity apiEntity = apiMapper.toEntity(GraviteeContext.getExecutionContext(), repositoryApi(), false, false, false);
            apiEntity.setDefinitionVersion(DefinitionVersion.V4);
            apiEntity.setFlows(List.of(mock(Flow.class), mock(Flow.class)));
            apiEntity.setOriginContext(new OriginContext.Kubernetes(OriginContext.Kubernetes.Mode.FULLY_MANAGED, syncFrom));
            return apiStateService.isSynchronized(GraviteeContext.getExecutionContext(), apiEntity);
        }

        private Api repositoryApi() throws JsonProcessingException {
            Api api = new Api();
            api.setId("apiId");
            api.setName("Api name");
            api.setDefinitionVersion(DefinitionVersion.V4);
            api.setDefinition(objectMapper.writeValueAsString(deployed));
            return api;
        }
    }
}
