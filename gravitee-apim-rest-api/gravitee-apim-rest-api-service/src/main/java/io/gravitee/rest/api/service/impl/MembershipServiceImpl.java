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

import static io.gravitee.apim.core.utils.CollectionUtils.isEmpty;
import static io.gravitee.repository.management.model.Membership.AuditEvent.MEMBERSHIP_CREATED;
import static io.gravitee.repository.management.model.Membership.AuditEvent.MEMBERSHIP_DELETED;
import static io.gravitee.rest.api.model.permissions.SystemRole.PRIMARY_OWNER;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singleton;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.UncheckedExecutionException;
import io.gravitee.apim.core.api_product.exception.ApiProductNotFoundException;
import io.gravitee.apim.core.api_product.model.ApiProduct;
import io.gravitee.apim.core.api_product.query_service.ApiProductQueryService;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.event.EventManager;
import io.gravitee.common.utils.UUID;
import io.gravitee.node.api.Node;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.ClusterRepository;
import io.gravitee.repository.management.api.CommandRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.api.search.ApiCriteria;
import io.gravitee.repository.management.api.search.ApiFieldFilter;
import io.gravitee.repository.management.model.Api;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.Command;
import io.gravitee.repository.management.model.MessageRecipient;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.InvalidateRoleCacheCommandEntity;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.NewExternalUserEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.UserMembership;
import io.gravitee.rest.api.model.alert.ApplicationAlertEventType;
import io.gravitee.rest.api.model.alert.ApplicationAlertMembershipEvent;
import io.gravitee.rest.api.model.command.CommandTags;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.PageableImpl;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.providers.User;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.service.ApiMetadataService;
import io.gravitee.rest.api.service.ApplicationAlertService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EmailNotification;
import io.gravitee.rest.api.service.EmailService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.IdentityService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.builder.EmailNotificationBuilder;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApiNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApiOwnershipTransferException;
import io.gravitee.rest.api.service.exceptions.ApiProductOwnershipTransferException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.MembershipAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.NotAuthorizedMembershipException;
import io.gravitee.rest.api.service.exceptions.PaginationInvalidException;
import io.gravitee.rest.api.service.exceptions.PrimaryOwnerNotFoundException;
import io.gravitee.rest.api.service.exceptions.PrimaryOwnerRemovalException;
import io.gravitee.rest.api.service.exceptions.RoleNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.v4.ApiGroupService;
import io.gravitee.rest.api.service.v4.ApiProductGroupService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.PrimaryOwnerService;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class MembershipServiceImpl extends AbstractService implements MembershipService {

    private static final String DEFAULT_SOURCE = "system";
    private static final int CACHE_EXPIRE_AFTER_WRITE_SECOND = 60;
    private final Cache<String, Set<RoleEntity>> cachedRoles = CacheBuilder.newBuilder()
        .expireAfterWrite(CACHE_EXPIRE_AFTER_WRITE_SECOND, TimeUnit.SECONDS)
        .build();
    private final Cache<String, Map<String, char[]>> cachedPermissions = CacheBuilder.newBuilder()
        .expireAfterWrite(CACHE_EXPIRE_AFTER_WRITE_SECOND, TimeUnit.SECONDS)
        .build();

    private final UserService userService;

    private final EmailService emailService;

    private final IdentityService identityService;

    private final MembershipRepository membershipRepository;

    private final RoleService roleService;

    private final ApplicationService applicationService;

    private final ApplicationAlertService applicationAlertService;

    private final ApiSearchService apiSearchService;

    private final ApiGroupService apiGroupService;

    private final GroupService groupService;

    private final AuditService auditService;

    private final ApiRepository apiRepository;

    private final ApiProductsRepository apiProductsRepository;

    private final ApiProductQueryService apiProductQueryService;

    private final ApplicationRepository applicationRepository;

    private final EventManager eventManager;

    private final PrimaryOwnerService primaryOwnerService;
    private final ParameterService parameterService;

    private final IntegrationRepository integrationRepository;
    private final ClusterRepository clusterRepository;
    private final Node node;
    private final ObjectMapper objectMapper;
    private final CommandRepository commandRepository;

    private final ApiProductGroupService apiProductGroupService;

    private final ApiMetadataService apiMetadataService;
    private final SearchEngineService searchEngineService;

    public MembershipServiceImpl(
        @Autowired @Lazy IdentityService identityService,
        @Autowired @Lazy UserService userService,
        @Autowired @Lazy ApplicationRepository applicationRepository,
        @Autowired EventManager eventManager,
        @Autowired @Lazy PrimaryOwnerService primaryOwnerService,
        @Autowired EmailService emailService,
        @Autowired @Lazy MembershipRepository membershipRepository,
        @Autowired @Lazy RoleService roleService,
        @Autowired @Lazy ApplicationService applicationService,
        @Autowired @Lazy ApplicationAlertService applicationAlertService,
        @Autowired ApiSearchService apiSearchService,
        @Autowired @Lazy ApiGroupService apiGroupService,
        @Autowired @Lazy ApiRepository apiRepository,
        @Autowired @Lazy ApiProductsRepository apiProductsRepository,
        @Autowired @Lazy ApiProductQueryService apiProductQueryService,
        @Autowired @Lazy GroupService groupService,
        @Autowired AuditService auditService,
        @Autowired ParameterService parameterService,
        @Autowired @Lazy IntegrationRepository integrationRepository,
        @Autowired Node node,
        @Autowired ObjectMapper objectMapper,
        @Autowired @Lazy CommandRepository commandRepository,
        @Autowired @Lazy ApiMetadataService apiMetadataService,
        @Autowired @Lazy SearchEngineService searchEngineService,
        @Autowired @Lazy ApiProductGroupService apiProductGroupService,
        @Autowired @Lazy ClusterRepository clusterRepository
    ) {
        this.identityService = identityService;
        this.userService = userService;
        this.applicationRepository = applicationRepository;
        this.eventManager = eventManager;
        this.primaryOwnerService = primaryOwnerService;
        this.emailService = emailService;
        this.membershipRepository = membershipRepository;
        this.roleService = roleService;
        this.applicationService = applicationService;
        this.applicationAlertService = applicationAlertService;
        this.apiSearchService = apiSearchService;
        this.apiGroupService = apiGroupService;
        this.apiRepository = apiRepository;
        this.apiProductsRepository = apiProductsRepository;
        this.apiProductQueryService = apiProductQueryService;
        this.groupService = groupService;
        this.auditService = auditService;
        this.parameterService = parameterService;
        this.integrationRepository = integrationRepository;
        this.node = node;
        this.objectMapper = objectMapper;
        this.commandRepository = commandRepository;
        this.apiMetadataService = apiMetadataService;
        this.searchEngineService = searchEngineService;
        this.apiProductGroupService = apiProductGroupService;
        this.clusterRepository = clusterRepository;
    }

    @Override
    public MemberEntity addRoleToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId,
        String role
    ) {
        return addRoleToMemberOnReference(executionContext, referenceType, referenceId, memberType, memberId, role, DEFAULT_SOURCE);
    }

    @Override
    public MemberEntity addRoleToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId,
        String role,
        String source
    ) {
        RoleEntity roleToAdd = roleService.findById(role);
        return _addRoleToMemberOnReference(
            executionContext,
            new MembershipReference(referenceType, referenceId),
            new MembershipMember(memberId, null, memberType),
            new MembershipRole(roleToAdd.getScope(), roleToAdd.getName()),
            source,
            true,
            false
        );
    }

    @Override
    public MemberEntity addRoleToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReference reference,
        MembershipMember member,
        MembershipRole role
    ) {
        return _addRoleToMemberOnReference(executionContext, reference, member, role, DEFAULT_SOURCE, true, false);
    }

    private MemberEntity _addRoleToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReference reference,
        MembershipMember member,
        MembershipRole role,
        String source,
        boolean notify,
        boolean update
    ) {
        try {
            log.debug("Add a new member for {} {}", reference.getType(), reference.getId());

            RoleEntity roleEntity = roleService
                .findByScopeAndName(role.getScope(), role.getName(), executionContext.getOrganizationId())
                .orElseThrow(() -> new RoleNotFoundException(role.getScope().name() + "_" + role.getName()));

            assertRoleScopeAllowedForReference(reference, roleEntity);
            assertRoleNameAllowedForReference(reference, roleEntity);

            if (member.getMemberId() != null) {
                Set<io.gravitee.repository.management.model.Membership> similarMemberships =
                    membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceIdAndRoleId(
                        member.getMemberId(),
                        convert(member.getMemberType()),
                        convert(reference.getType()),
                        reference.getId(),
                        roleEntity.getId()
                    );

                if (!similarMemberships.isEmpty()) {
                    if (update) {
                        UserEntity userEntity = findUserFromMembershipMember(executionContext, member);
                        return getUserMember(executionContext, reference.getType(), reference.getId(), userEntity.getId());
                    } else {
                        throw new MembershipAlreadyExistsException(
                            member.getMemberId(),
                            member.getMemberType(),
                            reference.getId(),
                            reference.getType()
                        );
                    }
                }
            }
            Date updateDate = new Date();
            MemberEntity userMember = null;
            if (member.getMemberType() == MembershipMemberType.USER) {
                UserEntity userEntity = findUserFromMembershipMember(executionContext, member);
                io.gravitee.repository.management.model.Membership membership = new io.gravitee.repository.management.model.Membership(
                    UuidString.generateRandom(),
                    userEntity.getId(),
                    convert(member.getMemberType()),
                    reference.getId(),
                    convert(reference.getType()),
                    roleEntity.getId()
                );
                membership.setSource(source);
                membership.setCreatedAt(updateDate);
                membership.setUpdatedAt(updateDate);
                membershipRepository.create(membership);
                invalidateRoleCacheAndSendCommand(
                    membership.getReferenceType().name(),
                    membership.getReferenceId(),
                    membership.getMemberType().name(),
                    membership.getMemberId(),
                    executionContext
                );
                createAuditLog(executionContext, MEMBERSHIP_CREATED, membership.getCreatedAt(), null, membership);

                if (MembershipReferenceType.APPLICATION.equals(reference.getType())) {
                    applicationAlertService.addMemberToApplication(executionContext, reference.getId(), userEntity.getEmail());
                }

                Set<io.gravitee.repository.management.model.Membership> userRolesOnReference =
                    membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                        userEntity.getId(),
                        convert(member.getMemberType()),
                        convert(reference.getType()),
                        reference.getId()
                    );
                boolean shouldNotify =
                    notify &&
                    userRolesOnReference != null &&
                    userRolesOnReference.size() == 1 &&
                    userEntity.getEmail() != null &&
                    !userEntity.getEmail().isEmpty();
                if (shouldNotify) {
                    if (MembershipReferenceType.GROUP.equals(reference.getType())) {
                        final GroupEntity group = groupService.findById(executionContext, reference.getId());
                        shouldNotify = !group.isDisableMembershipNotifications();
                    } else if (MembershipReferenceType.API.equals(reference.getType())) {
                        final Api api = apiSearchService.findRepositoryApiById(executionContext, reference.getId());
                        shouldNotify = !api.isDisableMembershipNotifications();
                    } else if (MembershipReferenceType.APPLICATION.equals(reference.getType())) {
                        final ApplicationEntity application = applicationService.findById(executionContext, reference.getId());
                        shouldNotify = !application.isDisableMembershipNotifications();
                    } else if (MembershipReferenceType.API_PRODUCT.equals(reference.getType())) {
                        final ApiProduct apiProduct = apiProductQueryService.findById(executionContext, reference.getId());
                        shouldNotify = !apiProduct.isDisableMembershipNotifications();
                    }
                }

                if (shouldNotify) {
                    EmailNotification emailNotification = buildEmailNotification(
                        executionContext,
                        userEntity,
                        reference.getType(),
                        reference.getId()
                    );
                    if (emailNotification != null) {
                        final boolean isTrialInstance = parameterService.findAsBoolean(
                            executionContext,
                            Key.TRIAL_INSTANCE,
                            ParameterReferenceType.SYSTEM
                        );
                        if (!isTrialInstance || userEntity.optedIn()) {
                            try {
                                emailService.sendAsyncEmailNotification(executionContext, emailNotification);
                            } catch (Exception e) {
                                log.error(
                                    "An error occurs while trying to send email notification for {} {} {}",
                                    reference.getType(),
                                    reference.getId(),
                                    userEntity.getId(),
                                    e
                                );
                            }
                        }
                    }
                }

                userMember = getUserMember(executionContext, reference.getType(), reference.getId(), userEntity.getId());
            } else {
                io.gravitee.repository.management.model.Membership membership = new io.gravitee.repository.management.model.Membership(
                    UuidString.generateRandom(),
                    member.getMemberId(),
                    convert(member.getMemberType()),
                    reference.getId(),
                    convert(reference.getType()),
                    roleEntity.getId()
                );
                membership.setSource(source);
                membership.setCreatedAt(updateDate);
                membership.setUpdatedAt(updateDate);
                membershipRepository.create(membership);
                invalidateRoleCacheAndSendCommand(
                    membership.getReferenceType().name(),
                    membership.getReferenceId(),
                    membership.getMemberType().name(),
                    membership.getMemberId(),
                    executionContext
                );
                createAuditLog(executionContext, MEMBERSHIP_CREATED, membership.getCreatedAt(), null, membership);
            }
            return userMember;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to add member for " + reference.getType() + " " + reference.getId(),
                ex
            );
        }
    }

    private void sendInvalidateRoleCacheCommand(
        String referenceType,
        String referenceId,
        String memberType,
        String memberId,
        ExecutionContext context
    ) {
        Command command = new Command();
        command.setOrganizationId(context.getOrganizationId());
        command.setFrom(node.id());
        command.setTo(MessageRecipient.MANAGEMENT_APIS.name());
        command.setTags(List.of(CommandTags.GROUP_DEFAULT_ROLES_UPDATE.name()));

        if (context.hasEnvironmentId()) {
            command.setEnvironmentId(context.getEnvironmentId());
        }
        InvalidateRoleCacheCommandEntity eventData = getEventData(referenceType, referenceId, memberType, memberId);

        try {
            String content = this.objectMapper.writeValueAsString(eventData);
            command.setContent(content);
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize map of properties {}", eventData, e);
            return;
        }

        try {
            commandRepository.create(command);
        } catch (TechnicalException e) {
            log.error("Failed to create command to invalidate cached default roles for {}", eventData, e);
        }
    }

    private static InvalidateRoleCacheCommandEntity getEventData(
        String referenceType,
        String referenceId,
        String memberType,
        String memberId
    ) {
        return InvalidateRoleCacheCommandEntity.builder()
            .referenceId(referenceId)
            .referenceType(referenceType)
            .memberType(memberType)
            .memberId(memberId)
            .build();
    }

    private void createAuditLog(
        ExecutionContext executionContext,
        Audit.AuditEvent event,
        Date date,
        io.gravitee.repository.management.model.Membership oldValue,
        io.gravitee.repository.management.model.Membership newValue
    ) {
        io.gravitee.repository.management.model.MembershipReferenceType referenceType = oldValue != null
            ? oldValue.getReferenceType()
            : newValue.getReferenceType();
        String referenceId = oldValue != null ? oldValue.getReferenceId() : newValue.getReferenceId();
        String username = oldValue != null ? oldValue.getMemberId() : newValue.getMemberId();

        Map<Audit.AuditProperties, String> properties = new HashMap<>();
        properties.put(Audit.AuditProperties.USER, username);
        switch (referenceType) {
            case API:
                auditService.createApiAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build(),
                    referenceId
                );
                break;
            case API_PRODUCT:
                auditService.createApiProductAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build(),
                    referenceId
                );
                break;
            case APPLICATION:
                auditService.createApplicationAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build(),
                    referenceId
                );
                break;
            case GROUP:
                properties.put(Audit.AuditProperties.GROUP, referenceId);
                auditService.createAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build()
                );
                break;
            case ENVIRONMENT:
                auditService.createAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build()
                );
                break;
            case ORGANIZATION:
                auditService.createOrganizationAuditLog(
                    executionContext,
                    AuditService.AuditLogData.builder()
                        .properties(properties)
                        .event(event)
                        .createdAt(date)
                        .oldValue(oldValue)
                        .newValue(newValue)
                        .build()
                );
                break;
        }
    }

    private EmailNotification buildEmailNotification(
        ExecutionContext executionContext,
        UserEntity user,
        MembershipReferenceType referenceType,
        String referenceId
    ) {
        EmailNotificationBuilder.EmailTemplate template = null;
        Map<String, Object> params = null;
        GroupEntity groupEntity;
        NotificationParamsBuilder paramsBuilder = new NotificationParamsBuilder();
        switch (referenceType) {
            case APPLICATION:
                ApplicationEntity applicationEntity = applicationService.findById(executionContext, referenceId);
                template = EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_APPLICATION_MEMBER_SUBSCRIPTION;
                params = paramsBuilder.application(applicationEntity).user(user).build();
                break;
            case API:
                try {
                    GenericApiEntity indexableApi = apiSearchService.findGenericById(executionContext, referenceId, false, false, false);
                    template = EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_API_MEMBER_SUBSCRIPTION;
                    params = paramsBuilder.api(indexableApi).user(user).build();
                } catch (PrimaryOwnerNotFoundException e) {
                    log.warn("Primary owner not found for API {} during notification, skipping email", referenceId, e);
                }
                break;
            case GROUP:
                groupEntity = groupService.findById(executionContext, referenceId);
                template = EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_GROUP_MEMBER_SUBSCRIPTION;
                params = paramsBuilder.group(groupEntity).user(user).build();
                break;
            default:
                break;
        }

        if (template == null) {
            return null;
        }

        return new EmailNotificationBuilder().to(user.getEmail()).template(template).params(params).build();
    }

    private MemberEntity convertToMemberEntity(io.gravitee.repository.management.model.Membership membership) {
        final MemberEntity member = new MemberEntity();
        member.setId(membership.getMemberId());
        member.setCreatedAt(membership.getCreatedAt());
        member.setUpdatedAt(membership.getUpdatedAt());
        member.setReferenceId(membership.getReferenceId());
        member.setReferenceType(convert(membership.getReferenceType()));
        if (membership.getRoleId() != null) {
            RoleEntity role = roleService.findById(membership.getRoleId());
            member.setPermissions(role.getPermissions());
            List<RoleEntity> roles = new ArrayList<>();
            roles.add(role);
            member.setRoles(roles);
        }
        member.setType(MembershipMemberType.valueOf(membership.getMemberType().name()));

        return member;
    }

    private void fillMemberUserInformation(
        final ExecutionContext executionContext,
        Set<io.gravitee.repository.management.model.Membership> memberships,
        List<MemberEntity> members
    ) {
        if (memberships != null && !memberships.isEmpty()) {
            final Set<UserEntity> userEntities = new LinkedHashSet<>();
            final List<String> userIds = members
                .stream()
                .filter(m -> m.getType() == MembershipMemberType.USER)
                .map(MemberEntity::getId)
                .collect(toList());
            if (!userIds.isEmpty()) {
                userEntities.addAll(userService.findByIds(executionContext, userIds, false));
            }

            final Set<GroupEntity> groupEntities = new HashSet<>();
            final Set<String> groupsIds = members
                .stream()
                .filter(m -> m.getType() == MembershipMemberType.GROUP)
                .map(MemberEntity::getId)
                .collect(toSet());
            if (!groupsIds.isEmpty()) {
                groupEntities.addAll(groupService.findByIds(groupsIds));
            }

            members.forEach(m -> {
                Optional<io.gravitee.repository.management.model.Membership> membership = memberships
                    .stream()
                    .filter(ms -> ms.getMemberId().equals(m.getId()))
                    .findFirst();
                membership.ifPresent(ms -> {
                    if (ms.getMemberType() == io.gravitee.repository.management.model.MembershipMemberType.USER) {
                        Optional<UserEntity> user = userEntities
                            .stream()
                            .filter(u -> u.getId().equals(ms.getMemberId()))
                            .findFirst();
                        user.ifPresent(u -> {
                            m.setDisplayName(u.getDisplayName());
                            m.setEmail(u.getEmail());
                        });
                    } else {
                        Optional<GroupEntity> group = groupEntities
                            .stream()
                            .filter(u -> u.getId().equals(ms.getMemberId()))
                            .findFirst();
                        group.ifPresent(g -> m.setDisplayName(g.getName()));
                    }
                });
            });
        }
    }

    private UserEntity findUserFromMembershipMember(ExecutionContext executionContext, MembershipMember member) {
        UserEntity userEntity;
        if (member.getMemberId() != null) {
            userEntity = userService.findById(executionContext, member.getMemberId());
        } else {
            // We have a user reference, meaning that the user is coming from an external system
            // User does not exist so we are looking into defined providers
            Optional<io.gravitee.rest.api.model.providers.User> providerUser = identityService.findByReference(member.getReference());
            if (providerUser.isPresent()) {
                User identityUser = providerUser.get();
                userEntity = findOrCreateUser(executionContext, identityUser);
            } else {
                throw new UserNotFoundException(member.getReference());
            }
        }
        return userEntity;
    }

    private UserEntity findOrCreateUser(ExecutionContext executionContext, User identityUser) {
        UserEntity userEntity;
        try {
            userEntity = userService.findBySource(
                executionContext.getOrganizationId(),
                identityUser.getSource(),
                identityUser.getSourceId(),
                false
            );
        } catch (UserNotFoundException unfe) {
            // The user is not yet registered in repository
            // Information will be updated after the first connection of the user
            NewExternalUserEntity newUser = new NewExternalUserEntity();
            newUser.setFirstname(identityUser.getFirstname());
            newUser.setLastname(identityUser.getLastname());
            newUser.setSource(identityUser.getSource());
            newUser.setEmail(identityUser.getEmail());
            newUser.setSourceId(identityUser.getSourceId());
            newUser.setPicture(identityUser.getPicture());
            if (identityUser.getRoles() == null || identityUser.getRoles().isEmpty()) {
                userEntity = userService.create(executionContext, newUser, true);
            } else {
                userEntity = userService.create(executionContext, newUser, false);
                for (Map.Entry<String, String> role : identityUser.getRoles().entrySet()) {
                    MembershipReferenceType membershipReferenceType = MembershipReferenceType.valueOf(role.getKey());
                    MembershipReference reference = null;
                    if (membershipReferenceType == MembershipReferenceType.ORGANIZATION) {
                        reference = new MembershipReference(membershipReferenceType, executionContext.getOrganizationId());
                    } else if (membershipReferenceType == MembershipReferenceType.ENVIRONMENT) {
                        reference = new MembershipReference(membershipReferenceType, executionContext.getEnvironmentId());
                    }

                    if (reference != null) {
                        this.addRoleToMemberOnReference(
                            executionContext,
                            reference,
                            new MembershipMember(userEntity.getId(), null, MembershipMemberType.USER),
                            new MembershipRole(RoleScope.valueOf(role.getKey()), role.getValue())
                        );
                    }
                }
            }
        }
        return userEntity;
    }

    /**
     * assert that the role's scope is allowed for the given reference
     */
    private void assertRoleScopeAllowedForReference(MembershipReference reference, RoleEntity roleEntity) {
        if (!reference.getType().allowedRoleScope(roleEntity.getScope())) {
            throw new NotAuthorizedMembershipException(roleEntity.getName());
        }
    }

    /**
     * assert that the roleEntity's name is allowed for the given reference
     */
    public void assertRoleNameAllowedForReference(MembershipReference reference, RoleEntity roleEntity) throws TechnicalException {
        if (MembershipReferenceType.GROUP == reference.getType() && SystemRole.PRIMARY_OWNER.name().equals(roleEntity.getName())) {
            if (roleEntity.getScope() == RoleScope.APPLICATION) {
                throw new NotAuthorizedMembershipException(roleEntity.getName());
            } else if (roleEntity.getScope() == RoleScope.API) {
                if (
                    !membershipRepository
                        .findByReferenceAndRoleId(
                            io.gravitee.repository.management.model.MembershipReferenceType.GROUP,
                            reference.getId(),
                            roleEntity.getId()
                        )
                        .isEmpty()
                ) {
                    throw new NotAuthorizedMembershipException(roleEntity.getName());
                }
            } else if (roleEntity.getScope() == RoleScope.API_PRODUCT) {
                if (
                    !membershipRepository
                        .findByReferenceAndRoleId(
                            io.gravitee.repository.management.model.MembershipReferenceType.GROUP,
                            reference.getId(),
                            roleEntity.getId()
                        )
                        .isEmpty()
                ) {
                    throw new NotAuthorizedMembershipException(roleEntity.getName());
                }
            }
        }
    }

    @Override
    public void deleteMembership(ExecutionContext executionContext, String membershipId) {
        try {
            Optional<io.gravitee.repository.management.model.Membership> optionalMembership = membershipRepository.findById(membershipId);
            if (optionalMembership.isPresent()) {
                io.gravitee.repository.management.model.Membership membership = optionalMembership.get();
                log.debug("Delete membership {}", membership);
                membershipRepository.delete(membershipId);
                createAuditLog(executionContext, MEMBERSHIP_DELETED, new Date(), membership, null);

                invalidateRoleCacheAndSendCommand(
                    membership.getReferenceType().name(),
                    membership.getReferenceId(),
                    membership.getMemberType().name(),
                    membership.getMemberId(),
                    executionContext
                );
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete membership " + membershipId, ex);
        }
    }

    @Override
    public void deleteReference(ExecutionContext executionContext, MembershipReferenceType referenceType, String referenceId) {
        try {
            Set<io.gravitee.repository.management.model.Membership> memberships = membershipRepository.findByReferenceAndRoleId(
                convert(referenceType),
                referenceId,
                null
            );
            if (!memberships.isEmpty()) {
                for (io.gravitee.repository.management.model.Membership membership : memberships) {
                    log.debug("Delete membership {}", membership.getId());
                    membershipRepository.delete(membership.getId());
                    createAuditLog(executionContext, MEMBERSHIP_DELETED, new Date(), membership, null);
                    invalidateRoleCacheAndSendCommand(
                        membership.getReferenceType().name(),
                        membership.getReferenceId(),
                        membership.getMemberType().name(),
                        membership.getMemberId(),
                        executionContext
                    );
                }
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to delete memberships for " + referenceType + " " + referenceId,
                ex
            );
        }
    }

    @Override
    public void deleteReferenceMember(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId
    ) {
        deleteReferenceMemberBySource(executionContext, referenceType, referenceId, memberType, memberId, null);
    }

    @Override
    public void deleteReferenceMemberBySource(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId,
        String sourceId
    ) {
        try {
            RoleEntity apiPORole = roleService
                .findByScopeAndName(RoleScope.API, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find API Primary Owner role"));
            RoleEntity applicationPORole = roleService
                .findByScopeAndName(RoleScope.APPLICATION, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find Integration Primary Owner role"));
            RoleEntity integrationPORole = roleService
                .findByScopeAndName(RoleScope.INTEGRATION, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find Application Primary Owner role"));
            RoleEntity apiProductPORole = roleService
                .findByScopeAndName(RoleScope.API_PRODUCT, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find API Product Primary Owner role"));
            Set<io.gravitee.repository.management.model.Membership> memberships =
                membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                    memberId,
                    convert(memberType),
                    convert(referenceType),
                    referenceId
                );

            if (MembershipReferenceType.API.equals(referenceType)) {
                assertNoPrimaryOwnerRemoval(apiPORole, memberships);
            }
            if (MembershipReferenceType.APPLICATION.equals(referenceType)) {
                assertNoPrimaryOwnerRemoval(applicationPORole, memberships);
            }
            if (MembershipReferenceType.INTEGRATION.equals(referenceType)) {
                assertNoPrimaryOwnerRemoval(integrationPORole, memberships);
            }
            if (MembershipReferenceType.API_PRODUCT.equals(referenceType)) {
                assertNoPrimaryOwnerRemoval(apiProductPORole, memberships);
            }

            for (io.gravitee.repository.management.model.Membership membership : memberships) {
                if (sourceId == null || membership.getSource().equals(sourceId)) {
                    log.debug("Delete membership {}", membership.getId());
                    membershipRepository.delete(membership.getId());
                    createAuditLog(executionContext, MEMBERSHIP_DELETED, new Date(), membership, null);
                    invalidateRoleCacheAndSendCommand(
                        membership.getReferenceType().name(),
                        membership.getReferenceId(),
                        membership.getMemberType().name(),
                        membership.getMemberId(),
                        executionContext
                    );

                    //if the API Primary owner of a group has been deleted, we must update the apiPrimaryOwnerField of this group
                    if (
                        membership.getReferenceType() == io.gravitee.repository.management.model.MembershipReferenceType.GROUP &&
                        membership.getRoleId().equals(apiPORole.getId())
                    ) {
                        groupService.updateApiPrimaryOwner(membership.getReferenceId(), null);
                    }
                    if (
                        membership.getReferenceType() == io.gravitee.repository.management.model.MembershipReferenceType.GROUP &&
                        membership.getRoleId().equals(apiProductPORole.getId())
                    ) {
                        groupService.updateApiProductPrimaryOwner(membership.getReferenceId(), null);
                    }
                }

                if (MembershipReferenceType.APPLICATION.equals(referenceType) && MembershipMemberType.USER.equals(memberType)) {
                    UserEntity userEntity = findUserFromMembershipMember(
                        executionContext,
                        new MembershipMember(memberId, null, memberType)
                    );
                    applicationAlertService.deleteMemberFromApplication(executionContext, referenceId, userEntity.getEmail());
                }
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to delete memberships for " +
                    referenceType +
                    " " +
                    referenceId +
                    " " +
                    memberType +
                    " " +
                    memberId,
                ex
            );
        }
    }

    private void assertNoPrimaryOwnerRemoval(RoleEntity poRole, Set<io.gravitee.repository.management.model.Membership> memberships) {
        memberships
            .stream()
            .filter(membership -> membership.getRoleId().equals(poRole.getId()))
            .findFirst()
            .ifPresent(membership -> {
                throw new PrimaryOwnerRemovalException();
            });
    }

    @Override
    public List<UserMembership> findUserMembershipBySource(
        ExecutionContext executionContext,
        MembershipReferenceType type,
        String userId,
        String sourceId
    ) {
        try {
            Map<String, RoleEntity> roleMap = roleService
                .findAllByOrganization(executionContext.getOrganizationId())
                .stream()
                .collect(Collectors.toMap(RoleEntity::getId, r -> r));
            HashMap<Integer, UserMembership> userMembershipMap = new HashMap<>();
            membershipRepository
                .findByMemberIdAndMemberTypeAndReferenceTypeAndSource(
                    userId,
                    io.gravitee.repository.management.model.MembershipMemberType.USER,
                    convert(type),
                    sourceId
                )
                .stream()
                .filter(membership -> sourceId != null && sourceId.equals(membership.getSource()))
                .forEach(membership -> {
                    UserMembership userMembership = new UserMembership();
                    userMembership.setType(type.name());
                    userMembership.setReference(membership.getReferenceId());
                    userMembership.setSource(membership.getSource());
                    RoleEntity role = roleMap.get(membership.getRoleId());
                    if (role != null) {
                        int key = userMembership.hashCode();
                        if (userMembershipMap.containsKey(key)) {
                            userMembershipMap.get(key).getRoles().put(role.getScope().name(), role.getName());
                        } else {
                            HashMap<String, String> roles = new HashMap<>();
                            roles.put(role.getScope().name(), role.getName());
                            userMembership.setRoles(roles);
                            userMembershipMap.put(userMembership.hashCode(), userMembership);
                        }
                    }
                });

            return new ArrayList<>(userMembershipMap.values());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to remove user " + userId, ex);
        }
    }

    @Override
    public List<UserMembership> findUserMembership(ExecutionContext executionContext, MembershipReferenceType type, String userId) {
        if (
            type == null ||
            (!type.equals(MembershipReferenceType.API) &&
                !type.equals(MembershipReferenceType.APPLICATION) &&
                !type.equals(MembershipReferenceType.GROUP))
        ) {
            return Collections.emptyList();
        }
        try {
            Map<String, RoleEntity> roleMap = roleService
                .findByScope(roleService.findScopeByMembershipReferenceType(type), executionContext.getOrganizationId())
                .stream()
                .collect(Collectors.toMap(RoleEntity::getId, r -> r));
            HashMap<Integer, UserMembership> userMembershipMap = new HashMap<>();
            membershipRepository
                .findByMemberIdAndMemberTypeAndReferenceType(
                    userId,
                    io.gravitee.repository.management.model.MembershipMemberType.USER,
                    convert(type)
                )
                .forEach(membership -> {
                    UserMembership userMembership = new UserMembership();
                    userMembership.setType(type.name());
                    userMembership.setReference(membership.getReferenceId());
                    userMembership.setSource(membership.getSource());
                    RoleEntity role = roleMap.get(membership.getRoleId());
                    if (role != null) {
                        int key = userMembership.hashCode();
                        if (userMembershipMap.containsKey(key)) {
                            userMembershipMap.get(key).getRoles().put(role.getScope().name(), role.getName());
                        } else {
                            HashMap<String, String> roles = new HashMap<>();
                            roles.put(role.getScope().name(), role.getName());
                            userMembership.setRoles(roles);
                            userMembershipMap.put(userMembership.hashCode(), userMembership);
                        }
                    }
                });
            Set<UserMembership> userMemberships = new HashSet<>(userMembershipMap.values());

            // Find all application Ids and api Ids linked to all user groups
            if (type.equals(MembershipReferenceType.APPLICATION) || type.equals(MembershipReferenceType.API)) {
                String[] groupIds = groupService.findByUser(userId).stream().map(GroupEntity::getId).toArray(String[]::new);

                List<String> resourceIds = new ArrayList<>();

                if (type.equals(MembershipReferenceType.APPLICATION) && groupIds.length > 0) {
                    Set<Application> groupApplications = applicationRepository.findByGroups(List.of(groupIds));
                    groupApplications.forEach(application -> resourceIds.add(application.getId()));
                } else if (type.equals(MembershipReferenceType.API) && groupIds.length > 0) {
                    ApiCriteria criteria = new ApiCriteria.Builder().groups(groupIds).build();
                    List<String> groupApisIds = apiRepository
                        .searchIds(List.of(criteria), convert(new PageableImpl(1, Integer.MAX_VALUE)), null)
                        .getContent();
                    if (groupApisIds != null) {
                        resourceIds.addAll(groupApisIds);
                    }
                }

                if (!resourceIds.isEmpty()) {
                    userMemberships.addAll(
                        resourceIds
                            .stream()
                            .map(id -> {
                                UserMembership userMembership = new UserMembership();
                                userMembership.setType(type.name());
                                userMembership.setReference(id);
                                return userMembership;
                            })
                            .collect(Collectors.toSet())
                    );
                }
            }

            return new ArrayList<>(userMemberships);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to remove user " + userId, ex);
        }
    }

    @Override
    public Metadata findUserMembershipMetadata(List<UserMembership> memberships, MembershipReferenceType type) {
        if (
            memberships == null ||
            memberships.isEmpty() ||
            type == null ||
            (!type.equals(MembershipReferenceType.API) &&
                !type.equals(MembershipReferenceType.APPLICATION) &&
                !type.equals(MembershipReferenceType.GROUP))
        ) {
            return new Metadata();
        }
        try {
            Metadata metadata = new Metadata();
            if (type.equals(MembershipReferenceType.API)) {
                ApiCriteria.Builder criteria = new ApiCriteria.Builder();
                criteria.ids(memberships.stream().map(UserMembership::getReference).toArray(String[]::new));
                apiRepository
                    .search(criteria.build(), null, ApiFieldFilter.defaultFields())
                    .forEach(api -> {
                        metadata.put(api.getId(), "name", api.getName());
                        metadata.put(api.getId(), "version", api.getVersion());
                        metadata.put(api.getId(), "visibility", api.getVisibility());
                        metadata.put(api.getId(), "environmentId", api.getEnvironmentId());
                    });
            } else if (type.equals(MembershipReferenceType.APPLICATION)) {
                applicationRepository
                    .findByIds(memberships.stream().map(UserMembership::getReference).collect(Collectors.toList()))
                    .forEach(application -> {
                        metadata.put(application.getId(), "name", application.getName());
                        metadata.put(application.getId(), "environmentId", application.getEnvironmentId());
                    });
            }
            return metadata;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get user membership metadata", ex);
        }
    }

    @Override
    public Page<MemberEntity> getMembersByReference(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        Pageable pageable
    ) {
        return getMembersByReference(executionContext, referenceType, referenceId, null, pageable);
    }

    @Override
    public Set<MemberEntity> getMembersByReference(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId
    ) {
        return this.getMembersByReferenceAndRole(executionContext, referenceType, referenceId, null);
    }

    @Override
    public Page<MemberEntity> getMembersByReference(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String role,
        Pageable pageable
    ) {
        return this.getMembersByReferenceAndRole(executionContext, referenceType, referenceId, role, pageable);
    }

    @Override
    public Set<MemberEntity> getMembersByReference(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String role
    ) {
        return this.getMembersByReferenceAndRole(executionContext, referenceType, referenceId, role);
    }

    @Override
    public Page<MemberEntity> getMembersByReferenceAndRole(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String role,
        Pageable pageable
    ) {
        return this.getMembersByReferencesAndRole(executionContext, referenceType, Collections.singletonList(referenceId), role, pageable);
    }

    @Override
    public Set<MemberEntity> getMembersByReferenceAndRole(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String role
    ) {
        return new LinkedHashSet<>(getMembersByReference(executionContext, referenceType, referenceId, role, null).getContent());
    }

    @Override
    public Set<MemberEntity> getMembersByReferencesAndRole(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        List<String> referenceIds,
        String role
    ) {
        return new HashSet<>(this.getMembersByReferencesAndRole(executionContext, referenceType, referenceIds, role, null).getContent());
    }

    @Override
    public Page<MemberEntity> getMembersByReferencesAndRole(
        final ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        List<String> referenceIds,
        String role,
        Pageable pageable
    ) {
        try {
            log.debug("Get members for {} {}", referenceType, referenceIds);
            Set<io.gravitee.repository.management.model.Membership> memberships = membershipRepository.findByReferencesAndRoleId(
                convert(referenceType),
                referenceIds,
                role
            );
            Map<String, MemberEntity> results = new HashMap<>();
            memberships
                .stream()
                .map(this::convertToMemberEntity)
                .forEach(member -> {
                    String key = member.getId() + member.getReferenceId();
                    MemberEntity existingEntity = results.get(key);
                    if (existingEntity == null) {
                        results.put(key, member);
                    } else {
                        Set<RoleEntity> existingRoles = new HashSet<>(existingEntity.getRoles());
                        existingRoles.addAll(member.getRoles());
                        existingEntity.setRoles(new ArrayList<>(existingRoles));
                    }
                });

            List<MemberEntity> members = new ArrayList<>(results.values());
            fillMemberUserInformation(executionContext, memberships, members);
            return paginate(results.values(), pageable);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get members for " + referenceType + " " + referenceIds,
                ex
            );
        }
    }

    private Page<MemberEntity> paginate(Collection<MemberEntity> members, Pageable pageable) {
        // Pagination requires sorting members to be able to navigate through pages.
        Comparator<MemberEntity> comparator = Comparator.comparing(memberEntity -> memberEntity.getDisplayName().toLowerCase(Locale.ROOT));

        if (pageable == null) {
            pageable = new PageableImpl(1, Integer.MAX_VALUE);
        }

        int totalCount = members.size();
        int startIndex = (pageable.getPageNumber() - 1) * pageable.getPageSize();

        if (pageable.getPageNumber() < 1 || (totalCount > 0 && startIndex >= totalCount)) {
            throw new PaginationInvalidException();
        }

        List<MemberEntity> subsetApis = members
            .stream()
            .sorted(comparator)
            .skip(startIndex)
            .limit(pageable.getPageSize())
            .collect(toList());

        return new Page<>(subsetApis, pageable.getPageNumber(), pageable.getPageSize(), members.size());
    }

    private io.gravitee.repository.management.model.MembershipReferenceType convert(MembershipReferenceType referenceType) {
        return io.gravitee.repository.management.model.MembershipReferenceType.valueOf(referenceType.name());
    }

    private MembershipReferenceType convert(io.gravitee.repository.management.model.MembershipReferenceType referenceType) {
        return MembershipReferenceType.valueOf(referenceType.name());
    }

    private io.gravitee.repository.management.model.MembershipMemberType convert(MembershipMemberType memberType) {
        return io.gravitee.repository.management.model.MembershipMemberType.valueOf(memberType.name());
    }

    private MembershipMemberType convert(io.gravitee.repository.management.model.MembershipMemberType memberType) {
        return MembershipMemberType.valueOf(memberType.name());
    }

    private MembershipEntity convert(io.gravitee.repository.management.model.Membership membership) {
        MembershipEntity result = new MembershipEntity();
        result.setCreatedAt(membership.getCreatedAt());
        result.setId(membership.getId());
        result.setMemberId(membership.getMemberId());
        result.setMemberType(convert(membership.getMemberType()));
        result.setReferenceId(membership.getReferenceId());
        result.setReferenceType(convert(membership.getReferenceType()));
        result.setRoleId(membership.getRoleId());
        result.setUpdatedAt(membership.getUpdatedAt());
        return result;
    }

    @Override
    public Set<MembershipEntity> getMembershipsByMember(MembershipMemberType memberType, String memberId) {
        try {
            return membershipRepository
                .findByMemberIdAndMemberType(memberId, convert(memberType))
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<String> getReferenceIdsByMemberAndReference(
        MembershipMemberType memberType,
        String memberId,
        MembershipReferenceType referenceType
    ) {
        try {
            return membershipRepository
                .findRefIdsByMemberIdAndMemberTypeAndReferenceType(memberId, convert(memberType), convert(referenceType))
                .collect(toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<String> getRoleIdsByMember(MembershipMemberType memberType, String memberId) {
        try {
            return membershipRepository.findRoleIdsByMemberIdAndMemberType(memberId, convert(memberType));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get the roles held by " + memberId, ex);
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByMemberAndReference(
        MembershipMemberType memberType,
        String memberId,
        MembershipReferenceType referenceType
    ) {
        try {
            return membershipRepository
                .findByMemberIdAndMemberTypeAndReferenceType(memberId, convert(memberType), convert(referenceType))
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByMemberAndReferenceAndRole(
        MembershipMemberType memberType,
        String memberId,
        MembershipReferenceType referenceType,
        String role
    ) {
        try {
            return membershipRepository
                .findByMemberIdAndMemberTypeAndReferenceTypeAndRoleId(memberId, convert(memberType), convert(referenceType), role)
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByMemberAndReferenceAndRoleIn(
        MembershipMemberType memberType,
        String memberId,
        MembershipReferenceType referenceType,
        Collection<String> roleIds
    ) {
        try {
            return membershipRepository
                .findByMemberIdAndMemberTypeAndReferenceTypeAndRoleIdIn(memberId, convert(memberType), convert(referenceType), roleIds)
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<String> getReferenceIdsByMemberAndReferenceAndRoleIn(
        MembershipMemberType memberType,
        String memberId,
        MembershipReferenceType referenceType,
        Collection<String> roleIds
    ) {
        try {
            return membershipRepository.findRefIdByMemberAndRefTypeAndRoleIdIn(
                memberId,
                convert(memberType),
                convert(referenceType),
                roleIds
            );
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberId, ex);
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByMembersAndReference(
        MembershipMemberType memberType,
        List<String> memberIds,
        MembershipReferenceType referenceType
    ) {
        try {
            return membershipRepository
                .findByMemberIdsAndMemberTypeAndReferenceType(memberIds, convert(memberType), convert(referenceType))
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to get memberships for " + memberIds, ex);
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByReference(MembershipReferenceType referenceType, String referenceId) {
        try {
            return membershipRepository
                .findByReferenceAndRoleId(convert(referenceType), referenceId, null)
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get memberships for " + referenceType + " " + referenceId,
                ex
            );
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByReferenceAndRole(MembershipReferenceType referenceType, String referenceId, String role) {
        try {
            return membershipRepository
                .findByReferenceAndRoleId(convert(referenceType), referenceId, role)
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get memberships for " + referenceType + " " + referenceId + " and role " + role,
                ex
            );
        }
    }

    @Override
    public Set<MembershipEntity> getMembershipsByReferencesAndRole(
        MembershipReferenceType referenceType,
        List<String> referenceIds,
        String role
    ) {
        try {
            return membershipRepository
                .findByReferencesAndRoleId(convert(referenceType), referenceIds, role)
                .stream()
                .map(this::convert)
                .collect(Collectors.toSet());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get memberships for " + referenceType + " " + referenceIds + " and role " + role,
                ex
            );
        }
    }

    @Override
    public MembershipEntity getPrimaryOwner(final String organizationId, MembershipReferenceType referenceType, String referenceId) {
        RoleScope poRoleScope = roleService.findScopeByMembershipReferenceType(referenceType);
        RoleEntity poRole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, poRoleScope);
        if (poRole != null) {
            try {
                return membershipRepository
                    .findByReferenceAndRoleId(convert(referenceType), referenceId, poRole.getId())
                    .stream()
                    .findFirst()
                    .map(this::convert)
                    .orElse(null);
            } catch (TechnicalException ex) {
                throw new TechnicalManagementException(
                    "An error occurs while trying to get primary owner for " + referenceType + " " + referenceId,
                    ex
                );
            }
        } else {
            throw new RoleNotFoundException(referenceType.name() + "_PRIMARY_OWNER");
        }
    }

    @Override
    public String getPrimaryOwnerUserId(String organizationId, MembershipReferenceType referenceType, String referenceId) {
        MembershipEntity primaryOwner = getPrimaryOwner(organizationId, referenceType, referenceId);
        String primaryOwnerId = primaryOwner.getMemberId();
        if (primaryOwner.getMemberType() == MembershipMemberType.GROUP) {
            Function<GroupEntity, String> poExtractor = referenceType == MembershipReferenceType.API_PRODUCT
                ? GroupEntity::getApiProductPrimaryOwner
                : GroupEntity::getApiPrimaryOwner;
            primaryOwnerId = groupService
                .findByIds(Set.of(primaryOwnerId))
                .stream()
                .findFirst()
                .map(poExtractor)
                .orElseThrow(() ->
                    new NoSuchElementException("Can't find PrimaryOwner for " + referenceType + " group " + primaryOwner.getMemberId())
                );
        }

        return primaryOwnerId;
    }

    @Override
    public Set<RoleEntity> getRoles(
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId
    ) {
        try {
            log.debug("Get role for {} {} and member {} {}", referenceType, referenceId, memberType, memberId);

            String cachedRoleKey = computeCachedRoleKey(referenceType.name(), referenceId, memberType.name(), memberId);
            return cachedRoles.get(cachedRoleKey, () ->
                membershipRepository
                    .findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                        memberId,
                        convert(memberType),
                        convert(referenceType),
                        referenceId
                    )
                    .stream()
                    .map(io.gravitee.repository.management.model.Membership::getRoleId)
                    .map(roleService::findById)
                    .collect(Collectors.toSet())
            );
        } catch (Exception ex) {
            final String message =
                "An error occurs while trying to get roles for " + referenceType + " " + referenceId + " " + memberType + " " + memberId;
            throw new TechnicalManagementException(message, ex);
        }
    }

    @Override
    public MemberEntity getUserMember(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String userId
    ) {
        try {
            Set<io.gravitee.repository.management.model.Membership> userMemberships =
                membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                    userId,
                    convert(MembershipMemberType.USER),
                    convert(referenceType),
                    referenceId
                );

            //Get entity groups
            Set<String> entityGroups = switch (referenceType) {
                case API -> apiRepository
                    .findById(referenceId)
                    .orElseThrow(() -> new ApiNotFoundException(referenceId))
                    .getGroups();
                case API_PRODUCT -> apiProductsRepository
                    .findById(referenceId)
                    .orElseThrow(() -> new ApiProductNotFoundException(referenceId))
                    .getGroups();
                case APPLICATION -> applicationRepository
                    .findById(referenceId)
                    .orElseThrow(() -> new ApplicationNotFoundException(referenceId))
                    .getGroups();
                case INTEGRATION -> integrationRepository
                    .findByIntegrationId(referenceId)
                    .orElseThrow(() -> new ApplicationNotFoundException(referenceId))
                    .getGroups();
                case CLUSTER -> clusterRepository
                    .findById(referenceId)
                    .map(c -> c.getGroups())
                    .orElse(Set.of());
                default -> Set.of();
            };

            if (userMemberships.isEmpty() && isEmpty(entityGroups)) {
                return null;
            }

            MemberEntity memberEntity = new MemberEntity();
            UserEntity userEntity = userService.findById(executionContext, userId);
            memberEntity.setCreatedAt(userEntity.getCreatedAt());
            memberEntity.setDisplayName(userEntity.getDisplayName());
            memberEntity.setEmail(userEntity.getEmail());
            memberEntity.setId(userEntity.getId());
            memberEntity.setUpdatedAt(userEntity.getUpdatedAt());

            Set<RoleEntity> userRoles = new HashSet<>();

            Set<RoleEntity> userDirectRoles = new HashSet<>();
            if (!userMemberships.isEmpty()) {
                Set<String> directRoleIds = userMemberships
                    .stream()
                    .map(io.gravitee.repository.management.model.Membership::getRoleId)
                    .collect(Collectors.toSet());
                userDirectRoles = new HashSet<>(roleService.findByIds(directRoleIds).values());

                userRoles.addAll(userDirectRoles);
            }
            memberEntity.setRoles(new ArrayList<>(userDirectRoles));

            if (entityGroups != null && !entityGroups.isEmpty()) {
                Set<io.gravitee.repository.management.model.Membership> groupMemberships =
                    membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceIds(
                        userId,
                        convert(MembershipMemberType.USER),
                        convert(MembershipReferenceType.GROUP),
                        entityGroups
                    );

                // Batch fetch all roles by role IDs
                Set<String> roleIds = groupMemberships
                    .stream()
                    .map(io.gravitee.repository.management.model.Membership::getRoleId)
                    .collect(Collectors.toSet());
                Map<String, RoleEntity> rolesById = roleService.findByIds(roleIds);

                // Pre-fetch the reference's primary owner (only relevant for API and API_PRODUCT). It is used to
                // tell whether the group itself is the PO of the reference, which decides whether a user holding
                // the group's PRIMARY_OWNER role should resolve to PRIMARY_OWNER on the reference or be
                // downgraded to the group's default role for that scope. Legacy API products may not yet have
                // a PO assigned, so absence is treated as "no group is PO".
                PrimaryOwnerEntity primaryOwner = null;
                if (MembershipReferenceType.API.equals(referenceType)) {
                    primaryOwner = primaryOwnerService.getPrimaryOwner(executionContext.getOrganizationId(), referenceId);
                } else if (MembershipReferenceType.API_PRODUCT.equals(referenceType)) {
                    primaryOwner = primaryOwnerService.getApiProductPrimaryOwner(executionContext.getOrganizationId(), referenceId);
                }

                // Batch fetch groups whose user-membership role is a PRIMARY_OWNER role for the requested scope
                // (API or API_PRODUCT). For other scopes this set is empty and the group lookup is skipped.
                Set<String> groupIdsWithPrimaryOwnerRole = groupMemberships
                    .stream()
                    .filter(m -> {
                        RoleEntity role = rolesById.get(m.getRoleId());
                        return role != null && (role.isApiPrimaryOwner() || role.isApiProductPrimaryOwner());
                    })
                    .map(io.gravitee.repository.management.model.Membership::getReferenceId)
                    .collect(Collectors.toSet());

                Map<String, GroupEntity> groupsById = groupIdsWithPrimaryOwnerRole.isEmpty()
                    ? Map.of()
                    : groupService
                        .findByIds(groupIdsWithPrimaryOwnerRole)
                        .stream()
                        .collect(Collectors.toMap(GroupEntity::getId, Function.identity()));

                final PrimaryOwnerEntity finalPrimaryOwner = primaryOwner;
                userRoles.addAll(
                    groupMemberships
                        .stream()
                        .map(membership -> {
                            RoleEntity role = rolesById.get(membership.getRoleId());
                            return new AbstractMap.SimpleEntry<>(membership.getReferenceId(), role);
                        })
                        .filter(entry -> entry.getValue() != null && entry.getValue().getScope().name().equals(referenceType.name()))
                        .map(entry -> {
                            RoleEntity role = entry.getValue();
                            String groupId = entry.getKey();
                            if (role.isApiPrimaryOwner()) {
                                return mapPrimaryOwnerRoleToGroupRole(
                                    executionContext,
                                    finalPrimaryOwner,
                                    groupsById.get(groupId),
                                    groupId,
                                    role,
                                    RoleScope.API
                                );
                            }
                            if (role.isApiProductPrimaryOwner()) {
                                return mapPrimaryOwnerRoleToGroupRole(
                                    executionContext,
                                    finalPrimaryOwner,
                                    groupsById.get(groupId),
                                    groupId,
                                    role,
                                    RoleScope.API_PRODUCT
                                );
                            }
                            return role;
                        })
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet())
                );
            }

            Map<String, char[]> permissions = new HashMap<>();
            if (!userRoles.isEmpty()) {
                permissions = computeGlobalPermissions(userRoles);
            }
            memberEntity.setPermissions(permissions);

            return memberEntity;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to get roles for " + referenceType + " " + referenceId + " " + userId,
                ex
            );
        }
    }

    /**
     * If the user's group holds the {@link SystemRole#PRIMARY_OWNER} role for the given scope but the
     * group itself is not the reference's primary owner, fall back to the group's default role for
     * that scope. Otherwise (group IS the PO) keep the PRIMARY_OWNER role. Used for both API and
     * API_PRODUCT permission resolution paths.
     */
    private RoleEntity mapPrimaryOwnerRoleToGroupRole(
        ExecutionContext executionContext,
        PrimaryOwnerEntity primaryOwner,
        GroupEntity userGroup,
        String groupId,
        RoleEntity role,
        RoleScope roleScope
    ) {
        if (primaryOwner != null && primaryOwner.getId().equals(groupId)) {
            return role;
        }

        if (userGroup == null || userGroup.getRoles() == null) {
            return null;
        }

        String groupDefaultRoleName = userGroup.getRoles().get(roleScope);
        return groupDefaultRoleName == null
            ? null
            : roleService.findByScopeAndName(roleScope, groupDefaultRoleName, executionContext.getOrganizationId()).orElse(null);
    }

    private Map<String, char[]> computeGlobalPermissions(Set<RoleEntity> userRoles) {
        Map<String, Set<Character>> mergedPermissions = new HashMap<>();
        for (RoleEntity role : userRoles) {
            for (Map.Entry<String, char[]> perm : role.getPermissions().entrySet()) {
                if (mergedPermissions.containsKey(perm.getKey())) {
                    Set<Character> previousCRUD = mergedPermissions.get(perm.getKey());
                    for (char c : perm.getValue()) {
                        previousCRUD.add(c);
                    }
                } else {
                    Set<Character> crudAsSet = new HashSet<>();
                    for (char c : perm.getValue()) {
                        crudAsSet.add(c);
                    }
                    mergedPermissions.put(perm.getKey(), crudAsSet);
                }
            }
        }
        Map<String, char[]> permissions = new HashMap<>(mergedPermissions.size());
        mergedPermissions.forEach((String k, Set<Character> v) -> {
            Character[] characters = v.toArray(new Character[0]);
            char[] chars = new char[characters.length];
            for (int i = 0; i < characters.length; i++) {
                chars[i] = characters[i];
            }
            permissions.put(k, chars);
        });
        return permissions;
    }

    @Override
    public Map<String, char[]> getUserMemberPermissions(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String userId
    ) {
        String cacheKey = computeUserPermissionsCacheKey(referenceType.name(), referenceId, userId);
        try {
            return cachedPermissions.get(cacheKey, () -> {
                MemberEntity member = this.getUserMember(executionContext, referenceType, referenceId, userId);
                if (member != null) {
                    return member.getPermissions();
                }
                return emptyMap();
            });
        } catch (UncheckedExecutionException e) {
            // Guava wraps unchecked exceptions thrown inside the cache loader (e.g. ApiNotFoundException) in an
            // UncheckedExecutionException. Unwrap it so the original exception reaches the REST layer and is mapped
            // to its proper HTTP status (e.g. 404) instead of falling through to a generic 500.
            if (e.getCause() instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw e;
        } catch (ExecutionException e) {
            log.error("Error getting user permissions from cache", e);
            // Fallback: compute without cache
            MemberEntity member = this.getUserMember(executionContext, referenceType, referenceId, userId);
            return member != null ? member.getPermissions() : emptyMap();
        }
    }

    @Override
    public Map<String, char[]> getUserMemberPermissions(ExecutionContext executionContext, GenericApiEntity api, String userId) {
        return getUserMemberPermissions(executionContext, MembershipReferenceType.API, api.getId(), userId);
    }

    @Override
    public Map<String, char[]> getUserMemberPermissions(ExecutionContext executionContext, ApplicationEntity application, String userId) {
        return getUserMemberPermissions(executionContext, MembershipReferenceType.APPLICATION, application.getId(), userId);
    }

    @Override
    public Map<String, char[]> getUserMemberPermissions(ExecutionContext executionContext, GroupEntity group, String userId) {
        return getUserMemberPermissions(executionContext, MembershipReferenceType.GROUP, group.getId(), userId);
    }

    @Override
    public Map<String, char[]> getUserMemberPermissions(ExecutionContext executionContext, EnvironmentEntity environment, String userId) {
        return getUserMemberPermissions(executionContext, MembershipReferenceType.ENVIRONMENT, environment.getId(), userId);
    }

    @Override
    public void removeRole(
        MembershipReferenceType referenceType,
        String referenceId,
        MembershipMemberType memberType,
        String memberId,
        String roleId
    ) {
        try {
            Set<io.gravitee.repository.management.model.Membership> membershipsToDelete =
                membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceIdAndRoleId(
                    memberId,
                    convert(memberType),
                    convert(referenceType),
                    referenceId,
                    roleId
                );
            for (io.gravitee.repository.management.model.Membership m : membershipsToDelete) {
                membershipRepository.delete(m.getId());
                invalidateRoleCacheAndSendCommand(
                    referenceType.name(),
                    referenceId,
                    memberType.name(),
                    memberId,
                    GraviteeContext.getExecutionContext()
                );
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to remove role " +
                    roleId +
                    " from member " +
                    memberType +
                    " " +
                    memberId +
                    " for " +
                    referenceType +
                    " " +
                    referenceId,
                ex
            );
        }
    }

    @Override
    public void removeRoleUsage(String oldRoleId, String newRoleId) {
        try {
            Set<io.gravitee.repository.management.model.Membership> membershipsWithOldRole = membershipRepository.findByRoleId(oldRoleId);
            for (io.gravitee.repository.management.model.Membership membership : membershipsWithOldRole) {
                Set<io.gravitee.repository.management.model.Membership> membershipsWithNewRole =
                    membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceIdAndRoleId(
                        membership.getMemberId(),
                        membership.getMemberType(),
                        membership.getReferenceType(),
                        membership.getReferenceId(),
                        newRoleId
                    );
                String oldMembershipId = membership.getId();
                if (membershipsWithNewRole.isEmpty()) {
                    membership.setId(UuidString.generateRandom());
                    membership.setRoleId(newRoleId);
                    membership.setSource(DEFAULT_SOURCE);
                    membershipRepository.create(membership);
                }
                membershipRepository.delete(oldMembershipId);
                invalidateRoleCacheAndSendCommand(
                    membership.getReferenceType().name(),
                    membership.getReferenceId(),
                    membership.getMemberType().name(),
                    membership.getMemberId(),
                    GraviteeContext.getExecutionContext()
                );
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to remove role " + oldRoleId, ex);
        }
    }

    @Override
    public void removeMemberMemberships(ExecutionContext executionContext, MembershipMemberType memberType, String memberId) {
        Set<String> applicationIds = new HashSet<>();
        Set<String> groupIds = new HashSet<>();
        try {
            for (io.gravitee.repository.management.model.Membership membership : membershipRepository.findByMemberIdAndMemberType(
                memberId,
                convert(memberType)
            )) {
                if (convert(MembershipReferenceType.APPLICATION).equals(membership.getReferenceType())) {
                    applicationIds.add(membership.getReferenceId());
                }
                if (convert(MembershipReferenceType.GROUP).equals(membership.getReferenceType())) {
                    groupIds.add(membership.getReferenceId());
                }
                membershipRepository.delete(membership.getId());

                invalidateRoleCacheAndSendCommand(
                    membership.getReferenceType().name(),
                    membership.getReferenceId(),
                    membership.getMemberType().name(),
                    membership.getMemberId(),
                    executionContext
                );
            }

            eventManager.publishEvent(
                ApplicationAlertEventType.APPLICATION_MEMBERSHIP_UPDATE,
                new ApplicationAlertMembershipEvent(executionContext.getOrganizationId(), applicationIds, groupIds)
            );
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to remove " + memberType + " " + memberId, ex);
        }
    }

    @Override
    public void transferApiOwnership(
        ExecutionContext executionContext,
        String apiId,
        MembershipMember newApiOwnerMember,
        List<RoleEntity> previousApiOwnerNewRoles
    ) {
        // If the new PO is a group but this group has no API PO member, we throw an exception.
        if (
            MembershipMemberType.GROUP.equals(newApiOwnerMember.getMemberType()) &&
            !this.hasApiPrimaryOwnerMemberInGroup(executionContext, newApiOwnerMember.getMemberId())
        ) {
            throw new ApiOwnershipTransferException(apiId);
        }

        this.transferOwnership(
            executionContext,
            MembershipReferenceType.API,
            RoleScope.API,
            apiId,
            newApiOwnerMember,
            previousApiOwnerNewRoles
        );
        GenericApiEntity apiEntity = apiSearchService.findGenericById(GraviteeContext.getExecutionContext(), apiId, false, false, true);
        GenericApiEntity genericApiEntity = apiMetadataService.fetchMetadataForApi(GraviteeContext.getExecutionContext(), apiEntity);
        searchEngineService.index(GraviteeContext.getExecutionContext(), genericApiEntity, false);
    }

    @Override
    public void transferApplicationOwnership(
        ExecutionContext executionContext,
        String applicationId,
        MembershipMember member,
        List<RoleEntity> newPrimaryOwnerRoles
    ) {
        this.transferOwnership(
            executionContext,
            MembershipReferenceType.APPLICATION,
            RoleScope.APPLICATION,
            applicationId,
            member,
            newPrimaryOwnerRoles
        );
    }

    @Override
    public void transferOwnership(
        ExecutionContext executionContext,
        MembershipReferenceType membershipReferenceType,
        RoleScope roleScope,
        String itemId,
        MembershipMember newOwnerMember,
        List<RoleEntity> newPrimaryOwnerRoles
    ) {
        if (
            newOwnerMember.getMemberType() == MembershipMemberType.GROUP &&
            membershipReferenceType == MembershipReferenceType.API_PRODUCT &&
            !this.hasPrimaryOwnerMemberInGroup(executionContext, newOwnerMember.getMemberId(), roleScope)
        ) {
            throw new ApiProductOwnershipTransferException(itemId);
        }

        List<RoleEntity> newRoles;
        if (newPrimaryOwnerRoles == null || newPrimaryOwnerRoles.isEmpty()) {
            newRoles = roleService.findDefaultRoleByScopes(executionContext.getOrganizationId(), roleScope);
        } else {
            newRoles = newPrimaryOwnerRoles;
        }

        MembershipEntity previousPrimaryOwner = this.getPrimaryOwner(executionContext.getOrganizationId(), membershipReferenceType, itemId);

        // Null-safe: the new owner may be identified by reference only (a not-yet-registered directory
        // user), leaving getMemberId() null — a documented, valid case. `Objects.equals` then correctly
        // resolves to false so the reference-based resolution below proceeds instead of NPE-ing.
        if (Objects.equals(newOwnerMember.getMemberId(), previousPrimaryOwner.getMemberId())) {
            log.debug("The new owner is the same as the previous one. Process stopped.");
            return;
        }

        this.addRoleToMemberOnReference(
            executionContext,
            new MembershipReference(membershipReferenceType, itemId),
            new MembershipMember(newOwnerMember.getMemberId(), newOwnerMember.getReference(), newOwnerMember.getMemberType()),
            new MembershipRole(roleScope, PRIMARY_OWNER.name())
        );

        if (newOwnerMember.getMemberType() == MembershipMemberType.GROUP) {
            if (membershipReferenceType == MembershipReferenceType.API) {
                apiGroupService.addGroup(executionContext, itemId, newOwnerMember.getMemberId());
            } else if (membershipReferenceType == MembershipReferenceType.API_PRODUCT) {
                apiProductGroupService.addGroup(executionContext, itemId, newOwnerMember.getMemberId());
            }
        }

        RoleEntity poRoleEntity = roleService.findPrimaryOwnerRoleByOrganization(executionContext.getOrganizationId(), roleScope);
        if (poRoleEntity != null) {
            // if the new primary owner is a user, remove its previous role
            if (newOwnerMember.getMemberType() == MembershipMemberType.USER) this.getRoles(
                membershipReferenceType,
                itemId,
                newOwnerMember.getMemberType(),
                newOwnerMember.getMemberId()
            ).forEach(role -> {
                if (!role.getId().equals(poRoleEntity.getId())) {
                    this.removeRole(
                        membershipReferenceType,
                        itemId,
                        newOwnerMember.getMemberType(),
                        newOwnerMember.getMemberId(),
                        role.getId()
                    );
                }
            });

            // remove role of the previous primary owner
            this.removeRole(
                membershipReferenceType,
                itemId,
                previousPrimaryOwner.getMemberType(),
                previousPrimaryOwner.getMemberId(),
                poRoleEntity.getId()
            );

            // if the previous primary owner was a user
            if (previousPrimaryOwner.getMemberType() == MembershipMemberType.USER) {
                // set the new role
                for (RoleEntity newRole : newRoles) {
                    if (!PRIMARY_OWNER.name().equals(newRole.getName())) {
                        this.addRoleToMemberOnReference(
                            executionContext,
                            new MembershipReference(membershipReferenceType, itemId),
                            new MembershipMember(previousPrimaryOwner.getMemberId(), null, previousPrimaryOwner.getMemberType()),
                            new MembershipRole(roleScope, newRole.getName())
                        );
                    }
                }
            } else if (previousPrimaryOwner.getMemberType() == MembershipMemberType.GROUP) {
                if (membershipReferenceType == MembershipReferenceType.API) {
                    apiGroupService.removeGroup(executionContext, itemId, previousPrimaryOwner.getMemberId());
                } else if (membershipReferenceType == MembershipReferenceType.API_PRODUCT) {
                    apiProductGroupService.removeGroup(executionContext, itemId, previousPrimaryOwner.getMemberId());
                }
            }
        }
    }

    @Override
    public MemberEntity updateRoleToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReference reference,
        MembershipMember member,
        MembershipRole role
    ) {
        return updateRolesToMemberOnReference(executionContext, reference, member, singleton(role), null, true)
            .stream()
            .findFirst()
            .orElse(null);
    }

    @Override
    public List<MemberEntity> updateRolesToMemberOnReference(
        ExecutionContext executionContext,
        MembershipReference reference,
        MembershipMember member,
        Collection<MembershipRole> roles,
        String source,
        boolean notify
    ) {
        try {
            RoleEntity apiPORole = roleService
                .findByScopeAndName(RoleScope.API, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find API Primary Owner role"));

            RoleEntity integrationPORole = roleService
                .findByScopeAndName(RoleScope.INTEGRATION, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find Integration Primary Owner role"));
            RoleEntity appPORole = roleService
                .findByScopeAndName(RoleScope.APPLICATION, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find APPLICATION Primary Owner role"));
            RoleEntity apiProductPORole = roleService
                .findByScopeAndName(RoleScope.API_PRODUCT, PRIMARY_OWNER.name(), executionContext.getOrganizationId())
                .orElseThrow(() -> new TechnicalManagementException("Unable to find API Product Primary Owner role"));

            Set<io.gravitee.repository.management.model.Membership> existingMemberships =
                this.membershipRepository.findByMemberIdAndMemberTypeAndReferenceTypeAndReferenceId(
                    member.getMemberId(),
                    convert(member.getMemberType()),
                    convert(reference.getType()),
                    reference.getId()
                );

            // If new roles do not contain PRIMARY_OWNER, check we are not removing PRIMARY_OWNER membership
            if (
                roles
                    .stream()
                    .filter(role -> role.getName().equals(PRIMARY_OWNER.name()))
                    .findAny()
                    .isEmpty()
            ) {
                assertNoPrimaryOwnerRemoval(apiPORole, existingMemberships);
                assertNoPrimaryOwnerRemoval(appPORole, existingMemberships);
                assertNoPrimaryOwnerRemoval(integrationPORole, existingMemberships);
                assertNoPrimaryOwnerRemoval(apiProductPORole, existingMemberships);
            }

            if (existingMemberships != null && !existingMemberships.isEmpty()) {
                existingMemberships.forEach(membership -> this.deleteMembership(executionContext, membership.getId()));
            }
            return roles
                .stream()
                .map(role -> _addRoleToMemberOnReference(executionContext, reference, member, role, source, notify, false))
                .collect(Collectors.toList());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying to update member for " + reference.getType() + " " + reference.getId(),
                ex
            );
        }
    }

    @Override
    public List<MemberEntity> updateRolesToMemberOnReferenceBySource(
        ExecutionContext executionContext,
        MembershipReference reference,
        MembershipMember member,
        Collection<MembershipRole> roles,
        String source
    ) {
        return roles
            .stream()
            .map(role -> _addRoleToMemberOnReference(executionContext, reference, member, role, source, false, true))
            .collect(Collectors.toList());
    }

    @Override
    public MemberEntity createNewMembership(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String userId,
        String externalReference,
        String roleName
    ) {
        return createNewMembership(
            executionContext,
            referenceType,
            referenceId,
            userId,
            externalReference,
            roleName,
            referenceType.findScope()
        );
    }

    @Override
    public MemberEntity createNewMembership(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        String userId,
        String externalReference,
        String roleName,
        RoleScope roleScope
    ) {
        MembershipService.MembershipReference reference = new MembershipService.MembershipReference(referenceType, referenceId);
        MembershipService.MembershipMember member = new MembershipService.MembershipMember(
            userId,
            externalReference,
            MembershipMemberType.USER
        );
        MembershipService.MembershipRole role = new MembershipService.MembershipRole(roleScope, roleName);

        if (member.getMemberId() != null) {
            MemberEntity userMember = getUserMember(
                GraviteeContext.getExecutionContext(),
                referenceType,
                referenceId,
                member.getMemberId()
            );
            if (userMember != null && userMember.getRoles() != null && !userMember.getRoles().isEmpty()) {
                throw new MembershipAlreadyExistsException(member.getMemberId(), MembershipMemberType.USER, referenceId, referenceType);
            }
        }
        return addRoleToMemberOnReference(GraviteeContext.getExecutionContext(), reference, member, role);
    }

    @Override
    public MemberEntity updateMembershipForApi(ExecutionContext executionContext, String apiId, String memberId, String roleName) {
        MemberEntity membership = null;
        MemberEntity userMember = getUserMember(GraviteeContext.getExecutionContext(), MembershipReferenceType.API, apiId, memberId);

        MembershipService.MembershipReference reference = new MembershipService.MembershipReference(MembershipReferenceType.API, apiId);
        MembershipService.MembershipMember member = new MembershipService.MembershipMember(memberId, null, MembershipMemberType.USER);
        MembershipService.MembershipRole role = new MembershipService.MembershipRole(RoleScope.API, roleName);

        if (userMember != null && userMember.getRoles() != null && !userMember.getRoles().isEmpty()) {
            membership = updateRoleToMemberOnReference(GraviteeContext.getExecutionContext(), reference, member, role);
        }
        return membership;
    }

    @Override
    public void deleteMemberForApi(ExecutionContext executionContext, String apiId, String memberId) {
        deleteReferenceMember(executionContext, MembershipReferenceType.API, apiId, MembershipMemberType.USER, memberId);
    }

    @Override
    public void deleteMemberForApplication(ExecutionContext executionContext, String applicationId, String memberId) {
        deleteReferenceMember(executionContext, MembershipReferenceType.APPLICATION, applicationId, MembershipMemberType.USER, memberId);
    }

    @Override
    public MemberEntity createNewMembershipForIntegration(
        ExecutionContext executionContext,
        String integrationId,
        String userId,
        String externalReference,
        String roleName
    ) {
        MembershipService.MembershipReference reference = new MembershipService.MembershipReference(
            MembershipReferenceType.INTEGRATION,
            integrationId
        );
        MembershipService.MembershipMember member = new MembershipService.MembershipMember(
            userId,
            externalReference,
            MembershipMemberType.USER
        );
        MembershipService.MembershipRole role = new MembershipService.MembershipRole(RoleScope.INTEGRATION, roleName);

        if (member.getMemberId() != null) {
            MemberEntity userMember = getUserMember(
                GraviteeContext.getExecutionContext(),
                MembershipReferenceType.INTEGRATION,
                integrationId,
                member.getMemberId()
            );
            if (userMember != null && userMember.getRoles() != null && !userMember.getRoles().isEmpty()) {
                throw new MembershipAlreadyExistsException(
                    member.getMemberId(),
                    MembershipMemberType.USER,
                    integrationId,
                    MembershipReferenceType.INTEGRATION
                );
            }
        }
        return addRoleToMemberOnReference(GraviteeContext.getExecutionContext(), reference, member, role);
    }

    @Override
    public MemberEntity updateMembershipForIntegration(ExecutionContext executionContext, String apiId, String memberId, String roleName) {
        MemberEntity membership = null;
        MemberEntity userMember = getUserMember(
            GraviteeContext.getExecutionContext(),
            MembershipReferenceType.INTEGRATION,
            apiId,
            memberId
        );

        MembershipService.MembershipReference reference = new MembershipService.MembershipReference(
            MembershipReferenceType.INTEGRATION,
            apiId
        );
        MembershipService.MembershipMember member = new MembershipService.MembershipMember(memberId, null, MembershipMemberType.USER);
        MembershipService.MembershipRole role = new MembershipService.MembershipRole(RoleScope.INTEGRATION, roleName);

        if (userMember != null && userMember.getRoles() != null && !userMember.getRoles().isEmpty()) {
            membership = updateRoleToMemberOnReference(GraviteeContext.getExecutionContext(), reference, member, role);
        }
        return membership;
    }

    @Override
    public void deleteMemberForIntegration(ExecutionContext executionContext, String integrationID, String memberId) {
        deleteReferenceMember(executionContext, MembershipReferenceType.INTEGRATION, integrationID, MembershipMemberType.USER, memberId);
    }

    private boolean hasApiPrimaryOwnerMemberInGroup(ExecutionContext executionContext, String groupId) {
        return this.hasPrimaryOwnerMemberInGroup(executionContext, groupId, RoleScope.API);
    }

    private boolean hasPrimaryOwnerMemberInGroup(ExecutionContext executionContext, String groupId, RoleScope roleScope) {
        return this.getMembersByReference(executionContext, MembershipReferenceType.GROUP, groupId)
            .stream()
            .anyMatch(member ->
                member
                    .getRoles()
                    .stream()
                    .anyMatch(role -> role.getScope() == roleScope && PRIMARY_OWNER.name().equals(role.getName()))
            );
    }

    public void invalidateRoleCacheAndSendCommand(
        String referenceType,
        String referenceId,
        String memberType,
        String memberId,
        ExecutionContext executionContext
    ) {
        this.invalidateRoleCache(referenceType, referenceId, memberType, memberId);
        this.sendInvalidateRoleCacheCommand(referenceType, referenceId, memberType, memberId, executionContext);
    }

    public void invalidateRoleCache(String referenceType, String referenceId, String memberType, String memberId) {
        String cachedRoleKey = computeCachedRoleKey(referenceType, referenceId, memberType, memberId);
        cachedRoles.invalidate(cachedRoleKey);

        // Invalidate the permissions cache if it's a USER
        if ("USER".equals(memberType)) {
            if (MembershipReferenceType.GROUP.name().equals(referenceType)) {
                // A group role also grants permissions on the APIs, API Products and applications of the group, cached under their own key.
                invalidateUsersPermissions(Set.of(memberId));
            } else {
                String permissionsCacheKey = computeUserPermissionsCacheKey(referenceType, referenceId, memberId);
                cachedPermissions.invalidate(permissionsCacheKey);
            }
        } else if ("GROUP".equals(memberType)) {
            // A role of the group, its default roles included, applies to every user of the group.
            invalidateGroupsMembersPermissions(Set.of(memberId));
        }
    }

    private void invalidateGroupsMembersPermissions(Set<String> groupIds) {
        if (groupIds.isEmpty()) {
            return;
        }
        try {
            invalidateUsersPermissions(
                membershipRepository
                    .findByReferencesAndRoleId(convert(MembershipReferenceType.GROUP), List.copyOf(groupIds), null)
                    .stream()
                    .filter(membership -> convert(MembershipMemberType.USER).equals(membership.getMemberType()))
                    .map(io.gravitee.repository.management.model.Membership::getMemberId)
                    .collect(Collectors.toSet())
            );
        } catch (TechnicalException e) {
            log.error("Failed to find the members of groups {}, invalidating every cached permission", groupIds, e);
            cachedPermissions.invalidateAll();
        }
    }

    private void invalidateUsersPermissions(Set<String> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        // Keys follow computeUserPermissionsCacheKey: <referenceType>#<referenceId>#<userId>.
        cachedPermissions
            .asMap()
            .keySet()
            .removeIf(key -> userIds.contains(key.substring(key.lastIndexOf('#') + 1)));
    }

    @Override
    public void invalidatePermissionCacheForReference(String referenceType, String referenceId) {
        if (referenceType == null || referenceId == null) {
            return;
        }
        String prefix = referenceType + "#" + referenceId + "#";
        cachedPermissions
            .asMap()
            .keySet()
            .removeIf(key -> key.startsWith(prefix));
    }

    @Override
    public void invalidatePermissionCacheForReferenceAndSendCommand(
        String referenceType,
        String referenceId,
        ExecutionContext executionContext
    ) {
        invalidatePermissionCacheForReference(referenceType, referenceId);
        sendInvalidatePermissionCacheForReferenceCommand(referenceType, referenceId, executionContext);
    }

    @Override
    public void invalidatePermissionCacheIfGroupsChanged(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        Set<String> groupsBefore,
        Set<String> groupsAfter
    ) {
        if (!Objects.equals(groupsOrEmpty(groupsBefore), groupsOrEmpty(groupsAfter))) {
            invalidatePermissionCacheForReferenceAndSendCommand(referenceType.name(), referenceId, executionContext);
        }
    }

    private static Set<String> groupsOrEmpty(Set<String> groups) {
        return groups == null ? Set.of() : groups;
    }

    private void sendInvalidatePermissionCacheForReferenceCommand(String referenceType, String referenceId, ExecutionContext context) {
        // Nodes that do not know invalidateAllMembers still call invalidateRoleCache, which requires a member type.
        // The id is empty, so that call drops no real cache entry. Nodes that know the flag clear every user of the reference.
        sendPermissionCacheCommand(
            InvalidateRoleCacheCommandEntity.builder()
                .referenceType(referenceType)
                .referenceId(referenceId)
                .memberType(MembershipMemberType.USER.name())
                .memberId("")
                .invalidateAllMembers(true)
                .build(),
            context
        );
    }

    private void sendInvalidateCacheForRoleCommand(String roleId, ExecutionContext context) {
        // As above: nodes that do not know roleId read a single-member eviction that drops no real cache entry.
        sendPermissionCacheCommand(
            InvalidateRoleCacheCommandEntity.builder()
                .referenceType("ROLE")
                .referenceId(roleId)
                .memberType(MembershipMemberType.USER.name())
                .memberId("")
                .roleId(roleId)
                .build(),
            context
        );
    }

    private void sendPermissionCacheCommand(InvalidateRoleCacheCommandEntity eventData, ExecutionContext context) {
        Command command = new Command();
        command.setOrganizationId(context.getOrganizationId());
        command.setFrom(node.id());
        command.setTo(MessageRecipient.MANAGEMENT_APIS.name());
        command.setTags(List.of(CommandTags.GROUP_DEFAULT_ROLES_UPDATE.name()));

        if (context.hasEnvironmentId()) {
            command.setEnvironmentId(context.getEnvironmentId());
        }

        try {
            command.setContent(this.objectMapper.writeValueAsString(eventData));
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize permission-cache invalidation command {}", eventData, e);
            return;
        }

        try {
            commandRepository.create(command);
        } catch (TechnicalException e) {
            log.error("Failed to create command to invalidate permission cache for {}", eventData, e);
        }
    }

    private static String computeCachedRoleKey(String referenceType, String referenceId, String memberType, String memberId) {
        String cachedRoleKey;
        if (memberType.equals("USER")) {
            cachedRoleKey = referenceType + referenceId + memberType + memberId;
        } else {
            // In case of GROUP, referenceId is null
            cachedRoleKey = referenceType + memberType + memberId;
        }
        return cachedRoleKey;
    }

    private static String computeUserPermissionsCacheKey(String referenceType, String referenceId, String userId) {
        return referenceType + "#" + referenceId + "#" + userId;
    }

    @Override
    public void invalidateCacheForRoleAndSendCommand(String roleId, ExecutionContext executionContext) {
        invalidateCacheForRole(roleId);
        sendInvalidateCacheForRoleCommand(roleId, executionContext);
    }

    @Override
    public void invalidateCacheForRole(String roleId) {
        try {
            Set<io.gravitee.repository.management.model.Membership> membershipsWithRole = membershipRepository.findByRoleId(roleId);
            // Group-derived permissions are evicted once for all the groups and users, not once per membership.
            Set<String> groupIds = new HashSet<>();
            Set<String> groupUserIds = new HashSet<>();
            for (io.gravitee.repository.management.model.Membership membership : membershipsWithRole) {
                String referenceType = membership.getReferenceType().name();
                String memberType = membership.getMemberType().name();
                cachedRoles.invalidate(
                    computeCachedRoleKey(referenceType, membership.getReferenceId(), memberType, membership.getMemberId())
                );
                if ("GROUP".equals(memberType)) {
                    groupIds.add(membership.getMemberId());
                } else if (MembershipReferenceType.GROUP.name().equals(referenceType)) {
                    groupUserIds.add(membership.getMemberId());
                } else if ("USER".equals(memberType)) {
                    cachedPermissions.invalidate(
                        computeUserPermissionsCacheKey(referenceType, membership.getReferenceId(), membership.getMemberId())
                    );
                }
            }
            invalidateUsersPermissions(groupUserIds);
            invalidateGroupsMembersPermissions(groupIds);
        } catch (TechnicalException ex) {
            log.error("Error invalidating cache for role {}", roleId, ex);
        }
    }
}
