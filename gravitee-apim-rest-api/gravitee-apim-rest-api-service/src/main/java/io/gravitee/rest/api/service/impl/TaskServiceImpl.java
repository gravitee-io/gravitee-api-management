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

import static io.gravitee.rest.api.model.SubscriptionStatus.PENDING;
import static io.gravitee.rest.api.model.WorkflowReferenceType.API;
import static io.gravitee.rest.api.model.permissions.ApiPermission.DEFINITION;
import static io.gravitee.rest.api.model.permissions.ApiPermission.REVIEWS;
import static io.gravitee.rest.api.model.permissions.ApiPermission.SUBSCRIPTION;
import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;

import io.gravitee.apim.infra.adapter.ApiAdapter;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.v4.ApiType;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.nativeapi.NativeApi;
import io.gravitee.definition.model.v4.nativeapi.NativeListener;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiProductCriteria;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.repository.management.model.Workflow;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.TaskEntity;
import io.gravitee.rest.api.model.TaskType;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.WorkflowState;
import io.gravitee.rest.api.model.WorkflowType;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.permissions.ApiProductPermission;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.TaskService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.WorkflowService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UnauthorizedAccessException;
import io.gravitee.rest.api.service.promotion.PromotionTasksService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Nicolas GERAUD(nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class TaskServiceImpl extends AbstractService implements TaskService {

    private static final int NUMBER_OF_PENDING_USERS_TO_SEARCH = 100;
    private static final int MAX_IDS_PER_QUERY = 500;
    private static final Comparator<SubscriptionEntity> NEWEST_SUBSCRIPTION_FIRST = Comparator.comparing(
        SubscriptionEntity::getCreatedAt,
        Comparator.nullsLast(Comparator.reverseOrder())
    );

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private UserService userService;

    @Autowired
    private WorkflowService workflowService;

    @Autowired
    private PromotionTasksService promotionTasksService;

    @Lazy
    @Autowired
    private ApplicationRepository applicationRepository;

    @Lazy
    @Autowired
    private PlanRepository planRepository;

    @Lazy
    @Autowired
    private ApiRepository apiRepository;

    @Lazy
    @Autowired
    private ApiProductsRepository apiProductsRepository;

    @Autowired
    private EnvironmentService environmentService;

    @Override
    public List<TaskEntity> findAll(ExecutionContext executionContext, String userId) {
        if (userId == null) {
            throw new UnauthorizedAccessException();
        }

        try {
            List<MembershipAndPermissions> userMembershipsAndPermissions = getUserMembershipsAndPermissions(userId);

            // because Tasks only consists on subscriptions, we can optimize the search by only look for apis where
            // the user has a SUBSCRIPTION_UPDATE permission

            // search for PENDING subscriptions (APIs)
            Set<String> apiIds = getApisForAPermission(executionContext, userMembershipsAndPermissions, SUBSCRIPTION.getName());
            final List<TaskEntity> tasks = new ArrayList<>();
            if (!apiIds.isEmpty()) {
                List<SubscriptionEntity> pendingApiSubscriptions = searchPendingSubscriptionsNewestFirst(
                    executionContext,
                    apiIds,
                    SubscriptionQuery::setApis
                );
                tasks.addAll(pendingApiSubscriptions.stream().map(this::convert).collect(toList()));
            }

            // search for PENDING subscriptions (API Products)
            Set<String> apiProductIds = getApiProductsForAPermission(
                executionContext,
                userMembershipsAndPermissions,
                ApiProductPermission.SUBSCRIPTION.getName()
            );
            if (!apiProductIds.isEmpty()) {
                List<SubscriptionEntity> pendingApiProductSubscriptions = searchPendingSubscriptionsNewestFirst(
                    executionContext,
                    apiProductIds,
                    SubscriptionQuery::setApiProducts
                );
                tasks.addAll(pendingApiProductSubscriptions.stream().map(this::convert).collect(toList()));
            }

            if (isEnvironmentAdmin()) {
                // search for PENDING user registration
                final Page<UserEntity> pendingUsers = userService.search(
                    executionContext,
                    new UserCriteria.Builder().statuses(UserStatus.PENDING).build(),
                    new PageableImpl(1, NUMBER_OF_PENDING_USERS_TO_SEARCH)
                );
                if (pendingUsers.getContent() != null && !pendingUsers.getContent().isEmpty()) {
                    tasks.addAll(pendingUsers.getContent().stream().map(this::convert).collect(toList()));
                }
            }

            // Batch API IDs to stay within SQL Server's bind-parameter limit when loading review workflows.
            final Set<String> reviewApiIds = getApisForAPermission(executionContext, userMembershipsAndPermissions, REVIEWS.getName());
            final Set<String> definitionApiIds = getApisForAPermission(
                executionContext,
                userMembershipsAndPermissions,
                DEFINITION.getName()
            );

            Set<String> allWorkflowApiIds = new HashSet<>();
            allWorkflowApiIds.addAll(reviewApiIds);
            allWorkflowApiIds.addAll(definitionApiIds);

            if (!allWorkflowApiIds.isEmpty()) {
                // Keep only the latest (first) workflow per API since results are ordered by createdAt desc
                Map<String, Workflow> latestWorkflowByApi = new HashMap<>();
                for (Set<String> workflowApiIdsBatch : splitIntoBatches(allWorkflowApiIds)) {
                    for (Workflow wf : workflowService.findByReferencesAndType(API, workflowApiIdsBatch, WorkflowType.REVIEW)) {
                        latestWorkflowByApi.putIfAbsent(wf.getReferenceId(), wf);
                    }
                }

                for (String apiId : reviewApiIds) {
                    Workflow wf = latestWorkflowByApi.get(apiId);
                    if (wf != null && WorkflowState.IN_REVIEW.name().equals(wf.getState())) {
                        tasks.add(convert(wf));
                    }
                }

                for (String apiId : definitionApiIds) {
                    Workflow wf = latestWorkflowByApi.get(apiId);
                    if (wf != null && WorkflowState.REQUEST_FOR_CHANGES.name().equals(wf.getState())) {
                        tasks.add(convert(wf));
                    }
                }
            }

            // search for TO_BE_VALIDATED promotions
            tasks.addAll(promotionTasksService.getPromotionTasks(executionContext));

            return tasks;
        } catch (TechnicalException e) {
            throw new TechnicalManagementException("Error retreiving user tasks", e);
        }
    }

    private List<SubscriptionEntity> searchPendingSubscriptionsNewestFirst(
        ExecutionContext executionContext,
        Set<String> ids,
        BiConsumer<? super SubscriptionQuery, ? super Set<String>> referenceIdsSetter
    ) {
        List<SubscriptionEntity> pendingSubscriptions = new ArrayList<>();
        for (Set<String> idsBatch : splitIntoBatches(ids)) {
            SubscriptionQuery query = new SubscriptionQuery();
            query.setStatuses(singleton(PENDING));
            referenceIdsSetter.accept(query, idsBatch);
            pendingSubscriptions.addAll(subscriptionService.search(executionContext, query));
        }
        pendingSubscriptions.sort(NEWEST_SUBSCRIPTION_FIRST);
        return pendingSubscriptions;
    }

    private static List<Set<String>> splitIntoBatches(Set<String> ids) {
        List<String> idList = new ArrayList<>(ids);
        List<Set<String>> batches = new ArrayList<>();
        for (int from = 0; from < idList.size(); from += MAX_IDS_PER_QUERY) {
            batches.add(new HashSet<>(idList.subList(from, Math.min(from + MAX_IDS_PER_QUERY, idList.size()))));
        }
        return batches;
    }

    private List<MembershipAndPermissions> getUserMembershipsAndPermissions(final String userId) {
        // 1. find apis and group memberships

        Set<MembershipEntity> memberships = membershipService.getMembershipsByMemberAndReference(
            MembershipMemberType.USER,
            userId,
            io.gravitee.rest.api.model.MembershipReferenceType.API
        );

        memberships.addAll(
            membershipService.getMembershipsByMemberAndReference(
                MembershipMemberType.USER,
                userId,
                io.gravitee.rest.api.model.MembershipReferenceType.GROUP
            )
        );

        memberships.addAll(
            membershipService.getMembershipsByMemberAndReference(
                MembershipMemberType.USER,
                userId,
                io.gravitee.rest.api.model.MembershipReferenceType.API_PRODUCT
            )
        );

        List<MembershipAndPermissions> userMembershipAndPermissions = new ArrayList<>();

        for (MembershipEntity membership : memberships) {
            // 2. get API/API Product roles in each memberships and search for roleEntity only once
            RoleEntity role = roleService.findById(membership.getRoleId());
            if (role.getScope() == RoleScope.API || role.getScope() == RoleScope.API_PRODUCT) {
                userMembershipAndPermissions.add(new MembershipAndPermissions(membership, role.getPermissions(), role.getScope()));
            }
        }

        return userMembershipAndPermissions;
    }

    private Set<String> getApisForAPermission(
        ExecutionContext executionContext,
        List<MembershipAndPermissions> membershipsAndPermissions,
        final String permission
    ) throws TechnicalException {
        Set<String> apiIds = new HashSet<>();
        List<String> groupIds = new ArrayList<>();

        for (MembershipAndPermissions membershipAndPermissions : membershipsAndPermissions) {
            if (membershipAndPermissions != null) {
                // 3. get apiId or groupId only if the role has a given permission
                final char[] rights = membershipAndPermissions.permission.get(permission);
                if (rights != null) {
                    for (char c : rights) {
                        if (c == 'U') {
                            switch (membershipAndPermissions.membership.getReferenceType()) {
                                case GROUP:
                                    groupIds.add(membershipAndPermissions.membership.getReferenceId());
                                    break;
                                case API:
                                    apiIds.add(membershipAndPermissions.membership.getReferenceId());
                                    break;
                                default:
                                    break;
                            }
                        }
                    }
                }
            }
        }

        List<ApiCriteria> apiCriteriaList = new ArrayList<>();
        // 54. add apiId that comes from group
        if (!groupIds.isEmpty()) {
            ApiCriteria criteria = new ApiCriteria.Builder().groups(groupIds).build();

            apiCriteriaList.add(criteria);
        }
        if (isEnvironmentAdmin()) {
            List<String> environmentIds = environmentService
                .findByOrganization(executionContext.getOrganizationId())
                .stream()
                .map(EnvironmentEntity::getId)
                .collect(toList());

            ApiCriteria criteria = new ApiCriteria.Builder().environments(environmentIds).build();

            apiCriteriaList.add(criteria);
        }

        // NOTE: Explicitly set the page size to MAX
        // If we want to improve performance, we need to change the way we retrieve tasks
        // ex: use a dedicated repository & collection to retrieve tasks
        if (!apiCriteriaList.isEmpty()) {
            apiIds.addAll(apiRepository.searchIds(apiCriteriaList, convert(new PageableImpl(1, Integer.MAX_VALUE)), null).getContent());
        }

        return apiIds;
    }

    private Set<String> getApiProductsForAPermission(
        ExecutionContext executionContext,
        List<MembershipAndPermissions> membershipsAndPermissions,
        final String permission
    ) throws TechnicalException {
        Set<String> apiProductIds = new HashSet<>();

        for (MembershipAndPermissions membershipWithPerms : membershipsAndPermissions) {
            if (membershipWithPerms == null) {
                continue;
            }
            if (membershipWithPerms.roleScope != RoleScope.API_PRODUCT) {
                continue;
            }
            final char[] rights = membershipWithPerms.permission.get(permission);
            if (rights == null) {
                continue;
            }
            boolean hasUpdateRight = false;
            for (char c : rights) {
                if (c == 'U') {
                    hasUpdateRight = true;
                    break;
                }
            }
            if (hasUpdateRight && membershipWithPerms.membership.getReferenceType() == MembershipReferenceType.API_PRODUCT) {
                apiProductIds.add(membershipWithPerms.membership.getReferenceId());
            }
        }

        List<ApiProductCriteria> apiProductCriteriaList = new ArrayList<>();
        if (isEnvironmentAdmin()) {
            List<String> environmentIds = environmentService
                .findByOrganization(executionContext.getOrganizationId())
                .stream()
                .map(EnvironmentEntity::getId)
                .collect(toList());
            apiProductCriteriaList.add(new ApiProductCriteria.Builder().environments(environmentIds).build());
        }

        if (!apiProductCriteriaList.isEmpty()) {
            try {
                apiProductIds.addAll(
                    apiProductsRepository
                        .searchIds(apiProductCriteriaList, convert(new PageableImpl(1, Integer.MAX_VALUE)), null)
                        .getContent()
                );
            } catch (TechnicalException e) {
                log.error("Error retrieving API Product IDs for environment admin tasks", e);
            }
        }

        return apiProductIds;
    }

    @Override
    public Metadata getMetadata(ExecutionContext executionContext, List<TaskEntity> tasks) {
        final Metadata metadata = new Metadata();
        tasks.forEach(task -> {
            final Object data = task.getData();
            if (data instanceof SubscriptionEntity) {
                addSubscriptionMetadata(metadata, (SubscriptionEntity) data);
            } else if (data instanceof Workflow) {
                addWorkflowMetadata(metadata, (Workflow) data);
            }
        });
        return metadata;
    }

    private void addSubscriptionMetadata(Metadata metadata, SubscriptionEntity subscription) {
        if (!metadata.containsKey(subscription.getApplication())) {
            addApplicationMetadata(metadata, subscription);
        }
        if (!metadata.containsKey(subscription.getPlan())) {
            addPlanMetadata(metadata, subscription);
        }
    }

    private void addWorkflowMetadata(Metadata metadata, Workflow workflow) {
        if (API.name().equals(workflow.getReferenceType()) && !metadata.containsKey(workflow.getReferenceId())) {
            try {
                Optional<Api> optionalApi = apiRepository.findById(workflow.getReferenceId());
                optionalApi.ifPresent(api -> {
                    metadata.put(workflow.getReferenceId(), "name", api.getName());
                    metadata.put(workflow.getReferenceId(), "environmentId", api.getEnvironmentId());
                    addApiTypeMetadata(metadata, workflow.getReferenceId(), api);
                });
            } catch (TechnicalException e) {
                log.error("Error retrieving api task metadata for workflow [{}]", workflow.getReferenceId(), e);
            }
        }
    }

    private void addApiTypeMetadata(Metadata metadata, String apiId, Api api) {
        if (api.getType() != null) {
            metadata.put(apiId, "apiType", api.getType().getLabel());
        }
        nativeListenerType(api).ifPresent(listenerType -> metadata.put(apiId, "listenerType", listenerType.name()));
    }

    // A native API runs a single protocol, so its first listener gives it.
    private static Optional<ListenerType> nativeListenerType(Api api) {
        if (api.getType() != ApiType.NATIVE) {
            return Optional.empty();
        }
        return ApiAdapter.INSTANCE.toApiDefinition(api) instanceof NativeApi definition
            ? definition.getListeners().stream().map(NativeListener::getType).findFirst()
            : Optional.empty();
    }

    private void addApplicationMetadata(Metadata metadata, SubscriptionEntity subscription) {
        try {
            Optional<Application> application = applicationRepository.findById(subscription.getApplication());

            application.ifPresent(value -> {
                metadata.put(subscription.getApplication(), "name", value.getName());
                metadata.put(subscription.getApplication(), "environmentId", value.getEnvironmentId());
            });
        } catch (TechnicalException e) {
            log.error("Error retrieving application task metadata for application [{}]", subscription.getApplication(), e);
        }
    }

    private void addPlanMetadata(Metadata metadata, SubscriptionEntity subscription) {
        try {
            Optional<Plan> optPlan = planRepository.findById(subscription.getPlan());

            if (optPlan.isPresent()) {
                Plan plan = optPlan.get();
                String referenceId = plan.getReferenceId();
                metadata.put(subscription.getPlan(), "name", plan.getName());
                metadata.put(subscription.getPlan(), "api", referenceId);

                if (plan.getReferenceType() == Plan.PlanReferenceType.API_PRODUCT) {
                    Optional<ApiProduct> optionalApiProduct = apiProductsRepository.findById(referenceId);
                    optionalApiProduct.ifPresent(product -> metadata.put(referenceId, "name", product.getName()));
                    optionalApiProduct.ifPresent(product -> metadata.put(referenceId, "environmentId", product.getEnvironmentId()));
                } else {
                    Optional<Api> optionalApi = apiRepository.findById(referenceId);
                    optionalApi.ifPresent(api -> metadata.put(referenceId, "name", api.getName()));
                    optionalApi.ifPresent(api -> metadata.put(referenceId, "environmentId", api.getEnvironmentId()));
                    optionalApi.ifPresent(api -> addApiTypeMetadata(metadata, referenceId, api));
                }
            }
        } catch (TechnicalException e) {
            log.error("Error retrieving plan task metadata for plan [{}]", subscription.getPlan(), e);
        }
    }

    private TaskEntity convert(UserEntity user) {
        TaskEntity taskEntity = new TaskEntity();
        try {
            taskEntity.setType(TaskType.USER_REGISTRATION_APPROVAL);
            taskEntity.setCreatedAt(user.getCreatedAt());
            taskEntity.setData(user);
        } catch (Exception e) {
            throw new TechnicalManagementException("Error converting user " + user.getId() + " to a Task", e);
        }
        return taskEntity;
    }

    private TaskEntity convert(SubscriptionEntity subscription) {
        TaskEntity taskEntity = new TaskEntity();
        try {
            taskEntity.setType(TaskType.SUBSCRIPTION_APPROVAL);
            taskEntity.setCreatedAt(subscription.getCreatedAt());
            taskEntity.setData(subscription);
        } catch (Exception e) {
            throw new TechnicalManagementException("Error converting subscription " + subscription.getId() + " to a Task", e);
        }
        return taskEntity;
    }

    private TaskEntity convert(Workflow workflow) {
        TaskEntity taskEntity = new TaskEntity();
        try {
            taskEntity.setType(TaskType.valueOf(workflow.getState()));
            taskEntity.setCreatedAt(workflow.getCreatedAt());
            taskEntity.setData(workflow);
        } catch (Exception e) {
            throw new TechnicalManagementException("Error converting workflow " + workflow.getId() + " to a Task", e);
        }
        return taskEntity;
    }

    private class MembershipAndPermissions {

        public MembershipEntity membership;
        public Map<String, char[]> permission;
        public RoleScope roleScope;

        MembershipAndPermissions(MembershipEntity membership, Map<String, char[]> permission, RoleScope roleScope) {
            this.membership = membership;
            this.permission = permission;
            this.roleScope = roleScope;
        }
    }
}
