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

import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import fixtures.core.model.ApiFixtures;
import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.common.data.domain.Page;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiProductCriteria;
import io.gravitee.repository.management.api.search.Pageable;
import io.gravitee.repository.management.api.search.Sortable;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.repository.management.model.Workflow;
import io.gravitee.rest.api.model.*;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.service.*;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.promotion.PromotionTasksService;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Florent CHAMFROY (forent.chamfroy at graviteesource.com)
 * @author GraviteeSource Team
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class TaskServiceTest {

    @InjectMocks
    private final TaskService taskService = new TaskServiceImpl();

    @Mock
    private SubscriptionService subscriptionService;

    @Mock
    private MembershipService membershipService;

    @Mock
    private GroupService groupService;

    @Mock
    private RoleService roleService;

    @Mock
    private UserService userService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private PromotionTasksService promotionTasksService;

    @Mock
    private ApplicationRepository applicationRepository;

    @Mock
    private PlanRepository planRepository;

    @Mock
    private ApiRepository apiRepository;

    @Mock
    private ApiProductsRepository apiProductsRepository;

    @Mock
    private EnvironmentService environmentService;

    @Mock
    private WorkflowService workflowService;

    @BeforeEach
    public void setUp() {
        MembershipEntity m1 = new MembershipEntity();
        m1.setId("1");
        m1.setReferenceId("api1");
        m1.setReferenceType(MembershipReferenceType.API);
        m1.setRoleId("API_PO");

        MembershipEntity m2 = new MembershipEntity();
        m2.setId("2");
        m2.setReferenceId("api2");
        m2.setReferenceType(MembershipReferenceType.API);
        m2.setRoleId("API_USER");

        MembershipEntity m3 = new MembershipEntity();
        m3.setId("3");
        m3.setReferenceId("api3");
        m3.setReferenceType(MembershipReferenceType.API);
        m3.setRoleId("API_PO");

        Map<String, char[]> withPerm = new HashMap<>();
        withPerm.put("SUBSCRIPTION", new char[] { 'C', 'R', 'U', 'D' });
        Map<String, char[]> withoutPerm = new HashMap<>();
        withoutPerm.put("SUBSCRIPTION", new char[] { 'C', 'R', 'D' });

        RoleEntity roleEntityWithPerm = new RoleEntity();
        roleEntityWithPerm.setId("API_PO");
        roleEntityWithPerm.setName("PO");
        roleEntityWithPerm.setPermissions(withPerm);
        roleEntityWithPerm.setScope(RoleScope.API);

        RoleEntity roleEntityWithoutPerm = new RoleEntity();
        roleEntityWithoutPerm.setId("API_USER");
        roleEntityWithoutPerm.setName("USER");
        roleEntityWithoutPerm.setPermissions(withoutPerm);
        roleEntityWithoutPerm.setScope(RoleScope.API);

        when(roleService.findById("API_PO")).thenReturn(roleEntityWithPerm);

        when(roleService.findById("API_USER")).thenReturn(roleEntityWithoutPerm);

        when(promotionTasksService.getPromotionTasks(GraviteeContext.getExecutionContext())).thenReturn(emptyList());

        Set<MembershipEntity> memberships = new HashSet<>();
        memberships.add(m1);
        memberships.add(m2);
        memberships.add(m3);
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(memberships);

        when(userService.search(eq(GraviteeContext.getExecutionContext()), any(UserCriteria.class), any())).thenReturn(
            new Page<>(emptyList(), 1, 0, 0)
        );
    }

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

    @Test
    public void shouldFindAll() throws TechnicalException {
        final Authentication authentication = mock(Authentication.class);

        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        verify(subscriptionService, times(1)).search(
            eq(GraviteeContext.getExecutionContext()),
            argThat(subscriptionQuery -> subscriptionQuery.getApis().size() == 2)
        );
        verify(promotionTasksService, times(1)).getPromotionTasks(GraviteeContext.getExecutionContext());
        verify(userService, times(0)).search(eq(GraviteeContext.getExecutionContext()), any(UserCriteria.class), any());
    }

    @Test
    public void shouldNotFindAnythingWhenUserHasNoMembership() {
        final Authentication authentication = mock(Authentication.class);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(Collections.emptySet());

        taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        verify(userService, times(0)).search(eq(GraviteeContext.getExecutionContext()), any(UserCriteria.class), any());
        verify(subscriptionService, times(0)).search(
            eq(GraviteeContext.getExecutionContext()),
            argThat(subscriptionQuery -> subscriptionQuery.getApis().size() == 2)
        );
        verify(apiRepository, times(0)).searchIds(any(), any(), any());
    }

    @Test
    public void shouldFindAllAsAdmin() throws TechnicalException {
        final Authentication authentication = mock(Authentication.class);
        Collection authorities = new ArrayList<>();
        GrantedAuthority admin = (GrantedAuthority) () -> "ENVIRONMENT:ADMIN";
        authorities.add(admin);
        when(authentication.getAuthorities()).thenReturn(authorities);
        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        final EnvironmentEntity environment = new EnvironmentEntity();
        environment.setId(GraviteeContext.getCurrentEnvironment());

        when(environmentService.findByOrganization(GraviteeContext.getCurrentOrganization())).thenReturn(List.of(environment));
        when(
            apiProductsRepository.searchIds(
                argThat(
                    (List<ApiProductCriteria> list) ->
                        list.size() == 1 &&
                        list.get(0).getEnvironments() != null &&
                        list.get(0).getEnvironments().contains(environment.getId())
                ),
                any(Pageable.class),
                isNull()
            )
        ).thenReturn(new Page<>(emptyList(), 0, 0, 0));
        when(
            apiRepository.searchIds(
                List.of(new ApiCriteria.Builder().environments(List.of(environment.getId())).build()),
                new PageableBuilder().pageNumber(0).pageSize(Integer.MAX_VALUE).build(),
                null
            )
        ).thenReturn(new Page<String>(emptyList(), 1, 0, 0));

        taskService.findAll(GraviteeContext.getExecutionContext(), "admin");

        verify(subscriptionService, times(1)).search(eq(GraviteeContext.getExecutionContext()), any());
        verify(promotionTasksService, times(1)).getPromotionTasks(GraviteeContext.getExecutionContext());
        verify(userService, times(1)).search(eq(GraviteeContext.getExecutionContext()), any(UserCriteria.class), any());
        verify(apiProductsRepository, times(1)).searchIds(any(), any(Pageable.class), isNull());
    }

    @Test
    public void shouldGetMetadata() throws TechnicalException {
        final Authentication authentication = mock(Authentication.class);

        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        // Task Subscription
        TaskEntity taskSubscription = new TaskEntity();
        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        taskSubscription.setData(subscriptionEntity);
        subscriptionEntity.setApplication("appId");
        subscriptionEntity.setPlan("planId");

        Application application = new Application();
        application.setName("App Name");
        application.setEnvironmentId("envId");
        when(applicationRepository.findById(eq("appId"))).thenReturn(Optional.of(application));

        Plan plan = new Plan();
        plan.setName("Plan Name");
        plan.setReferenceId("planApiId");
        when(planRepository.findById(eq("planId"))).thenReturn(Optional.of(plan));
        Api planApi = new Api();
        planApi.setName("Plan Api Name");
        planApi.setEnvironmentId("envId");
        when(apiRepository.findById(eq("planApiId"))).thenReturn(Optional.of(planApi));

        // Task Workflow
        TaskEntity taskWorkflow = new TaskEntity();
        Workflow workflow = new Workflow();
        taskWorkflow.setData(workflow);
        workflow.setReferenceType("API");
        workflow.setReferenceId("workflowApiId");
        Api workflowApi = new Api();
        workflowApi.setName("Workflow Api Name");
        workflowApi.setEnvironmentId("envId");
        when(apiRepository.findById(eq("workflowApiId"))).thenReturn(Optional.of(workflowApi));

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), Arrays.asList(taskSubscription, taskWorkflow));

        Map<String, Map<String, Object>> expectedMetadata = new HashMap<>();
        // expected Metadata for Task Subscription
        expectedMetadata.put("appId", Map.of("name", "App Name", "environmentId", "envId"));
        expectedMetadata.put("planApiId", Map.of("name", "Plan Api Name", "environmentId", "envId"));
        Map<String, Object> expectedPlanIdMetadata = new HashMap<>();
        expectedPlanIdMetadata.put("name", "Plan Name");
        expectedPlanIdMetadata.put("api", "planApiId");
        expectedMetadata.put("planId", expectedPlanIdMetadata);
        // expected Metadata for Task Workflow
        expectedMetadata.put("workflowApiId", Map.of("name", "Workflow Api Name", "environmentId", "envId"));

        assertEquals(metadata.toMap(), expectedMetadata);
    }

    @ParameterizedTest
    @MethodSource("nativeApisAndTheirListenerType")
    void should_give_the_listener_type_of_a_native_api_in_its_task_metadata(Api nativeApi, String listenerType) throws TechnicalException {
        TaskEntity taskWorkflow = new TaskEntity();
        Workflow workflow = new Workflow();
        workflow.setReferenceType("API");
        workflow.setReferenceId(nativeApi.getId());
        taskWorkflow.setData(workflow);
        when(apiRepository.findById(eq(nativeApi.getId()))).thenReturn(Optional.of(nativeApi));

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), List.of(taskWorkflow));

        assertThat(metadata.toMap().get(nativeApi.getId())).containsEntry("apiType", "native").containsEntry("listenerType", listenerType);
    }

    @ParameterizedTest
    @MethodSource("nativeApisAndTheirListenerType")
    void should_give_the_listener_type_of_a_native_api_in_its_subscription_task_metadata(Api nativeApi, String listenerType)
        throws TechnicalException {
        TaskEntity taskSubscription = new TaskEntity();
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setApplication("appId");
        subscription.setPlan("planId");
        taskSubscription.setData(subscription);
        Plan plan = new Plan();
        plan.setName("Plan Name");
        plan.setReferenceId(nativeApi.getId());
        when(planRepository.findById(eq("planId"))).thenReturn(Optional.of(plan));
        when(apiRepository.findById(eq(nativeApi.getId()))).thenReturn(Optional.of(nativeApi));

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), List.of(taskSubscription));

        assertThat(metadata.toMap().get(nativeApi.getId())).containsEntry("apiType", "native").containsEntry("listenerType", listenerType);
    }

    static Stream<Arguments> nativeApisAndTheirListenerType() {
        return Stream.of(
            arguments(named("MQTT", ApiAdapter.INSTANCE.toRepository(ApiFixtures.aNativeMqttApi())), "MQTT"),
            arguments(named("Kafka", ApiAdapter.INSTANCE.toRepository(ApiFixtures.aNativeApi())), "KAFKA")
        );
    }

    @Test
    void should_not_give_a_listener_type_for_an_http_api() throws TechnicalException {
        TaskEntity taskWorkflow = new TaskEntity();
        Workflow workflow = new Workflow();
        workflow.setReferenceType("API");
        workflow.setReferenceId("http-api");
        taskWorkflow.setData(workflow);
        Api httpApi = ApiAdapter.INSTANCE.toRepository(ApiFixtures.aProxyApiV4().toBuilder().id("http-api").build());
        when(apiRepository.findById(eq("http-api"))).thenReturn(Optional.of(httpApi));

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), List.of(taskWorkflow));

        assertThat(metadata.toMap().get("http-api")).containsEntry("apiType", "proxy").doesNotContainKey("listenerType");
    }

    @Test
    void should_not_give_a_listener_type_when_the_definition_of_a_native_api_cannot_be_read() throws TechnicalException {
        TaskEntity taskWorkflow = new TaskEntity();
        Workflow workflow = new Workflow();
        workflow.setReferenceType("API");
        workflow.setReferenceId("broken-native-api");
        taskWorkflow.setData(workflow);
        Api brokenApi = ApiAdapter.INSTANCE.toRepository(ApiFixtures.aNativeMqttApi().toBuilder().id("broken-native-api").build());
        brokenApi.setDefinition("{ not a definition");
        when(apiRepository.findById(eq("broken-native-api"))).thenReturn(Optional.of(brokenApi));

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), List.of(taskWorkflow));

        assertThat(metadata.toMap().get("broken-native-api")).containsEntry("apiType", "native").doesNotContainKey("listenerType");
    }

    @Test
    public void shouldGetMetadataWithoutThrowTechnicalException() throws TechnicalException {
        final Authentication authentication = mock(Authentication.class);

        SecurityContextHolder.setContext(new SecurityContextImpl(authentication));

        // Task Subscription
        TaskEntity taskSubscription = new TaskEntity();
        SubscriptionEntity subscriptionEntity = new SubscriptionEntity();
        taskSubscription.setData(subscriptionEntity);
        subscriptionEntity.setApplication("appId");
        subscriptionEntity.setPlan("planId");

        when(applicationRepository.findById(eq("appId"))).thenThrow(new TechnicalException());

        when(planRepository.findById(eq("planId"))).thenThrow(new TechnicalException());

        // Task Workflow
        TaskEntity taskWorkflow = new TaskEntity();
        Workflow workflow = new Workflow();
        taskWorkflow.setData(workflow);
        workflow.setReferenceType("API");
        workflow.setReferenceId("workflowApiId");
        when(apiRepository.findById(eq("workflowApiId"))).thenThrow(new TechnicalException());

        Metadata metadata = taskService.getMetadata(GraviteeContext.getExecutionContext(), Arrays.asList(taskSubscription, taskWorkflow));

        assertEquals(metadata.toMap(), Collections.emptyMap());
    }

    @ParameterizedTest
    @MethodSource("subscriptionManagersOf1050ReferencesWithQueriedIds")
    public void should_split_pending_subscription_search_into_batches_of_at_most_500_apis_when_user_manages_subscriptions_on_1050_apis(
        Set<String> managedReferenceIds,
        BiConsumer<TaskServiceTest, Set<String>> givenUserManagesSubscriptionsOn,
        Function<SubscriptionQuery, Collection<String>> queriedReferenceIds
    ) {
        SecurityContextHolder.setContext(new SecurityContextImpl(mock(Authentication.class)));
        givenUserManagesSubscriptionsOn.accept(this, managedReferenceIds);

        taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        ArgumentCaptor<SubscriptionQuery> queryCaptor = ArgumentCaptor.forClass(SubscriptionQuery.class);
        verify(subscriptionService, atLeastOnce()).search(eq(GraviteeContext.getExecutionContext()), queryCaptor.capture());
        List<Collection<String>> referenceIdBatches = queryCaptor
            .getAllValues()
            .stream()
            .map(queriedReferenceIds)
            .filter(Objects::nonNull)
            .collect(Collectors.toList());
        assertThat(referenceIdBatches).allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(500));
        assertThat(
            referenceIdBatches.stream().flatMap(Collection::stream).collect(Collectors.toList())
        ).containsExactlyInAnyOrderElementsOf(managedReferenceIds);
    }

    private static Stream<Arguments> subscriptionManagersOf1050ReferencesWithQueriedIds() {
        return Stream.of(
            arguments(
                named("1050 APIs", apiIds(1050)),
                (BiConsumer<TaskServiceTest, Set<String>>) TaskServiceTest::givenUserManagesSubscriptionsOnApis,
                (Function<SubscriptionQuery, Collection<String>>) SubscriptionQuery::getApis
            ),
            arguments(
                named("1050 API products", apiProductIds(1050)),
                (BiConsumer<TaskServiceTest, Set<String>>) TaskServiceTest::givenUserManagesSubscriptionsOnApiProducts,
                (Function<SubscriptionQuery, Collection<String>>) SubscriptionQuery::getApiProducts
            )
        );
    }

    @Test
    public void should_split_review_workflow_lookup_into_batches_of_at_most_500_apis_when_user_reviews_1050_apis() {
        SecurityContextHolder.setContext(new SecurityContextImpl(mock(Authentication.class)));
        Map<String, char[]> reviewPermission = new HashMap<>();
        reviewPermission.put("REVIEWS", new char[] { 'R', 'U' });
        givenUserHoldsApiReviewerRole(reviewPermission);
        Set<String> expectedApiIds = apiIds(1050);
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(
            memberships(expectedApiIds, MembershipReferenceType.API, "API_REVIEWER")
        );

        taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<String>> idsCaptor = ArgumentCaptor.forClass(Collection.class);
        verify(workflowService, atLeastOnce()).findByReferencesAndType(
            eq(WorkflowReferenceType.API),
            idsCaptor.capture(),
            eq(WorkflowType.REVIEW)
        );
        List<Collection<String>> apiBatches = idsCaptor.getAllValues();
        assertThat(apiBatches).allSatisfy(batch -> assertThat(batch).hasSizeLessThanOrEqualTo(500));
        assertThat(apiBatches.stream().flatMap(Collection::stream).collect(Collectors.toList())).containsExactlyInAnyOrderElementsOf(
            expectedApiIds
        );
    }

    @ParameterizedTest
    @MethodSource("subscriptionManagersOf1050References")
    public void should_return_pending_subscription_tasks_newest_first_when_user_manages_subscriptions_on_1050_apis(
        Set<String> managedReferenceIds,
        BiConsumer<TaskServiceTest, Set<String>> givenUserManagesSubscriptionsOn
    ) {
        SecurityContextHolder.setContext(new SecurityContextImpl(mock(Authentication.class)));
        givenUserManagesSubscriptionsOn.accept(this, managedReferenceIds);
        when(subscriptionService.search(eq(GraviteeContext.getExecutionContext()), any(SubscriptionQuery.class))).thenReturn(
            List.of(
                pendingSubscription("sub-e", "api800", 5000L),
                pendingSubscription("sub-d", "api300", 3000L),
                pendingSubscription("sub-a", "api7", 1000L)
            ),
            List.of(
                pendingSubscription("sub-b", "api512", 4000L),
                pendingSubscription("sub-c", "api1049", 2000L),
                pendingSubscription("sub-f", "api1", 1500L)
            ),
            emptyList()
        );

        List<TaskEntity> tasks = taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        assertThat(tasks)
            .extracting(task -> ((SubscriptionEntity) task.getData()).getId())
            .containsExactly("sub-e", "sub-b", "sub-d", "sub-c", "sub-f", "sub-a");
    }

    private static Stream<Arguments> subscriptionManagersOf1050References() {
        return Stream.of(
            arguments(
                named("1050 APIs", apiIds(1050)),
                (BiConsumer<TaskServiceTest, Set<String>>) TaskServiceTest::givenUserManagesSubscriptionsOnApis
            ),
            arguments(
                named("1050 API products", apiProductIds(1050)),
                (BiConsumer<TaskServiceTest, Set<String>>) TaskServiceTest::givenUserManagesSubscriptionsOnApiProducts
            )
        );
    }

    @ParameterizedTest
    @CsvSource({ "IN_REVIEW, REQUEST_FOR_CHANGES, IN_REVIEW", "REQUEST_FOR_CHANGES, IN_REVIEW, REQUEST_FOR_CHANGES" })
    public void should_produce_a_single_task_from_the_latest_review_workflow_when_api_has_two_review_workflows(
        String latestState,
        String olderState,
        TaskType expectedTaskType
    ) {
        SecurityContextHolder.setContext(new SecurityContextImpl(mock(Authentication.class)));
        Map<String, char[]> reviewAndDefinitionPermissions = new HashMap<>();
        reviewAndDefinitionPermissions.put("REVIEWS", new char[] { 'R', 'U' });
        reviewAndDefinitionPermissions.put("DEFINITION", new char[] { 'R', 'U' });
        givenUserHoldsApiReviewerRole(reviewAndDefinitionPermissions);
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(
            memberships(Set.of("reviewed-api"), MembershipReferenceType.API, "API_REVIEWER")
        );
        when(workflowService.findByReferencesAndType(eq(WorkflowReferenceType.API), any(), eq(WorkflowType.REVIEW))).thenReturn(
            List.of(reviewWorkflow("latest-workflow", latestState, 2000L), reviewWorkflow("older-workflow", olderState, 1000L))
        );

        List<TaskEntity> tasks = taskService.findAll(GraviteeContext.getExecutionContext(), "user");

        assertThat(tasks)
            .extracting(TaskEntity::getType, task -> ((Workflow) task.getData()).getId())
            .containsExactly(tuple(expectedTaskType, "latest-workflow"));
    }

    private SubscriptionEntity pendingSubscription(String id, String apiId, long createdAt) {
        SubscriptionEntity subscription = new SubscriptionEntity();
        subscription.setId(id);
        subscription.setApi(apiId);
        subscription.setStatus(SubscriptionStatus.PENDING);
        subscription.setCreatedAt(new Date(createdAt));
        return subscription;
    }

    private Workflow reviewWorkflow(String id, String state, long createdAt) {
        Workflow workflow = new Workflow();
        workflow.setId(id);
        workflow.setReferenceType("API");
        workflow.setReferenceId("reviewed-api");
        workflow.setType("REVIEW");
        workflow.setState(state);
        workflow.setCreatedAt(new Date(createdAt));
        return workflow;
    }

    private void givenUserHoldsApiReviewerRole(Map<String, char[]> permissions) {
        givenRoleExists("API_REVIEWER", "REVIEWER", RoleScope.API, permissions);
    }

    private void givenRoleExists(String id, String name, RoleScope scope, Map<String, char[]> permissions) {
        RoleEntity role = new RoleEntity();
        role.setId(id);
        role.setName(name);
        role.setPermissions(permissions);
        role.setScope(scope);
        when(roleService.findById(id)).thenReturn(role);
    }

    private void givenUserManagesSubscriptionsOnApis(Set<String> apiIds) {
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(
            memberships(apiIds, MembershipReferenceType.API, "API_PO")
        );
    }

    private void givenUserManagesSubscriptionsOnApiProducts(Set<String> apiProductIds) {
        Map<String, char[]> subscriptionPermission = new HashMap<>();
        subscriptionPermission.put("SUBSCRIPTION", new char[] { 'C', 'R', 'U', 'D' });
        givenRoleExists("API_PRODUCT_PO", "PO", RoleScope.API_PRODUCT, subscriptionPermission);
        when(membershipService.getMembershipsByMemberAndReference(any(), any(), any())).thenReturn(
            memberships(apiProductIds, MembershipReferenceType.API_PRODUCT, "API_PRODUCT_PO")
        );
    }

    private static Set<String> apiProductIds(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> "api-product" + i)
            .collect(Collectors.toSet());
    }

    private static Set<String> apiIds(int count) {
        return IntStream.range(0, count)
            .mapToObj(i -> "api" + i)
            .collect(Collectors.toSet());
    }

    private Set<MembershipEntity> memberships(Set<String> referenceIds, MembershipReferenceType referenceType, String roleId) {
        Set<MembershipEntity> memberships = new HashSet<>();
        for (String referenceId : referenceIds) {
            MembershipEntity membership = new MembershipEntity();
            membership.setId(referenceId);
            membership.setReferenceId(referenceId);
            membership.setReferenceType(referenceType);
            membership.setRoleId(roleId);
            memberships.add(membership);
        }
        return memberships;
    }
}
