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
package io.gravitee.rest.api.service.impl;

import static io.gravitee.rest.api.model.EventType.PUBLISH_API;
import static java.util.Collections.singleton;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ser.PropertyFilter;
import com.fasterxml.jackson.databind.ser.impl.SimpleFilterProvider;
import io.gravitee.apim.core.api.service_provider.ApiLifecycleNotifier;
import io.gravitee.apim.core.audit.model.AuditActor;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.definition.jackson.datatype.GraviteeMapper;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Event;
import io.gravitee.repository.management.model.LifecycleState;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.api.ApiEntity;
import io.gravitee.rest.api.model.mixin.ApiMixin;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.configuration.flow.FlowService;
import io.gravitee.rest.api.service.converter.ApiConverter;
import io.gravitee.rest.api.service.converter.CategoryMapper;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.jackson.filter.ApiPermissionFilter;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.NotificationTemplateService;
import io.gravitee.rest.api.service.v4.PrimaryOwnerService;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatcher;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author Azize ELAMRANI (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ApiService_StopTest {

    private static final String API_ID = "id-api";
    private static final String USER_NAME = "myUser";

    @InjectMocks
    private ApiServiceImpl apiService = new ApiServiceImpl();

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private MembershipService membershipService;

    @Spy
    private ObjectMapper objectMapper = new GraviteeMapper();

    @Mock
    private Api api;

    @Mock
    private EventService eventService;

    @Mock
    private UserService userService;

    @Mock
    private AuditService auditService;

    @Mock
    private NotifierService notifierService;

    private final ParameterService parameterService = mock(ParameterService.class);

    @Mock
    private CategoryService categoryService;

    private final PlanService planService = mock(PlanService.class);

    private final FlowService flowService = mock(FlowService.class);

    @Mock
    private ApiMetadataService apiMetadataService;

    @Mock
    private NotificationTemplateService notificationTemplateService;

    private final CategoryMapper categoryMapper = spy(new CategoryMapper(mock(CategoryService.class)));

    private ApiConverter apiConverter = Mockito.spy(
        new ApiConverter(objectMapper, planService, flowService, categoryMapper, parameterService, mock(WorkflowService.class))
    );

    @Mock
    private PrimaryOwnerService primaryOwnerService;

    @Mock
    private ApiLifecycleNotifier apiLifecycleNotifier;

    private ExecutionContext executionContext = GraviteeContext.getExecutionContext();

    @BeforeEach
    public void setUp() throws TechnicalException {
        PropertyFilter apiMembershipTypeFilter = new ApiPermissionFilter();
        objectMapper.setFilterProvider(
            new SimpleFilterProvider(Collections.singletonMap("apiMembershipTypeFilter", apiMembershipTypeFilter))
        );
        UserEntity u = new UserEntity();
        when(userService.findById(eq(executionContext), any())).thenReturn(u);
        when(primaryOwnerService.getPrimaryOwner(any(), any())).thenReturn(new PrimaryOwnerEntity(u));
        when(api.getId()).thenReturn(API_ID);
    }

    @Test
    public void shouldStop() throws Exception {
        objectMapper.addMixIn(Api.class, ApiMixin.class);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        when(apiRepository.update(api)).thenReturn(api);
        final EventEntity event = mockEvent(PUBLISH_API);
        final EventQuery query = new EventQuery();
        query.setApi(API_ID);
        query.setTypes(singleton(PUBLISH_API));
        query.setEnvironmentIds(Set.of(executionContext.getEnvironmentId()));
        query.setOrganizationIds(Set.of(executionContext.getOrganizationId()));
        when(eventService.search(executionContext, query)).thenReturn(singleton(event));
        when(apiMetadataService.fetchMetadataForApi(any(ExecutionContext.class), any(ApiEntity.class))).thenAnswer(invocation ->
            invocation.getArgument(1)
        );

        apiService.stop(executionContext, API_ID, USER_NAME);

        verify(api).setUpdatedAt(any());
        verify(api).setLifecycleState(LifecycleState.STOPPED);
        verify(apiRepository).update(api);
        verify(eventService).createApiEvent(
            eq(executionContext),
            eq(singleton(GraviteeContext.getCurrentEnvironment())),
            eq(GraviteeContext.getCurrentOrganization()),
            eq(EventType.STOP_API),
            argThat((ArgumentMatcher<Api>) apiArg -> apiArg.getId().equals(API_ID)),
            argThat((Map<String, String> props) -> USER_NAME.equals(props.get("user")) && props.containsKey("deployment_number"))
        );
        verify(notifierService, times(1)).trigger(eq(executionContext), eq(ApiHook.API_STOPPED), eq(API_ID), any());
    }

    @Test
    public void shouldNotStopBecauseNotFound() throws TechnicalException {
        assertThrows(ApiNotFoundException.class, () -> {
            when(apiRepository.findById(API_ID)).thenReturn(Optional.empty());

            apiService.stop(executionContext, API_ID, USER_NAME);

            verify(apiRepository, never()).update(api);
            verify(notifierService, never()).trigger(eq(executionContext), eq(ApiHook.API_STOPPED), eq(API_ID), any());
        });
    }

    @Test
    public void shouldNotStopBecauseTechnicalException() throws TechnicalException {
        assertThrows(TechnicalManagementException.class, () -> {
            when(apiRepository.findById(API_ID)).thenThrow(TechnicalException.class);

            apiService.stop(executionContext, API_ID, USER_NAME);
            verify(notifierService, never()).trigger(eq(executionContext), eq(ApiHook.API_STOPPED), eq(API_ID), any());
        });
    }

    @Test
    void should_tell_the_listeners_once_with_the_user_of_the_stop_after_the_stop_api_event() throws Exception {
        // Given
        var context = new ExecutionContext("organization-1", "environment-1");
        when(userService.findById(eq(context), any())).thenReturn(new UserEntity());
        objectMapper.addMixIn(Api.class, ApiMixin.class);
        when(apiRepository.findById(API_ID)).thenReturn(Optional.of(api));
        when(apiRepository.update(api)).thenReturn(api);
        final EventEntity event = mockEvent(PUBLISH_API);
        when(eventService.search(eq(context), any(EventQuery.class))).thenReturn(singleton(event));
        when(apiMetadataService.fetchMetadataForApi(any(ExecutionContext.class), any(ApiEntity.class))).thenAnswer(invocation ->
            invocation.getArgument(1)
        );

        // When
        apiService.stop(context, API_ID, USER_NAME);

        // Then
        var inOrder = inOrder(apiRepository, eventService, apiLifecycleNotifier, apiMetadataService);
        inOrder.verify(apiRepository).update(api);
        inOrder.verify(eventService).createApiEvent(eq(context), any(), any(), eq(EventType.STOP_API), any(Api.class), any());
        inOrder
            .verify(apiLifecycleNotifier)
            .onApiStopped(
                API_ID,
                AuditInfo.builder()
                    .organizationId("organization-1")
                    .environmentId("environment-1")
                    .actor(AuditActor.builder().userId(USER_NAME).build())
                    .build()
            );
        inOrder.verify(apiMetadataService).fetchMetadataForApi(eq(context), any(ApiEntity.class));
        verifyNoMoreInteractions(apiLifecycleNotifier);
    }

    @Test
    void should_not_tell_the_listeners_of_the_stop_of_an_api_not_found() throws TechnicalException {
        // Given
        when(apiRepository.findById(API_ID)).thenReturn(Optional.empty());

        // When
        var throwable = catchThrowable(() -> apiService.stop(executionContext, API_ID, USER_NAME));

        // Then
        assertThat(throwable).isInstanceOf(ApiNotFoundException.class);
        verifyNoInteractions(apiLifecycleNotifier);
    }

    private EventEntity mockEvent(EventType eventType) throws Exception {
        final JsonNodeFactory factory = JsonNodeFactory.instance;
        ObjectNode node = factory.objectNode();
        node.set("id", factory.textNode(API_ID));

        Map<String, String> properties = new HashMap<String, String>();
        properties.put(Event.EventProperties.USER.getValue(), USER_NAME);

        Api api = new Api();
        api.setId(API_ID);

        EventEntity event = new EventEntity();
        event.setType(eventType);
        event.setId(UUID.randomUUID().toString());
        event.setPayload(objectMapper.writeValueAsString(api));
        event.setCreatedAt(new Date());
        event.setUpdatedAt(event.getCreatedAt());
        event.setProperties(properties);

        return event;
    }
}
