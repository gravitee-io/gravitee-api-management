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

import static io.gravitee.repository.management.model.Application.AuditEvent.APPLICATION_ARCHIVED;
import static io.gravitee.repository.management.model.Application.AuditEvent.APPLICATION_CREATED;
import static io.gravitee.repository.management.model.Application.AuditEvent.APPLICATION_RESTORED;
import static io.gravitee.repository.management.model.Application.AuditEvent.APPLICATION_UPDATED;
import static io.gravitee.repository.management.model.Application.METADATA_ADDITIONAL_CLIENT_METADATA;
import static io.gravitee.repository.management.model.Application.METADATA_AGENT_ENTITY_ID;
import static io.gravitee.repository.management.model.Application.METADATA_AGENT_IDENTITY_ID;
import static io.gravitee.repository.management.model.Application.METADATA_CLIENT_ID;
import static io.gravitee.repository.management.model.Application.METADATA_REGISTRATION_PAYLOAD;
import static io.gravitee.repository.management.model.Application.METADATA_TYPE;
import static java.util.Collections.emptySet;
import static java.util.stream.Collectors.toSet;
import static org.apache.commons.lang3.StringUtils.isBlank;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.collect.Sets;
import io.gravitee.apim.core.application.domain_service.ValidateApplicationImagesDomainService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.ClientCertificateValidationDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.application_certificate.domain_service.MtlsSubscriptionSyncDomainService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.application_certificate.model.ClientCertificateStatus;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.integration.model.MtlsRegistrationPrefix;
import io.gravitee.apim.core.subscription.domain_service.FederatedSubscriptionsClosureDomainService;
import io.gravitee.apim.core.subscription.model.DeletionWarning;
import io.gravitee.apim.core.utils.CollectionUtils;
import io.gravitee.apim.core.validation.Validator;
import io.gravitee.common.data.domain.Page;
import io.gravitee.definition.model.Origin;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.search.ApplicationCriteria;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.ApplicationType;
import io.gravitee.repository.management.model.GroupEvent;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.Plan;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.UpdateApplicationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.application.AgentSettings;
import io.gravitee.rest.api.model.application.ApplicationExcludeFilter;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.application.ApplicationQuery;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.OAuthClientSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.application.TlsSettings;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.Sortable;
import io.gravitee.rest.api.model.configuration.application.ApplicationGrantTypeEntity;
import io.gravitee.rest.api.model.configuration.application.ApplicationTypeEntity;
import io.gravitee.rest.api.model.configuration.application.registration.ClientRegistrationProviderEntity;
import io.gravitee.rest.api.model.notification.GenericNotificationConfigEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.model.permissions.SystemRole;
import io.gravitee.rest.api.model.settings.ConsoleConfigEntity;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationAlertService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.ConfigService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.configuration.application.ApplicationTypeService;
import io.gravitee.rest.api.service.configuration.application.ClientRegistrationService;
import io.gravitee.rest.api.service.converter.ApplicationConverter;
import io.gravitee.rest.api.service.exceptions.AgentAlreadyLinkedException;
import io.gravitee.rest.api.service.exceptions.AgentNameImmutableException;
import io.gravitee.rest.api.service.exceptions.AgentSettingsRequiredException;
import io.gravitee.rest.api.service.exceptions.ApplicationActiveException;
import io.gravitee.rest.api.service.exceptions.ApplicationArchivedException;
import io.gravitee.rest.api.service.exceptions.ApplicationClientIdException;
import io.gravitee.rest.api.service.exceptions.ApplicationGrantTypesNotAllowedException;
import io.gravitee.rest.api.service.exceptions.ApplicationGrantTypesNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.ApplicationRedirectUrisNotFound;
import io.gravitee.rest.api.service.exceptions.ApplicationRenewClientSecretException;
import io.gravitee.rest.api.service.exceptions.ApplicationTypeNotFoundException;
import io.gravitee.rest.api.service.exceptions.ClientIdAlreadyExistsException;
import io.gravitee.rest.api.service.exceptions.InvalidAgentSettingsException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationApiKeyModeException;
import io.gravitee.rest.api.service.exceptions.InvalidApplicationTypeException;
import io.gravitee.rest.api.service.exceptions.PlanAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.ReservedClientIdPrefixException;
import io.gravitee.rest.api.service.exceptions.RoleNotFoundException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotPausedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotRestorableException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.impl.configuration.application.registration.client.register.ClientRegistrationResponse;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.HookScope;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import jakarta.ws.rs.BadRequestException;
import jakarta.xml.bind.DatatypeConverter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class ApplicationServiceImpl extends AbstractService implements ApplicationService {

    @Lazy
    @Autowired
    private ApplicationRepository applicationRepository;

    @Autowired
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Autowired
    private UserService userService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private FederatedSubscriptionsClosureDomainService federatedSubscriptionsClosureDomainService;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private GenericNotificationConfigService genericNotificationConfigService;

    @Autowired
    private PortalNotificationConfigService portalNotificationConfigService;

    @Autowired
    private ClientRegistrationService clientRegistrationService;

    @Autowired
    private ParameterService parameterService;

    @Autowired
    private ApplicationTypeService applicationTypeService;

    @Autowired
    private EnvironmentService environmentService;

    @Autowired
    @Lazy
    private ApplicationAlertService applicationAlertService;

    @Autowired
    private ApplicationConverter applicationConverter;

    @Autowired
    private PlanSearchService planSearchService;

    @Autowired
    private ConfigService configService;

    @Autowired
    private ClientCertificateCrudService clientCertificateCrudService;

    @Autowired
    private ClientCertificateRequestCrudService clientCertificateRequestCrudService;

    @Autowired
    private ClientCertificateValidationDomainService clientCertificateValidationDomainService;

    @Autowired
    private MtlsSubscriptionSyncDomainService applicationCertificatesUpdateDomainService;

    @Autowired
    private ValidateApplicationImagesDomainService validateApplicationImagesDomainService;

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public Optional<ApplicationEntity> findByAgentEntityId(final ExecutionContext executionContext, String agentEntityId) {
        log.debug("Find agent application by agent entity ID: {}", agentEntityId);
        // Mongo matches a null metadata value against every application without the key, so a blank id would name
        // an arbitrary application instead of none. JDBC already answers empty; this makes both agree.
        if (StringUtils.isBlank(agentEntityId)) {
            return Optional.empty();
        }
        return applicationRepository
            .findIdByMetadataEntryForEnv(METADATA_AGENT_ENTITY_ID, agentEntityId, executionContext.getEnvironmentId())
            .map(applicationId -> findById(executionContext, applicationId));
    }

    @Override
    public ApplicationEntity findById(final ExecutionContext executionContext, String applicationId) {
        try {
            log.debug("Find application by ID: {}", applicationId);

            Optional<Application> applicationOptional = applicationRepository.findById(applicationId);

            if (executionContext.hasEnvironmentId()) {
                applicationOptional = applicationOptional.filter(result ->
                    result.getEnvironmentId().equals(executionContext.getEnvironmentId())
                );
            }

            if (applicationOptional.isPresent()) {
                return convertAndFillPrimaryOwner(executionContext, applicationOptional.get());
            }

            throw new ApplicationNotFoundException(applicationId);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find an application using its ID " + applicationId, ex);
        }
    }

    @Override
    public Set<ApplicationListItem> findByIds(ExecutionContext executionContext, Collection<String> applicationIds) {
        return findByIdsAndStatus(executionContext, applicationIds, null);
    }

    @Override
    public Set<ApplicationListItem> findByIdsAndStatus(
        final ExecutionContext executionContext,
        Collection<String> applicationIds,
        ApplicationStatus applicationStatus
    ) {
        try {
            log.debug("Find application by IDs: {}", applicationIds);

            if (applicationIds.isEmpty()) {
                return Collections.emptySet();
            }

            ApplicationCriteria.ApplicationCriteriaBuilder criteriaBuilder = ApplicationCriteria.builder().restrictedToIds(
                new HashSet<>(applicationIds)
            );

            if (applicationStatus != null) {
                criteriaBuilder.status(applicationStatus);
            }

            if (executionContext.hasEnvironmentId()) {
                criteriaBuilder.environmentIds(Set.of(executionContext.getEnvironmentId()));
            }

            Page<Application> applications = applicationRepository.search(criteriaBuilder.build(), null);

            if (applications.getContent().isEmpty()) {
                return emptySet();
            }
            return this.convertToList(executionContext, applications.getContent());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find applications by ids {}" + applicationIds, ex);
        }
    }

    @Override
    public Set<String> findIdsByUser(ExecutionContext executionContext, String username, Sortable sortable) {
        log.debug("Find applications for user {}", username);

        ApplicationQuery applicationQuery = new ApplicationQuery();
        applicationQuery.setUser(username);
        applicationQuery.setStatus(ApplicationStatus.ACTIVE.name());
        applicationQuery.setExcludeFilters(Arrays.asList(ApplicationExcludeFilter.OWNER));

        return searchIds(executionContext, applicationQuery, sortable);
    }

    @Override
    public Set<String> findIdsByUserAndPermission(
        ExecutionContext executionContext,
        String username,
        Sortable sortable,
        RolePermission rolePermission,
        RolePermissionAction... acl
    ) {
        log.debug("Find applicationIds for user and permission {}, {}, {}", username, rolePermission, acl);
        Set<String> grantedApplicationIds = findApplicationIdsGrantingPermission(executionContext, username, rolePermission, acl);

        ApplicationQuery applicationQuery = new ApplicationQuery();
        applicationQuery.setIds(grantedApplicationIds);
        applicationQuery.setStatus(ApplicationStatus.ACTIVE.name());
        applicationQuery.setExcludeFilters(Arrays.asList(ApplicationExcludeFilter.OWNER));
        return searchIds(executionContext, applicationQuery, sortable);
    }

    private Set<String> findApplicationIdsGrantingPermission(
        ExecutionContext executionContext,
        String username,
        RolePermission rolePermission,
        RolePermissionAction[] acl
    ) {
        // Permission names are shared across scopes (API LOG vs APPLICATION LOG), and group memberships carry roles of every scope.
        List<String> roleIdsWithPermission = roleService
            .findAllByOrganization(executionContext.getOrganizationId())
            .stream()
            .filter(roleEntity -> roleEntity.getScope() == rolePermission.getScope())
            .filter(roleEntity -> roleService.hasPermission(roleEntity.getPermissions(), rolePermission.getPermission(), acl))
            .map(RoleEntity::getId)
            .toList();

        Set<String> applicationIds = new HashSet<>(
            membershipService.getReferenceIdsByMemberAndReferenceAndRoleIn(
                MembershipMemberType.USER,
                username,
                MembershipReferenceType.APPLICATION,
                roleIdsWithPermission
            )
        );

        Set<String> groupIds = membershipService.getReferenceIdsByMemberAndReferenceAndRoleIn(
            MembershipMemberType.USER,
            username,
            MembershipReferenceType.GROUP,
            roleIdsWithPermission
        );
        if (!groupIds.isEmpty()) {
            ApplicationQuery groupApplicationsQuery = new ApplicationQuery();
            groupApplicationsQuery.setGroups(groupIds);
            groupApplicationsQuery.setStatus(ApplicationStatus.ACTIVE.name());
            applicationIds.addAll(searchIds(executionContext, groupApplicationsQuery, null));
        }

        return applicationIds;
    }

    @Override
    public Set<ApplicationListItem> findByUser(final ExecutionContext executionContext, String username, Sortable sortable) {
        log.debug("Find applications for user {}", username);
        ApplicationQuery applicationQuery = ApplicationQuery.builder().user(username).status(ApplicationStatus.ACTIVE.name()).build();
        Page<ApplicationListItem> applications = search(executionContext, applicationQuery, sortable, null);
        return new LinkedHashSet<>(applications.getContent());
    }

    @Override
    public Set<String> findIdsByOrganization(String organizationId) {
        log.debug("Find applications by organization {} ", organizationId);
        if (organizationId == null || organizationId.trim().isEmpty()) {
            return emptySet();
        }

        return this.searchIds(new ExecutionContext(organizationId, null), new ApplicationQuery(), null);
    }

    @Override
    public Set<String> findIdsByEnvironment(final ExecutionContext executionContext) {
        log.debug("Find applications by environment {} ", executionContext.getEnvironmentId());
        if (isBlank(executionContext.getEnvironmentId())) {
            return Set.of();
        }

        return this.searchIds(executionContext, null, null);
    }

    @Override
    public Set<ApplicationListItem> findByGroups(final ExecutionContext executionContext, List<String> groupIds) {
        return this.findByGroupsAndStatus(executionContext, groupIds, ApplicationStatus.ACTIVE.name());
    }

    @Override
    public Set<ApplicationListItem> findByGroupsAndStatus(final ExecutionContext executionContext, List<String> groupIds, String status) {
        log.debug("Find applications by groups {}", groupIds);
        try {
            ApplicationStatus requestedStatus = ApplicationStatus.valueOf(status.toUpperCase());
            Set<Application> applications = applicationRepository.findByGroups(groupIds, ApplicationStatus.valueOf(status.toUpperCase()));

            return ApplicationStatus.ACTIVE.equals(requestedStatus)
                ? convertToList(executionContext, applications)
                : convertToSimpleList(applications);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find applications for groups " + groupIds, ex);
        }
    }

    @Override
    public ApplicationEntity create(final ExecutionContext executionContext, NewApplicationEntity newApplicationEntity, String userId) {
        log.debug("Create {} for user {}", newApplicationEntity, userId);

        creationPreFlightChecks(executionContext, newApplicationEntity);
        validateImages(newApplicationEntity.getPicture(), newApplicationEntity.getBackground());

        // Create application metadata
        Map<String, String> metadata = new HashMap<>();

        if (newApplicationEntity.getSettings().getAgent() != null) {
            // Create an agent application: the settings are the authoritative link to the one agent it acts
            // for, so a blank link or an agent that already has an application are both refused up front.
            AgentSettings agentSettings = newApplicationEntity.getSettings().getAgent();
            if (StringUtils.isBlank(agentSettings.getEntityId())) {
                throw new InvalidAgentSettingsException();
            }
            if (
                applicationRepository.existsMetadataEntryForEnv(
                    METADATA_AGENT_ENTITY_ID,
                    agentSettings.getEntityId(),
                    executionContext.getEnvironmentId()
                )
            ) {
                throw new AgentAlreadyLinkedException(agentSettings.getEntityId());
            }

            // If clientId is set, check for uniqueness
            if (StringUtils.isNotBlank(agentSettings.getClientId())) {
                refuseReservedClientIdPrefix(agentSettings.getClientId(), null);
                checkClientIdIsUniqueForEnv(agentSettings.getClientId(), executionContext.getEnvironmentId());
            }
        } else if (newApplicationEntity.getSettings().getApp() != null) {
            // Create a simple "internal" application
            // If client registration is enabled, check that the simple type is allowed
            if (
                isClientRegistrationEnabled(executionContext, executionContext.getEnvironmentId()) &&
                !isApplicationTypeAllowed(executionContext, "simple", executionContext.getEnvironmentId())
            ) {
                throw new IllegalStateException("Application type 'simple' is not allowed");
            }

            // If clientId is set, check for uniqueness
            String clientId = newApplicationEntity.getSettings().getApp().getClientId();
            if (StringUtils.isNotBlank(clientId)) {
                refuseReservedClientIdPrefix(clientId, null);
                checkClientIdIsUniqueForEnv(clientId, executionContext.getEnvironmentId());
            }
        } else {
            // Check that client registration is enabled
            checkClientRegistrationEnabled(executionContext, executionContext.getEnvironmentId());

            String appType = newApplicationEntity.getSettings().getOauth().getApplicationType();
            // Check that the application_type is allowed
            if (!isApplicationTypeAllowed(executionContext, appType, executionContext.getEnvironmentId())) {
                throw new IllegalStateException("Application type '" + appType + "' is not allowed");
            }
            checkAndSanitizeOAuthClientSettings(newApplicationEntity.getSettings().getOauth());

            // Create an OAuth client
            ClientRegistrationResponse registrationResponse = clientRegistrationService.register(
                executionContext,
                newApplicationEntity,
                userService.findIdpClaims(executionContext, userId)
            );
            try {
                metadata.put(METADATA_CLIENT_ID, registrationResponse.getClientId());
                metadata.put(METADATA_REGISTRATION_PAYLOAD, mapper.writeValueAsString(registrationResponse));
                metadata.put(
                    METADATA_ADDITIONAL_CLIENT_METADATA,
                    mapper.writeValueAsString(newApplicationEntity.getSettings().getOauth().getAdditionalClientMetadata())
                );
            } catch (JsonProcessingException e) {
                log.error("An error has occurred while serializing registration response", e);
            }
        }

        List<CreateClientCertificate> clientCertificates = getClientCertificates(
            newApplicationEntity.getName(),
            newApplicationEntity.getSettings()
        );

        if (newApplicationEntity.getGroups() != null && !newApplicationEntity.getGroups().isEmpty()) {
            Set<String> groups = groupService.retainGroupsTheCallerMayAssign(
                executionContext,
                userId,
                newApplicationEntity.getGroups(),
                Set.of()
            );
            newApplicationEntity.setGroups(groups);
            if (!groups.isEmpty()) {
                groupService.findByIds(groups);
            }
        }

        Application application = applicationConverter.toApplication(newApplicationEntity);
        boolean hasGivenId = StringUtils.isNotEmpty(newApplicationEntity.getId());
        application.setId(hasGivenId ? newApplicationEntity.getId() : UuidString.generateRandom());
        application.setStatus(ApplicationStatus.ACTIVE);
        metadata.forEach((key, value) -> application.getMetadata().put(key, value));

        // Add Default groups
        Set<String> defaultGroups = groupService
            .findByEvent(executionContext.getEnvironmentId(), GroupEvent.APPLICATION_CREATE)
            .stream()
            .map(GroupEntity::getId)
            .collect(toSet());
        if (!defaultGroups.isEmpty()) {
            application.addAllGroups(defaultGroups);
        }

        // Set date fields
        application.setCreatedAt(new Date());
        application.setUpdatedAt(application.getCreatedAt());

        return createApplicationForEnvironment(executionContext, userId, application, clientCertificates, hasGivenId);
    }

    private static List<CreateClientCertificate> getClientCertificates(String appName, ApplicationSettings settings) {
        if (settings.getTls() == null) {
            return List.of();
        }
        if (CollectionUtils.isNotEmpty(settings.getTls().getClientCertificates())) {
            return List.copyOf(settings.getTls().getClientCertificates());
        }
        if (StringUtils.isNotBlank(settings.getTls().getClientCertificate())) {
            return List.of(new CreateClientCertificate(appName, null, null, settings.getTls().getClientCertificate()));
        }
        return List.of();
    }

    private void validateImages(String picture, String background) {
        validateApplicationImagesDomainService
            .validateAndSanitize(new ValidateApplicationImagesDomainService.Input(picture, background))
            .severe()
            .ifPresent(errors -> {
                throw new ValidationDomainException(errors.stream().map(Validator.Error::getMessage).collect(Collectors.joining(", ")));
            });
    }

    // An image stored before the current checks may fail them: sent back unchanged, it must not block the rest of the update
    private static String changedImage(String sent, String stored) {
        return Objects.equals(sent, stored) ? null : sent;
    }

    private void creationPreFlightChecks(ExecutionContext executionContext, NewApplicationEntity newApplicationEntity) {
        // Check that exactly one settings kind is defined
        if (countSettingsKinds(newApplicationEntity.getSettings()) != 1) {
            throw new InvalidApplicationTypeException();
        }

        // Check that shared API Key mode is enabled
        if (
            newApplicationEntity.getApiKeyMode() == ApiKeyMode.SHARED &&
            !parameterService.findAsBoolean(executionContext, Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED, ParameterReferenceType.ENVIRONMENT)
        ) {
            throw new InvalidApplicationApiKeyModeException(
                "Can't create application with SHARED API Key mode cause environment setting is disabled"
            );
        }
    }

    private ApplicationEntity createApplicationForEnvironment(
        final ExecutionContext executionContext,
        String userId,
        Application application,
        List<CreateClientCertificate> clientCertificates,
        boolean hasGivenId
    ) {
        try {
            application.setEnvironmentId(executionContext.getEnvironmentId());

            var certificatesToCreate = clientCertificates
                .stream()
                .map(cert ->
                    validateAndEnrich(
                        new ClientCertificate(
                            cert.name() != null ? cert.name() : application.getName(),
                            cert.certificate(),
                            cert.startsAt(),
                            cert.endsAt()
                        ),
                        executionContext,
                        null
                    )
                )
                .toList();

            Application createdApplication = applicationRepository.create(application);

            // Audit
            createAuditLog(executionContext, APPLICATION_CREATED, createdApplication.getCreatedAt(), null, createdApplication);

            // Add the primary owner of the newly created Application
            membershipService.addRoleToMemberOnReference(
                executionContext,
                new MembershipService.MembershipReference(MembershipReferenceType.APPLICATION, createdApplication.getId()),
                new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                new MembershipService.MembershipRole(RoleScope.APPLICATION, SystemRole.PRIMARY_OWNER.name())
            );

            // create the default mail notification
            UserEntity userEntity = userService.findById(executionContext, userId);
            if (userEntity.getEmail() != null && !userEntity.getEmail().isEmpty()) {
                GenericNotificationConfigEntity notificationConfigEntity = new GenericNotificationConfigEntity();
                notificationConfigEntity.setName("Default Mail Notifications");
                notificationConfigEntity.setReferenceType(HookScope.APPLICATION.name());
                notificationConfigEntity.setReferenceId(createdApplication.getId());
                notificationConfigEntity.setHooks(
                    Arrays.stream(ApplicationHook.values())
                        .filter(ApplicationHook::isIncludedInDefaultMailSubscription)
                        .map(Enum::name)
                        .toList()
                );
                notificationConfigEntity.setNotifier(NotifierServiceImpl.DEFAULT_EMAIL_NOTIFIER_ID);
                notificationConfigEntity.setConfig(userEntity.getEmail());
                genericNotificationConfigService.create(notificationConfigEntity);
            }

            // Last, so that a failure leaves a complete application, which a later import or update gives the missing certificates
            try {
                certificatesToCreate.forEach(cert -> clientCertificateCrudService.create(createdApplication.getId(), cert));
            } catch (RuntimeException storeFailure) {
                if (!hasGivenId) {
                    archiveAfter(storeFailure, executionContext, createdApplication.getId());
                }
                throw storeFailure;
            }

            return convert(executionContext, createdApplication, userEntity, true);
        } catch (DuplicateKeyException ex) {
            throw new ClientIdAlreadyExistsException(application.getMetadata().get(METADATA_CLIENT_ID));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                "An error occurs while trying create " +
                    application +
                    " for user " +
                    userId +
                    " in environment " +
                    executionContext.getEnvironmentId(),
                ex
            );
        }
    }

    /** A retry without a given id creates another application, which the first one, left active, would duplicate or refuse. */
    private void archiveAfter(RuntimeException storeFailure, ExecutionContext executionContext, String applicationId) {
        try {
            archive(executionContext, applicationId);
        } catch (RuntimeException archiveFailure) {
            storeFailure.addSuppressed(archiveFailure);
            log.error("Application [{}] stays active without all its certificates: archiving it failed", applicationId, storeFailure);
        }
    }

    private void checkAndSanitizeOAuthClientSettings(OAuthClientSettings oAuthClientSettings) {
        if (oAuthClientSettings.getGrantTypes() == null || oAuthClientSettings.getGrantTypes().isEmpty()) {
            throw new ApplicationGrantTypesNotFoundException();
        }

        if (oAuthClientSettings.getApplicationType() == null || oAuthClientSettings.getApplicationType().isEmpty()) {
            throw new ApplicationTypeNotFoundException(null);
        }

        ApplicationTypeEntity applicationTypeEntity = applicationTypeService.getApplicationType(oAuthClientSettings.getApplicationType());

        List<String> targetGrantTypes = oAuthClientSettings.getGrantTypes();
        List<String> allowedGrantTypes = applicationTypeEntity
            .getAllowed_grant_types()
            .stream()
            .map(ApplicationGrantTypeEntity::getType)
            .toList();
        if (!allowedGrantTypes.containsAll(targetGrantTypes)) {
            throw new ApplicationGrantTypesNotAllowedException(oAuthClientSettings.getApplicationType(), targetGrantTypes);
        }

        List<String> redirectUris = oAuthClientSettings.getRedirectUris();
        if (Boolean.TRUE.equals(applicationTypeEntity.getRequires_redirect_uris()) && (redirectUris == null || redirectUris.isEmpty())) {
            throw new ApplicationRedirectUrisNotFound();
        }

        List<String> responseTypes = applicationTypeEntity
            .getAllowed_grant_types()
            .stream()
            .filter(applicationGrantTypeEntity -> targetGrantTypes.contains(applicationGrantTypeEntity.getType()))
            .map(ApplicationGrantTypeEntity::getResponse_types)
            .flatMap(Collection::stream)
            .distinct()
            .toList();

        oAuthClientSettings.setResponseTypes(responseTypes);
    }

    @Override
    public ApplicationEntity update(
        final ExecutionContext executionContext,
        String applicationId,
        UpdateApplicationEntity updateApplicationEntity
    ) {
        try {
            log.debug("Update application {}", applicationId);

            validateApplicationClientId(executionContext, applicationId, updateApplicationEntity);
            Application applicationToUpdate = applicationRepository
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
            validateImages(
                changedImage(updateApplicationEntity.getPicture(), applicationToUpdate.getPicture()),
                changedImage(updateApplicationEntity.getBackground(), applicationToUpdate.getBackground())
            );

            Set<String> groups = groupService.retainGroupsTheCallerMayAssign(
                executionContext,
                getAuthenticatedUsername(),
                updateApplicationEntity.getGroups(),
                applicationToUpdate.getGroups()
            );
            updateApplicationEntity.setGroups(groups);
            validateUserGroups(executionContext, groups);

            updatePreFlightChecks(updateApplicationEntity, applicationToUpdate, groups);

            // Retro-compatibility : If input API Key mode is not specified, get it from existing application
            if (updateApplicationEntity.getApiKeyMode() == null && applicationToUpdate.getApiKeyMode() != null) {
                updateApplicationEntity.setApiKeyMode(ApiKeyMode.valueOf(applicationToUpdate.getApiKeyMode().name()));
            } else {
                // Check that application API Key mode is valid
                checkApiKeyModeUpdate(executionContext, updateApplicationEntity.getApiKeyMode(), applicationToUpdate);
            }

            // Update application metadata
            Map<String, String> metadata = new HashMap<>();

            if (applicationToUpdate.getType() == ApplicationType.AGENT) {
                // An application's metadata is rebuilt from whatever settings the payload carries, so an update
                // sending app or oauth settings for an agent application would erase the link to the agent it acts
                // for — leaving the AI catalog seeing an agent with no application. Generic settings screens send
                // exactly that, so the refusal lives here rather than in each of them.
                if (updateApplicationEntity.getSettings().getAgent() == null) {
                    throw new AgentSettingsRequiredException();
                }

                // Update an agent application. The agent link is server-authoritative: whatever the payload
                // says, the stored agent is kept — re-targeting an application to another agent is not a thing.
                AgentSettings updatedAgentSettings = updateApplicationEntity.getSettings().getAgent();
                updatedAgentSettings.setEntityId(applicationToUpdate.getMetadata().get(METADATA_AGENT_ENTITY_ID));

                // The identity, unlike the agent, is the caller's to set — that is how one gets attached and, later,
                // detached. An update that stays silent about it (null) keeps the stored one; one that says so
                // explicitly (an empty string) clears it, and the client id it brought leaves with it.
                boolean detaching = updatedAgentSettings.getIdentityId() != null && updatedAgentSettings.getIdentityId().isBlank();
                if (updatedAgentSettings.getIdentityId() == null) {
                    updatedAgentSettings.setIdentityId(applicationToUpdate.getMetadata().get(METADATA_AGENT_IDENTITY_ID));
                } else if (detaching) {
                    updatedAgentSettings.setIdentityId(null);
                }

                // The client id reads the same way. Silence has to keep the stored one: the metadata is rebuilt from
                // the settings the payload carries, and every update of an agent application must carry them, so
                // dropping it on null would make an edit of the description alone unregister the agent's client.
                if (updatedAgentSettings.getClientId() == null && !detaching) {
                    updatedAgentSettings.setClientId(applicationToUpdate.getMetadata().get(METADATA_CLIENT_ID));
                } else if (updatedAgentSettings.getClientId() != null && updatedAgentSettings.getClientId().isBlank()) {
                    updatedAgentSettings.setClientId(null);
                }

                // An agent application loses its client id the same way a simple one does, and its subscriptions to
                // JWT and OAuth2 plans match on it, so the same guard applies.
                if (StringUtils.isEmpty(updatedAgentSettings.getClientId())) {
                    refuseClientIdRemovalWithSubscriptions(executionContext, applicationId);
                }

                // The name is shared with the agent identity and set at provisioning; a rename is refused
                // rather than silently dropped, because the caller typed it and must hear it did not land.
                if (!applicationToUpdate.getName().equals(StringUtils.trim(updateApplicationEntity.getName()))) {
                    throw new AgentNameImmutableException(applicationToUpdate.getName());
                }

                // If clientId is set, check for uniqueness
                checkClientIdUniqueness(
                    executionContext,
                    updateApplicationEntity.getSettings().getAgent().getClientId(),
                    applicationToUpdate
                );
            } else if (applicationToUpdate.getType() == ApplicationType.SIMPLE && updateApplicationEntity.getSettings().getApp() != null) {
                // Update a simple application
                // If clientId is set, check for uniqueness
                checkClientIdUniqueness(
                    executionContext,
                    updateApplicationEntity.getSettings().getApp().getClientId(),
                    applicationToUpdate
                );
            } else {
                // Check that client registration is enabled
                checkClientRegistrationEnabled(executionContext, executionContext.getEnvironmentId());
                // Some IdPs do not support the optional application_type parameter. However, the DCR implementation expects this parameter to never be empty
                if (updateApplicationEntity.getSettings().getOauth().getApplicationType() == null) {
                    updateApplicationEntity.getSettings().getOauth().setApplicationType(applicationToUpdate.getType().name());
                }
                checkAndSanitizeOAuthClientSettings(updateApplicationEntity.getSettings().getOauth());

                // Update an OAuth client
                final String registrationPayload = applicationToUpdate.getMetadata().get(METADATA_REGISTRATION_PAYLOAD);
                if (registrationPayload != null) {
                    updateClientRegistration(executionContext, updateApplicationEntity, registrationPayload, metadata, applicationToUpdate);
                } else {
                    keepPreviousOAuthMetadata(applicationToUpdate, metadata);
                }
            }

            Application application = applicationConverter.toApplication(updateApplicationEntity);
            application.setId(applicationId);
            application.setHrid(applicationToUpdate.getHrid());
            application.setEnvironmentId(applicationToUpdate.getEnvironmentId());
            application.setStatus(ApplicationStatus.ACTIVE);
            application.setType(applicationToUpdate.getType());
            application.setCreatedAt(applicationToUpdate.getCreatedAt());
            application.setUpdatedAt(new Date());
            application.setOrigin(applicationToUpdate.getOrigin() != null ? applicationToUpdate.getOrigin() : Origin.MANAGEMENT);
            metadata.forEach((key, value) -> application.getMetadata().put(key, value));

            Application updatedApplication = updateApplication(application);

            // Group-derived application permissions are cached per user. Updating the application's
            // groups does not touch membership rows, so invalidate those cache entries (locally and
            // across Management API instances) or /members/permissions stays stale for up to 60s.
            if (applicationGroupsChanged(applicationToUpdate.getGroups(), groups)) {
                membershipService.invalidatePermissionCacheForReferenceAndSendCommand(
                    MembershipReferenceType.APPLICATION.name(),
                    applicationId,
                    executionContext
                );
            }

            createAuditLog(
                executionContext,
                APPLICATION_UPDATED,
                updatedApplication.getUpdatedAt(),
                applicationToUpdate,
                updatedApplication
            );

            updateActiveSubscriptions(executionContext, applicationId, application);
            return convertApplication(executionContext, Collections.singleton(updatedApplication), true).iterator().next();
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to update application %s", applicationId),
                ex
            );
        }
    }

    private static boolean applicationGroupsChanged(Set<String> previousGroups, Set<String> nextGroups) {
        Set<String> previous = previousGroups == null ? Set.of() : previousGroups;
        Set<String> next = nextGroups == null ? Set.of() : nextGroups;
        return !previous.equals(next);
    }

    @Override
    public void syncClientCertificates(
        ExecutionContext executionContext,
        String applicationId,
        UpdateApplicationEntity updateApplicationEntity
    ) {
        // Handle TLS certificate changes via ClientCertificateCrudService
        List<CreateClientCertificate> incoming = getClientCertificates(
            updateApplicationEntity.getName(),
            updateApplicationEntity.getSettings()
        );

        // Get all currently active certificates, sorted by creation date desc
        var existing = clientCertificateCrudService
            .findByApplicationIdAndStatuses(applicationId, ClientCertificateStatus.ACTIVE, ClientCertificateStatus.ACTIVE_WITH_END)
            .stream()
            .sorted(Comparator.comparing(ClientCertificate::createdAt))
            .toList();

        Map<String, ClientCertificate> existingByFingerprint = existing
            .stream()
            .collect(Collectors.toMap(this::fingerprintOf, c -> c, (a, b) -> a));

        Map<CreateClientCertificate, String> incomingFingerprints = incoming
            .stream()
            .collect(Collectors.toMap(cert -> cert, cert -> fingerprint(cert.certificate())));
        Set<String> matchedIds = new HashSet<>();
        List<ClientCertificate> createdCertificates = new ArrayList<>();
        Map<ClientCertificate, ClientCertificate> redatedFrom = new LinkedHashMap<>();
        for (CreateClientCertificate incomingCert : incoming) {
            String incomingFingerprint = incomingFingerprints.get(incomingCert);
            ClientCertificate existingCert = existingByFingerprint.get(incomingFingerprint);
            if (existingCert == null) {
                var certToCreate = new ClientCertificate(
                    incomingCert.name(),
                    incomingCert.certificate(),
                    incomingCert.startsAt(),
                    incomingCert.endsAt()
                );
                var created = clientCertificateCrudService.create(
                    applicationId,
                    validateAndEnrich(certToCreate, executionContext, applicationId)
                );
                createdCertificates.add(created);
            } else {
                matchedIds.add(existingCert.id());
                if (hasChanges(incomingCert, existingCert)) {
                    clientCertificateCrudService.update(
                        existingCert.id(),
                        new ClientCertificate(incomingCert.name(), incomingCert.startsAt(), incomingCert.endsAt())
                    );
                    redatedFrom.put(redated(existingCert, incomingCert), existingCert);
                }
            }
        }

        recheckFederatedMtlsRules(applicationId, existing, matchedIds, createdCertificates, redatedFrom);
        federatedMtlsCertificateRulesDomainService.recordCertificates(applicationId, createdCertificates);

        for (ClientCertificate cert : existing) {
            if (!matchedIds.contains(cert.id())) {
                clientCertificateCrudService.delete(cert.id());
            }
        }

        applicationCertificatesUpdateDomainService.updateActiveMTLSSubscriptions(applicationId);
    }

    /**
     * Runs the federated mTLS rules of the settings check again once the certificates are written: a federated mTLS
     * subscription stored meanwhile is seen now, as the subscribe re-checks the certificates once its subscription is
     * stored. On a violation the creations and date edits are undone, before any existing certificate is deleted.
     */
    private void recheckFederatedMtlsRules(
        String applicationId,
        List<ClientCertificate> existing,
        Set<String> matchedIds,
        List<ClientCertificate> created,
        Map<ClientCertificate, ClientCertificate> redatedFrom
    ) {
        var after = new ArrayList<ClientCertificate>(created);
        after.addAll(redatedFrom.keySet());
        var redatedIds = redatedFrom.keySet().stream().map(ClientCertificate::id).collect(Collectors.toSet());
        existing
            .stream()
            .filter(certificate -> matchedIds.contains(certificate.id()) && !redatedIds.contains(certificate.id()))
            .forEach(after::add);
        var violations = federatedMtlsCertificateRulesDomainService.writeViolations(
            applicationId,
            existing,
            after,
            created,
            List.copyOf(redatedFrom.keySet())
        );
        if (!violations.isEmpty()) {
            created.forEach(certificate -> clientCertificateCrudService.delete(certificate.id()));
            redatedFrom.values().forEach(original -> clientCertificateCrudService.update(original.id(), original));
            throw new ValidationDomainException(
                "Certificate refused by the federated mTLS rules: " + String.join("; ", violations),
                Map.of("applicationId", applicationId)
            );
        }
    }

    private static ClientCertificate redated(ClientCertificate existing, CreateClientCertificate incoming) {
        return new ClientCertificate(
            existing.id(),
            existing.crossId(),
            existing.applicationId(),
            incoming.name(),
            incoming.startsAt(),
            incoming.endsAt(),
            existing.createdAt(),
            existing.updatedAt(),
            existing.certificate(),
            existing.certificateExpiration(),
            existing.subject(),
            existing.issuer(),
            existing.fingerprint(),
            existing.environmentId(),
            existing.status()
        );
    }

    private ClientCertificate validateAndEnrich(
        ClientCertificate certToCreate,
        ExecutionContext executionContext,
        String excludeApplicationId
    ) {
        var certInfo = clientCertificateValidationDomainService.validateForCreation(
            certToCreate,
            executionContext.getEnvironmentId(),
            excludeApplicationId
        );
        return new ClientCertificate(
            null,
            null,
            null,
            certToCreate.name(),
            certToCreate.startsAt(),
            certToCreate.endsAt(),
            null,
            null,
            certToCreate.certificate(),
            certInfo.certificateExpiration(),
            certInfo.subject(),
            certInfo.issuer(),
            certInfo.fingerprint(),
            null,
            null
        );
    }

    private boolean hasChanges(CreateClientCertificate incoming, ClientCertificate existing) {
        return (
            !Objects.equals(incoming.name(), existing.name()) ||
            !Objects.equals(incoming.startsAt(), existing.startsAt()) ||
            !Objects.equals(incoming.endsAt(), existing.endsAt())
        );
    }

    private String fingerprint(String certificatePem) {
        return clientCertificateValidationDomainService.validate(certificatePem).fingerprint();
    }

    private String fingerprintOf(ClientCertificate certificate) {
        if (StringUtils.isNotBlank(certificate.fingerprint())) {
            return certificate.fingerprint();
        }
        return fingerprint(certificate.certificate());
    }

    private void createAuditLog(
        ExecutionContext executionContext,
        Application.AuditEvent applicationUpdated,
        Date updatedApplication,
        Application applicationToUpdate,
        Application updatedApplication1
    ) {
        // Audit
        auditService.createApplicationAuditLog(
            executionContext,
            AuditService.AuditLogData.builder()
                .properties(Collections.emptyMap())
                .event(applicationUpdated)
                .createdAt(updatedApplication)
                .oldValue(applicationToUpdate)
                .newValue(updatedApplication1)
                .build(),
            updatedApplication1.getId()
        );
    }

    private void updateActiveSubscriptions(ExecutionContext executionContext, String applicationId, Application application) {
        SubscriptionQuery subQuery = new SubscriptionQuery();
        subQuery.setApplication(applicationId);
        subQuery.setStatuses(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING));

        String clientId = application.getMetadata().get(METADATA_CLIENT_ID);

        Consumer<Subscription> clientIdSubscriptionModifier = s -> s.setClientId(clientId);
        Consumer<Subscription> applicationNameSubscriptionModifier = s -> s.setApplicationName(application.getName());

        subscriptionService
            .search(executionContext, subQuery)
            .forEach(subscriptionEntity -> {
                Consumer<Subscription> subscriptionModifier = null;
                if (areNotEmptyAndDifferent(clientId, subscriptionEntity.getClientId())) {
                    subscriptionModifier = clientIdSubscriptionModifier;
                }
                if (areNotEmptyAndDifferent(application.getName(), subscriptionEntity.getApplicationName())) {
                    subscriptionModifier = subscriptionModifier == null
                        ? applicationNameSubscriptionModifier
                        : subscriptionModifier.andThen(applicationNameSubscriptionModifier);
                }
                if (subscriptionModifier != null) {
                    UpdateSubscriptionEntity updateSubscriptionEntity = new UpdateSubscriptionEntity();
                    updateSubscriptionEntity.setId(subscriptionEntity.getId());
                    updateSubscriptionEntity.setStartingAt(subscriptionEntity.getStartingAt());
                    updateSubscriptionEntity.setEndingAt(subscriptionEntity.getEndingAt());
                    updateSubscriptionEntity.setConfiguration(subscriptionEntity.getConfiguration());
                    // The update replaces the metadata with the request's. Restoring the stored map verbatim, instead of
                    // sending it in the request, keeps it clear of the key validation older entries may not pass.
                    Map<String, String> storedMetadata = subscriptionEntity.getMetadata();
                    subscriptionService.update(
                        executionContext,
                        updateSubscriptionEntity,
                        subscriptionModifier.andThen(subscription -> subscription.setMetadata(storedMetadata))
                    );
                }
            });
    }

    private void checkClientIdUniqueness(ExecutionContext executionContext, String clientId, Application applicationToUpdate)
        throws TechnicalException {
        refuseReservedClientIdPrefix(
            clientId,
            applicationToUpdate.getMetadata() != null ? applicationToUpdate.getMetadata().get(METADATA_CLIENT_ID) : null
        );
        if (!StringUtils.isBlank(clientId)) {
            log.debug("Check that client_id is unique among all applications");
            final Set<Application> applications = applicationRepository.findAllByEnvironment(
                executionContext.getEnvironmentId(),
                ApplicationStatus.ACTIVE
            );
            final Optional<Application> byClientId = applications
                .stream()
                .filter(app -> app.getMetadata() != null)
                .filter(app -> clientId.equals(app.getMetadata().get(METADATA_CLIENT_ID)))
                .findAny();
            if (byClientId.map(app -> !app.getId().equals(applicationToUpdate.getId())).orElse(false)) {
                throw new ClientIdAlreadyExistsException(clientId);
            }
        }
    }

    private void updatePreFlightChecks(
        UpdateApplicationEntity updateApplicationEntity,
        Application applicationToUpdate,
        Set<String> groups
    ) {
        if (groups != null && !groups.isEmpty()) {
            //throw a NotFoundException if the group doesn't exist
            groupService.findByIds(groups);
        }

        if (ApplicationStatus.ARCHIVED.equals(applicationToUpdate.getStatus())) {
            throw new ApplicationArchivedException(applicationToUpdate.getName());
        }

        // Agent settings describe an agent application and nothing else. Without this, they satisfy the count below
        // on any application, and the update falls through to the client-registration branch, which answers a 500 on
        // the missing oauth settings instead of saying what is wrong. The mirror of AgentSettingsRequiredException.
        if (updateApplicationEntity.getSettings().getAgent() != null && applicationToUpdate.getType() != ApplicationType.AGENT) {
            throw new InvalidApplicationTypeException();
        }

        // Check that exactly one settings kind is defined
        if (countSettingsKinds(updateApplicationEntity.getSettings()) != 1) {
            throw new InvalidApplicationTypeException();
        }
    }

    private static long countSettingsKinds(ApplicationSettings settings) {
        return Stream.of(settings.getApp(), settings.getOauth(), settings.getAgent()).filter(Objects::nonNull).count();
    }

    /**
     * Carries the OAuth metadata of an application over to the update being built. The metadata map of an updated
     * application is rebuilt from scratch — {@code applicationConverter.toApplication} returns an empty one for an
     * OAuth application — so a key that is not re-applied is <b>dropped</b> from the persisted application rather than
     * left untouched. Whenever the update has no fresh registration response to store, the previous values have to be
     * put back explicitly.
     */
    private static void keepPreviousOAuthMetadata(Application applicationToUpdate, Map<String, String> metadata) {
        if (applicationToUpdate.getMetadata() == null) {
            return;
        }
        for (String key : List.of(METADATA_CLIENT_ID, METADATA_REGISTRATION_PAYLOAD, METADATA_ADDITIONAL_CLIENT_METADATA)) {
            String previousValue = applicationToUpdate.getMetadata().get(key);
            if (previousValue != null) {
                metadata.put(key, previousValue);
            }
        }
    }

    private void updateClientRegistration(
        ExecutionContext executionContext,
        UpdateApplicationEntity updateApplicationEntity,
        String registrationPayload,
        Map<String, String> metadata,
        Application applicationToUpdate
    ) {
        try {
            // Inject the application owner's IdP claims (not the editor's) so the tenant/user context registered with
            // the IdP stays tied to who owns the application and does not flip when another user edits it. Resolved
            // defensively: an unresolvable owner must degrade to "no claims injected", never break the DCR update.
            ClientRegistrationResponse registrationResponse = clientRegistrationService.update(
                executionContext,
                registrationPayload,
                updateApplicationEntity,
                resolveOwnerIdpClaims(executionContext, applicationToUpdate.getId())
            );
            metadata.put(METADATA_CLIENT_ID, registrationResponse.getClientId());
            metadata.put(METADATA_REGISTRATION_PAYLOAD, mapper.writeValueAsString(registrationResponse));
            metadata.put(
                METADATA_ADDITIONAL_CLIENT_METADATA,
                mapper.writeValueAsString(updateApplicationEntity.getSettings().getOauth().getAdditionalClientMetadata())
            );
        } catch (Exception e) {
            log.error("Failed to update OAuth client data from client registration. Keeping old OAuth client data.", e);
            keepPreviousOAuthMetadata(applicationToUpdate, metadata);
        }
    }

    /**
     * Resolves the persisted IdP claims of the application's primary owner. {@code getPrimaryOwnerUserId} can throw
     * (no primary owner, group-owned application, missing role), so this degrades to {@code null} — a missing owner
     * must mean "no claims injected", never a failure that aborts the DCR update.
     */
    private Map<String, String> resolveOwnerIdpClaims(ExecutionContext executionContext, String applicationId) {
        try {
            String ownerId = membershipService.getPrimaryOwnerUserId(
                executionContext.getOrganizationId(),
                MembershipReferenceType.APPLICATION,
                applicationId
            );
            return ownerId != null ? userService.findIdpClaims(executionContext, ownerId) : null;
        } catch (Exception e) {
            log.warn("Could not resolve primary owner IdP claims for application {}; proceeding without injection", applicationId, e);
            return null;
        }
    }

    private void validateUserGroups(ExecutionContext executionContext, Set<String> groups) {
        ConsoleConfigEntity consoleConfig = configService.getConsoleConfig(executionContext);

        if (consoleConfig.getUserGroup().getRequired().isEnabled() && CollectionUtils.isEmpty(groups)) {
            throw new BadRequestException("Updating an application is not allowed as at least one group is required on the application.");
        }
    }

    private static boolean areNotEmptyAndDifferent(String applicationField, String subscriptionField) {
        return (
            StringUtils.isNotEmpty(subscriptionField) &&
            StringUtils.isNotEmpty(applicationField) &&
            !subscriptionField.equals(applicationField)
        );
    }

    @Override
    public ApplicationEntity updateApiKeyMode(final ExecutionContext executionContext, String applicationId, ApiKeyMode apiKeyMode) {
        try {
            log.debug("Update application {} with apiKeyMode {}", applicationId, apiKeyMode);

            Application applicationToUpdate = applicationRepository
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));

            if (ApplicationStatus.ARCHIVED.equals(applicationToUpdate.getStatus())) {
                throw new ApplicationArchivedException(applicationToUpdate.getName());
            }

            // Check that application Api Key mode is valid
            checkApiKeyModeUpdate(executionContext, apiKeyMode, applicationToUpdate);

            applicationToUpdate.setApiKeyMode(io.gravitee.repository.management.model.ApiKeyMode.valueOf(apiKeyMode.name()));
            Application updatedApplication = applicationRepository.update(applicationToUpdate);

            // Audit
            createAuditLog(
                executionContext,
                APPLICATION_UPDATED,
                updatedApplication.getUpdatedAt(),
                applicationToUpdate,
                updatedApplication
            );

            return convertApplication(executionContext, Collections.singleton(updatedApplication), true).iterator().next();
        } catch (TechnicalException ex) {
            String error = String.format(
                "An error occurs while trying to update application %s with apiKeyMode %s",
                applicationId,
                apiKeyMode
            );
            throw new TechnicalManagementException(error, ex);
        }
    }

    private void validateApplicationClientId(
        ExecutionContext executionContext,
        String applicationId,
        UpdateApplicationEntity updateApplicationEntity
    ) {
        if (
            null != updateApplicationEntity.getSettings() &&
            null != updateApplicationEntity.getSettings().getApp() &&
            StringUtils.isEmpty(updateApplicationEntity.getSettings().getApp().getClientId())
        ) {
            refuseClientIdRemovalWithSubscriptions(executionContext, applicationId);
        }
    }

    @Override
    public void refuseClientIdRemovalWithSubscriptions(ExecutionContext executionContext, String applicationId) {
        Set<String> planIds = subscriptionService
            .findByApplicationAndPlan(executionContext, applicationId, null)
            .stream()
            .filter(subscriptionEntity ->
                Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING).contains(
                    subscriptionEntity.getStatus()
                )
            )
            .map(SubscriptionEntity::getPlan)
            .collect(Collectors.toSet());

        if (!planIds.isEmpty()) {
            Set<GenericPlanEntity> plans = this.planSearchService.findByIdIn(executionContext, planIds)
                .stream()
                .filter(planEntity -> PlanMode.STANDARD.equals(planEntity.getPlanMode()))
                .filter(planEntity -> {
                    PlanSecurityType security = PlanSecurityType.valueOfLabel(planEntity.getPlanSecurity().getType());
                    return security == PlanSecurityType.JWT || security == PlanSecurityType.OAUTH2;
                })
                .collect(toSet());

            if (!plans.isEmpty()) {
                throw new ApplicationClientIdException("Can't update application because client_id is missing and it has subscriptions");
            }
        }
    }

    @Override
    public ApplicationEntity renewClientSecret(final ExecutionContext executionContext, String applicationId) {
        try {
            log.debug("Renew client secret for application {}", applicationId);

            Application applicationToUpdate = applicationRepository
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));

            if (ApplicationStatus.ARCHIVED.equals(applicationToUpdate.getStatus())) {
                throw new ApplicationArchivedException(applicationToUpdate.getName());
            }

            // Check that client registration is enabled
            checkClientRegistrationEnabled(executionContext, executionContext.getEnvironmentId());

            ApplicationEntity applicationEntity = findById(executionContext, applicationId);

            // Check that the application can be updated with a new client secret
            if (
                applicationEntity.getSettings().getOauth() != null &&
                applicationEntity.getSettings().getOauth().isRenewClientSecretSupported()
            ) {
                ClientRegistrationResponse registrationResponse = clientRegistrationService.renewClientSecret(
                    executionContext,
                    applicationToUpdate.getMetadata().get(METADATA_REGISTRATION_PAYLOAD)
                );

                // Update application metadata
                Map<String, String> metadata = new HashMap<>();

                try {
                    metadata.put(METADATA_CLIENT_ID, registrationResponse.getClientId());
                    metadata.put(METADATA_REGISTRATION_PAYLOAD, mapper.writeValueAsString(registrationResponse));
                } catch (JsonProcessingException e) {
                    log.error("An error has occurred while writing registration response", e);
                }

                applicationToUpdate.setUpdatedAt(new Date());

                metadata.forEach((key, value) -> applicationToUpdate.getMetadata().put(key, value));

                Application updatedApplication = applicationRepository.update(applicationToUpdate);

                // Audit
                createAuditLog(
                    executionContext,
                    APPLICATION_UPDATED,
                    updatedApplication.getUpdatedAt(),
                    applicationToUpdate,
                    updatedApplication
                );

                return convertApplication(executionContext, Collections.singleton(updatedApplication), true).iterator().next();
            }

            throw new ApplicationRenewClientSecretException(applicationToUpdate.getName());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to renew client secret %s", applicationId),
                ex
            );
        }
    }

    @Override
    public ApplicationEntity restore(final ExecutionContext executionContext, String applicationId) {
        try {
            log.debug("Restore application {}", applicationId);

            Application application = applicationRepository
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));

            if (!ApplicationStatus.ARCHIVED.equals(application.getStatus())) {
                throw new ApplicationActiveException(application.getName());
            }

            if (application.getMetadata() != null && application.getMetadata().containsKey(METADATA_CLIENT_ID)) {
                checkClientIdIsUniqueForEnv(application.getMetadata().get(METADATA_CLIENT_ID), application.getEnvironmentId());
            }

            // Archiving frees the agent, so the agent may have been given another application since. Restoring without
            // this check leaves two active applications acting for one agent, which findByAgentEntityId cannot tell
            // apart. Mirrors the client id check above, and covers the CRD path, which restores through here too.
            if (application.getMetadata() != null && application.getMetadata().containsKey(METADATA_AGENT_ENTITY_ID)) {
                checkAgentIsFreeForEnv(application.getMetadata().get(METADATA_AGENT_ENTITY_ID), application.getEnvironmentId());
            }

            application.setStatus(ApplicationStatus.ACTIVE);
            application.setUpdatedAt(new Date());

            String userId = getAuthenticatedUsername();
            membershipService.deleteReference(executionContext, MembershipReferenceType.APPLICATION, applicationId);
            // Add the primary owner of the newly created Application
            membershipService.addRoleToMemberOnReference(
                executionContext,
                new MembershipService.MembershipReference(MembershipReferenceType.APPLICATION, applicationId),
                new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                new MembershipService.MembershipRole(RoleScope.APPLICATION, SystemRole.PRIMARY_OWNER.name())
            );

            // delete notifications
            genericNotificationConfigService.deleteReference(NotificationReferenceType.APPLICATION, applicationId);
            portalNotificationConfigService.deleteReference(NotificationReferenceType.APPLICATION, applicationId);

            Application restoredApplication = updateApplication(application);

            Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApplicationAndPlan(
                executionContext,
                applicationId,
                null
            );

            // Most recently closed first: when the application subscribed a plan again after closing a subscription to it,
            // only the subscription it had when archived is active again.
            subscriptions
                .stream()
                .sorted(Comparator.comparing(SubscriptionEntity::getClosedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .forEach(subscription -> {
                    try {
                        subscriptionService.restore(executionContext, subscription.getId());
                    } catch (SubscriptionNotPausedException snce) {
                        // Subscription cannot be closed because it is already closed or not yet accepted
                        log.debug("The subscription cannot be closed: {}", snce.getMessage());
                    } catch (PlanAlreadySubscribedException e) {
                        log.info(
                            "Subscription [{}] of application [{}] not restored: the application already has an active subscription to plan [{}]",
                            subscription.getId(),
                            applicationId,
                            subscription.getPlan()
                        );
                    } catch (SubscriptionNotRestorableException e) {
                        log.info("Application [{}] restored without one of its subscriptions: {}", applicationId, e.getMessage());
                    }
                });

            UserEntity userEntity = userService.findById(executionContext, userId);

            // Audit
            createAuditLog(executionContext, APPLICATION_RESTORED, restoredApplication.getUpdatedAt(), application, restoredApplication);

            return convert(executionContext, restoredApplication, userEntity, true);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(String.format("An error occurs while trying to restore %s", applicationId), ex);
        }
    }

    private void checkClientRegistrationEnabled(ExecutionContext executionContext, String environmentId) {
        if (!isClientRegistrationEnabled(executionContext, environmentId)) {
            throw new IllegalStateException("The client registration is disabled");
        }
    }

    private boolean isClientRegistrationEnabled(ExecutionContext executionContext, String environmentId) {
        return parameterService.findAsBoolean(
            executionContext,
            Key.APPLICATION_REGISTRATION_ENABLED,
            environmentId,
            ParameterReferenceType.ENVIRONMENT
        );
    }

    private boolean isApplicationTypeAllowed(ExecutionContext executionContext, String applicationType, String environmentId) {
        Key key = Key.valueOf("APPLICATION_TYPE_" + applicationType.toUpperCase() + "_ENABLED");
        return parameterService.findAsBoolean(executionContext, key, environmentId, ParameterReferenceType.ENVIRONMENT);
    }

    @Override
    public DeletionWarning archive(
        final ExecutionContext executionContext,
        String applicationId,
        boolean closeInGraviteeOnly,
        boolean acknowledged
    ) {
        try {
            log.debug("Delete application {}", applicationId);

            Application application = applicationRepository
                .findById(applicationId)
                .orElseThrow(() -> new ApplicationNotFoundException(applicationId));
            Application previousApplication = new Application(application);
            Collection<SubscriptionEntity> subscriptions = subscriptionService.findByApplicationAndPlan(
                executionContext,
                applicationId,
                null
            );

            var subscriptionIds = subscriptions.stream().map(SubscriptionEntity::getId).toList();
            var auditInfo = AuditInfo.builder()
                .organizationId(executionContext.getOrganizationId())
                .environmentId(executionContext.getEnvironmentId())
                .actor(getAuthenticatedUserAsAuditActor())
                .build();
            var warning = closeInGraviteeOnly
                ? federatedSubscriptionsClosureDomainService.closeAllOrInGraviteeOnly(subscriptionIds, acknowledged, auditInfo)
                : federatedSubscriptionsClosureDomainService.closeAll(subscriptionIds, auditInfo);
            warning = warning.and(federatedSubscriptionsClosureDomainService.releaseClosedByProvider(subscriptionIds, auditInfo));
            // After the subscriptions are closed, so that their keys are revoked first.
            apiKeyService.deleteByApplication(applicationId);

            // Archive the application
            application.setUpdatedAt(new Date());
            application.setStatus(ApplicationStatus.ARCHIVED);
            applicationRepository.update(application);
            // remove notifications
            genericNotificationConfigService.deleteReference(NotificationReferenceType.APPLICATION, applicationId);
            // delete memberships
            membershipService.deleteReference(executionContext, MembershipReferenceType.APPLICATION, applicationId);
            // delete alerts
            applicationAlertService.deleteAll(applicationId);
            clientCertificateCrudService.deleteByApplicationId(applicationId);
            clientCertificateRequestCrudService.deleteByApplicationId(applicationId);
            // Audit
            createAuditLog(executionContext, APPLICATION_ARCHIVED, application.getUpdatedAt(), previousApplication, application);
            return warning;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to delete application %s", applicationId),
                ex
            );
        }
    }

    private Set<ApplicationEntity> convertApplication(
        ExecutionContext executionContext,
        Collection<Application> applications,
        boolean fetchCertificate
    ) {
        if (applications == null || applications.isEmpty()) {
            return Collections.emptySet();
        }
        RoleEntity primaryOwnerRole = roleService.findPrimaryOwnerRoleByOrganization(
            executionContext.getOrganizationId(),
            RoleScope.APPLICATION
        );
        if (primaryOwnerRole == null) {
            throw new RoleNotFoundException("APPLICATION_PRIMARY_OWNER");
        }

        //find primary owners usernames of each application
        final List<String> activeApplicationIds = applications
            .stream()
            .filter(app -> ApplicationStatus.ACTIVE.equals(app.getStatus()))
            .map(Application::getId)
            .collect(Collectors.toList());

        Set<MembershipEntity> memberships = membershipService.getMembershipsByReferencesAndRole(
            io.gravitee.rest.api.model.MembershipReferenceType.APPLICATION,
            activeApplicationIds,
            primaryOwnerRole.getId()
        );
        int poMissing = activeApplicationIds.size() - memberships.size();
        if (poMissing > 0) {
            Set<String> appMembershipsIds = memberships.stream().map(MembershipEntity::getReferenceId).collect(toSet());

            activeApplicationIds.removeAll(appMembershipsIds);
            Optional<String> optionalApplicationsAsString = activeApplicationIds.stream().reduce((a, b) -> a + " / " + b);

            String applicationsAsString = "?";
            if (optionalApplicationsAsString.isPresent()) applicationsAsString = optionalApplicationsAsString.get();
            throw new TechnicalManagementException(
                poMissing + " applications has no identified primary owners in this list " + applicationsAsString + "."
            );
        }

        Map<String, String> applicationToUser = HashMap.newHashMap(memberships.size());
        Map<String, UserEntity> userIdToUserEntity = HashMap.newHashMap(memberships.size());

        if (!memberships.isEmpty()) {
            memberships.forEach(membership -> applicationToUser.put(membership.getReferenceId(), membership.getMemberId()));

            // We don't need user metadata, only global information
            userService
                .findByIds(executionContext, memberships.stream().map(MembershipEntity::getMemberId).toList(), false)
                .forEach(userEntity -> userIdToUserEntity.put(userEntity.getId(), userEntity));
        }

        return applications
            .stream()
            .map(publicApplication ->
                convert(
                    executionContext,
                    publicApplication,
                    userIdToUserEntity.get(applicationToUser.get(publicApplication.getId())),
                    fetchCertificate
                )
            )
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<ApplicationListItem> convertToSimpleList(Collection<Application> applications) {
        return applications
            .stream()
            .map(application -> {
                ApplicationListItem item = new ApplicationListItem();
                item.setId(application.getId());
                item.setName(application.getName());
                item.setDescription(application.getDescription());
                item.setDomain(application.getDomain());
                item.setCreatedAt(application.getCreatedAt());
                item.setUpdatedAt(application.getUpdatedAt());
                item.setType(application.getType().name());
                item.setStatus(application.getStatus().name());
                item.setPicture(application.getPicture());
                item.setBackground(application.getBackground());
                item.setDisableMembershipNotifications(application.isDisableMembershipNotifications());
                item.setOrigin(application.getOrigin());
                return item;
            })
            .collect(toSet());
    }

    private Page<ApplicationListItem> convertToSimpleList(Page<Application> applications) {
        Set<ApplicationListItem> applicationListItems = convertToSimpleList(applications.getContent());
        return new Page<>(
            List.copyOf(applicationListItems),
            applications.getPageNumber(),
            applicationListItems.size(),
            applications.getTotalElements()
        );
    }

    private Page<ApplicationListItem> convertToList(final ExecutionContext executionContext, Page<Application> applications) {
        Set<ApplicationListItem> applicationListItems = convertToList(executionContext, applications.getContent());
        return new Page<>(
            List.copyOf(applicationListItems),
            applications.getPageNumber(),
            applicationListItems.size(),
            applications.getTotalElements()
        );
    }

    private Set<ApplicationListItem> convertToList(final ExecutionContext executionContext, Collection<Application> applications) {
        // fetchCertificate=false: certificates are resolved in bulk below, resolving them per-application here would be N+1 and wasted work
        Set<ApplicationEntity> entities = convertApplication(executionContext, applications, false);

        Set<ApplicationListItem> apps = entities
            .stream()
            .map(applicationEntity -> {
                ApplicationListItem item = new ApplicationListItem();
                item.setId(applicationEntity.getId());
                item.setName(applicationEntity.getName());
                item.setDescription(applicationEntity.getDescription());
                item.setDomain(applicationEntity.getDomain());
                item.setCreatedAt(applicationEntity.getCreatedAt());
                item.setUpdatedAt(applicationEntity.getUpdatedAt());
                item.setGroups(applicationEntity.getGroups());
                item.setPrimaryOwner(applicationEntity.getPrimaryOwner());
                item.setType(applicationEntity.getType());
                item.setStatus(applicationEntity.getStatus());
                item.setPicture(applicationEntity.getPicture());
                item.setBackground(applicationEntity.getBackground());
                item.setApiKeyMode(applicationEntity.getApiKeyMode());
                item.setDisableMembershipNotifications(applicationEntity.isDisableMembershipNotifications());
                item.setOrigin(applicationEntity.getOrigin());

                final Application app = applications
                    .stream()
                    .filter(application -> application.getId().equals(applicationEntity.getId()))
                    .findFirst()
                    .get();
                final ApplicationSettings settings = getSettings(executionContext, app, false);
                settings.clearClientSecret();
                item.setSettings(settings);
                return item;
            })
            .collect(Collectors.toCollection(LinkedHashSet::new));

        List<ClientCertificate> certificates = clientCertificateCrudService.findByApplicationIdsAndStatuses(
            apps.stream().map(ApplicationListItem::getId).toList(),
            ClientCertificateStatus.ACTIVE,
            ClientCertificateStatus.ACTIVE_WITH_END
        );

        // Group by applicationId and find most recent certificate
        Map<String, ClientCertificate> mostRecentCertificates = certificates
            .stream()
            .collect(
                Collectors.groupingBy(
                    ClientCertificate::applicationId,
                    Collectors.collectingAndThen(Collectors.maxBy(Comparator.comparing(ClientCertificate::createdAt)), opt ->
                        opt.orElse(null)
                    )
                )
            );

        // Set TLS settings with most recent certificate for each app
        apps.forEach(app -> {
            ClientCertificate mostRecent = mostRecentCertificates.get(app.getId());
            if (mostRecent != null) {
                app.getSettings().setTls(TlsSettings.builder().clientCertificate(mostRecent.certificate()).build());
            }
        });

        return apps;
    }

    private ApplicationEntity convert(
        final ExecutionContext executionContext,
        Application application,
        UserEntity primaryOwner,
        boolean fetchCertificate
    ) {
        if (primaryOwner == null) {
            // add a default unknown user
            primaryOwner = new UserEntity();
            primaryOwner.setId("0");
            primaryOwner.setFirstname("Unknown");
            primaryOwner.setLastname("User");
        }

        ApplicationEntity applicationEntity = new ApplicationEntity();

        applicationEntity.setId(application.getId());
        applicationEntity.setHrid(application.getHrid());
        applicationEntity.setEnvironmentId(application.getEnvironmentId());
        applicationEntity.setName(application.getName());
        applicationEntity.setDescription(application.getDescription());
        applicationEntity.setDomain(application.getDomain());
        if (application.getType() != null) {
            applicationEntity.setType(application.getType().name());
        }
        applicationEntity.setStatus(application.getStatus().toString());
        applicationEntity.setPicture(application.getPicture());
        applicationEntity.setBackground(application.getBackground());
        applicationEntity.setGroups(application.getGroups());
        applicationEntity.setCreatedAt(application.getCreatedAt());
        applicationEntity.setUpdatedAt(application.getUpdatedAt());
        applicationEntity.setPrimaryOwner(new PrimaryOwnerEntity(primaryOwner));

        applicationEntity.setSettings(getSettings(executionContext, application, fetchCertificate));
        applicationEntity.setDisableMembershipNotifications(application.isDisableMembershipNotifications());
        if (application.getApiKeyMode() != null) {
            applicationEntity.setApiKeyMode(ApiKeyMode.valueOf(application.getApiKeyMode().name()));
        }
        applicationEntity.setOrigin(application.getOrigin() != null ? application.getOrigin() : Origin.MANAGEMENT);
        return applicationEntity;
    }

    private ApplicationSettings getSettings(final ExecutionContext executionContext, Application application, boolean fetchCertificate) {
        final ApplicationSettings settings = new ApplicationSettings();
        if (application.getType() == ApplicationType.AGENT) {
            setAgentSettings(application, settings);
        } else if (application.getType() == ApplicationType.SIMPLE) {
            setSimpleAppSettings(application, settings);
        } else {
            setOAuthSettings(executionContext, application, settings);
        }

        if (fetchCertificate) {
            // Fetch the most recent active certificate from ClientCertificateCrudService
            List<ClientCertificate> list = clientCertificateCrudService
                .findByApplicationIdAndStatuses(
                    application.getId(),
                    ClientCertificateStatus.ACTIVE,
                    ClientCertificateStatus.ACTIVE_WITH_END
                )
                .stream()
                .sorted(Comparator.comparing(ClientCertificate::createdAt))
                .toList();

            if (!list.isEmpty()) {
                if (list.size() == 1 && Objects.equals(list.getFirst().name(), application.getName())) {
                    // This is a nasty trick to comply with upgraded application
                    // or legacy management or application in APIs (using the certificate singular instead of the list)
                    settings.setTls(
                        TlsSettings.builder().clientCertificate(list.getFirst().certificate()).certificateCount(list.size()).build()
                    );
                } else {
                    settings.setTls(
                        TlsSettings.builder()
                            .clientCertificates(
                                list
                                    .stream()
                                    .map(c -> new CreateClientCertificate(c.name(), c.startsAt(), c.endsAt(), c.certificate()))
                                    .toList()
                            )
                            .certificateCount(list.size())
                            .build()
                    );
                }
            }
        }

        return settings;
    }

    private void setOAuthSettings(ExecutionContext executionContext, Application application, ApplicationSettings settings) {
        OAuthClientSettings clientSettings = new OAuthClientSettings();
        if (application.getMetadata() != null) {
            try {
                final String registrationPayload = application.getMetadata().get(METADATA_REGISTRATION_PAYLOAD);
                if (registrationPayload != null) {
                    final ClientRegistrationResponse registrationResponse = mapper.readValue(
                        registrationPayload,
                        ClientRegistrationResponse.class
                    );
                    clientSettings.setClientId(registrationResponse.getClientId());
                    clientSettings.setClientSecret(registrationResponse.getClientSecret());
                    clientSettings.setClientUri(registrationResponse.getClientUri());
                    clientSettings.setApplicationType(registrationResponse.getApplicationType());
                    clientSettings.setLogoUri(registrationResponse.getLogoUri());
                    clientSettings.setResponseTypes(registrationResponse.getResponseTypes());
                    clientSettings.setRedirectUris(registrationResponse.getRedirectUris());
                    clientSettings.setGrantTypes(registrationResponse.getGrantTypes());
                }

                final String additionalClientMetadata = application.getMetadata().get(METADATA_ADDITIONAL_CLIENT_METADATA);
                if (additionalClientMetadata != null) {
                    clientSettings.setAdditionalClientMetadata(mapper.readValue(additionalClientMetadata, new TypeReference<>() {}));
                }

                Iterator<ClientRegistrationProviderEntity> clientRegistrationProviderIte = clientRegistrationService
                    .findAll(executionContext)
                    .iterator();
                if (clientRegistrationProviderIte.hasNext()) {
                    clientSettings.setRenewClientSecretSupported(clientRegistrationProviderIte.next().isRenewClientSecretSupport());
                }
            } catch (IOException e) {
                log.error("An error occurred while reading client settings");
            }
        }
        settings.setOauth(clientSettings);
    }

    private static void setAgentSettings(Application application, ApplicationSettings settings) {
        AgentSettings agentSettings = new AgentSettings();
        if (application.getMetadata() != null) {
            agentSettings.setEntityId(application.getMetadata().get(METADATA_AGENT_ENTITY_ID));
            agentSettings.setClientId(application.getMetadata().get(METADATA_CLIENT_ID));
            agentSettings.setIdentityId(application.getMetadata().get(METADATA_AGENT_IDENTITY_ID));
        }
        settings.setAgent(agentSettings);
    }

    private static void setSimpleAppSettings(Application application, ApplicationSettings settings) {
        SimpleApplicationSettings simpleSettings = new SimpleApplicationSettings();
        if (application.getMetadata() != null) {
            if (application.getMetadata().get(METADATA_CLIENT_ID) != null) {
                simpleSettings.setClientId(application.getMetadata().get(METADATA_CLIENT_ID));
            }
            if (application.getMetadata().get(METADATA_TYPE) != null) {
                simpleSettings.setType(application.getMetadata().get(METADATA_TYPE));
            }
        }
        settings.setApp(simpleSettings);
    }

    @Override
    public InlinePictureEntity getPicture(final ExecutionContext executionContext, String applicationId) {
        ApplicationEntity applicationEntity = findById(executionContext, applicationId);
        InlinePictureEntity imageEntity = new InlinePictureEntity();
        if (applicationEntity.getPicture() != null && !applicationEntity.getPicture().isEmpty()) {
            String[] parts = applicationEntity.getPicture().split(";", 2);
            encodeImage(imageEntity, parts, applicationEntity.getPicture());
        }
        return imageEntity;
    }

    @Override
    public InlinePictureEntity getBackground(final ExecutionContext executionContext, String applicationId) {
        ApplicationEntity applicationEntity = findById(executionContext, applicationId);
        InlinePictureEntity imageEntity = new InlinePictureEntity();
        if (applicationEntity.getBackground() != null) {
            String[] parts = applicationEntity.getBackground().split(";", 2);
            encodeImage(imageEntity, parts, applicationEntity.getBackground());
        }
        return imageEntity;
    }

    private static void encodeImage(InlinePictureEntity imageEntity, String[] parts, String applicationEntity) {
        imageEntity.setType(parts[0].split(":")[1]);
        String base64Content = applicationEntity.split(",", 2)[1];
        imageEntity.setContent(DatatypeConverter.parseBase64Binary(base64Content));
    }

    @Override
    public Map<String, Object> findByIdAsMap(String id) throws TechnicalException {
        Application application = applicationRepository.findById(id).orElseThrow(() -> new ApplicationNotFoundException(id));

        ExecutionContext executionContext = new ExecutionContext(environmentService.findById(application.getEnvironmentId()));
        ApplicationEntity applicationEntity = convertAndFillPrimaryOwner(executionContext, application);
        applicationEntity.clearClientSecret();

        Map<String, Object> dataAsMap = mapper.convertValue(applicationEntity, Map.class);
        dataAsMap.remove("picture");
        return dataAsMap;
    }

    public Set<String> searchIds(ExecutionContext executionContext, ApplicationQuery applicationQuery, Sortable sortable) {
        try {
            ApplicationCriteria searchCriteria = buildSearchCriteria(executionContext, applicationQuery);

            if (searchCriteria == null) {
                return Collections.emptySet();
            }

            return applicationRepository.searchIds(searchCriteria, convert(sortable));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find applications for query " + applicationQuery, ex);
        }
    }

    @Override
    public Page<ApplicationListItem> search(
        ExecutionContext executionContext,
        ApplicationQuery applicationQuery,
        Sortable sortable,
        Pageable pageable
    ) {
        try {
            ApplicationCriteria searchCriteria = buildSearchCriteria(executionContext, applicationQuery);

            if (searchCriteria == null) {
                return new Page<>(Collections.emptyList(), 1, 0, 0);
            }

            Page<Application> applications = applicationRepository.search(searchCriteria, convert(pageable), convert(sortable));

            // An archived doesn't have owner
            if (!ApplicationStatus.ARCHIVED.name().equals(applicationQuery.getStatus()) && applicationQuery.includeOwner()) {
                return this.convertToList(executionContext, applications);
            }
            return this.convertToSimpleList(applications);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find applications for query " + applicationQuery, ex);
        }
    }

    ApplicationCriteria buildSearchCriteria(ExecutionContext executionContext, ApplicationQuery applicationQuery) {
        ApplicationCriteria.ApplicationCriteriaBuilder criteriaBuilder = ApplicationCriteria.builder();

        if (executionContext.hasEnvironmentId()) {
            criteriaBuilder.environmentIds(Sets.newHashSet(executionContext.getEnvironmentId()));
        } else {
            final Set<String> environmentIds = environmentService
                .findByOrganization(executionContext.getOrganizationId())
                .stream()
                .map(EnvironmentEntity::getId)
                .collect(toSet());
            criteriaBuilder.environmentIds(environmentIds);
        }

        if (applicationQuery != null) {
            if (applicationQuery.getQuery() != null) {
                criteriaBuilder.query(applicationQuery.getQuery());
            }

            criteriaBuilder.groups(applicationQuery.getGroups());

            if (StringUtils.isNotBlank(applicationQuery.getName())) {
                criteriaBuilder.name(applicationQuery.getName());
            }

            ApplicationStatus applicationStatus = null;
            if (applicationQuery.getStatus() != null && !applicationQuery.getStatus().isBlank()) {
                applicationStatus = ApplicationStatus.valueOf(applicationQuery.getStatus().toUpperCase());
                criteriaBuilder.status(applicationStatus);
            }

            if (applicationQuery.getIds() != null && applicationQuery.getIds().isEmpty()) {
                return null;
            }
            criteriaBuilder.restrictedToIds(applicationQuery.getIds());

            if (StringUtils.isNotBlank(applicationQuery.getUser())) {
                Set<String> userApplicationsIds = findUserApplicationsIds(executionContext, applicationQuery.getUser(), applicationStatus);
                if (userApplicationsIds.isEmpty()) {
                    return null;
                }
                if (CollectionUtils.isNotEmpty(applicationQuery.getIds())) {
                    Set<String> authorizedApps = userApplicationsIds.stream().filter(applicationQuery.getIds()::contains).collect(toSet());
                    if (authorizedApps.isEmpty()) {
                        return null;
                    }
                    criteriaBuilder.restrictedToIds(authorizedApps);
                } else {
                    criteriaBuilder.restrictedToIds(userApplicationsIds);
                }
            }
        }
        return criteriaBuilder.build();
    }

    public Set<String> findUserApplicationsIds(ExecutionContext executionContext, String username, ApplicationStatus status) {
        //find applications where the user is a member
        Set<String> appIds = membershipService.getReferenceIdsByMemberAndReference(
            MembershipMemberType.USER,
            username,
            MembershipReferenceType.APPLICATION
        );

        //find user groups
        List<String> groupIds = membershipService
            .getMembershipsByMemberAndReference(MembershipMemberType.USER, username, MembershipReferenceType.GROUP)
            .stream()
            .filter(m -> m.getRoleId() != null && roleService.findById(m.getRoleId()).getScope().equals(RoleScope.APPLICATION))
            .map(MembershipEntity::getReferenceId)
            .toList();

        if (!groupIds.isEmpty()) {
            ApplicationQuery applicationQueryWithGroupsAndStatus = new ApplicationQuery();
            applicationQueryWithGroupsAndStatus.setGroups(new HashSet<>(groupIds));
            if (status != null) {
                applicationQueryWithGroupsAndStatus.setStatus(status.name());
            }
            appIds.addAll(this.searchIds(executionContext, applicationQueryWithGroupsAndStatus, null));
        }

        return appIds;
    }

    /**
     * An application that already had a client id with the reserved prefix before it was reserved keeps it on edit,
     * and is listed on the integration page instead.
     */
    private void refuseReservedClientIdPrefix(String clientId, String storedClientId) {
        if (MtlsRegistrationPrefix.isReserved(clientId) && !clientId.equals(storedClientId)) {
            throw new ReservedClientIdPrefixException(clientId, MtlsRegistrationPrefix.RESERVED_PREFIX);
        }
    }

    private void checkClientIdIsUniqueForEnv(String clientId, String environmentId) {
        if (applicationRepository.existsMetadataEntryForEnv(METADATA_CLIENT_ID, clientId, environmentId)) {
            throw new ClientIdAlreadyExistsException(clientId);
        }
    }

    private void checkAgentIsFreeForEnv(String agentEntityId, String environmentId) {
        if (applicationRepository.existsMetadataEntryForEnv(METADATA_AGENT_ENTITY_ID, agentEntityId, environmentId)) {
            throw new AgentAlreadyLinkedException(agentEntityId);
        }
    }

    /**
     * The checks above cannot see an application being created or updated concurrently by another node, only the
     * repository can reject it.
     */
    private Application updateApplication(Application application) throws TechnicalException {
        try {
            return applicationRepository.update(application);
        } catch (DuplicateKeyException ex) {
            throw new ClientIdAlreadyExistsException(application.getMetadata().get(METADATA_CLIENT_ID));
        }
    }

    private void checkApiKeyModeUpdate(ExecutionContext executionContext, ApiKeyMode apiKeyMode, Application applicationToUpdate) {
        if (
            applicationToUpdate.getApiKeyMode() != null &&
            !applicationToUpdate.getApiKeyMode().isUpdatable() &&
            !applicationToUpdate.getApiKeyMode().name().equals(apiKeyMode.name())
        ) {
            throw new InvalidApplicationApiKeyModeException(
                String.format(
                    "Can't update application %s API Key mode cause current API Key Mode %s is not updatable",
                    applicationToUpdate.getId(),
                    applicationToUpdate.getApiKeyMode()
                )
            );
        } else if (
            apiKeyMode == ApiKeyMode.SHARED &&
            applicationToUpdate.getApiKeyMode() != io.gravitee.repository.management.model.ApiKeyMode.SHARED &&
            !parameterService.findAsBoolean(executionContext, Key.PLAN_SECURITY_APIKEY_SHARED_ALLOWED, ParameterReferenceType.ENVIRONMENT)
        ) {
            throw new InvalidApplicationApiKeyModeException(
                String.format(
                    "Can't update application %s API Key mode to SHARED cause environment setting is disabled",
                    applicationToUpdate.getId()
                )
            );
        }
    }

    private ApplicationEntity convertAndFillPrimaryOwner(ExecutionContext executionContext, Application application) {
        MembershipEntity primaryOwnerMemberEntity = membershipService.getPrimaryOwner(
            executionContext.getOrganizationId(),
            MembershipReferenceType.APPLICATION,
            application.getId()
        );
        if (primaryOwnerMemberEntity == null) {
            if (!ApplicationStatus.ARCHIVED.equals(application.getStatus())) {
                log.error("The Application {} doesn't have any primary owner.", application.getId());
            }
            return convert(executionContext, application, null, true);
        }

        return convert(executionContext, application, userService.findById(executionContext, primaryOwnerMemberEntity.getMemberId()), true);
    }
}
