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

import static io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService.DEFAULT_CONSOLE_URL;
import static io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService.DEFAULT_PORTAL_URL;
import static io.gravitee.repository.management.model.Audit.AuditProperties.USER;
import static io.gravitee.repository.management.model.User.AuditEvent.PASSWORD_CHANGED;
import static io.gravitee.repository.management.model.User.AuditEvent.PASSWORD_RESET;
import static io.gravitee.repository.management.model.User.AuditEvent.USER_CONNECTED;
import static io.gravitee.repository.management.model.User.AuditEvent.USER_CREATED;
import static io.gravitee.repository.management.model.User.AuditEvent.USER_DELETED;
import static io.gravitee.repository.management.model.User.AuditEvent.USER_UPDATED;
import static io.gravitee.rest.api.model.permissions.RolePermissionAction.UPDATE;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.APPLICATION_INVITATION;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.GROUP_INVITATION;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.RESET_PASSWORD;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.USER_CREATION;
import static io.gravitee.rest.api.service.common.JWTHelper.ACTION.USER_REGISTRATION;
import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER;
import static io.gravitee.rest.api.service.common.JWTHelper.DefaultValues.DEFAULT_JWT_ISSUER;
import static io.gravitee.rest.api.service.impl.PermissionServiceImpl.isOrganizationAdmin;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.GAMMA_REGISTRATION_PATH;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.GAMMA_RESET_PASSWORD_PATH;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.REGISTRATION_PATH;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.RESET_PASSWORD_PATH;
import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isEmpty;
import static org.apache.commons.lang3.StringUtils.isNotBlank;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.ReadContext;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.invitation.exception.InvitationCanceledException;
import io.gravitee.apim.core.user.domain_service.AssignUserDefaultRolesDomainService;
import io.gravitee.apim.core.user.domain_service.UserLimitDomainService;
import io.gravitee.common.data.domain.MetadataPage;
import io.gravitee.common.data.domain.Page;
import io.gravitee.el.TemplateEngine;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.ClusterRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.MembershipRepository;
import io.gravitee.repository.management.api.UserRepository;
import io.gravitee.repository.management.api.search.UserCriteria;
import io.gravitee.repository.management.model.Application;
import io.gravitee.repository.management.model.Group;
import io.gravitee.repository.management.model.Membership;
import io.gravitee.repository.management.model.RegistrationOrigin;
import io.gravitee.repository.management.model.User;
import io.gravitee.repository.management.model.UserStatus;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.GroupEntity;
import io.gravitee.rest.api.model.InlinePictureEntity;
import io.gravitee.rest.api.model.InvitationEntity;
import io.gravitee.rest.api.model.InvitationReferenceType;
import io.gravitee.rest.api.model.MemberEntity;
import io.gravitee.rest.api.model.MembershipEntity;
import io.gravitee.rest.api.model.MembershipMemberType;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.MetadataFormat;
import io.gravitee.rest.api.model.NewApplicationEntity;
import io.gravitee.rest.api.model.NewExternalUserEntity;
import io.gravitee.rest.api.model.NewPreRegisterUserEntity;
import io.gravitee.rest.api.model.NewUserMetadataEntity;
import io.gravitee.rest.api.model.PictureEntity;
import io.gravitee.rest.api.model.RegisterUserEntity;
import io.gravitee.rest.api.model.ResetPasswordUserEntity;
import io.gravitee.rest.api.model.RoleEntity;
import io.gravitee.rest.api.model.UpdateUserEntity;
import io.gravitee.rest.api.model.UpdateUserMetadataEntity;
import io.gravitee.rest.api.model.UrlPictureEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.UserMetadataEntity;
import io.gravitee.rest.api.model.UserRoleEntity;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.application.SimpleApplicationSettings;
import io.gravitee.rest.api.model.audit.AuditEntity;
import io.gravitee.rest.api.model.audit.AuditQuery;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.common.SortableImpl;
import io.gravitee.rest.api.model.configuration.identity.GroupMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.RoleMappingEntity;
import io.gravitee.rest.api.model.configuration.identity.SocialIdentityProviderEntity;
import io.gravitee.rest.api.model.parameters.Key;
import io.gravitee.rest.api.model.parameters.ParameterReferenceType;
import io.gravitee.rest.api.model.permissions.RolePermission;
import io.gravitee.rest.api.model.permissions.RolePermissionAction;
import io.gravitee.rest.api.model.permissions.RoleScope;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EmailService;
import io.gravitee.rest.api.service.EmailValidator;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GenericNotificationConfigService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.InvitationService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.NewsletterService;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.OrganizationService;
import io.gravitee.rest.api.service.ParameterService;
import io.gravitee.rest.api.service.PasswordValidator;
import io.gravitee.rest.api.service.PermissionService;
import io.gravitee.rest.api.service.PortalNotificationConfigService;
import io.gravitee.rest.api.service.PortalNotificationService;
import io.gravitee.rest.api.service.RoleService;
import io.gravitee.rest.api.service.TokenService;
import io.gravitee.rest.api.service.UserAccessGuard;
import io.gravitee.rest.api.service.UserMetadataService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.builder.EmailNotificationBuilder;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.GraviteeContext;
import io.gravitee.rest.api.service.common.JWTHelper;
import io.gravitee.rest.api.service.common.JWTHelper.ACTION;
import io.gravitee.rest.api.service.common.JWTHelper.Claims;
import io.gravitee.rest.api.service.common.JWTHelper.TokenType;
import io.gravitee.rest.api.service.common.ReferenceContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.configuration.identity.IdentityProviderService;
import io.gravitee.rest.api.service.converter.UserConverter;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import io.gravitee.rest.api.service.exceptions.ApplicationNotFoundException;
import io.gravitee.rest.api.service.exceptions.EmailFormatInvalidException;
import io.gravitee.rest.api.service.exceptions.EmailRequiredException;
import io.gravitee.rest.api.service.exceptions.ForbiddenAccessException;
import io.gravitee.rest.api.service.exceptions.GroupNotFoundException;
import io.gravitee.rest.api.service.exceptions.InvalidUserException;
import io.gravitee.rest.api.service.exceptions.PasswordAlreadyResetException;
import io.gravitee.rest.api.service.exceptions.PasswordFormatInvalidException;
import io.gravitee.rest.api.service.exceptions.RoleNotFoundException;
import io.gravitee.rest.api.service.exceptions.ServiceAccountNotManageableException;
import io.gravitee.rest.api.service.exceptions.StillPrimaryOwnerException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.UrlForbiddenException;
import io.gravitee.rest.api.service.exceptions.UserAlreadyFinalizedException;
import io.gravitee.rest.api.service.exceptions.UserNotActiveException;
import io.gravitee.rest.api.service.exceptions.UserNotFoundException;
import io.gravitee.rest.api.service.exceptions.UserNotInternallyManagedException;
import io.gravitee.rest.api.service.exceptions.UserRegistrationPendingApprovalException;
import io.gravitee.rest.api.service.exceptions.UserRegistrationUnavailableException;
import io.gravitee.rest.api.service.exceptions.UserStateConflictException;
import io.gravitee.rest.api.service.impl.search.SearchResult;
import io.gravitee.rest.api.service.impl.search.lucene.transformer.UserDocumentTransformer;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.notification.PortalHook;
import io.gravitee.rest.api.service.sanitizer.UrlSanitizerUtils;
import io.gravitee.rest.api.service.search.SearchEngineService;
import io.gravitee.rest.api.service.search.query.Query;
import io.gravitee.rest.api.service.search.query.QueryBuilder;
import jakarta.xml.bind.DatatypeConverter;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author Azize Elamrani (azize.elamrani at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class UserServiceImpl extends AbstractService implements UserService, InitializingBean {

    /**
     * A default source used for user registration.
     */
    private static final String IDP_SOURCE_GRAVITEE = "gravitee";

    /** The only email link destination a caller may name. Never a URL -- see registerWithTarget. */
    private static final String GAMMA_TARGET = "gamma";
    private static final String TEMPLATE_ENGINE_PROFILE_ATTRIBUTE = "profile";
    private static final String TEMPLATE_ENGINE_ACCESSTOKEN_ATTRIBUTE = "accessToken";
    private static final String TEMPLATE_ENGINE_IDTOKEN_ATTRIBUTE = "idToken";
    private static final ObjectMapper CLAIMS_MAPPER = new ObjectMapper();
    private static final String PORTAL_REGISTRATION_CONFIRMATION_PATH = "/user/registration/confirm";

    @Lazy
    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserAccessGuard userAccessGuard;

    @Autowired
    private ConfigurableEnvironment environment;

    @Autowired
    private EmailService emailService;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private RoleService roleService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private AssignUserDefaultRolesDomainService assignUserDefaultRolesDomainService;

    @Autowired
    private UserLimitDomainService userLimitDomainService;

    @Lazy
    @Autowired
    private MembershipRepository membershipRepository;

    @Lazy
    @Autowired
    private ApplicationRepository applicationRepository;

    @Lazy
    @Autowired
    private ApiProductsRepository apiProductsRepository;

    @Lazy
    @Autowired
    private IntegrationRepository integrationRepository;

    @Lazy
    @Autowired
    private ClusterRepository clusterRepository;

    @Autowired
    private PermissionService permissionService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private NotifierService notifierService;

    @Autowired
    private ParameterService parameterService;

    @Autowired
    private SearchEngineService searchEngineService;

    @Autowired
    private InvitationService invitationService;

    @Autowired
    private PortalNotificationService portalNotificationService;

    @Autowired
    private PortalNotificationConfigService portalNotificationConfigService;

    @Autowired
    private GenericNotificationConfigService genericNotificationConfigService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private OrganizationService organizationService;

    @Autowired
    private NewsletterService newsletterService;

    @Autowired
    private PasswordValidator passwordValidator;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private EnvironmentService environmentService;

    @Autowired
    private IdentityProviderService identityProviderService;

    @Autowired
    private UserMetadataService userMetadataService;

    @Autowired
    private UserConverter userConverter;

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    private DefaultApplicationCreationPolicy defaultApplicationCreationPolicy;

    @Value("${user.anonymize-on-delete.enabled:false}")
    private boolean anonymizeOnDelete;

    private List<String> portalWhitelist;
    private PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Override
    public void afterPropertiesSet() {
        int i = 0;
        portalWhitelist = new ArrayList<>();

        String whitelistUrl;

        while ((whitelistUrl = environment.getProperty("portal.whitelist[" + i + "]")) != null) {
            portalWhitelist.add(whitelistUrl);
            i++;
        }
    }

    /**
     * Registration confirmation and password reset links embed a signed token in the caller-supplied redirect
     * URL. Without an explicit whitelist, that URL is only trusted when it matches the installation's own
     * resolved portal URL; any other URL is dropped (returning {@code null}) so {@link #getTokenRegistrationParams}
     * falls back to its default link instead of exfiltrating the token to an attacker-controlled domain.
     * Only {@link #register} and the caller-facing {@link #resetPassword(ExecutionContext, String, String)}
     * receive an externally-supplied redirect URL; other callers of {@code getTokenRegistrationParams} (gamma
     * reset target, gamma registration target, registration-approval flow) build their target page URL themselves
     * from trusted installation configuration and must not be sanitized here.
     */
    private String sanitizePortalRedirectUrl(ExecutionContext executionContext, String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        String environmentId = executionContext.hasEnvironmentId() ? executionContext.getEnvironmentId() : null;
        List<String> configuredWhitelist = portalWhitelist == null ? List.of() : portalWhitelist;
        List<String> effectiveWhitelist = configuredWhitelist.isEmpty() ? fallbackPortalWhitelist(executionContext) : configuredWhitelist;
        if (effectiveWhitelist.isEmpty()) {
            log.warn(
                "Rejected redirect URL '{}' for environment {}: no 'portal.whitelist' is configured and no portal URL could be resolved for this environment. Falling back to the default link.",
                url,
                environmentId
            );
            return null;
        }
        try {
            UrlSanitizerUtils.checkAllowed(url, effectiveWhitelist, true);
            return url;
        } catch (UrlForbiddenException e) {
            log.warn(
                "Rejected redirect URL '{}' for environment {}: not part of the allowed whitelist {}. Falling back to the default link.",
                url,
                environmentId,
                effectiveWhitelist
            );
            return null;
        }
    }

    private List<String> fallbackPortalWhitelist(ExecutionContext executionContext) {
        if (!executionContext.hasEnvironmentId()) {
            return List.of();
        }
        List<String> portalUrls = installationAccessQueryService.getPortalUrls(executionContext.getEnvironmentId());
        if (portalUrls == null) {
            return List.of();
        }
        return portalUrls
            .stream()
            .filter(portalUrl -> !isEmpty(portalUrl) && !DEFAULT_PORTAL_URL.equals(portalUrl))
            .toList();
    }

    @Override
    public UserEntity connect(ExecutionContext executionContext, String userId) {
        try {
            log.debug("Connection of {}", userId);
            userAccessGuard.assertCanAct(userId);
            Optional<User> checkUser = userRepository.findById(userId);
            if (!checkUser.isPresent()) {
                throw new UserNotFoundException(userId);
            }

            User user = checkUser.get();
            // The access check above may rely on a cached status: refuse a suspension it has not seen yet.
            if (user.getStatus() == UserStatus.SUSPENDED) {
                throw new UserNotActiveException(userId);
            }
            User previousUser = new User(user);

            // First connection: create default application for user & notify
            if (user.getLastConnectionAt() == null && user.getFirstConnectionAt() == null) {
                notifierService.trigger(
                    executionContext,
                    PortalHook.USER_FIRST_LOGIN,
                    new NotificationParamsBuilder().user(convert(user, false)).build()
                );
                user.setFirstConnectionAt(new Date());
                createDefaultApplications(executionContext, userId);
            }
            // Set date fields
            user.setLastConnectionAt(new Date());
            if (user.getFirstConnectionAt() == null) {
                user.setFirstConnectionAt(user.getLastConnectionAt());
            }
            user.setUpdatedAt(user.getLastConnectionAt());

            user.setLoginCount(user.getLoginCount() + 1);

            User updatedUser = userRepository.update(user);
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, userId))
                    .event(USER_CONNECTED)
                    .createdAt(user.getUpdatedAt())
                    .oldValue(previousUser)
                    .newValue(user)
                    .build()
            );

            final UserEntity userEntity = convert(updatedUser, true);
            searchEngineService.index(executionContext, userEntity, false);
            return userEntity;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to connect " + userId, ex);
        }
    }

    private void createDefaultApplications(ExecutionContext executionContext, String userId) {
        if (defaultApplicationCreationPolicy.isLockedByInstallation()) {
            return;
        }
        String organizationId = executionContext.getOrganizationId();
        NewApplicationEntity defaultApp = new NewApplicationEntity();
        defaultApp.setName("Default application");
        defaultApp.setDescription("My default application");

        // To preserve backward compatibility, ensure that we have at least default settings for simple application type
        ApplicationSettings settings = new ApplicationSettings();
        SimpleApplicationSettings simpleAppSettings = new SimpleApplicationSettings();
        settings.setApp(simpleAppSettings);
        defaultApp.setSettings(settings);

        try {
            environmentService
                .findByUser(organizationId, userId)
                .stream()
                .map(env -> new ExecutionContext(organizationId, env.getId()))
                .filter(defaultApplicationCreationPolicy::isEnabledIn)
                .forEach(environmentContext -> {
                    log.debug("Create a default application for {} in environment {}", userId, environmentContext.getEnvironmentId());
                    applicationService.create(environmentContext, defaultApp, userId);
                });
        } catch (IllegalStateException ex) {
            //do not fail to create a user even if we are not able to create its default app
            log.warn("Not able to create default app for user {}", userId);
        }
    }

    @Override
    public UserEntity findById(ExecutionContext executionContext, String id, boolean defaultValue) {
        return GraviteeContext.getCurrentUsers().computeIfAbsent(id, k -> {
            try {
                log.debug("Find user by ID: {}", k);

                Optional<User> optionalUser = userRepository
                    .findById(k)
                    .filter(u -> u.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()));
                if (optionalUser.isPresent()) {
                    return convert(optionalUser.get(), false, userMetadataService.findAllByUserId(k), true);
                }

                if (defaultValue) {
                    UserEntity unknownUser = new UserEntity();
                    unknownUser.setId(k);
                    unknownUser.setFirstname("Unknown user");
                    return unknownUser;
                }

                //should never happen
                throw new UserNotFoundException(k);
            } catch (TechnicalException ex) {
                throw new TechnicalManagementException("An error occurs while trying to find user using its ID " + k, ex);
            }
        });
    }

    @Override
    public List<UserEntity> findByEmail(ExecutionContext executionContext, String email) {
        try {
            log.debug("Find user by Email: {}", email);
            List<User> users = userRepository.findByEmail(email, executionContext.getOrganizationId());
            return users
                .stream()
                .map(user -> convert(user, false))
                .toList();
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find user using its email", ex);
        }
    }

    @Override
    public UserEntity findByIdWithRoles(ExecutionContext executionContext, String userId) {
        log.debug("Find user by ID: {}", userId);
        try {
            return userRepository
                .findById(userId)
                .filter(user -> user.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()))
                .map(user -> convertWithFlags(executionContext, user))
                .orElseThrow(() -> new UserNotFoundException(userId)); // should never happen
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find user using its ID " + userId, ex);
        }
    }

    @Override
    public UserEntity findBySource(String organizationId, String source, String sourceId, boolean loadRoles) {
        try {
            log.debug("Find user by source[{}] user[{}]", source, sourceId);

            return userRepository
                .findBySource(source, sourceId, organizationId)
                .map(user -> convert(user, loadRoles, emptyList(), false))
                .orElseThrow(() -> new UserNotFoundException(sourceId));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find user using source " + source + ':' + sourceId, ex);
        }
    }

    @Override
    public Set<UserEntity> findByIds(ExecutionContext executionContext, Collection<String> ids) {
        return this.findByIds(executionContext, ids, true);
    }

    @Override
    public Set<UserEntity> findByIds(ExecutionContext executionContext, Collection<String> ids, boolean withUserMetadata) {
        try {
            log.debug("Find users by ID: {}", ids);

            Set<User> users = userRepository.findByIds(ids);

            if (!users.isEmpty()) {
                return users
                    .stream()
                    .map(u -> this.convert(u, false, withUserMetadata ? userMetadataService.findAllByUserId(u.getId()) : emptyList(), true))
                    .collect(Collectors.toCollection(LinkedHashSet::new));
            }

            Optional<String> idsAsString = ids.stream().reduce((a, b) -> a + '/' + b);
            if (idsAsString.isPresent()) {
                throw new UserNotFoundException(idsAsString.get());
            } else {
                throw new UserNotFoundException("?");
            }
        } catch (TechnicalException ex) {
            Optional<String> idsAsString = ids.stream().reduce((a, b) -> a + '/' + b);
            throw new TechnicalManagementException("An error occurs while trying to find users using their ID " + idsAsString, ex);
        }
    }

    private void checkUserRegistrationEnabled(ExecutionContext executionContext) {
        boolean userCreationEnabled;
        ReferenceContext currentContext = executionContext.getReferenceContext();
        if (currentContext.getReferenceType().equals(ReferenceContext.Type.ORGANIZATION)) {
            userCreationEnabled = parameterService.findAsBoolean(
                executionContext,
                Key.CONSOLE_USERCREATION_ENABLED,
                currentContext.getReferenceId(),
                ParameterReferenceType.ORGANIZATION
            );
        } else {
            userCreationEnabled = parameterService.findAsBoolean(
                executionContext,
                Key.PORTAL_USERCREATION_ENABLED,
                currentContext.getReferenceId(),
                ParameterReferenceType.ENVIRONMENT
            );
        }

        if (!userCreationEnabled) {
            throw new UserRegistrationUnavailableException();
        }
    }

    /**
     * Allows to complete the creation of a user which is pre-created.
     *
     * @param executionContext
     * @param registerUserEntity a valid token and a password
     * @return the user
     */
    @Override
    public UserEntity finalizeRegistration(ExecutionContext executionContext, final RegisterUserEntity registerUserEntity) {
        try {
            DecodedJWT jwt = getDecodedJWT(registerUserEntity.getToken());

            final String action = jwt.getClaim(Claims.ACTION).asString();
            JWTHelper.checkRegistrationAction(action);
            final boolean invitationAction = GROUP_INVITATION.name().equals(action) || APPLICATION_INVITATION.name().equals(action);

            // Only an invitation may finalize a user who does not exist yet: every other token names the pending user.
            if (jwt.getSubject() == null) {
                if (!invitationAction) {
                    throw new UserStateConflictException("Registration token does not reference any user");
                }
                if (isBlank(jwt.getClaim(Claims.EMAIL).asString())) {
                    throw new UserStateConflictException("Invitation token does not reference any email");
                }
            }

            List<PendingInvitation> pendingInvitations = List.of();
            if (USER_REGISTRATION.name().equals(action)) {
                checkUserRegistrationEnabled(executionContext);
            } else if (invitationAction) {
                // check invitations
                final String email = jwt.getClaim(Claims.EMAIL).asString();
                final List<InvitationEntity> invitations = invitationService.findAll();
                final List<InvitationEntity> userInvitations = invitations
                    .stream()
                    .filter(invitation -> invitation.getEmail().equals(email))
                    .collect(toList());
                if (userInvitations.isEmpty()) {
                    throw new InvitationCanceledException(email);
                }
                // Resolved before the user is created, so an invitation that cannot be accepted leaves nothing behind.
                pendingInvitations = resolveInvitations(executionContext, userInvitations);
            }

            // check password here to avoid user creation if password is invalid
            if (registerUserEntity.getPassword() != null) {
                if (!passwordValidator.validate(registerUserEntity.getPassword())) {
                    throw new PasswordFormatInvalidException();
                }
            }

            final Object subject = jwt.getSubject();
            User user;
            if (subject == null) {
                final NewExternalUserEntity externalUser = new NewExternalUserEntity();
                final String email = jwt.getClaim(Claims.EMAIL).asString();
                externalUser.setSource(IDP_SOURCE_GRAVITEE);
                externalUser.setSourceId(email);
                externalUser.setFirstname(registerUserEntity.getFirstname());
                externalUser.setLastname(registerUserEntity.getLastname());
                externalUser.setEmail(email);
                // An administrator invited this email: the invitation stands for the registration approval, so the user is active.
                user = userConverter.toUser(create(executionContext, externalUser, true));
                user.setOrganizationId(executionContext.getOrganizationId());
            } else {
                final String username = subject.toString();
                log.debug("Create an internal user {}", username);
                user = userRepository.findById(username).orElseThrow(() -> new UserNotFoundException(username));
                if (StringUtils.isNotBlank(user.getPassword())) {
                    throw new UserAlreadyFinalizedException(executionContext.getOrganizationId());
                }
                if (UserStatus.PENDING == user.getStatus()) {
                    throw new UserRegistrationPendingApprovalException(username);
                }
                if (
                    UserStatus.REJECTED == user.getStatus() ||
                    UserStatus.ARCHIVED == user.getStatus() ||
                    UserStatus.SUSPENDED == user.getStatus()
                ) {
                    throw new UserStateConflictException("Registration of user " + username + " cannot be finalized anymore");
                }
                if (isServiceAccount(user)) {
                    throw new ServiceAccountNotManageableException(username);
                }
            }

            for (PendingInvitation pendingInvitation : pendingInvitations) {
                acceptInvitation(executionContext, pendingInvitation, user.getId());
            }

            // Set date fields
            user.setUpdatedAt(new Date());

            // Encrypt password if internal user
            encryptPassword(user, registerUserEntity.getPassword());

            user = userRepository.update(user);
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(USER_CREATED)
                    .createdAt(user.getUpdatedAt())
                    .oldValue(null)
                    .newValue(user)
                    .build()
            );

            // Do not send back the password
            user.setPassword(null);

            final UserEntity userEntity = convert(user, true);
            searchEngineService.index(executionContext, userEntity, false);
            notifierService.trigger(executionContext, PortalHook.USER_REGISTERED, Map.of("user", userEntity));
            return userEntity;
        } catch (AbstractManagementException | ValidationDomainException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new TechnicalManagementException(ex.getMessage(), ex);
        }
    }

    /**
     * @param applicationContext for an application invitation, the context of the application's environment, which the
     *     organization-level registration endpoint does not carry; {@code null} for any other invitation
     */
    private record PendingInvitation(InvitationEntity invitation, ExecutionContext applicationContext) {}

    private List<PendingInvitation> resolveInvitations(ExecutionContext executionContext, List<InvitationEntity> invitations)
        throws TechnicalException {
        final List<PendingInvitation> pendingInvitations = new ArrayList<>();
        for (InvitationEntity invitation : invitations) {
            if (invitation.getReferenceType() == InvitationReferenceType.APPLICATION) {
                final Application application = applicationRepository
                    .findById(invitation.getReferenceId())
                    .orElseThrow(() -> new ApplicationNotFoundException(invitation.getReferenceId()));
                roleService
                    .findByScopeAndName(RoleScope.APPLICATION, invitation.getApplicationRole(), executionContext.getOrganizationId())
                    .orElseThrow(() -> new RoleNotFoundException(RoleScope.APPLICATION, invitation.getApplicationRole()));
                pendingInvitations.add(
                    new PendingInvitation(
                        invitation,
                        new ExecutionContext(executionContext.getOrganizationId(), application.getEnvironmentId())
                    )
                );
            } else {
                pendingInvitations.add(new PendingInvitation(invitation, null));
            }
        }
        return pendingInvitations;
    }

    private void acceptInvitation(ExecutionContext executionContext, PendingInvitation pendingInvitation, String userId) {
        final InvitationEntity invitation = pendingInvitation.invitation();
        if (invitation.getReferenceType() == InvitationReferenceType.APPLICATION) {
            membershipService.addRoleToMemberOnReference(
                pendingInvitation.applicationContext(),
                new MembershipService.MembershipReference(MembershipReferenceType.APPLICATION, invitation.getReferenceId()),
                new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                new MembershipService.MembershipRole(RoleScope.APPLICATION, invitation.getApplicationRole())
            );
        } else {
            invitationService.addMember(
                executionContext,
                invitation.getReferenceType().name(),
                invitation.getReferenceId(),
                userId,
                invitation.getApiRole(),
                invitation.getApplicationRole()
            );
        }
        invitationService.delete(invitation.getId(), invitation.getReferenceId());
    }

    @Override
    public UserEntity finalizeResetPassword(ExecutionContext executionContext, ResetPasswordUserEntity registerUserEntity) {
        try {
            DecodedJWT jwt = getDecodedJWT(registerUserEntity.getToken());

            final String action = jwt.getClaim(Claims.ACTION).asString();
            if (!RESET_PASSWORD.name().equals(action)) {
                throw new UserStateConflictException("Invalid action on reset password resource");
            }

            final Object subject = jwt.getSubject();
            User user;
            if (subject == null) {
                throw new UserNotFoundException("Subject missing from JWT token");
            } else {
                final String username = subject.toString();
                log.debug("Find user {} to update password", username);
                user = userRepository
                    .findById(username)
                    .filter(u -> u.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()))
                    .orElseThrow(() -> new UserNotFoundException(username));
            }
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new UserNotActiveException(user.getId());
            }

            // Set date fields
            user.setUpdatedAt(new Date());

            // Encrypt password if internal user
            encryptPassword(user, registerUserEntity.getPassword());

            user = userRepository.update(user);

            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(PASSWORD_CHANGED)
                    .createdAt(user.getUpdatedAt())
                    .oldValue(null)
                    .newValue(null)
                    .build()
            );

            // Do not send back the password
            user.setPassword(null);

            return convert(user, true);
        } catch (AbstractManagementException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new TechnicalManagementException(ex.getMessage(), ex);
        }
    }

    private long countPrimaryOwnerships(
        ExecutionContext executionContext,
        String userId,
        RoleScope scope,
        MembershipReferenceType referenceType
    ) {
        return countPrimaryOwnerships(
            roleService.findPrimaryOwnerRoleByOrganization(executionContext.getOrganizationId(), scope),
            userId,
            referenceType
        );
    }

    private long countPrimaryOwnerships(RoleEntity primaryOwnerRole, String userId, MembershipReferenceType referenceType) {
        if (primaryOwnerRole == null) {
            return 0;
        }
        return membershipService
            .getMembershipsByMemberAndReferenceAndRole(MembershipMemberType.USER, userId, referenceType, primaryOwnerRole.getId())
            .stream()
            .filter(membership -> referenceExists(referenceType, membership.getReferenceId()))
            .count();
    }

    /**
     * Deleting an API product, an integration or a cluster can leave its primary owner membership behind: a resource that no longer
     * exists must not block the deletion of its former owner.
     */
    private boolean referenceExists(MembershipReferenceType referenceType, String referenceId) {
        try {
            return switch (referenceType) {
                case API_PRODUCT -> apiProductsRepository.findById(referenceId).isPresent();
                case INTEGRATION -> integrationRepository.findByIntegrationId(referenceId).isPresent();
                case CLUSTER -> clusterRepository.findById(referenceId).isPresent();
                default -> true;
            };
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find the " + referenceType + " " + referenceId, ex);
        }
    }

    private void encryptPassword(User user, String password) {
        if (password != null) {
            if (passwordValidator.validate(password)) {
                user.setPassword(passwordEncoder.encode(password));
            } else {
                throw new PasswordFormatInvalidException();
            }
        }
    }

    private DecodedJWT getDecodedJWT(String token) {
        final String jwtSecret = environment.getProperty("jwt.secret");
        if (jwtSecret == null || jwtSecret.isEmpty()) {
            throw new IllegalStateException("JWT secret is mandatory");
        }

        Algorithm algorithm = Algorithm.HMAC256(jwtSecret);
        JWTVerifier verifier = JWT.require(algorithm)
            .withIssuer(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER))
            .withClaim(Claims.TOKEN_TYPE, TokenType.USER_ACTION)
            .build();

        return verifier.verify(token);
    }

    @Override
    public PictureEntity getPicture(ExecutionContext executionContext, String id) {
        UserEntity user = findById(executionContext, id);

        if (user.getPicture() != null) {
            String picture = user.getPicture();

            if (picture.matches("^(http|https)://.*$")) {
                return new UrlPictureEntity(picture);
            } else {
                try {
                    InlinePictureEntity imageEntity = new InlinePictureEntity();
                    String[] parts = picture.split(";", 2);
                    imageEntity.setType(parts[0].split(":")[1]);
                    String base64Content = picture.split(",", 2)[1];
                    imageEntity.setContent(DatatypeConverter.parseBase64Binary(base64Content));
                    return imageEntity;
                } catch (Exception ex) {
                    log.warn("Unable to get user picture for id[{}]", id);
                }
            }
        }

        // Return empty image
        InlinePictureEntity imageEntity = new InlinePictureEntity();
        imageEntity.setType("image/png");
        return imageEntity;
    }

    /**
     * Allows to create a user.
     *
     * @param executionContext
     * @param newExternalUserEntity
     * @return
     */
    @Override
    public UserEntity create(ExecutionContext executionContext, NewExternalUserEntity newExternalUserEntity, boolean addDefaultRole) {
        return create(executionContext, newExternalUserEntity, addDefaultRole, true, null);
    }

    /**
     * @param registrationOrigin the product the user signed themselves up on, or {@code null} when they did not --
     *     an administrator created them. Recorded because the activation email of a registration awaiting approval
     *     is built by a later request, which has no other way of knowing which front door to send them back to.
     */
    private UserEntity create(
        ExecutionContext executionContext,
        NewExternalUserEntity newExternalUserEntity,
        boolean addDefaultRole,
        boolean autoRegistrationEnabled,
        RegistrationOrigin registrationOrigin
    ) {
        try {
            String organizationId = executionContext.getOrganizationId();

            // First we check that organization exist
            this.organizationService.findById(organizationId);

            log.debug("Create an external user {}", newExternalUserEntity);
            Optional<User> checkUser = userRepository.findBySource(
                newExternalUserEntity.getSource(),
                newExternalUserEntity.getSourceId(),
                organizationId
            );

            if (checkUser.isPresent()) {
                throw InvalidUserException.cannotBeCreated(
                    newExternalUserEntity.getSource(),
                    newExternalUserEntity.getSourceId(),
                    organizationId
                );
            }

            var serviceAccount = newExternalUserEntity instanceof NewPreRegisterUserEntity preRegistered && preRegistered.isService();
            if (UserLimitDomainService.countsAsPerson(newExternalUserEntity.getSource(), serviceAccount)) {
                userLimitDomainService.ensureCanCreate(organizationId);
            }

            User user = userConverter.toUser(newExternalUserEntity);
            user.setId(UuidString.generateRandom());
            user.setOrganizationId(organizationId);
            user.setStatus(autoRegistrationEnabled ? UserStatus.ACTIVE : UserStatus.PENDING);
            user.setRegistrationOrigin(registrationOrigin);
            user.setIsServiceAccount(false);
            if (newExternalUserEntity instanceof NewPreRegisterUserEntity preRegisterUser) {
                user.setIsServiceAccount(preRegisterUser.isService());
            }

            // Set date fields
            user.setCreatedAt(new Date());
            user.setUpdatedAt(user.getCreatedAt());

            User createdUser = userRepository.create(user);
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(USER_CREATED)
                    .createdAt(user.getCreatedAt())
                    .oldValue(null)
                    .newValue(user)
                    .build()
            );

            List<UserMetadataEntity> metadata = new ArrayList<>();
            if (newExternalUserEntity.getCustomFields() != null) {
                for (Map.Entry<String, Object> entry : newExternalUserEntity.getCustomFields().entrySet()) {
                    NewUserMetadataEntity metadataEntity = new NewUserMetadataEntity();
                    metadataEntity.setName(entry.getKey());
                    metadataEntity.setUserId(createdUser.getId());
                    metadataEntity.setFormat(MetadataFormat.STRING);
                    metadataEntity.setValue(String.valueOf(entry.getValue()));
                    metadata.add(userMetadataService.create(executionContext, metadataEntity));
                }
            }

            if (addDefaultRole) {
                addDefaultMembership(executionContext, createdUser);
            }

            final UserEntity userEntity = convert(createdUser, true, metadata, true);
            searchEngineService.index(executionContext, userEntity, false);
            return userEntity;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to create an external user" + newExternalUserEntity, ex);
        }
    }

    private void addDefaultMembership(ExecutionContext executionContext, User user) {
        assignUserDefaultRolesDomainService.assignDefaultRoles(executionContext, user.getId());
    }

    @Override
    public UserEntity register(
        ExecutionContext executionContext,
        final NewExternalUserEntity newExternalUserEntity,
        final String confirmationPageUrl
    ) {
        return doRegister(
            executionContext,
            newExternalUserEntity,
            () -> sanitizePortalRedirectUrl(executionContext, confirmationPageUrl),
            RegistrationOrigin.PORTAL
        );
    }

    @Override
    public UserEntity registerWithTarget(
        ExecutionContext executionContext,
        final NewExternalUserEntity newExternalUserEntity,
        final String registrationTarget
    ) {
        if (registrationTarget == null || registrationTarget.isBlank()) {
            return doRegister(executionContext, newExternalUserEntity, () -> null, RegistrationOrigin.CONSOLE);
        }

        if (GAMMA_TARGET.equalsIgnoreCase(registrationTarget.trim())) {
            // Built from installation configuration rather than from the caller, so it deliberately does
            // not pass through sanitizePortalRedirectUrl: that whitelist exists for caller-supplied portal
            // URLs and would drop a trusted one built here.
            return doRegister(
                executionContext,
                newExternalUserEntity,
                () -> buildGammaRegistrationPageUrl(executionContext.getOrganizationId()),
                RegistrationOrigin.GAMMA
            );
        }

        throw new ValidationDomainException("Unsupported registration target: " + registrationTarget);
    }

    /**
     * @param confirmationPageUrl resolved only once registration is known to be enabled, and trusted by
     *     then -- either sanitised from a caller or built here from installation configuration. It is a
     *     supplier so a request rejected for a disabled registration does no whitelist lookup and no
     *     installation lookup on its way out.
     */
    private UserEntity doRegister(
        ExecutionContext executionContext,
        final NewExternalUserEntity newExternalUserEntity,
        final Supplier<String> confirmationPageUrl,
        final RegistrationOrigin registrationOrigin
    ) {
        final ReferenceContext currentContext = executionContext.getReferenceContext();

        checkUserRegistrationEnabled(executionContext);
        boolean autoRegistrationEnabled = isAutoRegistrationEnabled(executionContext, currentContext);

        return createAndSendEmail(
            executionContext,
            newExternalUserEntity,
            USER_REGISTRATION,
            confirmationPageUrl.get(),
            autoRegistrationEnabled,
            false,
            registrationOrigin
        );
    }

    private boolean isAutoRegistrationEnabled(ExecutionContext executionContext, ReferenceContext currentContext) {
        if (currentContext.getReferenceType().equals(ReferenceContext.Type.ORGANIZATION)) {
            return parameterService.findAsBoolean(
                executionContext,
                Key.CONSOLE_USERCREATION_AUTOMATICVALIDATION_ENABLED,
                currentContext.getReferenceId(),
                ParameterReferenceType.ORGANIZATION
            );
        }
        return parameterService.findAsBoolean(
            executionContext,
            Key.PORTAL_USERCREATION_AUTOMATICVALIDATION_ENABLED,
            currentContext.getReferenceId(),
            ParameterReferenceType.ENVIRONMENT
        );
    }

    @Override
    public UserEntity create(ExecutionContext executionContext, final NewPreRegisterUserEntity newPreRegisterUserEntity) {
        return createAndSendEmail(
            executionContext,
            newPreRegisterUserEntity,
            USER_CREATION,
            null,
            true,
            newPreRegisterUserEntity.isService(),
            null
        );
    }

    private boolean isServiceAccount(User user) {
        // isServiceAccount is authoritative; a sourceId comparison was a heuristic for records predating the
        // flag and incorrectly excludes a service account created with an explicit sourceId that differs
        // from both email and lastname (e.g. sourceId "sa-billing" with email "ops@acme.com").
        return IDP_SOURCE_GRAVITEE.equals(user.getSource()) && Boolean.TRUE.equals(user.getIsServiceAccount());
    }

    /**
     * Allows to create an user and send an email notification to finalize its creation.
     */
    private UserEntity createAndSendEmail(
        ExecutionContext executionContext,
        final NewExternalUserEntity newExternalUserEntity,
        final ACTION action,
        final String confirmationPageUrl,
        final boolean autoRegistrationEnabled,
        final boolean isServiceUser,
        final RegistrationOrigin registrationOrigin
    ) {
        if (
            (!isServiceUser || StringUtils.isNotEmpty(newExternalUserEntity.getEmail())) &&
            !EmailValidator.isValid(newExternalUserEntity.getEmail())
        ) {
            throw new EmailFormatInvalidException(newExternalUserEntity.getEmail());
        }

        String organizationId = executionContext.getOrganizationId();

        if (isBlank(newExternalUserEntity.getSource())) {
            newExternalUserEntity.setSource(IDP_SOURCE_GRAVITEE);
        } else if (!IDP_SOURCE_GRAVITEE.equals(newExternalUserEntity.getSource())) {
            identityProviderService.findById(newExternalUserEntity.getSource());
        }

        if (isServiceUser && isBlank(newExternalUserEntity.getFirstname())) {
            newExternalUserEntity.setFirstname(null);
        }

        final String resolvedSourceId;
        if (isBlank(newExternalUserEntity.getSourceId())) {
            if (isServiceUser && isNotBlank(newExternalUserEntity.getLastname())) {
                resolvedSourceId = newExternalUserEntity.getLastname();
            } else {
                resolvedSourceId = newExternalUserEntity.getEmail();
            }
        } else {
            resolvedSourceId = newExternalUserEntity.getSourceId();
        }
        final String trimmedSourceId = StringUtils.trim(resolvedSourceId);
        if (isBlank(trimmedSourceId)) {
            throw new InvalidUserException(
                "a service account requires a sourceId, lastname or email to derive a unique identifier",
                newExternalUserEntity.getSource(),
                null,
                organizationId
            );
        }
        newExternalUserEntity.setSourceId(trimmedSourceId);

        final Optional<User> optionalUser;
        try {
            optionalUser = userRepository.findBySource(
                newExternalUserEntity.getSource(),
                newExternalUserEntity.getSourceId(),
                organizationId
            );
            if (optionalUser.isPresent()) {
                throw InvalidUserException.cannotBeCreated(
                    newExternalUserEntity.getSource(),
                    newExternalUserEntity.getSourceId(),
                    organizationId
                );
            }
        } catch (final TechnicalException e) {
            throw new TechnicalManagementException(e.getMessage(), e);
        }

        final UserEntity userEntity = create(executionContext, newExternalUserEntity, true, autoRegistrationEnabled, registrationOrigin);

        if (userEntity == null) {
            throw new TechnicalManagementException("An error occurs while trying to create user");
        }

        if (!isServiceUser) {
            if (IDP_SOURCE_GRAVITEE.equals(newExternalUserEntity.getSource())) {
                final Map<String, Object> params = getTokenRegistrationParams(
                    executionContext,
                    userEntity,
                    REGISTRATION_PATH,
                    action,
                    confirmationPageUrl
                );
                if (autoRegistrationEnabled) {
                    sendRegistrationEmail(executionContext, userEntity, action, params);
                    notifierService.trigger(
                        executionContext,
                        ACTION.USER_REGISTRATION.equals(action) ? PortalHook.USER_REGISTERED : PortalHook.USER_CREATED,
                        params
                    );
                } else {
                    notifierService.trigger(executionContext, PortalHook.USER_REGISTRATION_REQUEST, params);
                }
            }
        }

        if (!isServiceUser && newExternalUserEntity.getNewsletter() != null && newExternalUserEntity.getNewsletter()) {
            newsletterService.subscribe(newExternalUserEntity.getEmail());
        }

        return userEntity;
    }

    private void sendRegistrationEmail(
        ExecutionContext executionContext,
        final UserEntity userEntity,
        final ACTION action,
        final Map<String, Object> params
    ) {
        emailService.sendAsyncEmailNotification(
            executionContext,
            new EmailNotificationBuilder()
                .to(userEntity.getEmail())
                .template(EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_USER_REGISTRATION)
                .params(params)
                .param("registrationAction", USER_REGISTRATION.equals(action) ? "registration" : "creation")
                .build()
        );
    }

    private String registrationEnvironmentId(ExecutionContext executionContext, String userId) {
        // The approval request is organization scoped, but the user got a membership on the environment they registered on.
        Set<String> environmentIds = membershipService.getReferenceIdsByMemberAndReference(
            MembershipMemberType.USER,
            userId,
            MembershipReferenceType.ENVIRONMENT
        );
        if (environmentIds != null && environmentIds.size() == 1) {
            return environmentIds.iterator().next();
        }
        return executionContext.hasEnvironmentId() ? executionContext.getEnvironmentId() : GraviteeContext.getDefaultEnvironment();
    }

    private String portalRegistrationConfirmationUrl(ExecutionContext executionContext, String userId) {
        // The URL given at registration time is not kept, so the confirmation page is rebuilt from the environment.
        final String environmentId = registrationEnvironmentId(executionContext, userId);
        String portalUrl = installationAccessQueryService.getPortalUrl(environmentId);
        // Registrations can also be requested from the console, and the 'Portal URL' may not be configured for this
        // environment: without an explicit one, the email falls back to the console registration link.
        if (isEmpty(portalUrl) || DEFAULT_PORTAL_URL.equals(portalUrl)) {
            log.warn(
                "No 'Portal URL' configured for environment {}, the registration email will link to the console. You may want to change this default configuration in the Settings.",
                environmentId
            );
            return null;
        }
        if (portalUrl.endsWith("/")) {
            portalUrl = portalUrl.substring(0, portalUrl.length() - 1);
        }
        return portalUrl + PORTAL_REGISTRATION_CONFIRMATION_PATH;
    }

    /**
     * The page the activation link opens once a registration is approved, chosen by the front door the user signed
     * up on. Only the origin can answer this: the approval is a separate request from the sign-up, and configuration
     * describes the organization where the question is about the person.
     *
     * @return {@code null} for the classic console, whose link {@link #getTokenRegistrationParams} builds itself.
     */
    private String registrationConfirmationUrl(ExecutionContext executionContext, User user) {
        final RegistrationOrigin origin = user.getRegistrationOrigin();
        if (RegistrationOrigin.GAMMA == origin) {
            return buildGammaRegistrationPageUrl(executionContext.getOrganizationId());
        }
        if (RegistrationOrigin.CONSOLE == origin) {
            return null;
        }
        // PORTAL, and null for accounts that registered before the origin was recorded: both resolve the portal of
        // the environment, which is what every approval did before there was an origin to read.
        return portalRegistrationConfirmationUrl(executionContext, user.getId());
    }

    private User findUserToProcess(String userId) {
        try {
            return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find user using its ID " + userId, ex);
        }
    }

    @Override
    public UserEntity processRegistration(ExecutionContext executionContext, String userId, boolean accepted) {
        UserEntity userToProcess = findById(executionContext, userId);
        final User user = findUserToProcess(userId);
        if (user.getStatus() != UserStatus.PENDING) {
            throw new UserStateConflictException("Only a pending registration can be processed");
        }
        // An accepted user still having to choose a password gets the registration email instead: telling them they can
        // sign in would be misleading, and the registration email is the one carrying the activation link.
        final boolean registrationEmailToSend = accepted && !userToProcess.isHasPassword();
        // Resolved before the status changes, so an unresolvable destination leaves the user PENDING and re-approvable.
        // Resolving afterwards would leave them ACTIVE with no activation link and no way to reissue one.
        final String confirmationPageUrl = registrationEmailToSend ? registrationConfirmationUrl(executionContext, user) : null;

        UserEntity processedUser = this.changeUserStatus(user, accepted ? UserStatus.ACTIVE : UserStatus.REJECTED);
        final Map<String, Object> params = new NotificationParamsBuilder().user(processedUser).build();
        if (!registrationEmailToSend) {
            emailService.sendAsyncEmailNotification(
                executionContext,
                new EmailNotificationBuilder()
                    .to(userToProcess.getEmail())
                    .template(EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_USER_REGISTRATION_REQUEST_PROCESSED)
                    .params(params)
                    .param("registrationStatus", accepted ? "accepted" : "rejected")
                    .build()
            );
        }
        auditService.createAuditLog(
            executionContext,
            AuditService.AuditLogData.builder()
                .properties(Collections.singletonMap(USER, processedUser.getId()))
                .event(accepted ? User.AuditEvent.USER_CONFIRMED : User.AuditEvent.USER_REJECTED)
                .createdAt(processedUser.getUpdatedAt())
                .oldValue(userToProcess)
                .newValue(processedUser)
                .build()
        );

        if (registrationEmailToSend) {
            sendRegistrationEmail(
                executionContext,
                processedUser,
                USER_REGISTRATION,
                getTokenRegistrationParams(executionContext, processedUser, REGISTRATION_PATH, USER_REGISTRATION, confirmationPageUrl)
            );
        }

        return processedUser;
    }

    private UserEntity changeUserStatus(User user, UserStatus newStatus) {
        try {
            user.setStatus(newStatus);
            user.setUpdatedAt(new Date());
            if (newStatus == UserStatus.REJECTED) {
                //so a new registration can be requested with the same email
                user.setSourceId(newStatus.name().toLowerCase() + "-" + user.getSourceId());
            }
            final User updatedUser = this.userRepository.update(user);
            if (updatedUser == null) {
                throw new TechnicalManagementException("An error occurs while trying to update user");
            }
            userAccessGuard.invalidate(updatedUser.getOrganizationId(), updatedUser.getId());
            return convert(updatedUser, true);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to create an external user" + user.getId(), ex);
        }
    }

    @Override
    public Map<String, Object> getTokenRegistrationParams(
        ExecutionContext executionContext,
        final UserEntity userEntity,
        final String managementUri,
        final ACTION action
    ) {
        return getTokenRegistrationParams(executionContext, userEntity, managementUri, action, null);
    }

    @Override
    public Map<String, Object> getTokenRegistrationParams(
        ExecutionContext executionContext,
        final UserEntity userEntity,
        final String managementUri,
        final ACTION action,
        final String targetPageUrl
    ) {
        // generate a JWT to store user's information and for security purpose
        final String jwtSecret = environment.getProperty("jwt.secret");
        if (jwtSecret == null || jwtSecret.isEmpty()) {
            throw new IllegalStateException("JWT secret is mandatory");
        }

        Algorithm algorithm = Algorithm.HMAC256(environment.getProperty("jwt.secret"));

        Date issueAt = new Date();
        Instant expireAt = issueAt
            .toInstant()
            .plus(
                Duration.ofSeconds(
                    environment.getProperty("user.creation.token.expire-after", Integer.class, DEFAULT_JWT_EMAIL_REGISTRATION_EXPIRE_AFTER)
                )
            );

        final String token = JWT.create()
            .withIssuer(environment.getProperty("jwt.issuer", DEFAULT_JWT_ISSUER))
            .withIssuedAt(issueAt)
            .withExpiresAt(Date.from(expireAt))
            .withSubject(userEntity.getId())
            .withClaim(Claims.EMAIL, userEntity.getEmail())
            .withClaim(Claims.FIRSTNAME, userEntity.getFirstname())
            .withClaim(Claims.LASTNAME, userEntity.getLastname())
            .withClaim(Claims.ACTION, action.name())
            .withClaim(Claims.TOKEN_TYPE, TokenType.USER_ACTION)
            .sign(algorithm);

        String userURL = "";
        String managementURL = installationAccessQueryService.getConsoleUrl(executionContext.getOrganizationId());
        if (!StringUtils.isEmpty(managementURL)) {
            if (managementURL.endsWith("/")) {
                managementURL = managementURL.substring(0, managementURL.length() - 1);
            }
            userURL = managementURL + "/#!/_organization/users/" + userEntity.getId();
        }

        String registrationUrl = "";
        if (targetPageUrl != null && !targetPageUrl.isEmpty()) {
            registrationUrl += targetPageUrl;
            if (!targetPageUrl.endsWith("/")) {
                registrationUrl += "/";
            }
            registrationUrl += token;
        } else if (!StringUtils.isEmpty(managementURL) && !DEFAULT_CONSOLE_URL.equals(managementURL)) {
            registrationUrl = managementURL + managementUri + token;
        } else {
            // This value is used as a fallback when no Management URL has been configured by the platform admin.
            registrationUrl = DEFAULT_CONSOLE_URL + managementUri + token;
            log.warn(
                "An email will be sent with a default '" +
                    managementUri.substring(4, managementUri.indexOf('/', 4)) +
                    "' link. You may want to change this default configuration of the 'Management URL' in the Settings."
            );
        }

        // send a confirm email with the token
        return new NotificationParamsBuilder().user(userEntity).token(token).registrationUrl(registrationUrl).userUrl(userURL).build();
    }

    @Override
    public UserEntity update(ExecutionContext executionContext, String id, UpdateUserEntity updateUserEntity) {
        return this.update(executionContext, id, updateUserEntity, updateUserEntity.getEmail());
    }

    @Override
    public UserEntity update(ExecutionContext executionContext, String id, UpdateUserEntity updateUserEntity, String newsletterEmail) {
        try {
            log.debug("Updating {}", updateUserEntity);
            Optional<User> checkUser = userRepository.findById(id);
            if (!checkUser.isPresent()) {
                throw new UserNotFoundException(id);
            }

            User user = checkUser.get();
            User previousUser = new User(user);

            // Set date fields
            user.setUpdatedAt(new Date());

            // Set variant fields
            final String picture = updateUserEntity.getPicture();
            if (picture != null) {
                // An empty picture is an explicit request to remove it ("Use default").
                user.setPicture(picture.isEmpty() ? null : picture);
            }

            if (updateUserEntity.getFirstname() != null) {
                user.setFirstname(updateUserEntity.getFirstname());
            }
            if (updateUserEntity.getLastname() != null) {
                user.setLastname(updateUserEntity.getLastname());
            }
            if (updateUserEntity.getEmail() != null && !updateUserEntity.getEmail().equals(user.getEmail())) {
                if (isInternalUser(user)) {
                    if (StringUtils.isNotEmpty(updateUserEntity.getEmail()) && !EmailValidator.isValid(updateUserEntity.getEmail())) {
                        throw new EmailFormatInvalidException(updateUserEntity.getEmail());
                    }

                    // sourceId can be updated only for user registered into the Gravitee Repository
                    // in that case, check if the email is available before update sourceId
                    final Optional<User> optionalUser = userRepository.findBySource(
                        user.getSource(),
                        updateUserEntity.getEmail(),
                        user.getOrganizationId()
                    );
                    if (optionalUser.isPresent()) {
                        throw InvalidUserException.cannotBeUpdated(user.getSource(), updateUserEntity.getEmail(), user.getOrganizationId());
                    }
                    user.setSourceId(updateUserEntity.getEmail());
                }
                user.setEmail(updateUserEntity.getEmail());
            }
            if (updateUserEntity.getStatus() != null) {
                user.setStatus(UserStatus.valueOf(updateUserEntity.getStatus()));
            }

            if (updateUserEntity.isNewsletter() != null) {
                user.setNewsletterSubscribed(updateUserEntity.isNewsletter());
                if (updateUserEntity.isNewsletter() && newsletterEmail != null) {
                    newsletterService.subscribe(newsletterEmail);
                }
            }

            User updatedUser = userRepository.update(user);
            if (previousUser.getStatus() != user.getStatus()) {
                userAccessGuard.invalidate(user.getOrganizationId(), user.getId());
            }
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(USER_UPDATED)
                    .createdAt(user.getUpdatedAt())
                    .oldValue(previousUser)
                    .newValue(user)
                    .build()
            );

            List<UserMetadataEntity> updatedMetadata = new ArrayList<>();
            if (updateUserEntity.getCustomFields() != null && !updateUserEntity.getCustomFields().isEmpty()) {
                List<UserMetadataEntity> metadata = userMetadataService.findAllByUserId(user.getId());
                for (Map.Entry<String, Object> entry : updateUserEntity.getCustomFields().entrySet()) {
                    Optional<UserMetadataEntity> existingMeta = metadata
                        .stream()
                        .filter(meta -> meta.getKey().equals(entry.getKey()))
                        .findFirst();
                    if (existingMeta.isPresent()) {
                        UserMetadataEntity meta = existingMeta.get();
                        UpdateUserMetadataEntity metadataEntity = new UpdateUserMetadataEntity();
                        metadataEntity.setName(meta.getName());
                        metadataEntity.setKey(meta.getKey());
                        metadataEntity.setValue(String.valueOf(entry.getValue()));
                        metadataEntity.setUserId(meta.getUserId());
                        metadataEntity.setFormat(meta.getFormat());
                        updatedMetadata.add(userMetadataService.update(executionContext, metadataEntity));
                    } else {
                        // some additional fields may have been added after the user registration
                        NewUserMetadataEntity metadataEntity = new NewUserMetadataEntity();
                        metadataEntity.setName(entry.getKey());
                        metadataEntity.setValue(String.valueOf(entry.getValue()));
                        metadataEntity.setUserId(user.getId());
                        metadataEntity.setFormat(MetadataFormat.STRING);
                        updatedMetadata.add(userMetadataService.create(executionContext, metadataEntity));
                    }
                }
            }

            return convert(updatedUser, true, updatedMetadata, true);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying update " + updateUserEntity, ex);
        }
    }

    @Override
    public Page<UserEntity> search(ExecutionContext executionContext, String query, Pageable pageable) {
        log.debug("search users");

        Query<UserEntity> userQuery;
        if (query == null || query.isEmpty()) {
            // Browsing with no search term: keep the alphabetical (lastname/firstname) order.
            userQuery = QueryBuilder.create(UserEntity.class)
                .setQuery("*")
                .setPage(pageable)
                .setSort(new SortableImpl(UserDocumentTransformer.FIELD_LASTNAME_FIRSTNAME, true))
                .build();
        } else {
            // UserDocumentTransformation remove domain from email address for security reasons
            // remove it during search phase to provide results
            String sanitizedQuery = query.indexOf('@') > 0 ? query.substring(0, query.indexOf('@')) : query;
            // No sort: let the search engine rank by relevance score (best matches first) so the most
            // relevant users stay within bounded result windows such as the user picker's top 20.
            userQuery = QueryBuilder.create(UserEntity.class).setQuery(sanitizedQuery).setPage(pageable).build();
        }
        SearchResult results = searchEngineService.search(executionContext, userQuery);

        if (results.hasResults()) {
            List<String> orderedIds = new ArrayList<>(results.getDocuments());
            List<UserEntity> users = new ArrayList<>((findByIds(executionContext, orderedIds)));
            users.sort(Comparator.comparingInt(user -> orderedIds.indexOf(user.getId())));

            populateUserFlags(executionContext.getOrganizationId(), users);

            return new Page<>(users, pageable.getPageNumber(), pageable.getPageSize(), results.getHits());
        }
        return new Page<>(emptyList(), 1, 0, 0);
    }

    private void populateUserFlags(String organizationId, final List<UserEntity> users) {
        RoleEntity apiPORole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, RoleScope.API);
        RoleEntity applicationPORole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, RoleScope.APPLICATION);
        RoleEntity apiProductPORole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, RoleScope.API_PRODUCT);
        RoleEntity integrationPORole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, RoleScope.INTEGRATION);
        RoleEntity clusterPORole = roleService.findPrimaryOwnerRoleByOrganization(organizationId, RoleScope.CLUSTER);

        users.forEach(user -> {
            final boolean apiPO = !membershipService
                .getMembershipsByMemberAndReferenceAndRole(
                    MembershipMemberType.USER,
                    user.getId(),
                    MembershipReferenceType.API,
                    apiPORole.getId()
                )
                .isEmpty();
            final boolean appPO = !membershipService
                .getMembershipsByMemberAndReferenceAndRole(
                    MembershipMemberType.USER,
                    user.getId(),
                    MembershipReferenceType.APPLICATION,
                    applicationPORole.getId()
                )
                .isEmpty();

            user.setPrimaryOwner(
                apiPO ||
                    appPO ||
                    countPrimaryOwnerships(apiProductPORole, user.getId(), MembershipReferenceType.API_PRODUCT) > 0 ||
                    countPrimaryOwnerships(integrationPORole, user.getId(), MembershipReferenceType.INTEGRATION) > 0 ||
                    countPrimaryOwnerships(clusterPORole, user.getId(), MembershipReferenceType.CLUSTER) > 0
            );
            user.setNbActiveTokens(tokenService.findByUser(user.getId()).size());
        });
    }

    @Override
    public Page<UserEntity> search(ExecutionContext executionContext, UserCriteria criteria, Pageable pageable) {
        try {
            log.debug("search users");
            UserCriteria.Builder builder = new UserCriteria.Builder()
                .organizationId(executionContext.getOrganizationId())
                .statuses(criteria.getStatuses());
            if (criteria.hasNoStatus()) {
                builder.noStatus();
            }
            UserCriteria newCriteria = builder.build();

            Page<User> users = userRepository.search(newCriteria, convert(pageable));

            List<UserEntity> entities = users
                .getContent()
                .stream()
                .map(u -> convert(u, false, userMetadataService.findAllByUserId(u.getId())))
                .collect(toList());

            populateUserFlags(executionContext.getOrganizationId(), entities);

            return new Page<>(entities, users.getPageNumber() + 1, (int) users.getPageElements(), users.getTotalElements());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to search users", ex);
        }
    }

    @Override
    public void delete(ExecutionContext executionContext, String id) {
        try {
            User user = userRepository
                .findById(id)
                .filter(u -> u.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()))
                .orElseThrow(() -> new UserNotFoundException(id));

            long apiCount = countPrimaryOwnerships(executionContext, id, RoleScope.API, MembershipReferenceType.API);
            long applicationCount = countPrimaryOwnerships(
                executionContext,
                id,
                RoleScope.APPLICATION,
                MembershipReferenceType.APPLICATION
            );
            long apiProductCount = countPrimaryOwnerships(executionContext, id, RoleScope.API_PRODUCT, MembershipReferenceType.API_PRODUCT);
            long integrationCount = countPrimaryOwnerships(
                executionContext,
                id,
                RoleScope.INTEGRATION,
                MembershipReferenceType.INTEGRATION
            );
            long clusterCount = countPrimaryOwnerships(executionContext, id, RoleScope.CLUSTER, MembershipReferenceType.CLUSTER);

            if (apiCount + applicationCount + apiProductCount + integrationCount + clusterCount > 0) {
                throw new StillPrimaryOwnerException(apiCount, applicationCount, apiProductCount, integrationCount, clusterCount);
            }

            membershipService.removeMemberMemberships(executionContext, MembershipMemberType.USER, id);

            //remove notifications
            portalNotificationService.deleteAll(user.getId());
            portalNotificationConfigService.deleteByUser(user.getId());
            genericNotificationConfigService.deleteByUser(user);

            //remove tokens
            tokenService.revokeByUser(executionContext, user.getId());

            User previousUser = new User(user);
            previousUser.setPassword(null);

            // change user datas
            // The id alone keeps it unique; the previous source id is often an email, which anonymization must not keep
            user.setSourceId(anonymizeOnDelete ? "deleted-" + user.getId() : formatDeletedSourceId(user.getId(), user.getSourceId()));
            user.setStatus(UserStatus.ARCHIVED);
            user.setPassword(null);
            user.setUpdatedAt(new Date());

            if (anonymizeOnDelete) {
                User anonym = new User();
                anonym.setId(user.getId());
                anonym.setOrganizationId(user.getOrganizationId());
                anonym.setCreatedAt(user.getCreatedAt());
                anonym.setUpdatedAt(user.getUpdatedAt());
                anonym.setStatus(user.getStatus());
                anonym.setSource(user.getSource());
                anonym.setLastConnectionAt(user.getLastConnectionAt());
                anonym.setSourceId(user.getSourceId());
                anonym.setFirstname("Unknown");
                anonym.setLastname("");
                anonym.setLoginCount(user.getLoginCount());
                user = anonym;
            }

            userRepository.update(user);
            userAccessGuard.invalidate(user.getOrganizationId(), user.getId());
            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(USER_DELETED)
                    .createdAt(user.getUpdatedAt())
                    // An anonymised user leaves no personal data behind, not even in the audit
                    .oldValue(anonymizeOnDelete ? null : previousUser)
                    .newValue(user)
                    .build()
            );

            final UserEntity userEntity = convert(user, false);
            searchEngineService.delete(executionContext, userEntity);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to delete user", ex);
        }
    }

    private String formatDeletedSourceId(String userId, String sourceId) {
        final var deletedSourceId = String.format("deleted-%s-%s", userId, sourceId);
        // crop to 128 chars for compliance with JDBC sourceId size
        return deletedSourceId.substring(0, Math.min(deletedSourceId.length(), 128));
    }

    @Override
    public void resetPassword(ExecutionContext executionContext, final String id) {
        resetPasswordWithTarget(executionContext, id, null);
    }

    @Override
    public void resetPassword(ExecutionContext executionContext, final String id, final String resetPageUrl) {
        doResetPassword(executionContext, id, sanitizePortalRedirectUrl(executionContext, resetPageUrl));
    }

    @Override
    public void resetPasswordWithTarget(ExecutionContext executionContext, final String id, final String resetTarget) {
        if (resetTarget == null || resetTarget.isBlank()) {
            resetPassword(executionContext, id, null);
            return;
        }

        if (GAMMA_TARGET.equalsIgnoreCase(resetTarget.trim())) {
            doResetPassword(executionContext, id, buildGammaResetPasswordPageUrl(executionContext.getOrganizationId()));
            return;
        }

        throw new ValidationDomainException("Unsupported password reset target: " + resetTarget);
    }

    private String buildGammaResetPasswordPageUrl(final String organizationId) {
        return buildGammaPageUrl(organizationId, GAMMA_RESET_PASSWORD_PATH);
    }

    private String buildGammaRegistrationPageUrl(final String organizationId) {
        return buildGammaPageUrl(organizationId, GAMMA_REGISTRATION_PATH);
    }

    /**
     * Asks what the organization actually configured rather than {@code getGammaUrl}, which substitutes
     * {@code DEFAULT_GAMMA_URL} so a caller always has somewhere to send a browser. This link carries a signed
     * token, so an unconfigured organization has to be refused instead of defaulted -- and an organization that
     * genuinely serves Gamma on the default URL must still be served.
     */
    private String buildGammaPageUrl(final String organizationId, final String path) {
        String gammaUrl = installationAccessQueryService
            .findGammaUrl(organizationId)
            .filter(url -> !url.isBlank())
            .orElseThrow(() ->
                new ValidationDomainException(
                    "No Gamma URL is configured for organization " +
                        organizationId +
                        ". Set 'installation.standalone.gamma-console.url', or the organization's Gamma console access point on a multi-tenant installation."
                )
            );
        if (gammaUrl.endsWith("/")) {
            gammaUrl = gammaUrl.substring(0, gammaUrl.length() - 1);
        }
        return gammaUrl + path;
    }

    @Override
    public void updateServiceAccountStatus(ExecutionContext executionContext, String id, boolean serviceAccount) {
        try {
            Optional<User> optionalUser = userRepository
                .findById(id)
                .filter(user -> user.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()));

            if (optionalUser.isEmpty()) {
                throw new UserNotFoundException(id);
            }

            User user = optionalUser.get();
            if (
                !UserLimitDomainService.countsAsPerson(user.getSource(), Boolean.TRUE.equals(user.getIsServiceAccount())) &&
                UserLimitDomainService.countsAsPerson(user.getSource(), serviceAccount) &&
                (UserStatus.ACTIVE.equals(user.getStatus()) ||
                    UserStatus.PENDING.equals(user.getStatus()) ||
                    UserStatus.SUSPENDED.equals(user.getStatus()))
            ) {
                userLimitDomainService.ensureCanCreate(executionContext.getOrganizationId());
            }
            user.setIsServiceAccount(serviceAccount);
            user.setUpdatedAt(new Date());
            userRepository.update(user);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to update service account status for user " + id, ex);
        }
    }

    @Override
    public UserEntity resetPasswordFromSourceId(ExecutionContext executionContext, String sourceId, String resetPageUrl) {
        if (sourceId.startsWith("deleted")) {
            throw new UserNotActiveException(sourceId);
        }

        UserEntity foundUser = this.findBySource(executionContext.getOrganizationId(), IDP_SOURCE_GRAVITEE, sourceId, false);
        if ("ACTIVE".equals(foundUser.getStatus())) {
            resetPassword(executionContext, foundUser.getId(), resetPageUrl);
            return foundUser;
        } else {
            throw new UserNotActiveException(foundUser.getSourceId());
        }
    }

    private boolean isInternalUser(User user) {
        return IDP_SOURCE_GRAVITEE.equals(user.getSource());
    }

    private void doResetPassword(ExecutionContext executionContext, final String id, final String resetPageUrl) {
        try {
            log.debug("Resetting password of user id {}", id);

            Optional<User> optionalUser = userRepository
                .findById(id)
                .filter(user -> user.getOrganizationId().equalsIgnoreCase(executionContext.getOrganizationId()));

            if (!optionalUser.isPresent()) {
                throw new UserNotFoundException(id);
            }
            final User user = optionalUser.get();
            if (!isInternalUser(user)) {
                throw new UserNotInternallyManagedException(id);
            }

            if (isServiceAccount(user)) {
                throw new ServiceAccountNotManageableException(id);
            }

            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new UserNotActiveException(id);
            }

            // do not update password to null anymore to avoid DoS attack on a user account.
            // use the audit events to throttle the number of resetPassword for a given userid
            // see: https://github.com/gravitee-io/issues/issues/4410

            // do not perform this check if the request comes from an authenticated user (ie. admin or someone with right permission)
            if (!isAuthenticated() || !canResetPassword(executionContext)) {
                AuditQuery query = new AuditQuery();
                query.setEvents(Arrays.asList(User.AuditEvent.PASSWORD_RESET.name()));
                query.setFrom(Instant.now().minus(1, ChronoUnit.HOURS).toEpochMilli());
                query.setPage(1);
                query.setSize(100);
                MetadataPage<AuditEntity> events = auditService.search(executionContext, query);
                if (events != null) {
                    if (events.getContent().size() == 100) {
                        log.warn("More than 100 reset password received in less than 1 hour", user.getId());
                    }

                    Optional<AuditEntity> optReset = events
                        .getContent()
                        .stream()
                        .filter(evt -> user.getId().equals(evt.getProperties().get(USER.name())))
                        .findFirst();
                    if (optReset.isPresent()) {
                        throw new PasswordAlreadyResetException();
                    }
                }
            }

            final Map<String, Object> params = getTokenRegistrationParams(
                executionContext,
                convert(user, false),
                RESET_PASSWORD_PATH,
                RESET_PASSWORD,
                resetPageUrl
            );

            notifierService.trigger(executionContext, PortalHook.PASSWORD_RESET, params);

            auditService.createOrganizationAuditLog(
                executionContext,
                AuditService.AuditLogData.builder()
                    .properties(Collections.singletonMap(USER, user.getId()))
                    .event(PASSWORD_RESET)
                    .createdAt(new Date())
                    .oldValue(null)
                    .newValue(null)
                    .build()
            );
            emailService.sendAsyncEmailNotification(
                executionContext,
                new EmailNotificationBuilder()
                    .to(user.getEmail())
                    .template(EmailNotificationBuilder.EmailTemplate.TEMPLATES_FOR_ACTION_USER_PASSWORD_RESET)
                    .params(params)
                    .build()
            );
        } catch (TechnicalException ex) {
            final String message = "An error occurs while trying to reset password for user " + id;
            throw new TechnicalManagementException(message, ex);
        }
    }

    protected boolean canResetPassword(ExecutionContext executionContext) {
        if (isEnvironmentAdmin()) {
            return true;
        }
        return permissionService.hasPermission(
            executionContext,
            RolePermission.ORGANIZATION_USERS,
            executionContext.getOrganizationId(),
            new RolePermissionAction[] { UPDATE }
        );
    }

    private UserEntity convertWithFlags(final ExecutionContext executionContext, User user) {
        UserEntity userEntity = convert(user, true, userMetadataService.findAllByUserId(user.getId()), true);
        populateUserFlags(user.getOrganizationId(), List.of(userEntity));
        return userEntity;
    }

    private UserEntity convert(User user, boolean loadRoles) {
        return convert(user, loadRoles, emptyList(), true);
    }

    private UserEntity convert(User user, boolean loadRoles, List<UserMetadataEntity> customUserFields) {
        return convert(user, loadRoles, customUserFields, true);
    }

    private UserEntity convert(User user, boolean loadRoles, List<UserMetadataEntity> customUserFields, boolean nullifyPassword) {
        if (user == null) {
            return null;
        }

        UserEntity userEntity = userConverter.toUserEntity(user, customUserFields);

        if (loadRoles) {
            Set<UserRoleEntity> roles = new HashSet<>();
            Set<RoleEntity> roleEntities = membershipService.getRoles(
                MembershipReferenceType.ORGANIZATION,
                user.getOrganizationId(),
                MembershipMemberType.USER,
                user.getId()
            );
            if (!roleEntities.isEmpty()) {
                roleEntities.forEach(roleEntity -> roles.add(convert(roleEntity)));
            }

            List<EnvironmentEntity> environmentEntities = this.environmentService.findByOrganization(user.getOrganizationId());
            environmentEntities
                .stream()
                .flatMap(env ->
                    membershipService
                        .getRoles(MembershipReferenceType.ENVIRONMENT, env.getId(), MembershipMemberType.USER, user.getId())
                        .stream()
                )
                .filter(Objects::nonNull)
                .forEach(roleEntity -> roles.add(convert(roleEntity)));

            userEntity.setRoles(roles);

            Map<String, Set<UserRoleEntity>> envRolesMap = new HashMap<>();
            environmentEntities.forEach(env -> {
                Set<UserRoleEntity> envRoles = new HashSet<>();
                Set<RoleEntity> envRoleEntities = membershipService.getRoles(
                    MembershipReferenceType.ENVIRONMENT,
                    env.getId(),
                    MembershipMemberType.USER,
                    user.getId()
                );
                if (!envRoleEntities.isEmpty()) {
                    envRoleEntities.forEach(roleEntity -> envRoles.add(convert(roleEntity)));
                }
                envRolesMap.put(env.getId(), envRoles);
            });
            userEntity.setEnvRoles(envRolesMap);
        }

        if (nullifyPassword) {
            userEntity.setHasPassword(user.getPassword() != null && !user.getPassword().isEmpty());
            // Delete password for security reason
            userEntity.setPassword(null);
        }

        return userEntity;
    }

    private UserRoleEntity convert(RoleEntity roleEntity) {
        if (roleEntity == null) {
            return null;
        }

        UserRoleEntity userRoleEntity = new UserRoleEntity();
        userRoleEntity.setId(roleEntity.getId());
        userRoleEntity.setScope(roleEntity.getScope());
        userRoleEntity.setName(roleEntity.getName());
        userRoleEntity.setPermissions(roleEntity.getPermissions());
        return userRoleEntity;
    }

    @Override
    public UserEntity createOrUpdateUserFromSocialIdentityProvider(
        ExecutionContext executionContext,
        SocialIdentityProviderEntity socialProvider,
        String userInfo,
        String accessToken,
        String idToken
    ) {
        HashMap<String, String> attrs = getUserProfileAttrs(socialProvider.getUserProfileMapping(), userInfo);

        String email = attrs.get(SocialIdentityProviderEntity.UserProfile.EMAIL);
        if (email == null && socialProvider.isEmailRequired()) {
            throw new EmailRequiredException(attrs.get(SocialIdentityProviderEntity.UserProfile.ID));
        }

        String idTokenPayloadAsString = null;
        if (idToken != null) {
            try {
                idTokenPayloadAsString = new String(Base64.getUrlDecoder().decode(JWT.decode(idToken).getPayload()));
            } catch (Exception e) {
                log.debug("IdToken  \"{}\" is not valid.", idToken, e);
            }
        }

        String accessTokenPayloadAsString = null;
        if (accessToken != null) {
            try {
                accessTokenPayloadAsString = new String(Base64.getUrlDecoder().decode(JWT.decode(accessToken).getPayload()));
            } catch (Exception e) {
                //access token is opaque, do nothing
                log.debug("AccessToken  \"{}\" is not valid.", accessToken, e);
            }
        }

        // Compute group and role mappings
        // This is done BEFORE updating or creating the user account to ensure this one is properly created with correct
        // information (ie. mappings)
        Set<GroupEntity> userGroups = computeUserGroups(
            email,
            socialProvider.getGroupMappings(),
            userInfo,
            accessTokenPayloadAsString,
            idTokenPayloadAsString,
            executionContext
        );

        List<RoleMappingEntity> rolesMapping = socialProvider.getRoleMappings() == null || socialProvider.getRoleMappings().isEmpty()
            ? emptyList()
            : socialProvider.getRoleMappings();

        Set<RoleEntity> userOrganizationRoles = this.computeOrganizationRoles(
            executionContext,
            rolesMapping,
            email,
            userInfo,
            accessTokenPayloadAsString,
            idTokenPayloadAsString
        );
        Map<String, Set<RoleEntity>> userEnvironmentRoles = this.computeEnvironmentRoles(
            executionContext,
            rolesMapping,
            email,
            userInfo,
            accessTokenPayloadAsString,
            idTokenPayloadAsString
        );

        UserEntity user = null;
        boolean created = false;
        try {
            user = refreshExistingUser(executionContext, socialProvider, attrs, email);
        } catch (UserNotFoundException unfe) {
            created = true;
            user = createNewExternalUser(executionContext, socialProvider, userInfo, attrs, email);
        }

        // Memberships must be refreshed only when it is a user creation context or mappings should be synced during
        // later authentication
        List<MembershipService.Membership> groupMemberships = refreshUserGroups(
            executionContext,
            user.getId(),
            socialProvider.getId(),
            userGroups
        );
        List<MembershipService.Membership> roleOrganizationMemberships = refreshUserOrganizationRoles(
            executionContext,
            user.getId(),
            socialProvider.getId(),
            userOrganizationRoles
        );
        List<MembershipService.Membership> roleEnvironmentMemberships = refreshUserEnvironmentRoles(
            user.getId(),
            socialProvider.getId(),
            userEnvironmentRoles
        );

        if (created || socialProvider.isSyncMappings()) {
            final boolean hasGroupMapping = socialProvider.getGroupMappings() != null && !socialProvider.getGroupMappings().isEmpty();
            refreshUserMemberships(
                executionContext,
                user.getId(),
                socialProvider.getId(),
                groupMemberships,
                hasGroupMapping,
                MembershipReferenceType.GROUP
            );

            final boolean hasRoleMapping = socialProvider.getRoleMappings() != null && !socialProvider.getRoleMappings().isEmpty();
            refreshUserMemberships(
                executionContext,
                user.getId(),
                socialProvider.getId(),
                roleOrganizationMemberships,
                hasRoleMapping,
                MembershipReferenceType.ORGANIZATION
            );
            refreshUserMemberships(
                executionContext,
                user.getId(),
                socialProvider.getId(),
                roleEnvironmentMemberships,
                hasRoleMapping,
                MembershipReferenceType.ENVIRONMENT
            );
        }

        persistWhitelistedClaims(
            socialProvider.getPersistedClaimsWhitelist(),
            user.getId(),
            userInfo,
            accessTokenPayloadAsString,
            idTokenPayloadAsString
        );

        return user;
    }

    @Override
    public Map<String, String> findIdpClaims(ExecutionContext executionContext, String userId) {
        try {
            return userRepository.findById(userId).map(User::getIdpClaims).orElse(null);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException("An error occurs while trying to find IdP claims for user " + userId, ex);
        }
    }

    /**
     * Persists the IdP claims whitelisted on the social identity provider onto the user record, refreshing them on
     * every login. An absent or empty whitelist means nothing may be retained, so previously captured claims are
     * removed at the user's next login (APIM-14840).
     *
     * <p>Removal is therefore only as timely as that login: a user who never authenticates again keeps whatever was
     * captured, and no bulk purge or administrative delete exists to reach them.
     */
    private void persistWhitelistedClaims(
        List<String> whitelist,
        String userId,
        String userInfo,
        String accessTokenPayload,
        String idTokenPayload
    ) {
        // Null, not an empty map: User.setIdpClaims treats null as "no claims stored" and an empty map as a stored
        // empty value, and only the former clears the column.
        Map<String, String> idpClaims = whitelist == null || whitelist.isEmpty()
            ? null
            : extractWhitelistedClaims(whitelist, userInfo, accessTokenPayload, idTokenPayload);
        try {
            Optional<User> optionalUser = userRepository.findById(userId);
            if (optionalUser.isEmpty()) {
                // The user was created or refreshed a few statements ago, so this means concurrent deletion or replica
                // lag. On a retention path a silent skip would leave no trace that the purge was even attempted.
                log.warn("Cannot apply the IdP claims whitelist: user {} was not found", userId);
                return;
            }

            User user = optionalUser.get();
            // Every login reaches this point and most deployments configure no whitelist at all, so without this
            // guard the common case would add a redundant write to each login.
            if (!Objects.equals(user.getIdpClaims(), idpClaims)) {
                user.setIdpClaims(idpClaims);
                userRepository.update(user);
            }
        } catch (TechnicalException e) {
            // Deliberately not rethrown: a claims failure must not fail the login. Logged as a retention failure rather
            // than a persistence one, because when the whitelist was cleared the claims are still stored.
            log.error("Unable to apply the IdP claims whitelist for user {}; previously stored claims may remain", userId, e);
        }
    }

    /**
     * Extracts the whitelisted claims from the IdP sources, looking them up in order id_token, access_token then
     * userinfo (first source containing the claim wins). Missing claims are skipped; complex values are JSON-serialized.
     */
    private Map<String, String> extractWhitelistedClaims(
        List<String> whitelist,
        String userInfo,
        String accessTokenPayload,
        String idTokenPayload
    ) {
        List<JsonNode> sources = new ArrayList<>();
        for (String source : new String[] { idTokenPayload, accessTokenPayload, userInfo }) {
            if (source != null && !source.isEmpty()) {
                try {
                    sources.add(CLAIMS_MAPPER.readTree(source));
                } catch (Exception e) {
                    log.debug("Unable to parse IdP claim source as JSON", e);
                }
            }
        }

        Map<String, String> claims = new HashMap<>();
        for (String claimName : whitelist) {
            for (JsonNode source : sources) {
                // Deliberate flat lookup (not a dot-notation path like the DCR field side): OIDC namespaced claim
                // names such as "https://example.com/org_id" contain dots that must be treated as a single literal key.
                JsonNode value = source.get(claimName);
                if (value != null && !value.isNull()) {
                    claims.put(claimName, value.isValueNode() ? value.asText() : value.toString());
                    break;
                }
            }
        }
        return claims;
    }

    private HashMap<String, String> getUserProfileAttrs(Map<String, String> userProfileMapping, String userInfo) {
        TemplateEngine templateEngine = TemplateEngine.templateEngine();
        templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_PROFILE_ATTRIBUTE, userInfo);

        ReadContext userInfoPath = JsonPath.parse(userInfo);
        HashMap<String, String> map = new HashMap<>(userProfileMapping.size());

        for (Map.Entry<String, String> entry : userProfileMapping.entrySet()) {
            String field = entry.getKey();
            String mapping = entry.getValue();

            if (!isEmpty(mapping)) {
                try {
                    if (mapping.contains("{#")) {
                        map.put(field, templateEngine.getValue(mapping, String.class));
                    } else {
                        map.put(field, userInfoPath.read(mapping, String.class));
                    }
                } catch (Exception e) {
                    log.warn("Using mapping: \"{}\" (on field:\"{}\"), no fields are located in {}", mapping, field, userInfo);
                }
            }
        }

        return map;
    }

    private UserEntity createNewExternalUser(
        ExecutionContext executionContext,
        final SocialIdentityProviderEntity socialProvider,
        final String userInfo,
        HashMap<String, String> attrs,
        String email
    ) {
        final NewExternalUserEntity newUser = new NewExternalUserEntity();
        newUser.setEmail(email);
        newUser.setSource(socialProvider.getId());

        if (attrs.get(SocialIdentityProviderEntity.UserProfile.ID) != null) {
            newUser.setSourceId(attrs.get(SocialIdentityProviderEntity.UserProfile.ID));
        }
        if (attrs.get(SocialIdentityProviderEntity.UserProfile.LASTNAME) != null) {
            newUser.setLastname(attrs.get(SocialIdentityProviderEntity.UserProfile.LASTNAME));
        }
        if (attrs.get(SocialIdentityProviderEntity.UserProfile.FIRSTNAME) != null) {
            newUser.setFirstname(attrs.get(SocialIdentityProviderEntity.UserProfile.FIRSTNAME));
        }
        if (attrs.get(SocialIdentityProviderEntity.UserProfile.PICTURE) != null) {
            newUser.setPicture(attrs.get(SocialIdentityProviderEntity.UserProfile.PICTURE));
        }

        return this.create(executionContext, newUser, false);
    }

    private UserEntity refreshExistingUser(
        ExecutionContext executionContext,
        final SocialIdentityProviderEntity socialProvider,
        HashMap<String, String> attrs,
        String email
    ) {
        String userId;
        UserEntity registeredUser = this.findBySource(
            executionContext.getOrganizationId(),
            socialProvider.getId(),
            attrs.get(SocialIdentityProviderEntity.UserProfile.ID),
            false
        );
        userId = registeredUser.getId();
        // Refused before anything is written: the profile here, then the memberships that the identity provider maps.
        userAccessGuard.assertCanAct(userId);

        // User refresh
        UpdateUserEntity user = new UpdateUserEntity();

        if (attrs.get(SocialIdentityProviderEntity.UserProfile.LASTNAME) != null) {
            user.setLastname(attrs.get(SocialIdentityProviderEntity.UserProfile.LASTNAME));
        }
        if (attrs.get(SocialIdentityProviderEntity.UserProfile.FIRSTNAME) != null) {
            user.setFirstname(attrs.get(SocialIdentityProviderEntity.UserProfile.FIRSTNAME));
        }
        if (attrs.get(SocialIdentityProviderEntity.UserProfile.PICTURE) != null) {
            user.setPicture(attrs.get(SocialIdentityProviderEntity.UserProfile.PICTURE));
        }
        user.setEmail(email);

        return this.update(executionContext, userId, user);
    }

    protected Set<RoleEntity> computeOrganizationRoles(
        ExecutionContext executionContext,
        List<RoleMappingEntity> rolesMapping,
        String username,
        String userInfo,
        String accessToken,
        String idToken
    ) {
        // First get all org roles based on the mappings
        Set<RoleEntity> orgRoles = rolesMapping
            .stream()
            .filter(mapping -> mapping.getOrganizations() != null && !mapping.getOrganizations().isEmpty())
            // Filter mappings that match the user profile
            .filter(mapping -> {
                TemplateEngine templateEngine = TemplateEngine.templateEngine();
                templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_PROFILE_ATTRIBUTE, userInfo);
                templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_ACCESSTOKEN_ATTRIBUTE, accessToken);
                templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_IDTOKEN_ATTRIBUTE, idToken);

                boolean match = evalCondition(username, mapping.getCondition(), templateEngine);

                trace(username, match, mapping.getCondition());

                return match;
            })
            // Get all organization included in this mapping
            .flatMap(mapping -> mapping.getOrganizations().stream())
            // Get all roles for each organization
            .flatMap(org -> roleService.findByScopeAndName(RoleScope.ORGANIZATION, org, executionContext.getOrganizationId()).stream())
            .collect(toSet());

        // If no org roles are found, get the default ones
        if (orgRoles.isEmpty()) {
            orgRoles.addAll(roleService.findDefaultRoleByScopes(executionContext.getOrganizationId(), RoleScope.ORGANIZATION));
        }

        return orgRoles;
    }

    private boolean evalCondition(String userData, String condition, TemplateEngine templateEngine) {
        try {
            return templateEngine.eval(condition, boolean.class).blockingGet();
        } catch (Exception e) {
            log.warn("Failed to evaluate condition for user: {}. Condition: {}. Error: {}", userData, condition, e.getMessage(), e);
            return false;
        }
    }

    protected Map<String, Set<RoleEntity>> computeEnvironmentRoles(
        ExecutionContext executionContext,
        List<RoleMappingEntity> rolesMapping,
        String username,
        String userInfo,
        String accessToken,
        String idToken
    ) {
        Map<String, Set<RoleEntity>> environmentRoles = new HashMap<>();

        List<RoleMappingEntity> envRolesMapping = rolesMapping
            .stream()
            .filter(mapping -> mapping.getEnvironments() != null && !mapping.getEnvironments().isEmpty())
            .collect(toList());

        for (RoleMappingEntity mapping : envRolesMapping) {
            TemplateEngine templateEngine = TemplateEngine.templateEngine();
            templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_PROFILE_ATTRIBUTE, userInfo);
            templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_ACCESSTOKEN_ATTRIBUTE, accessToken);
            templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_IDTOKEN_ATTRIBUTE, idToken);

            boolean match = evalCondition(username, mapping.getCondition(), templateEngine);

            trace(username, match, mapping.getCondition());

            // Get roles
            if (match) {
                mapping
                    .getEnvironments()
                    .forEach((environmentName, roles) -> {
                        Set<RoleEntity> envRoles = environmentRoles.computeIfAbsent(environmentName, k -> new HashSet<>());
                        for (String environmentRoleName : roles) {
                            roleService
                                .findByScopeAndName(RoleScope.ENVIRONMENT, environmentRoleName, executionContext.getOrganizationId())
                                .ifPresent(envRoles::add);
                        }
                    });
            }
        }

        // If no env roles are found, get the default ones
        if (environmentRoles.isEmpty()) {
            String environmentId = executionContext.hasEnvironmentId()
                ? executionContext.getEnvironmentId()
                : GraviteeContext.getDefaultEnvironment();
            List<RoleEntity> defaultRoles = roleService.findDefaultRoleByScopes(
                executionContext.getOrganizationId(),
                RoleScope.ENVIRONMENT
            );
            environmentRoles.computeIfAbsent(environmentId, k -> new HashSet<>()).addAll(defaultRoles);
        }

        return environmentRoles;
    }

    private void addRolesToUser(
        ExecutionContext executionContext,
        String userId,
        Collection<RoleEntity> rolesToAdd,
        MembershipReferenceType referenceType,
        String referenceId
    ) {
        // add roles to user
        for (RoleEntity roleEntity : rolesToAdd) {
            MembershipService.MembershipReference ref = null;
            if (referenceType != null && referenceId != null) {
                ref = new MembershipService.MembershipReference(referenceType, referenceId);
            } else if (roleEntity.getScope() == RoleScope.ORGANIZATION) {
                ref = new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, executionContext.getOrganizationId());
            } else {
                ref = new MembershipService.MembershipReference(MembershipReferenceType.ENVIRONMENT, executionContext.getEnvironmentId());
            }
            membershipService.addRoleToMemberOnReference(
                executionContext,
                ref,
                new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                new MembershipService.MembershipRole(RoleScope.valueOf(roleEntity.getScope().name()), roleEntity.getName())
            );
        }
    }

    private void trace(String userId, boolean match, String condition) {
        if (log.isDebugEnabled()) {
            if (match) {
                log.debug("the expression {} match {} on user's info ", condition, userId);
            } else {
                log.debug("the expression {} didn't match {} on user's info ", condition, userId);
            }
        }
    }

    /**
     * Calculate the list of groups to associate to a user according to its OIDC profile (ie. UserInfo).
     * <p>
     * A mapping value is either a group id or an expression such as {@code {#jsonPath(#idToken, '$.groups')}}. An expression
     * resolves to group names (a list or a single value), each one is matched exactly against the names of the
     * groups of the login's environment, or of every environment of the organization when the login has no environment;
     * names matching no group are ignored.
     *
     * @param userId
     * @param mappings
     * @param userInfo
     * @param executionContext
     * @return
     */
    private Set<GroupEntity> computeUserGroups(
        String userId,
        List<GroupMappingEntity> mappings,
        String userInfo,
        String accessToken,
        String idToken,
        ExecutionContext executionContext
    ) {
        if (mappings == null || mappings.isEmpty()) {
            return Collections.emptySet();
        }

        TemplateEngine templateEngine = TemplateEngine.templateEngine();
        templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_PROFILE_ATTRIBUTE, userInfo);
        templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_ACCESSTOKEN_ATTRIBUTE, accessToken);
        templateEngine.getTemplateContext().setVariable(TEMPLATE_ENGINE_IDTOKEN_ATTRIBUTE, idToken);

        Set<String> groupIds = new LinkedHashSet<>();
        Map<String, List<String>> groupIdsByName = null;

        for (GroupMappingEntity mapping : mappings) {
            boolean match = evalCondition(userInfo, mapping.getCondition(), templateEngine);

            trace(userId, match, mapping.getCondition());

            if (!match) {
                continue;
            }

            for (String group : mapping.getGroups()) {
                if (!GroupMappingEntity.isExpression(group)) {
                    groupIds.add(group);
                    continue;
                }

                if (groupIdsByName == null) {
                    groupIdsByName = findGroupIdsByName(executionContext);
                }

                for (String groupName : evalGroupNames(userId, group, templateEngine)) {
                    List<String> matchingGroupIds = groupIdsByName.get(groupName);
                    if (matchingGroupIds == null) {
                        log.debug("Unable to map user {} to group {}, no group with this name", userId, groupName);
                    } else {
                        groupIds.addAll(matchingGroupIds);
                    }
                }
            }
        }

        Set<GroupEntity> groups = new HashSet<>();
        for (String groupId : groupIds) {
            try {
                groups.add(groupService.findById(executionContext, groupId));
            } catch (GroupNotFoundException gnfe) {
                log.warn("Unable to map user groups, missing group in repository: {}", groupId);
            }
        }

        return groups;
    }

    private Map<String, List<String>> findGroupIdsByName(ExecutionContext executionContext) {
        Stream<String> environmentIds = executionContext.hasEnvironmentId()
            ? Stream.of(executionContext.getEnvironmentId())
            : environmentService.findByOrganization(executionContext.getOrganizationId()).stream().map(EnvironmentEntity::getId);

        return environmentIds
            .flatMap(environmentId -> groupService.findAllByEnvironment(environmentId).stream())
            .filter(group -> group.getName() != null)
            .collect(Collectors.groupingBy(Group::getName, Collectors.mapping(Group::getId, toList())));
    }

    private Collection<String> evalGroupNames(String userId, String expression, TemplateEngine templateEngine) {
        Object value;
        try {
            value = templateEngine.eval(expression.strip(), Object.class).blockingGet();
        } catch (Exception e) {
            // A missing optional claim fails here on every login of the users without it: keep the stack trace out of warn
            log.warn("Failed to evaluate group mapping for user: {}. Expression: {}. Error: {}", userId, expression, e.getMessage());
            log.debug("Failed to evaluate group mapping for user: {}. Expression: {}", userId, expression, e);
            return emptyList();
        }

        if (value instanceof Collection<?> values) {
            return values.stream().filter(Objects::nonNull).map(String::valueOf).toList();
        }
        return value == null ? emptyList() : List.of(String.valueOf(value));
    }

    private List<MembershipService.Membership> refreshUserGroups(
        ExecutionContext executionContext,
        String userId,
        String identityProviderId,
        Collection<GroupEntity> userGroups
    ) {
        List<MembershipService.Membership> memberships = new ArrayList<>();

        // Get the default group roles from system
        List<RoleEntity> roleEntities = roleService.findDefaultRoleByScopes(
            executionContext.getOrganizationId(),
            RoleScope.API,
            RoleScope.APPLICATION,
            RoleScope.API_PRODUCT
        );

        for (GroupEntity group : userGroups) {
            if (group == null) {
                continue;
            }
            for (RoleScope scope : List.of(RoleScope.API, RoleScope.APPLICATION, RoleScope.API_PRODUCT)) {
                String roleName = Optional.ofNullable(group.getRoles())
                    .map(roles -> roles.get(scope))
                    .orElseGet(() ->
                        roleEntities
                            .stream()
                            .filter(role -> role.getScope() == scope)
                            .map(RoleEntity::getName)
                            .findFirst()
                            .orElse(null)
                    );

                // Skip if no group or default role is found
                if (roleName == null) {
                    continue;
                }

                MembershipService.Membership membership = new MembershipService.Membership(
                    new MembershipService.MembershipReference(MembershipReferenceType.GROUP, group.getId()),
                    new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                    new MembershipService.MembershipRole(scope, roleName)
                );
                membership.setSource(identityProviderId);
                memberships.add(membership);
            }
        }
        return memberships;
    }

    private List<MembershipService.Membership> refreshUserOrganizationRoles(
        ExecutionContext executionContext,
        String userId,
        String identityProviderId,
        Collection<RoleEntity> userOrganizationRoles
    ) {
        return userOrganizationRoles
            .stream()
            .map(roleEntity -> {
                MembershipService.Membership membership = new MembershipService.Membership(
                    new MembershipService.MembershipReference(MembershipReferenceType.ORGANIZATION, executionContext.getOrganizationId()),
                    new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                    new MembershipService.MembershipRole(RoleScope.valueOf(roleEntity.getScope().name()), roleEntity.getName())
                );
                membership.setSource(identityProviderId);
                return membership;
            })
            .collect(Collectors.toList());
    }

    private List<MembershipService.Membership> refreshUserEnvironmentRoles(
        String userId,
        String identityProviderId,
        Map<String, Set<RoleEntity>> userRolesByEnvironment
    ) {
        List<MembershipService.Membership> result = new ArrayList<>();
        userRolesByEnvironment.forEach((environmentId, userRoles) ->
            result.addAll(
                userRoles
                    .stream()
                    .map(roleEntity -> {
                        MembershipService.Membership membership = new MembershipService.Membership(
                            new MembershipService.MembershipReference(MembershipReferenceType.ENVIRONMENT, environmentId),
                            new MembershipService.MembershipMember(userId, null, MembershipMemberType.USER),
                            new MembershipService.MembershipRole(RoleScope.valueOf(roleEntity.getScope().name()), roleEntity.getName())
                        );

                        membership.setSource(identityProviderId);
                        return membership;
                    })
                    .collect(Collectors.toList())
            )
        );
        return result;
    }

    /**
     * Refresh user memberships.
     *
     * @param executionContext
     * @param userId             User identifier.
     * @param identityProviderId The identity provider used to authenticate the user.
     * @param memberships        List of memberships to associate to the user
     * @param hasMapping         If the social provider has a mapping for the given type
     * @param types              The types of user memberships to manage
     */
    private void refreshUserMemberships(
        ExecutionContext executionContext,
        String userId,
        String identityProviderId,
        List<MembershipService.Membership> memberships,
        boolean hasMapping,
        MembershipReferenceType... types
    ) {
        // Get existing memberships for a given type
        List<Membership> userMemberships = new ArrayList<>();

        for (MembershipReferenceType type : types) {
            try {
                userMemberships.addAll(
                    membershipRepository.findByMemberIdAndMemberTypeAndReferenceType(
                        userId,
                        io.gravitee.repository.management.model.MembershipMemberType.USER,
                        io.gravitee.repository.management.model.MembershipReferenceType.valueOf(type.name())
                    )
                );
            } catch (TechnicalException e) {
                final String msg = "An error occurs while finding memberships for user " + userId;
                throw new TechnicalManagementException(msg, e);
            }
        }

        List<Membership> overrideUserMemberships = new ArrayList<>();
        // Reference ids are unique across membership types (GROUP, ORGANIZATION, ENVIRONMENT).
        Map<String, Set<RoleScope>> manuallyAssignedRolesByReference = new HashMap<>();
        Map<String, Optional<RoleScope>> roleScopeByRoleId = new HashMap<>();
        userMemberships.forEach(membership -> {
            if (hasMapping) {
                if (identityProviderId.equals(membership.getSource())) {
                    membershipService.deleteReferenceMemberBySource(
                        executionContext,
                        MembershipReferenceType.valueOf(membership.getReferenceType().name()),
                        membership.getReferenceId(),
                        MembershipMemberType.USER,
                        userId,
                        membership.getSource()
                    );
                } else {
                    // Admin-assigned roles (non-IdP source) must survive IdP re-sync.
                    resolveRoleScope(membership.getRoleId(), roleScopeByRoleId).ifPresent(roleScope ->
                        manuallyAssignedRolesByReference
                            .computeIfAbsent(membership.getReferenceId(), ignore -> new HashSet<>())
                            .add(roleScope)
                    );
                }
            } else {
                // if there is no mapping configured on the social idp, we do not remove / reset it
                overrideUserMemberships.add(membership);
            }
        });

        Map<
            MembershipService.MembershipReference,
            Map<MembershipService.MembershipMember, Map<String, Collection<MembershipService.MembershipRole>>>
        > groupedRoles = new HashMap<>();
        memberships
            .stream()
            .filter(membership -> !containsMembership(overrideUserMemberships, membership))
            .filter(membership -> {
                if (!hasMapping) {
                    return true;
                }
                Set<RoleScope> manualScopes = manuallyAssignedRolesByReference.get(membership.getReference().getId());
                return manualScopes == null || !manualScopes.contains(membership.getRole().getScope());
            })
            .forEach(membership ->
                groupedRoles
                    .computeIfAbsent(membership.getReference(), ignore -> new HashMap<>())
                    .computeIfAbsent(membership.getMember(), ignore -> new HashMap<>())
                    .computeIfAbsent(membership.getSource(), ignore -> new ArrayList<>())
                    .add(membership.getRole())
            );
        // Create updated memberships
        groupedRoles.forEach((reference, memberMapping) ->
            memberMapping.forEach((member, sourceMapping) ->
                sourceMapping.forEach((source, roles) ->
                    membershipService.updateRolesToMemberOnReferenceBySource(executionContext, reference, member, roles, source)
                )
            )
        );
    }

    private boolean containsMembership(List<Membership> overrideUserMemberships, MembershipService.Membership membership) {
        return overrideUserMemberships
            .stream()
            .anyMatch(membership1 -> {
                if (membership1.getReferenceId().equals(membership.getReference().getId())) {
                    try {
                        return membership.getRole().getScope().equals(roleService.findById(membership1.getRoleId()).getScope());
                    } catch (RoleNotFoundException e) {
                        return false;
                    }
                }
                return false;
            });
    }

    private Optional<RoleScope> resolveRoleScope(String roleId, Map<String, Optional<RoleScope>> roleScopeByRoleId) {
        return roleScopeByRoleId.computeIfAbsent(roleId, id -> {
            try {
                return Optional.of(roleService.findById(id).getScope());
            } catch (RoleNotFoundException e) {
                log.warn("Skip manual membership role {} during IdP sync: role no longer exists", id);
                return Optional.empty();
            }
        });
    }

    @Override
    public void updateUserRoles(
        ExecutionContext executionContext,
        String userId,
        MembershipReferenceType referenceType,
        String referenceId,
        List<String> roleIds
    ) {
        // check if user exist
        this.findById(executionContext, userId);
        MemberEntity userMember = membershipService.getUserMember(executionContext, referenceType, referenceId, userId);
        List<RoleEntity> currentRoles = userMember == null ? List.of() : userMember.getRoles();
        Set<String> currentRoleIds = currentRoles.stream().map(RoleEntity::getId).collect(toSet());
        List<RoleEntity> rolesToRemove = currentRoles
            .stream()
            .filter(role -> !roleIds.contains(role.getId()))
            .toList();
        Set<RoleEntity> rolesToAdd = roleIds
            .stream()
            .filter(roleId -> !currentRoleIds.contains(roleId))
            .map(roleService::findById)
            .filter(role -> role.getScope().equals(RoleScope.valueOf(referenceType.name())))
            .collect(toSet());
        assertCallerHoldsRolesPermissions(
            executionContext,
            referenceType,
            referenceId,
            Stream.concat(rolesToRemove.stream(), rolesToAdd.stream()).toList()
        );

        rolesToRemove.forEach(role ->
            membershipService.removeRole(referenceType, referenceId, MembershipMemberType.USER, userId, role.getId())
        );
        if (!rolesToAdd.isEmpty()) {
            this.addRolesToUser(executionContext, userId, rolesToAdd, referenceType, referenceId);
        }
    }

    private void assertCallerHoldsRolesPermissions(
        ExecutionContext executionContext,
        MembershipReferenceType referenceType,
        String referenceId,
        Collection<RoleEntity> roles
    ) {
        if (roles.isEmpty() || isOrganizationAdmin()) {
            return;
        }
        Map<String, char[]> callerPermissions = membershipService.getUserMemberPermissions(
            executionContext,
            referenceType,
            referenceId,
            getAuthenticatedUsername()
        );
        if (roles.stream().anyMatch(role -> !holdsAllPermissions(callerPermissions, role.getPermissions()))) {
            throw new ForbiddenAccessException();
        }
    }

    private static boolean holdsAllPermissions(Map<String, char[]> heldPermissions, Map<String, char[]> requiredPermissions) {
        if (requiredPermissions == null) {
            return true;
        }
        return requiredPermissions
            .entrySet()
            .stream()
            .allMatch(required -> {
                String held = new String(heldPermissions.getOrDefault(required.getKey(), new char[0]));
                return new String(required.getValue()).chars().allMatch(action -> held.indexOf(action) >= 0);
            });
    }
}
