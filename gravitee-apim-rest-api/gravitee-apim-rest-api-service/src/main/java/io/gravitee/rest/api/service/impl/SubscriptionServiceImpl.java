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

import static io.gravitee.repository.management.model.Audit.AuditProperties.API;
import static io.gravitee.repository.management.model.Audit.AuditProperties.API_PRODUCT;
import static io.gravitee.repository.management.model.Audit.AuditProperties.APPLICATION;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_CREATED;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_DELETED;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_PAUSED;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_PAUSED_BY_CONSUMER;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_RESUMED;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_RESUMED_BY_CONSUMER;
import static io.gravitee.repository.management.model.Subscription.AuditEvent.SUBSCRIPTION_UPDATED;
import static io.gravitee.repository.management.model.Subscription.Status.PENDING;
import static io.gravitee.rest.api.model.ApiKeyMode.EXCLUSIVE;
import static io.gravitee.rest.api.model.ApiKeyMode.SHARED;
import static io.gravitee.rest.api.model.ApiKeyMode.UNSPECIFIED;
import static io.gravitee.rest.api.model.v4.plan.PlanValidationType.MANUAL;
import static java.lang.System.lineSeparator;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.gravitee.apim.core.api_product.crud_service.ApiProductCrudService;
import io.gravitee.apim.core.application_certificate.domain_service.FederatedMtlsCertificateRulesDomainService;
import io.gravitee.apim.core.audit.model.AuditInfo;
import io.gravitee.apim.core.exception.ValidationDomainException;
import io.gravitee.apim.core.federated_subscription_status.crud_service.FederatedSubscriptionStatusCrudService;
import io.gravitee.apim.core.federated_subscription_status.model.FederatedSubscriptionStatus;
import io.gravitee.apim.core.installation.query_service.InstallationAccessQueryService;
import io.gravitee.apim.core.integration.domain_service.CertificateOnlyAccessDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.plan.domain_service.PlanExcludedGroupsDomainService;
import io.gravitee.apim.core.subscription.domain_service.AcceptSubscriptionDomainService;
import io.gravitee.apim.core.subscription.domain_service.FederatedMtlsWithdrawalDomainService;
import io.gravitee.apim.core.subscription.domain_service.RejectSubscriptionDomainService;
import io.gravitee.apim.core.subscription.exception.FederatedMtlsApprovalHeldException;
import io.gravitee.apim.core.subscription.model.FederatedSubscriptionMetadata;
import io.gravitee.apim.infra.adapter.SubscriptionAdapter;
import io.gravitee.common.data.domain.Page;
import io.gravitee.common.security.PKCS7Utils;
import io.gravitee.definition.model.DefinitionVersion;
import io.gravitee.definition.model.v4.listener.ListenerType;
import io.gravitee.definition.model.v4.plan.PlanMode;
import io.gravitee.definition.model.v4.plan.PlanSecurity;
import io.gravitee.definition.model.v4.plan.PlanStatus;
import io.gravitee.repository.exceptions.DuplicateKeyException;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiKeyRepository;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.api.search.Order;
import io.gravitee.repository.management.api.search.SubscriptionCriteria;
import io.gravitee.repository.management.api.search.builder.PageableBuilder;
import io.gravitee.repository.management.model.ApiKey;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.repository.management.model.ApplicationStatus;
import io.gravitee.repository.management.model.Audit;
import io.gravitee.repository.management.model.NotificationReferenceType;
import io.gravitee.repository.management.model.Subscription;
import io.gravitee.repository.management.model.SubscriptionReferenceType;
import io.gravitee.rest.api.idp.api.authentication.UserDetails;
import io.gravitee.rest.api.model.ApiKeyEntity;
import io.gravitee.rest.api.model.ApiKeyMode;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.EnvironmentEntity;
import io.gravitee.rest.api.model.MembershipReferenceType;
import io.gravitee.rest.api.model.NewSubscriptionEntity;
import io.gravitee.rest.api.model.PageEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.ProcessSubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.SubscriptionConsumerStatus;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.SubscriptionStatus;
import io.gravitee.rest.api.model.TransferSubscriptionEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionConfigurationEntity;
import io.gravitee.rest.api.model.UpdateSubscriptionEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.model.api.ApiEntrypointEntity;
import io.gravitee.rest.api.model.application.ApplicationListItem;
import io.gravitee.rest.api.model.application.ApplicationSettings;
import io.gravitee.rest.api.model.clientcertificate.CreateClientCertificate;
import io.gravitee.rest.api.model.common.Pageable;
import io.gravitee.rest.api.model.pagedresult.Metadata;
import io.gravitee.rest.api.model.subscription.ReferenceDisplayInfo;
import io.gravitee.rest.api.model.subscription.SubscribedReference;
import io.gravitee.rest.api.model.subscription.SubscriptionMetadataQuery;
import io.gravitee.rest.api.model.subscription.SubscriptionQuery;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiModel;
import io.gravitee.rest.api.model.v4.plan.BasePlanEntity;
import io.gravitee.rest.api.model.v4.plan.GenericPlanEntity;
import io.gravitee.rest.api.model.v4.plan.PlanSecurityType;
import io.gravitee.rest.api.model.v4.plan.PlanValidationType;
import io.gravitee.rest.api.service.ApiKeyService;
import io.gravitee.rest.api.service.ApplicationService;
import io.gravitee.rest.api.service.AuditService;
import io.gravitee.rest.api.service.EnvironmentService;
import io.gravitee.rest.api.service.GroupService;
import io.gravitee.rest.api.service.MembershipService;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.PageService;
import io.gravitee.rest.api.service.SubscriptionService;
import io.gravitee.rest.api.service.UserService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.common.UuidString;
import io.gravitee.rest.api.service.exceptions.ApplicationArchivedException;
import io.gravitee.rest.api.service.exceptions.PlanAlreadyClosedException;
import io.gravitee.rest.api.service.exceptions.PlanAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanGeneralConditionAcceptedException;
import io.gravitee.rest.api.service.exceptions.PlanGeneralConditionRevisionException;
import io.gravitee.rest.api.service.exceptions.PlanMtlsAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanNotFoundException;
import io.gravitee.rest.api.service.exceptions.PlanNotSubscribableException;
import io.gravitee.rest.api.service.exceptions.PlanNotSubscribableWithSharedApiKeyException;
import io.gravitee.rest.api.service.exceptions.PlanNotSubscribableWithoutClientCertificateException;
import io.gravitee.rest.api.service.exceptions.PlanNotYetPublishedException;
import io.gravitee.rest.api.service.exceptions.PlanOAuth2OrJWTAlreadySubscribedException;
import io.gravitee.rest.api.service.exceptions.PlanRestrictedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionConsumerStatusNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionFailureCustomerStatusRequiredException;
import io.gravitee.rest.api.service.exceptions.SubscriptionFailureException;
import io.gravitee.rest.api.service.exceptions.SubscriptionMetadataNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotClosedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotFoundException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotPausableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotPausedException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotRestorableException;
import io.gravitee.rest.api.service.exceptions.SubscriptionNotUpdatableException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.exceptions.TransferNotAllowedException;
import io.gravitee.rest.api.service.notification.ApiHook;
import io.gravitee.rest.api.service.notification.ApiProductHook;
import io.gravitee.rest.api.service.notification.ApiProductTemplateModel;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import io.gravitee.rest.api.service.v4.ApiEntrypointService;
import io.gravitee.rest.api.service.v4.ApiSearchService;
import io.gravitee.rest.api.service.v4.ApiTemplateService;
import io.gravitee.rest.api.service.v4.PlanSearchService;
import io.gravitee.rest.api.service.v4.validation.SubscriptionValidationService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import lombok.CustomLog;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.FastDateFormat;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class SubscriptionServiceImpl extends AbstractService implements SubscriptionService {

    private static final String SUBSCRIPTION_SYSTEM_VALIDATOR = "system";
    private static final String RFC_3339_DATE_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSSZ";
    private static final FastDateFormat dateFormatter = FastDateFormat.getInstance(RFC_3339_DATE_FORMAT);
    private static final String separator = ";";
    /** Shown to the consumer: why the product is held is for the API owner and the integration admin. */
    static final String FEDERATED_MTLS_SUBSCRIBE_HELD_MESSAGE =
        "Subscribing to a federated mTLS plan is refused: the plan does not accept new subscriptions for now";

    @Lazy
    @Autowired
    private PlanSearchService planSearchService;

    @Lazy
    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Lazy
    @Autowired
    private FederatedSubscriptionStatusCrudService federatedSubscriptionStatusCrudService;

    @Autowired
    private ApiKeyService apiKeyService;

    @Lazy
    @Autowired
    private ApiKeyRepository apiKeyRepository;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private ApiSearchService apiSearchService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private NotifierService notifierService;

    @Autowired
    private GroupService groupService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private InstallationAccessQueryService installationAccessQueryService;

    @Autowired
    private UserService userService;

    @Autowired
    private PageService pageService;

    @Autowired
    private ApiEntrypointService apiEntrypointService;

    @Autowired
    private ApiTemplateService apiTemplateService;

    @Autowired
    private SubscriptionValidationService subscriptionValidationService;

    @Autowired
    private AcceptSubscriptionDomainService acceptSubscriptionDomainService;

    @Autowired
    private FederatedMtlsCertificateRulesDomainService federatedMtlsCertificateRulesDomainService;

    @Autowired
    private ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;

    @Autowired
    private CertificateOnlyAccessDomainService certificateOnlyAccessDomainService;

    @Autowired
    private RejectSubscriptionDomainService rejectSubscriptionDomainService;

    @Autowired
    private SubscriptionAdapter subscriptionAdapter;

    @Lazy
    @Autowired
    private FederatedMtlsWithdrawalDomainService federatedMtlsWithdrawalDomainService;

    @Lazy
    @Autowired
    private ApiProductsRepository apiProductsRepository;

    @Autowired
    private ApiProductCrudService apiProductCrudService;

    @Autowired
    private PlanExcludedGroupsDomainService planExcludedGroupsDomainService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EnvironmentService environmentService;

    @Override
    public SubscriptionEntity findById(String subscriptionId) {
        try {
            log.debug("Find subscription by id : {}", subscriptionId);

            return subscriptionRepository
                .findById(subscriptionId)
                .map(this::convert)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to find a subscription using its ID: %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public Set<SubscriptionEntity> findByIdIn(Collection<String> subscriptionIds) {
        try {
            return subscriptionRepository.findByIdIn(subscriptionIds).stream().map(this::convert).collect(toSet());
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to find subscriptions using IDs [%s]", subscriptionIds),
                e
            );
        }
    }

    @Override
    public List<SubscribedReference> getSubscribedReferences(ExecutionContext executionContext, String applicationId) {
        log.debug("Get subscribed references for application {}", applicationId);

        SubscriptionQuery query = new SubscriptionQuery();
        query.setApplication(applicationId);
        Collection<SubscriptionEntity> subscriptions = search(executionContext, query);

        Set<SubscriptionReferenceKey> subscribedRefKeys = subscriptions
            .stream()
            .filter(sub -> sub.getReferenceId() != null && sub.getReferenceType() != null)
            .map(sub -> new SubscriptionReferenceKey(sub.getReferenceId(), sub.getReferenceType()))
            .collect(toSet());

        Set<String> apiIds = subscribedRefKeys
            .stream()
            .filter(refKey -> !SubscriptionReferenceType.API_PRODUCT.name().equals(refKey.refType()))
            .map(SubscriptionReferenceKey::refId)
            .collect(toSet());
        Set<String> apiProductIds = subscribedRefKeys
            .stream()
            .filter(refKey -> SubscriptionReferenceType.API_PRODUCT.name().equals(refKey.refType()))
            .map(SubscriptionReferenceKey::refId)
            .collect(toSet());

        final Map<String, GenericApiEntity> apisById = apiIds.isEmpty()
            ? Collections.emptyMap()
            : apiSearchService
                .findGenericByEnvironmentAndIdIn(executionContext, apiIds)
                .stream()
                .collect(toMap(GenericApiEntity::getId, Function.identity()));
        final Map<String, ApiProduct> apiProductsById = apiProductIds.isEmpty()
            ? Collections.emptyMap()
            : apiProductIds
                .stream()
                .flatMap(id -> {
                    try {
                        return apiProductsRepository.findById(id).stream();
                    } catch (TechnicalException e) {
                        throw new TechnicalManagementException(
                            String.format("An error occurs while trying to find API Products using IDs [%s]", apiProductIds),
                            e
                        );
                    }
                })
                .collect(toMap(ApiProduct::getId, Function.identity()));

        return subscribedRefKeys
            .stream()
            .map(refKey ->
                SubscriptionReferenceType.API_PRODUCT.name().equals(refKey.refType())
                    ? toSubscribedRef(apiProductsById.get(refKey.refId()), ApiProduct::getId, ApiProduct::getName)
                    : toSubscribedRef(apisById.get(refKey.refId()), GenericApiEntity::getId, GenericApiEntity::getName)
            )
            .filter(Objects::nonNull)
            .sorted((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(a.getName(), b.getName()))
            .collect(toList());
    }

    private static <T> SubscribedReference toSubscribedRef(T entity, Function<T, String> getId, Function<T, String> getName) {
        return entity == null ? null : toSubscribedRef(getId.apply(entity), getName.apply(entity));
    }

    private static SubscribedReference toSubscribedRef(String id, String name) {
        return id == null ? null : SubscribedReference.builder().id(id).name(name).build();
    }

    private record SubscriptionReferenceKey(String refId, String refType) {}

    @Override
    public Optional<ReferenceDisplayInfo> getReferenceDisplayInfo(
        ExecutionContext executionContext,
        String referenceType,
        String referenceId
    ) {
        if (referenceId == null || referenceType == null) {
            return Optional.empty();
        }
        final SubscriptionReferenceType type;
        try {
            type = SubscriptionReferenceType.valueOf(referenceType);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        try {
            return switch (type) {
                case API_PRODUCT -> getApiProductReferenceDisplayInfo(executionContext, referenceId);
                case API -> getApiReferenceDisplayInfo(executionContext, referenceId);
            };
        } catch (Exception e) {
            log.debug("Could not load reference display info for {} {}: {}", referenceType, referenceId, e.getMessage());
            return Optional.empty();
        }
    }

    private Optional<ReferenceDisplayInfo> getApiProductReferenceDisplayInfo(ExecutionContext executionContext, String referenceId)
        throws TechnicalException {
        return apiProductsRepository
            .findById(referenceId)
            .map(apiProduct -> {
                String ownerUserId = getPrimaryOwnerUserIdOrNull(executionContext, apiProduct.getId());
                return ReferenceDisplayInfo.builder()
                    .id(apiProduct.getId())
                    .name(apiProduct.getName())
                    .version(Objects.requireNonNullElse(apiProduct.getVersion(), ""))
                    .ownerId(Objects.requireNonNullElse(ownerUserId, ""))
                    .ownerDisplayName(getDisplayNameForUserId(executionContext, ownerUserId))
                    .build();
            });
    }

    private String getPrimaryOwnerDisplayName(ExecutionContext executionContext, String productId) {
        return getDisplayNameForUserId(executionContext, getPrimaryOwnerUserIdOrNull(executionContext, productId));
    }

    private String getDisplayNameForUserId(ExecutionContext executionContext, String userId) {
        if (userId == null) {
            return "";
        }
        try {
            return Objects.requireNonNullElse(userService.findById(executionContext, userId).getDisplayName(), "");
        } catch (Exception ex) {
            log.debug("Could not load display name for user {}", userId, ex);
            return "";
        }
    }

    private Optional<ReferenceDisplayInfo> getApiReferenceDisplayInfo(ExecutionContext executionContext, String referenceId) {
        GenericApiEntity api = apiSearchService.findGenericById(executionContext, referenceId, false, false, false);
        var primaryOwner = api.getPrimaryOwner();
        return Optional.of(
            ReferenceDisplayInfo.builder()
                .id(api.getId())
                .name(api.getName())
                .version(Objects.requireNonNullElse(api.getApiVersion(), ""))
                .definitionVersion(api.getDefinitionVersion())
                .ownerId(primaryOwner != null ? primaryOwner.getId() : "")
                .ownerDisplayName(primaryOwner != null ? primaryOwner.getDisplayName() : "")
                .build()
        );
    }

    @Override
    public Collection<SubscriptionEntity> findByApplicationAndPlan(
        final ExecutionContext executionContext,
        String application,
        String plan
    ) {
        log.debug("Find subscriptions by application {} and plan {}", application, plan);

        SubscriptionQuery query = new SubscriptionQuery();
        if (plan != null) {
            query.setPlan(plan);
        }

        if (application != null && !application.trim().isEmpty()) {
            query.setApplication(application);
        } else if (isAuthenticated()) {
            Set<ApplicationListItem> applications = applicationService.findByUser(executionContext, getAuthenticatedUsername());
            // The repositories read an empty application filter as no filter at all
            if (applications.isEmpty()) {
                return List.of();
            }
            query.setApplications(applications.stream().map(ApplicationListItem::getId).collect(toList()));
        } else {
            return List.of();
        }

        return search(executionContext, query);
    }

    @Override
    public Collection<SubscriptionEntity> findByApi(final ExecutionContext executionContext, String api) {
        log.debug("Find subscriptions by api {}", api);

        SubscriptionQuery query = new SubscriptionQuery();
        query.setApi(api);

        return search(executionContext, query);
    }

    @Override
    public Collection<SubscriptionEntity> findByPlan(final ExecutionContext executionContext, String plan) {
        log.debug("Find subscriptions by plan {}", plan);

        SubscriptionQuery query = new SubscriptionQuery();
        query.setPlan(plan);

        return search(executionContext, query);
    }

    @Override
    public SubscriptionEntity create(final ExecutionContext executionContext, NewSubscriptionEntity newSubscriptionEntity) {
        return create(executionContext, newSubscriptionEntity, null);
    }

    @Override
    public SubscriptionEntity create(
        final ExecutionContext executionContext,
        NewSubscriptionEntity newSubscriptionEntity,
        String customApiKey
    ) {
        return create(executionContext, newSubscriptionEntity, customApiKey, null);
    }

    @Override
    public SubscriptionEntity create(
        final ExecutionContext executionContext,
        NewSubscriptionEntity newSubscriptionEntity,
        String customApiKey,
        @Nullable String customId
    ) {
        String plan = newSubscriptionEntity.getPlan();
        String application = newSubscriptionEntity.getApplication();

        try {
            log.debug("Create a new subscription for plan {} and application {}", plan, application);

            GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, plan);
            if (!executionContext.getEnvironmentId().equals(genericPlanEntity.getEnvironmentId())) {
                throw new PlanNotFoundException(plan);
            }

            subscriptionValidationService.validateAndSanitize(genericPlanEntity, newSubscriptionEntity);

            if (genericPlanEntity.getPlanStatus() == PlanStatus.DEPRECATED) {
                throw new PlanNotSubscribableException(plan);
            }

            if (genericPlanEntity.getPlanStatus() == PlanStatus.CLOSED) {
                throw new PlanAlreadyClosedException(plan);
            }

            if (genericPlanEntity.getPlanStatus() == PlanStatus.STAGING) {
                throw new PlanNotYetPublishedException(plan);
            }

            if (isNotFoundInProvider(genericPlanEntity)) {
                throw new PlanNotSubscribableException(
                    "Plan " + plan + " is not found in the latest version of its provider product and takes no new subscription."
                );
            }

            PlanMode planMode = genericPlanEntity.getPlanMode();
            PlanSecurityType planSecurityType = null;
            if (planMode == PlanMode.STANDARD) {
                PlanSecurity planSecurity = genericPlanEntity.getPlanSecurity();
                planSecurityType = PlanSecurityType.valueOfLabel(planSecurity.getType());
                if (planSecurityType == PlanSecurityType.KEY_LESS) {
                    throw new PlanNotSubscribableException("A keyless plan is not subscribable!");
                }
            }

            if (genericPlanEntity.getExcludedGroups() != null && !genericPlanEntity.getExcludedGroups().isEmpty()) {
                String referenceId = genericPlanEntity.getReferenceId();
                if (referenceId != null) {
                    final boolean userAuthorized;
                    if (genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT) {
                        userAuthorized = planExcludedGroupsDomainService.isUserAuthorizedToAccessApiProductPlan(
                            apiProductCrudService.get(referenceId),
                            genericPlanEntity.getExcludedGroups(),
                            getAuthenticatedUsername()
                        );
                    } else {
                        userAuthorized = groupService.isUserAuthorizedToAccessApiData(
                            apiSearchService.findGenericById(executionContext, referenceId, false, false, false),
                            genericPlanEntity.getExcludedGroups(),
                            getAuthenticatedUsername()
                        );
                    }
                    if (!userAuthorized && !isEnvironmentAdmin()) {
                        throw new PlanRestrictedException(plan);
                    }
                }
            }

            if (genericPlanEntity.getGeneralConditions() != null && !genericPlanEntity.getGeneralConditions().isEmpty()) {
                if (
                    (Boolean.FALSE.equals(newSubscriptionEntity.getGeneralConditionsAccepted()) ||
                        (newSubscriptionEntity.getGeneralConditionsContentRevision() == null))
                ) {
                    throw new PlanGeneralConditionAcceptedException(genericPlanEntity.getName());
                }

                PageEntity generalConditions = pageService.findById(genericPlanEntity.getGeneralConditions());
                if (!generalConditions.getContentRevisionId().equals(newSubscriptionEntity.getGeneralConditionsContentRevision())) {
                    throw new PlanGeneralConditionRevisionException(genericPlanEntity.getName());
                }
            }

            ApplicationEntity applicationEntity = applicationService.findById(executionContext, application);
            if (ApplicationStatus.ARCHIVED.name().equals(applicationEntity.getStatus())) {
                throw new ApplicationArchivedException(applicationEntity.getName());
            }
            applicationPrimaryOwnerDomainService.assertNotSuspended(executionContext.getOrganizationId(), application);

            // Check existing subscriptions

            SubscriptionCriteria.SubscriptionCriteriaBuilder criteriaBuilder = SubscriptionCriteria.builder().applications(
                Collections.singleton(application)
            );

            String refId = genericPlanEntity.getReferenceId();
            if (refId != null) {
                SubscriptionReferenceType referenceType = genericPlanEntity.getReferenceType() ==
                    GenericPlanEntity.ReferenceType.API_PRODUCT
                    ? SubscriptionReferenceType.API_PRODUCT
                    : SubscriptionReferenceType.API;
                criteriaBuilder.referenceIds(Collections.singleton(refId)).referenceType(referenceType);
            }

            List<Subscription> subscriptions = subscriptionRepository.search(criteriaBuilder.build());

            if (!subscriptions.isEmpty()) {
                Predicate<Subscription> onlyValidSubs = subscription ->
                    subscription.getStatus() != Subscription.Status.REJECTED && subscription.getStatus() != Subscription.Status.CLOSED;

                // First, check that there is no subscription to the same plan only for non-subscription plan
                long subscriptionCount = subscriptions
                    .stream()
                    .filter(onlyValidSubs)
                    .filter(subscription -> subscription.getPlan().equals(plan))
                    .filter(subscription -> {
                        if (planMode == PlanMode.PUSH) {
                            if (subscription.getConfiguration() == null && newSubscriptionEntity.getConfiguration() == null) {
                                return true;
                            }
                            if (subscription.getConfiguration() != null && newSubscriptionEntity.getConfiguration() != null) {
                                try {
                                    var configuration = objectMapper.readValue(
                                        subscription.getConfiguration(),
                                        SubscriptionConfigurationEntity.class
                                    );
                                    String subscriptionChannel = configuration.getChannel();
                                    String newSubscriptionChannel = newSubscriptionEntity.getConfiguration().getChannel();
                                    return (
                                        (subscriptionChannel == null && newSubscriptionChannel == null) ||
                                        (subscriptionChannel != null && subscriptionChannel.equals(newSubscriptionChannel))
                                    );
                                } catch (IOException ioe) {
                                    // Ignore in case of error
                                }
                            }
                            return false;
                        }
                        return true;
                    })
                    .count();

                if (subscriptionCount > 0) {
                    throw new PlanAlreadySubscribedException(plan);
                }

                // Check that there is no existing subscription based on an mtls plan
                if (planSecurityType == PlanSecurityType.MTLS) {
                    long count = countSubscriptionMatchingPredicate(
                        executionContext,
                        subscriptions,
                        onlyValidSubs,
                        subPlanSecurityType -> subPlanSecurityType == PlanSecurityType.MTLS
                    );
                    if (count > 0) {
                        throw new PlanMtlsAlreadySubscribedException("An other mTLS plan is already subscribed by the same application.");
                    }
                }

                // Then, if user is subscribing to an oauth2 or jwt plan.
                // Check that there is no existing subscription based on an OAuth2 or JWT plan,
                // unless the API allows multiple JWT/OAuth2 subscriptions (V4 only).
                if (planSecurityType == PlanSecurityType.OAUTH2 || planSecurityType == PlanSecurityType.JWT) {
                    boolean allowMulti = false;
                    if (GenericPlanEntity.ReferenceType.API == genericPlanEntity.getReferenceType()) {
                        GenericApiEntity apiEntity = apiSearchService.findGenericById(
                            executionContext,
                            genericPlanEntity.getReferenceId(),
                            false,
                            false,
                            false
                        );
                        allowMulti =
                            apiEntity.getDefinitionVersion() == io.gravitee.definition.model.DefinitionVersion.V4 &&
                            apiEntity.isAllowMultiJwtOauth2Subscriptions();
                    }
                    if (!allowMulti) {
                        long count = countSubscriptionMatchingPredicate(
                            executionContext,
                            subscriptions,
                            onlyValidSubs,
                            subPlanSecurityType ->
                                subPlanSecurityType == PlanSecurityType.OAUTH2 || subPlanSecurityType == PlanSecurityType.JWT
                        );
                        if (count > 0) {
                            throw new PlanOAuth2OrJWTAlreadySubscribedException(
                                "An other OAuth2 or JWT plan is already subscribed by the same application."
                            );
                        }
                    }
                }

                if (planSecurityType == PlanSecurityType.API_KEY && applicationEntity.hasApiKeySharedMode()) {
                    final long count = countSubscriptionMatchingPredicate(
                        executionContext,
                        subscriptions,
                        onlyValidSubs,
                        subPlanSecurityType -> subPlanSecurityType == PlanSecurityType.API_KEY
                    );
                    if (count > 0) {
                        throw new PlanNotSubscribableWithSharedApiKeyException();
                    }
                }
            }

            // Extract the client_id according to the application type
            String clientId = null;
            if (planSecurityType == PlanSecurityType.OAUTH2 || planSecurityType == PlanSecurityType.JWT) {
                clientId = applicationEntity.getSettings() == null
                    ? null
                    : applicationEntity.getSettings().clientIdFor(applicationEntity.getType());

                // Check that the application contains a client_id
                if (clientId == null || clientId.trim().isEmpty()) {
                    throw new PlanNotSubscribableException("A client_id is required to subscribe to an OAuth2 or JWT plan.");
                }
            }

            String clientCertificate = null;
            String federatedMtlsCommonName = null;
            if (planSecurityType == PlanSecurityType.MTLS) {
                if (certificateOnlyAccessDomainService.holdReason(plan).isPresent()) {
                    throw new ValidationDomainException(
                        FEDERATED_MTLS_SUBSCRIBE_HELD_MESSAGE,
                        Map.of("applicationId", application, "planId", plan)
                    );
                }
                federatedMtlsCommonName = federatedMtlsCertificateRulesDomainService
                    .checkSubscribe(plan, application, federatedMtlsCaller(executionContext))
                    .orElse(null);
                clientCertificate = extractAndEncodeClientCertificate(applicationEntity).orElseThrow(
                    PlanNotSubscribableWithoutClientCertificateException::new
                );
            }

            updateApplicationApiKeyMode(executionContext, planSecurityType, applicationEntity, newSubscriptionEntity.getApiKeyMode());

            Subscription subscription = new Subscription();
            subscription.setPlan(plan);
            subscription.setId(customId == null ? UuidString.generateRandom() : customId);
            subscription.setApplication(application);
            subscription.setApplicationName(applicationEntity.getName());
            subscription.setEnvironmentId(executionContext.getEnvironmentId());
            subscription.setCreatedAt(new Date());
            subscription.setUpdatedAt(subscription.getCreatedAt());
            subscription.setStatus(Subscription.Status.PENDING);
            subscription.setRequest(newSubscriptionEntity.getRequest());
            subscription.setSubscribedBy(getAuthenticatedUser().getUsername());
            subscription.setClientId(clientId);
            subscription.setClientCertificate(clientCertificate);
            subscription.setFederatedMtlsCommonName(federatedMtlsCommonName);
            subscription.setMetadata(
                isFederated(genericPlanEntity)
                    ? FederatedSubscriptionMetadata.withStoredApimOnlyKeys(newSubscriptionEntity.getMetadata(), null).orElse(null)
                    : newSubscriptionEntity.getMetadata()
            );
            subscription.setOrigin(newSubscriptionEntity.getOrigin().name());

            setSubscriptionConfig(newSubscriptionEntity.getConfiguration(), subscription);

            String referenceId = genericPlanEntity.getReferenceId();
            boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            String apiId = isApiProduct ? null : referenceId;

            subscription.setApi(apiId);
            subscription.setReferenceId(referenceId);
            subscription.setReferenceType(isApiProduct ? SubscriptionReferenceType.API_PRODUCT : SubscriptionReferenceType.API);

            subscription.setGeneralConditionsAccepted(newSubscriptionEntity.getGeneralConditionsAccepted());
            if (newSubscriptionEntity.getGeneralConditionsContentRevision() != null) {
                subscription.setGeneralConditionsContentRevision(newSubscriptionEntity.getGeneralConditionsContentRevision().getRevision());
                subscription.setGeneralConditionsContentPageId(newSubscriptionEntity.getGeneralConditionsContentRevision().getPageId());
            }

            if (planMode == PlanMode.PUSH) {
                subscription.setType(Subscription.Type.PUSH);
            } else {
                subscription.setType(Subscription.Type.STANDARD);
            }

            try {
                subscription = subscriptionRepository.create(subscription);
            } catch (DuplicateKeyException e) {
                // Created meanwhile by a concurrent request, which the check of the existing subscriptions above cannot see.
                throw planAlreadySubscribed(plan, e);
            }
            if (federatedMtlsCommonName != null) {
                recheckFederatedMtlsSubscribe(executionContext, plan, application, subscription, federatedMtlsCommonName);
            }

            createAudit(
                executionContext,
                referenceId,
                subscription.getReferenceType(),
                application,
                SUBSCRIPTION_CREATED,
                subscription.getCreatedAt(),
                null,
                subscription
            );

            GenericApiModel api = null;
            PrimaryOwnerEntity apiOwner = null;
            String subscriptionsUrl = "";

            // Get API details for API subscriptions
            if (!isApiProduct && apiId != null) {
                api = apiTemplateService.findByIdForTemplates(executionContext, apiId);
                if (api != null) {
                    apiOwner = api.getPrimaryOwner();
                }
            }

            // Build subscriptions URL
            String managementURL = installationAccessQueryService.getConsoleUrl(executionContext.getOrganizationId());
            if (StringUtils.isNotEmpty(managementURL)) {
                // Remove trailing slash if present
                if (managementURL.endsWith("/")) {
                    managementURL = managementURL.substring(0, managementURL.length() - 1);
                }

                String resourceType = isApiProduct ? "api-products" : "apis";
                String resourceId = isApiProduct ? referenceId : (api != null ? api.getId() : null);

                if (resourceId != null) {
                    subscriptionsUrl = String.format(
                        "%s/#!/%s/%s/%s/subscriptions/%s",
                        managementURL,
                        executionContext.getEnvironmentId(),
                        resourceType,
                        resourceId,
                        subscription.getId()
                    );
                }
            }

            if (PlanValidationType.AUTO == genericPlanEntity.getPlanValidation()) {
                ProcessSubscriptionEntity process = new ProcessSubscriptionEntity();
                process.setId(subscription.getId());
                process.setAccepted(true);
                process.setStartingAt(new Date());
                process.setCustomApiKey(customApiKey);
                // Do process
                try {
                    return process(executionContext, process, SUBSCRIPTION_SYSTEM_VALIDATOR);
                } catch (RuntimeException e) {
                    if (isFederated(genericPlanEntity)) {
                        deleteIfNothingWasSent(subscription.getId(), e);
                    }
                    throw e;
                }
            } else {
                SubscriptionEntity paramSubscription = convert(subscription);
                // If the request contains html elements, we remove them
                if (subscription.getRequest() != null) {
                    paramSubscription.setRequest(Jsoup.clean(subscription.getRequest(), Safelist.none()));
                }

                if (isApiProduct) {
                    triggerSubscriptionNotificationsForApiProduct(
                        executionContext,
                        referenceId,
                        application,
                        applicationEntity,
                        genericPlanEntity,
                        paramSubscription,
                        Optional.of(subscriptionsUrl),
                        true,
                        ApiProductHook.SUBSCRIPTION_NEW
                    );
                } else {
                    triggerSubscriptionNotificationsForApi(
                        executionContext,
                        apiId,
                        application,
                        apiOwner,
                        api,
                        genericPlanEntity,
                        applicationEntity,
                        paramSubscription,
                        subscriptionsUrl,
                        ApiHook.SUBSCRIPTION_NEW
                    );
                }
                return convert(subscription);
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(String.format("An error occurs while trying to subscribe to the plan %s", plan), ex);
        }
    }

    private Optional<String> extractAndEncodeClientCertificate(ApplicationEntity applicationEntity) {
        final ApplicationSettings settings = applicationEntity.getSettings();
        if (settings == null || settings.getTls() == null) {
            return Optional.empty();
        }

        List<String> certificates = new ArrayList<>();
        if (settings.getTls().getClientCertificates() != null) {
            certificates.addAll(settings.getTls().getClientCertificates().stream().map(CreateClientCertificate::certificate).toList());
        } else if (settings.getTls().getClientCertificate() != null) {
            certificates.add(settings.getTls().getClientCertificate());
        }

        if (certificates.isEmpty()) {
            return Optional.empty();
        }

        if (certificates.size() == 1) {
            String pem = certificates.getFirst();
            return Optional.of(Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.UTF_8)));
        } else {
            byte[] pkcs7Bundle = PKCS7Utils.createBundle(certificates);
            return Optional.of(Base64.getEncoder().encodeToString(pkcs7Bundle));
        }
    }

    private void triggerSubscriptionNotificationsForApi(
        ExecutionContext executionContext,
        String apiId,
        String applicationId,
        PrimaryOwnerEntity owner,
        GenericApiModel genericApiModel,
        GenericPlanEntity genericPlanEntity,
        ApplicationEntity applicationEntity,
        SubscriptionEntity subscriptionEntity,
        String subscriptionsUrl,
        ApiHook hook
    ) {
        if (owner == null) {
            return;
        }
        NotificationParamsBuilder paramsBuilder = new NotificationParamsBuilder()
            .owner(owner)
            .api(genericApiModel)
            .plan(genericPlanEntity)
            .application(applicationEntity);
        if (subscriptionEntity != null) {
            paramsBuilder.subscription(subscriptionEntity);
            String subscribedBy = subscriptionEntity.getSubscribedBy();
            if (subscribedBy != null) {
                try {
                    UserEntity subscribedByUser = userService.findById(executionContext, subscribedBy);
                    if (subscribedByUser != null) {
                        paramsBuilder.user(subscribedByUser);
                    }
                } catch (Exception e) {
                    log.debug("Could not resolve subscribed-by user {} for API subscription notification params", subscribedBy, e);
                }
            }
        }
        if (subscriptionsUrl != null) {
            paramsBuilder.subscriptionsUrl(subscriptionsUrl);
        }
        triggerSubscriptionNotificationsForApi(executionContext, apiId, applicationId, paramsBuilder.build(), hook);
    }

    private Map<String, Object> buildSubscriptionNotificationParamsForApiProduct(
        ExecutionContext executionContext,
        String apiProductId,
        ApplicationEntity applicationEntity,
        GenericPlanEntity genericPlanEntity,
        SubscriptionEntity subscriptionEntity,
        Optional<String> subscriptionsUrl,
        boolean includeSubscribedByUser
    ) throws TechnicalException {
        Optional<ApiProduct> apiProductOpt = apiProductsRepository.findById(apiProductId);
        if (apiProductOpt.isEmpty()) {
            log.debug("API Product [{}] not found, skipping subscription notification params", apiProductId);
            return Map.of();
        }
        ApiProduct apiProduct = apiProductOpt.get();
        PrimaryOwnerEntity productOwner = null;
        String ownerUserId = getPrimaryOwnerUserIdOrNull(executionContext, apiProductId);
        if (ownerUserId != null) {
            try {
                productOwner = new PrimaryOwnerEntity(userService.findById(executionContext, ownerUserId));
            } catch (Exception e) {
                log.debug("Could not resolve primary owner user {} for API Product notification", ownerUserId, e);
            }
        }
        ApiProductTemplateModel apiProductModel = ApiProductTemplateModel.builder()
            .id(apiProduct.getId())
            .name(apiProduct.getName())
            .version(apiProduct.getVersion() != null ? apiProduct.getVersion() : "")
            .primaryOwner(productOwner)
            .build();
        PrimaryOwnerEntity owner = productOwner != null ? productOwner : applicationEntity.getPrimaryOwner();
        NotificationParamsBuilder paramsBuilder = new NotificationParamsBuilder()
            .apiProduct(apiProductModel)
            .plan(genericPlanEntity)
            .application(applicationEntity)
            .subscription(subscriptionEntity);
        if (owner != null) {
            paramsBuilder.owner(owner);
        }
        subscriptionsUrl.ifPresent(paramsBuilder::subscriptionsUrl);
        if (includeSubscribedByUser) {
            UserDetails authenticatedUser = getAuthenticatedUser();
            if (authenticatedUser != null && authenticatedUser.getId() != null) {
                try {
                    UserEntity subscribedByUser = userService.findById(executionContext, authenticatedUser.getId());
                    if (subscribedByUser != null) {
                        paramsBuilder.user(subscribedByUser);
                    }
                } catch (Exception e) {
                    log.debug("Could not resolve subscribed-by user {} for notification params", authenticatedUser.getId(), e);
                }
            }
        }
        return paramsBuilder.build();
    }

    private void triggerSubscriptionNotificationsForApi(
        ExecutionContext executionContext,
        String apiId,
        String applicationId,
        Map<String, Object> params,
        ApiHook hook
    ) {
        notifierService.trigger(executionContext, hook, NotificationReferenceType.API, apiId, params);
        notifierService.trigger(executionContext, ApplicationHook.valueOf(hook.name()), applicationId, params);
    }

    private void triggerSubscriptionNotificationsForApiProduct(
        ExecutionContext executionContext,
        String apiProductId,
        String applicationId,
        ApplicationEntity applicationEntity,
        GenericPlanEntity genericPlanEntity,
        SubscriptionEntity subscriptionEntity,
        Optional<String> subscriptionsUrl,
        boolean includeSubscribedByUser,
        ApiProductHook hook
    ) throws TechnicalException {
        Map<String, Object> params = buildSubscriptionNotificationParamsForApiProduct(
            executionContext,
            apiProductId,
            applicationEntity,
            genericPlanEntity,
            subscriptionEntity,
            subscriptionsUrl,
            includeSubscribedByUser
        );
        if (!params.isEmpty()) {
            notifierService.trigger(executionContext, hook, apiProductId, params);
            notifierService.trigger(executionContext, ApplicationHook.valueOf(hook.name()), applicationId, params);
        }
    }

    private long countSubscriptionMatchingPredicate(
        ExecutionContext executionContext,
        List<Subscription> subscriptions,
        Predicate<Subscription> onlyValidSubs,
        Predicate<PlanSecurityType> subscriptionPlanSecurityTypePredicate
    ) {
        return subscriptions
            .stream()
            .filter(onlyValidSubs)
            .map(Subscription::getPlan)
            .distinct()
            .map(plan -> planSearchService.findById(executionContext, plan))
            .filter(subPlan -> subPlan.getPlanMode() == PlanMode.STANDARD)
            .filter(subPlan -> {
                PlanSecurity subPlanSecurity = subPlan.getPlanSecurity();
                PlanSecurityType subPlanSecurityType = PlanSecurityType.valueOfLabel(subPlanSecurity.getType());
                return subscriptionPlanSecurityTypePredicate.test(subPlanSecurityType);
            })
            .count();
    }

    private void updateApplicationApiKeyMode(
        final ExecutionContext executionContext,
        PlanSecurityType planSecurityType,
        ApplicationEntity application,
        ApiKeyMode apiKeyModeSelected
    ) {
        // If not an API Key plan, do nothing
        if (planSecurityType != PlanSecurityType.API_KEY) {
            return;
        }
        // If API Key mode already set, do nothing
        if (application.getApiKeyMode() != UNSPECIFIED) {
            return;
        }

        long apiKeySubscriptions = countApiKeySubscriptions(executionContext, application);

        // If apiKeyModeSelected is SHARED, do nothing if there is no subscription
        if (apiKeyModeSelected == SHARED && apiKeySubscriptions == 0) {
            log.debug("Do not set application {} Api Key mode to SHARED, as there is no subscription", application.getId());
            return;
        }
        // If apiKeyModeSelected is SHARED and if there is more than one subscription. Force to EXCLUSIVE
        if (apiKeyModeSelected == SHARED && apiKeySubscriptions > 1) {
            log.debug("Force application {} API Key mode to EXCLUSIVE, as there is more than one subscription", application.getId());
            apiKeyModeSelected = EXCLUSIVE;
        }

        if (apiKeyModeSelected == null && apiKeySubscriptions > 0) {
            apiKeyModeSelected = EXCLUSIVE;
        }

        if (apiKeyModeSelected != null) {
            applicationService.updateApiKeyMode(executionContext, application.getId(), apiKeyModeSelected);
        }
    }

    @Override
    public SubscriptionEntity update(final ExecutionContext executionContext, UpdateSubscriptionEntity updateSubscription) {
        return update(executionContext, updateSubscription, s -> {});
    }

    @Override
    public SubscriptionEntity update(
        final ExecutionContext executionContext,
        UpdateSubscriptionConfigurationEntity subscriptionConfigEntity
    ) {
        try {
            Subscription subscription = subscriptionRepository
                .findById(subscriptionConfigEntity.getSubscriptionId())
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionConfigEntity.getSubscriptionId()));

            if (subscription.getStatus() == Subscription.Status.CLOSED) {
                throw new SubscriptionNotUpdatableException(subscriptionConfigEntity.getSubscriptionId());
            }

            final GenericPlanEntity planEntity = planSearchService.findById(executionContext, subscription.getPlan());

            if (!subscriptionConfigEntity.isUpdateMetadata()) {
                subscriptionConfigEntity.setMetadata(subscription.getMetadata());
            }
            boolean federated = isFederated(planEntity);
            Map<String, String> federatedMetadata = federated
                ? federatedMetadataAfterConsumerUpdate(planEntity, subscriptionConfigEntity.getMetadata(), subscription)
                : null;

            subscriptionValidationService.validateAndSanitize(planEntity, subscriptionConfigEntity);

            Subscription.Status newSubscriptionStatus = requiresNewValidation(planEntity, subscription)
                ? PENDING
                : subscription.getStatus();

            Subscription previousSubscription = new Subscription(subscription);
            subscription.setUpdatedAt(new Date());
            subscription.setStatus(newSubscriptionStatus);
            // Recover from failure or keep previous consumer status
            subscription.setConsumerStatus(
                previousSubscription.getConsumerStatus().equals(Subscription.ConsumerStatus.FAILURE)
                    ? Subscription.ConsumerStatus.STARTED
                    : previousSubscription.getConsumerStatus()
            );
            subscription.setFailureCause(null);
            setSubscriptionConfig(subscriptionConfigEntity.getConfiguration(), subscription);
            subscription.setMetadata(
                federated
                    ? FederatedSubscriptionMetadata.withStoredApimOnlyKeys(federatedMetadata, previousSubscription.getMetadata()).orElse(
                        null
                    )
                    : subscriptionConfigEntity.getMetadata()
            );

            subscription = updateUnlessAlreadySubscribed(subscription, subscription.getPlan());
            String referenceId = planEntity.getReferenceId();
            createAudit(
                executionContext,
                referenceId,
                subscription.getReferenceType(),
                subscription.getApplication(),
                SUBSCRIPTION_UPDATED,
                subscription.getUpdatedAt(),
                previousSubscription,
                subscription
            );

            return convert(subscription);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format(
                    "An error occurs while trying to update subscription %s configuration",
                    subscriptionConfigEntity.getSubscriptionId()
                ),
                ex
            );
        }
    }

    /**
     * The provider's agent identifies what it grants and revokes with some keys of a federated subscription metadata, so
     * these keys keep their stored value. Once the provider has granted the access, the values the API publisher approved
     * are kept as stored too: the consumer cannot change them, and they are not sanitized again. Until then, an absent or
     * empty metadata leaves the stored one unchanged, as on the API publisher side.
     */
    private Map<String, String> federatedMetadataAfterConsumerUpdate(
        GenericPlanEntity plan,
        Map<String, String> requestedMetadata,
        Subscription subscription
    ) {
        if (isGrantedByProvider(subscription)) {
            if (!sameMetadata(requestedMetadata, subscription.getMetadata())) {
                throw new SubscriptionMetadataNotUpdatableException(subscription.getId());
            }
            return subscription.getMetadata();
        }
        if (requestedMetadata == null || requestedMetadata.isEmpty()) {
            return subscription.getMetadata();
        }
        return subscriptionValidationService.mergeFederatedMetadata(plan, requestedMetadata, subscription.getMetadata());
    }

    private static boolean isGrantedByProvider(Subscription subscription) {
        return subscription.getStatus() == Subscription.Status.ACCEPTED || subscription.getStatus() == Subscription.Status.PAUSED;
    }

    private static boolean isFederated(GenericPlanEntity plan) {
        return plan.getDefinitionVersion() == DefinitionVersion.FEDERATED;
    }

    private static boolean sameMetadata(Map<String, String> metadata, Map<String, String> storedMetadata) {
        return Objects.equals(metadata != null ? metadata : Map.of(), storedMetadata != null ? storedMetadata : Map.of());
    }

    /**
     * A federated provider has already granted the access of an accepted or paused subscription: validating it again
     * would subscribe again on the provider.
     */
    private static boolean requiresNewValidation(GenericPlanEntity plan, Subscription subscription) {
        if (plan.getPlanValidation() != MANUAL) {
            return false;
        }
        if (!isFederated(plan)) {
            return true;
        }
        return !isGrantedByProvider(subscription);
    }

    /**
     * For the updates that can make a subscription collide with another active one: a transfer to another plan, a
     * change of PUSH channel, a restore. The repository refuses a second active subscription of the application to the
     * plan (and channel).
     */
    private Subscription updateUnlessAlreadySubscribed(Subscription subscription, String plan) throws TechnicalException {
        try {
            return subscriptionRepository.update(subscription);
        } catch (DuplicateKeyException e) {
            throw planAlreadySubscribed(plan, e);
        }
    }

    private AuditInfo federatedMtlsCaller(ExecutionContext executionContext) {
        return AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .environmentId(executionContext.getEnvironmentId())
            .actor(getAuthenticatedUserAsAuditActor())
            .build();
    }

    /**
     * Re-checks the certificates once the subscription is stored, as a certificate write re-checks the subscriptions once
     * the certificate is stored: of two concurrent writes, at least one sees the other. A certificate stored meanwhile
     * removes this subscription.
     */
    private void recheckFederatedMtlsSubscribe(
        ExecutionContext executionContext,
        String plan,
        String application,
        Subscription subscription,
        String federatedMtlsCommonName
    ) throws TechnicalException {
        try {
            var commonName = federatedMtlsCertificateRulesDomainService
                .checkSubscribe(plan, application, federatedMtlsCaller(executionContext))
                .orElse(null);
            if (!federatedMtlsCommonName.equals(commonName)) {
                throw new ValidationDomainException(
                    "Subscribing to a federated mTLS plan is refused: the application's certificates changed while subscribing",
                    Map.of("applicationId", application, "planId", plan)
                );
            }
        } catch (RuntimeException e) {
            try {
                subscriptionRepository.delete(subscription.getId());
            } catch (TechnicalException | RuntimeException deleteFailure) {
                e.addSuppressed(deleteFailure);
            }
            throw e;
        }
    }

    /**
     * An auto-validated federated subscription whose approval was refused before anything was sent to the provider is
     * removed, so that the consumer can subscribe again: no owner would ever be asked to process it.
     */
    private void deleteIfNothingWasSent(String subscriptionId, RuntimeException refusal) {
        try {
            var stored = subscriptionRepository.findById(subscriptionId);
            if (
                stored.isPresent() &&
                stored.get().getStatus() == Subscription.Status.PENDING &&
                (stored.get().getMetadata() == null ||
                    !stored.get().getMetadata().containsKey(FederatedSubscriptionMetadata.SUBSCRIBE_COMMAND_SENT_AT))
            ) {
                subscriptionRepository.delete(subscriptionId);
                if (refusal instanceof FederatedMtlsApprovalHeldException) {
                    // Nothing retries a deleted subscription: the CN its hold reserved ends with it
                    federatedMtlsWithdrawalDomainService.endHold(subscriptionAdapter.toEntity(stored.get()));
                }
            }
        } catch (TechnicalException | RuntimeException e) {
            refusal.addSuppressed(e);
        }
    }

    private static PlanAlreadySubscribedException planAlreadySubscribed(String plan, DuplicateKeyException cause) {
        // The 400 answer does not tell which subscription the repository refused, nor why.
        log.debug("Plan [{}] already subscribed: the repository refused a second active subscription", plan, cause);
        PlanAlreadySubscribedException exception = new PlanAlreadySubscribedException(plan);
        exception.initCause(cause);
        return exception;
    }

    private void setSubscriptionConfig(final SubscriptionConfigurationEntity subscriptionConfigEntity, final Subscription subscription) {
        if (subscriptionConfigEntity != null) {
            try {
                subscription.setConfiguration(objectMapper.writeValueAsString(subscriptionConfigEntity));
            } catch (IOException ioe) {
                log.error("Unexpected error while generating subscription configuration", ioe);
            }
        }
    }

    @Override
    public SubscriptionEntity updateDaysToExpirationOnLastNotification(String subscriptionId, Integer value) {
        try {
            return subscriptionRepository
                .findById(subscriptionId)
                .map(subscription -> {
                    subscription.setDaysToExpirationOnLastNotification(value);
                    try {
                        return subscriptionRepository.update(subscription);
                    } catch (TechnicalException ex) {
                        throw new TechnicalManagementException(
                            String.format("An error occurs while trying to update subscription %s", subscriptionId),
                            ex
                        );
                    }
                })
                .map(this::convert)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to update subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public SubscriptionEntity update(
        final ExecutionContext executionContext,
        UpdateSubscriptionEntity updateSubscription,
        Consumer<Subscription> subscriptionTransformer
    ) {
        try {
            log.debug("Update subscription {}", updateSubscription.getId());

            Subscription subscription = subscriptionRepository
                .findById(updateSubscription.getId())
                .orElseThrow(() -> new SubscriptionNotFoundException(updateSubscription.getId()));

            if (
                subscription.getStatus() == Subscription.Status.ACCEPTED ||
                subscription.getStatus() == PENDING ||
                subscription.getStatus() == Subscription.Status.PAUSED
            ) {
                final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());

                boolean federated = isFederated(genericPlanEntity);
                Map<String, String> federatedMetadata = null;
                if (federated) {
                    Map<String, String> requestedMetadata = updateSubscription.getMetadata();
                    // The Management API v2 model turns an absent metadata into an empty map: both leave it unchanged.
                    federatedMetadata = requestedMetadata == null || requestedMetadata.isEmpty()
                        ? subscription.getMetadata()
                        : subscriptionValidationService.mergeFederatedMetadata(
                            genericPlanEntity,
                            requestedMetadata,
                            subscription.getMetadata()
                        );
                    // Otherwise validateAndSanitize would sanitize the requested map a second time, reserved keys included, which the
                    // merge keeps as stored.
                    updateSubscription.setMetadata(null);
                }

                subscriptionValidationService.validateAndSanitize(genericPlanEntity, updateSubscription, subscription.getApplication());

                Subscription previousSubscription = new Subscription(subscription);
                setSubscriptionConfig(updateSubscription.getConfiguration(), subscription);
                subscription.setMetadata(
                    federated
                        ? FederatedSubscriptionMetadata.withStoredApimOnlyKeys(
                            federatedMetadata,
                            previousSubscription.getMetadata()
                        ).orElse(null)
                        : updateSubscription.getMetadata()
                );
                subscription.setUpdatedAt(new Date());
                subscription.setStartingAt(updateSubscription.getStartingAt());
                subscription.setEndingAt(updateSubscription.getEndingAt());
                // Reset info about pre expiration notification as the expiration date has changed
                subscription.setDaysToExpirationOnLastNotification(null);
                subscriptionTransformer.accept(subscription);

                subscription = updateUnlessAlreadySubscribed(subscription, subscription.getPlan());
                String referenceId = genericPlanEntity.getReferenceId();
                createAudit(
                    executionContext,
                    referenceId,
                    subscription.getReferenceType(),
                    subscription.getApplication(),
                    SUBSCRIPTION_UPDATED,
                    subscription.getUpdatedAt(),
                    previousSubscription,
                    subscription
                );

                // Update the expiration date for not yet revoked api-keys relative to this subscription (except for shared API Keys)
                PlanSecurity planSecurity = genericPlanEntity.getPlanSecurity();
                if (planSecurity != null) {
                    Date endingAt = subscription.getEndingAt();
                    PlanSecurityType planSecurityType = PlanSecurityType.valueOfLabel(planSecurity.getType());
                    if (planSecurityType == PlanSecurityType.API_KEY && endingAt != null) {
                        streamActiveApiKeys(executionContext, subscription.getId())
                            .filter(apiKey -> !apiKey.getApplication().hasApiKeySharedMode())
                            .forEach(apiKey -> {
                                apiKey.setExpireAt(endingAt);
                                apiKeyService.update(executionContext, apiKey);
                            });
                    }
                }

                return convert(subscription);
            }

            throw new SubscriptionNotUpdatableException(updateSubscription.getId());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to update subscription %s", updateSubscription.getId()),
                ex
            );
        }
    }

    SubscriptionEntity process(final ExecutionContext executionContext, ProcessSubscriptionEntity processSubscription, String userId) {
        log.debug("Subscription {} processed by {}", processSubscription.getId(), userId);

        var auditInfo = AuditInfo.builder()
            .organizationId(executionContext.getOrganizationId())
            .environmentId(executionContext.getEnvironmentId())
            .actor(getAuthenticatedUserAsAuditActor())
            .build();
        io.gravitee.apim.core.subscription.model.SubscriptionEntity result;

        if (processSubscription.isAccepted()) {
            result = acceptSubscriptionDomainService.autoAccept(
                processSubscription.getId(),
                processSubscription.getStartingAt() != null
                    ? processSubscription.getStartingAt().toInstant().atZone(ZoneId.systemDefault())
                    : null,
                processSubscription.getEndingAt() != null
                    ? processSubscription.getEndingAt().toInstant().atZone(ZoneId.systemDefault())
                    : null,
                processSubscription.getReason(),
                processSubscription.getCustomApiKey(),
                auditInfo
            );
        } else {
            result = rejectSubscriptionDomainService.reject(processSubscription.getId(), processSubscription.getReason(), auditInfo);
        }

        return subscriptionAdapter.map(result);
    }

    @Override
    public SubscriptionEntity fail(String subscriptionId, String failureCause) {
        try {
            log.debug("Fail subscription {}", subscriptionId);

            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));

            final Date now = new Date();
            subscription.setUpdatedAt(now);
            subscription.setConsumerPausedAt(null);
            subscription.setConsumerStatus(Subscription.ConsumerStatus.FAILURE);
            subscription.setFailureCause(failureCause);
            subscription = subscriptionRepository.update(subscription);
            SubscriptionEntity result = convert(subscription);
            // send notification to subscriber
            EnvironmentEntity environmentEntity = environmentService.findById(subscription.getEnvironmentId());
            ExecutionContext executionContext = new ExecutionContext(environmentEntity.getOrganizationId(), environmentEntity.getId());
            final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
            final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
            String referenceId = genericPlanEntity.getReferenceId();
            boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            GenericApiModel genericApiModel = null;
            if (!isApiProduct && referenceId != null) {
                genericApiModel = apiTemplateService.findByIdForTemplates(executionContext, referenceId);
            }
            final PrimaryOwnerEntity owner = application.getPrimaryOwner();
            if (isApiProduct) {
                triggerSubscriptionNotificationsForApiProduct(
                    executionContext,
                    referenceId,
                    application.getId(),
                    application,
                    genericPlanEntity,
                    result,
                    Optional.empty(),
                    false,
                    ApiProductHook.SUBSCRIPTION_FAILED
                );
            } else if (owner != null) {
                triggerSubscriptionNotificationsForApi(
                    executionContext,
                    referenceId,
                    application.getId(),
                    owner,
                    genericApiModel,
                    genericPlanEntity,
                    application,
                    result,
                    null,
                    ApiHook.SUBSCRIPTION_FAILED
                );
            }

            return result;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to fail subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public SubscriptionEntity notifyError(String subscriptionId, String failureCause) {
        try {
            log.debug("Failed subscription Notification{}", subscriptionId);
            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));
            final Date now = new Date();
            subscription.setUpdatedAt(now);
            subscription.setConsumerPausedAt(null);
            subscription.setFailureCause(failureCause);
            subscription = subscriptionRepository.update(subscription);
            SubscriptionEntity result = convert(subscription);
            // send notification to subscriber
            EnvironmentEntity environmentEntity = environmentService.findById(subscription.getEnvironmentId());
            ExecutionContext executionContext = new ExecutionContext(environmentEntity.getOrganizationId(), environmentEntity.getId());
            final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
            final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
            String referenceId = genericPlanEntity.getReferenceId();
            boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            GenericApiModel genericApiModel = null;
            if (!isApiProduct && referenceId != null) {
                genericApiModel = apiTemplateService.findByIdForTemplates(executionContext, referenceId);
            }
            final PrimaryOwnerEntity owner = application.getPrimaryOwner();
            if (isApiProduct) {
                triggerSubscriptionNotificationsForApiProduct(
                    executionContext,
                    referenceId,
                    application.getId(),
                    application,
                    genericPlanEntity,
                    result,
                    Optional.empty(),
                    false,
                    ApiProductHook.SUBSCRIPTION_FAILED
                );
            } else if (owner != null) {
                triggerSubscriptionNotificationsForApi(
                    executionContext,
                    referenceId,
                    application.getId(),
                    owner,
                    genericApiModel,
                    genericPlanEntity,
                    application,
                    result,
                    null,
                    ApiHook.SUBSCRIPTION_FAILED
                );
            }

            return result;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to fail subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public SubscriptionEntity pauseConsumer(ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Pause subscription {} by consumer", subscriptionId);

            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));

            final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
            final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
            String referenceId = genericPlanEntity.getReferenceId();
            boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            if (!isApiProduct && referenceId != null) {
                validateConsumerStatus(subscription, apiSearchService.findGenericById(executionContext, referenceId, false, false, false));
            }

            // Here, do not care about the status managed by the publisher. The subscription will be active on the gateway if consumerStatus == ACTIVE and status == ACCEPTED
            if (subscription.canBeStoppedByConsumer()) {
                Subscription previousSubscription = new Subscription(subscription);
                final Date now = new Date();
                subscription.setUpdatedAt(now);
                subscription.setConsumerPausedAt(now);
                subscription.setConsumerStatus(Subscription.ConsumerStatus.STOPPED);

                subscription = subscriptionRepository.update(subscription);

                createAudit(
                    executionContext,
                    referenceId,
                    subscription.getReferenceType(),
                    subscription.getApplication(),
                    SUBSCRIPTION_PAUSED_BY_CONSUMER,
                    subscription.getUpdatedAt(),
                    previousSubscription,
                    subscription
                );

                // active API Keys are automatically paused (if they are not shared)
                pauseNonSharedApiKeys(executionContext, subscription, application);
                return convert(subscription);
            }
            throw new SubscriptionNotPausableException(subscription);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to pause subscription %s by consumer", subscriptionId),
                ex
            );
        }
    }

    private void pauseNonSharedApiKeys(ExecutionContext executionContext, Subscription subscription, ApplicationEntity application) {
        streamActiveApiKeys(executionContext, subscription.getId()).forEach(apiKey -> {
            // Only paused key if the applicatio is not using shared API Key
            if (!application.hasApiKeySharedMode()) {
                apiKey.setPaused(true);
            }
            // Anyway update the shared key updateAt timestamp to detect changes
            apiKeyService.update(executionContext, apiKey);
        });
    }

    @Override
    public SubscriptionEntity pause(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Pause subscription {}", subscriptionId);

            Subscription subscription = findSubscriptionInEnvironment(executionContext, subscriptionId);

            if (subscription.getStatus() == Subscription.Status.ACCEPTED) {
                Subscription previousSubscription = new Subscription(subscription);
                final Date now = new Date();
                subscription.setUpdatedAt(now);
                subscription.setPausedAt(now);
                subscription.setStatus(Subscription.Status.PAUSED);

                subscription = subscriptionRepository.update(subscription);

                // Send an email to subscriber
                final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
                final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
                String referenceId = genericPlanEntity.getReferenceId();
                boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
                GenericApiModel genericApiModel = null;
                if (!isApiProduct && referenceId != null) {
                    genericApiModel = apiTemplateService.findByIdForTemplates(executionContext, referenceId);
                }
                final PrimaryOwnerEntity owner = application.getPrimaryOwner();
                if (isApiProduct) {
                    triggerSubscriptionNotificationsForApiProduct(
                        executionContext,
                        referenceId,
                        application.getId(),
                        application,
                        genericPlanEntity,
                        convert(subscription),
                        Optional.empty(),
                        false,
                        ApiProductHook.SUBSCRIPTION_PAUSED
                    );
                } else if (owner != null) {
                    triggerSubscriptionNotificationsForApi(
                        executionContext,
                        referenceId,
                        application.getId(),
                        owner,
                        genericApiModel,
                        genericPlanEntity,
                        application,
                        convert(subscription),
                        null,
                        ApiHook.SUBSCRIPTION_PAUSED
                    );
                }
                createAudit(
                    executionContext,
                    referenceId,
                    subscription.getReferenceType(),
                    subscription.getApplication(),
                    SUBSCRIPTION_PAUSED,
                    subscription.getUpdatedAt(),
                    previousSubscription,
                    subscription
                );

                // active API Keys are automatically paused (if they are not shared)
                pauseNonSharedApiKeys(executionContext, subscription, application);

                return convert(subscription);
            }

            throw new SubscriptionNotPausableException(subscription);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to pause subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public SubscriptionEntity resumeConsumer(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Resume subscription by {} by consumer", subscriptionId);

            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));

            final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
            String referenceId = genericPlanEntity.getReferenceId();
            boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            if (!isApiProduct && referenceId != null) {
                validateConsumerStatus(subscription, apiSearchService.findGenericById(executionContext, referenceId, false, false, false));
            }

            if (subscription.canBeStartedByConsumer()) {
                return resumeSubscription(executionContext, subscription, referenceId);
            }

            throw new SubscriptionNotPausedException(subscription);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to resume subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public SubscriptionEntity resumeFailed(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Resume failed subscription by {} by consumer", subscriptionId);

            Subscription subscription = findSubscriptionInEnvironment(executionContext, subscriptionId);

            Subscription.ConsumerStatus consumerStatus = subscription.getConsumerStatus();

            if (!Subscription.ConsumerStatus.FAILURE.equals(consumerStatus)) {
                throw new SubscriptionFailureCustomerStatusRequiredException();
            }

            String referenceId = subscription.getIdentifier();
            boolean isApiProduct = subscription.getReferenceType() == SubscriptionReferenceType.API_PRODUCT;
            if (!isApiProduct && referenceId != null) {
                checkApiDefinitionVersion(
                    subscription,
                    apiSearchService.findGenericById(executionContext, referenceId, false, false, false)
                );
            }

            return resumeSubscription(executionContext, subscription, referenceId);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to resume subscription %s", subscriptionId),
                ex
            );
        }
    }

    private Subscription findSubscriptionInEnvironment(ExecutionContext executionContext, String subscriptionId) throws TechnicalException {
        return subscriptionRepository
            .findById(subscriptionId)
            .filter(subscription -> executionContext.getEnvironmentId().equals(subscription.getEnvironmentId()))
            .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));
    }

    private SubscriptionEntity resumeSubscription(ExecutionContext executionContext, Subscription subscription, String referenceId)
        throws TechnicalException {
        Subscription previousSubscription = new Subscription(subscription);
        final Date now = new Date();
        subscription.setUpdatedAt(now);
        subscription.setConsumerPausedAt(null);
        subscription.setFailureCause(null);
        subscription.setConsumerStatus(Subscription.ConsumerStatus.STARTED);

        subscription = subscriptionRepository.update(subscription);

        createAudit(
            executionContext,
            referenceId,
            subscription.getReferenceType(),
            subscription.getApplication(),
            SUBSCRIPTION_RESUMED_BY_CONSUMER,
            subscription.getUpdatedAt(),
            previousSubscription,
            subscription
        );

        // active API Keys are automatically unpause
        resumeApiKeys(executionContext, subscription);

        return convert(subscription);
    }

    private void resumeApiKeys(ExecutionContext executionContext, Subscription subscription) {
        streamActiveApiKeys(executionContext, subscription.getId()).forEach(apiKey -> {
            apiKey.setPaused(false);
            apiKeyService.update(executionContext, apiKey);
        });
    }

    private static void validateConsumerStatus(Subscription subscription, GenericApiEntity api) {
        if (subscription.getConsumerStatus() == Subscription.ConsumerStatus.FAILURE) {
            throw new SubscriptionFailureException(subscription);
        }
        checkApiDefinitionVersion(subscription, api);
    }

    private static void checkApiDefinitionVersion(Subscription subscription, GenericApiEntity api) {
        if (!DefinitionVersion.V4.equals(api.getDefinitionVersion())) {
            throw new SubscriptionConsumerStatusNotUpdatableException(
                subscription,
                SubscriptionConsumerStatusNotUpdatableException.Cause.DEFINITION_NOT_V4
            );
        }
        if (
            !(api instanceof io.gravitee.rest.api.model.v4.api.ApiEntity v4Api) ||
            v4Api.getListeners() == null ||
            v4Api
                .getListeners()
                .stream()
                .noneMatch(l -> l.getType().equals(ListenerType.SUBSCRIPTION))
        ) {
            throw new SubscriptionConsumerStatusNotUpdatableException(
                subscription,
                SubscriptionConsumerStatusNotUpdatableException.Cause.NO_SUBSCRIPTION_LISTENER
            );
        }
    }

    @Override
    public SubscriptionEntity resume(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Resume subscription {}", subscriptionId);

            Subscription subscription = findSubscriptionInEnvironment(executionContext, subscriptionId);

            if (subscription.getStatus() == Subscription.Status.PAUSED) {
                applicationPrimaryOwnerDomainService.assertNotSuspended(
                    executionContext.getOrganizationId(),
                    subscription.getApplication()
                );
                Subscription previousSubscription = new Subscription(subscription);
                final Date now = new Date();
                subscription.setUpdatedAt(now);
                subscription.setPausedAt(null);
                subscription.setStatus(Subscription.Status.ACCEPTED);

                subscription = subscriptionRepository.update(subscription);

                // Send an email to subscriber
                final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
                final GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
                String referenceId = genericPlanEntity.getReferenceId();
                boolean isApiProduct = genericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
                GenericApiModel genericApiModel = null;
                if (!isApiProduct && referenceId != null) {
                    genericApiModel = apiTemplateService.findByIdForTemplates(executionContext, referenceId);
                }
                final PrimaryOwnerEntity owner = application.getPrimaryOwner();
                if (isApiProduct) {
                    triggerSubscriptionNotificationsForApiProduct(
                        executionContext,
                        referenceId,
                        application.getId(),
                        application,
                        genericPlanEntity,
                        convert(subscription),
                        Optional.empty(),
                        false,
                        ApiProductHook.SUBSCRIPTION_RESUMED
                    );
                } else if (owner != null) {
                    triggerSubscriptionNotificationsForApi(
                        executionContext,
                        referenceId,
                        application.getId(),
                        owner,
                        genericApiModel,
                        genericPlanEntity,
                        application,
                        convert(subscription),
                        null,
                        ApiHook.SUBSCRIPTION_RESUMED
                    );
                }
                createAudit(
                    executionContext,
                    referenceId,
                    subscription.getReferenceType(),
                    subscription.getApplication(),
                    SUBSCRIPTION_RESUMED,
                    subscription.getUpdatedAt(),
                    previousSubscription,
                    subscription
                );

                // active API Keys are automatically unpause
                resumeApiKeys(executionContext, subscription);

                return convert(subscription);
            }

            throw new SubscriptionNotPausedException(subscription);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to resume subscription %s", subscriptionId),
                ex
            );
        }
    }

    /**
     * Restore a closed subscription in PENDING status. A closed or rejected federated mTLS subscription is refused with
     * {@link SubscriptionNotRestorableException}: subscribing again checks the application certificates. So is a federated
     * subscription whose access may still be live in the provider, until that access is deleted.
     */
    @Override
    public SubscriptionEntity restore(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Restore subscription {}", subscriptionId);

            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));

            final boolean closedOrRejected =
                subscription.getStatus() == Subscription.Status.CLOSED || subscription.getStatus() == Subscription.Status.REJECTED;

            // A federated mTLS subscription stays closed or rejected: a restore would skip the certificate rules checked on
            // subscribe.
            if (closedOrRejected && subscription.getFederatedMtlsCommonName() != null) {
                throw new SubscriptionNotRestorableException(subscriptionId);
            }

            if (closedOrRejected) {
                // Restoring forgets the provider access status, the only record of an access the provider may still hold.
                if (
                    federatedSubscriptionStatusCrudService
                        .findBySubscriptionId(subscriptionId)
                        .filter(FederatedSubscriptionStatus::accessLeftInProvider)
                        .isPresent()
                ) {
                    throw SubscriptionNotRestorableException.accessLeftInProvider(subscriptionId);
                }

                Subscription previousSubscription = new Subscription(subscription);
                final Date now = new Date();
                subscription.setUpdatedAt(now);
                subscription.setPausedAt(null);
                subscription.setStatus(Subscription.Status.PENDING);

                subscription = updateUnlessAlreadySubscribed(subscription, subscription.getPlan());
                // What the provider reported belongs to the closed access: the restored subscription gets a new one once accepted.
                federatedSubscriptionStatusCrudService.delete(subscriptionId);

                createAudit(
                    executionContext,
                    subscription.getReferenceId(),
                    subscription.getReferenceType(),
                    subscription.getApplication(),
                    SUBSCRIPTION_RESUMED,
                    subscription.getUpdatedAt(),
                    previousSubscription,
                    subscription
                );

                // active API Keys are automatically unpause
                streamActiveApiKeys(executionContext, subscription.getId()).forEach(apiKey -> {
                    apiKey.setPaused(false);
                    apiKeyService.update(executionContext, apiKey);
                });

                return convert(subscription);
            }

            throw new SubscriptionNotClosedException(subscriptionId);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to restore subscription %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public void delete(final ExecutionContext executionContext, String subscriptionId) {
        try {
            log.debug("Delete subscription {}", subscriptionId);

            Subscription subscription = subscriptionRepository
                .findById(subscriptionId)
                .orElseThrow(() -> new SubscriptionNotFoundException(subscriptionId));

            // Delete API Keys
            apiKeyService.findBySubscription(executionContext, subscriptionId).forEach(apiKey -> apiKeyService.delete(apiKey.getKey()));

            // Delete subscription
            subscriptionRepository.delete(subscriptionId);
            federatedSubscriptionStatusCrudService.delete(subscriptionId);
            createAudit(
                executionContext,
                subscription.getReferenceId(),
                subscription.getReferenceType(),
                subscription.getApplication(),
                SUBSCRIPTION_DELETED,
                subscription.getUpdatedAt(),
                subscription,
                null
            );
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to delete subscription: %s", subscriptionId),
                ex
            );
        }
    }

    @Override
    public Collection<SubscriptionEntity> search(final ExecutionContext executionContext, SubscriptionQuery query) {
        try {
            log.debug("Search subscriptions {}", query);

            final SubscriptionCriteria.SubscriptionCriteriaBuilder builder = toSubscriptionCriteriaBuilder(query);

            Set<String> subscriptionsIds = null;
            if (query.getApiKey() != null && !query.getApiKey().isEmpty()) {
                if (query.getApis() != null && query.getApis().size() == 1) {
                    // Search by API & API Key
                    final ApiKeyEntity apiKey = apiKeyService.findByKeyAndApi(
                        executionContext,
                        query.getApiKey(),
                        query.getApis().iterator().next()
                    );
                    if (apiKey != null) {
                        subscriptionsIds = apiKey.getSubscriptions().stream().map(SubscriptionEntity::getId).collect(Collectors.toSet());
                    }
                } else {
                    // Search by API Key
                    List<ApiKeyEntity> apiKeys = apiKeyService.findByKey(executionContext, query.getApiKey());
                    if (apiKeys != null) {
                        subscriptionsIds = apiKeys
                            .stream()
                            .flatMap(apiKeyEntity -> apiKeyEntity.getSubscriptions().stream())
                            .map(SubscriptionEntity::getId)
                            .collect(Collectors.toSet());
                    }
                }
            }
            builder.ids(subscriptionsIds);

            var criteria = builder.build();
            var subscriptions = query.getSortable() == null
                ? subscriptionRepository.search(criteria)
                : subscriptionRepository.search(criteria, convert(query.getSortable()));
            Stream<SubscriptionEntity> subscriptionsStream = subscriptions.stream().map(this::convert);

            return subscriptionsStream.collect(toList());
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to search for subscriptions: %s", query),
                ex
            );
        }
    }

    @Override
    public Page<SubscriptionEntity> search(ExecutionContext executionContext, SubscriptionQuery query, Pageable pageable) {
        return search(executionContext, query, pageable, false, false);
    }

    @Override
    public Page<SubscriptionEntity> search(
        ExecutionContext executionContext,
        SubscriptionQuery query,
        Pageable pageable,
        boolean fillApiKey,
        boolean fillPlanSecurityType
    ) {
        try {
            log.debug("Search pageable subscriptions {}", query);

            if (query.getApiKey() != null && !query.getApiKey().isEmpty()) {
                List<SubscriptionEntity> filteredSubscriptions = apiKeyService
                    .findByKey(executionContext, query.getApiKey())
                    .stream()
                    .flatMap(apiKey -> findByIdIn(apiKey.getSubscriptionIds()).stream())
                    .filter(
                        subscription ->
                            query.matchesApi(subscription.getReferenceId()) &&
                            query.matchesReference(subscription.getReferenceId(), subscription.getReferenceType()) &&
                            query.matchesApplication(subscription.getApplication()) &&
                            query.matchesPlan(subscription.getPlan()) &&
                            query.matchesStatus(subscription.getStatus())
                    )
                    .collect(toList());

                return new Page<>(filteredSubscriptions, 1, filteredSubscriptions.size(), filteredSubscriptions.size());
            } else {
                final SubscriptionCriteria.SubscriptionCriteriaBuilder builder = toSubscriptionCriteriaBuilder(query);

                var pageSubscription = subscriptionRepository
                    .search(
                        builder.build(),
                        convert(query.getSortable()),
                        new PageableBuilder().pageNumber(pageable.getPageNumber() - 1).pageSize(pageable.getPageSize()).build()
                    )
                    .map(this::convert);

                List<SubscriptionEntity> subscriptions = pageSubscription.getContent();

                if (fillPlanSecurityType) {
                    fillPlanSecurityType(executionContext, subscriptions);
                }
                if (fillApiKey) {
                    fillApiKeys(executionContext, subscriptions);
                }

                return new Page<>(
                    subscriptions,
                    pageSubscription.getPageNumber() + 1,
                    (int) pageSubscription.getPageElements(),
                    pageSubscription.getTotalElements()
                );
            }
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to search for pageable subscriptions: %s", query),
                ex
            );
        }
    }

    private void fillPlanSecurityType(ExecutionContext executionContext, List<SubscriptionEntity> subscriptions) {
        Map<String, List<SubscriptionEntity>> subscriptionsByPlan = subscriptions
            .stream()
            .filter(subscription -> subscription.getPlan() != null)
            .collect(groupingBy(SubscriptionEntity::getPlan));

        planSearchService
            .findByIdIn(executionContext, subscriptionsByPlan.keySet())
            .forEach(plan -> {
                PlanSecurity planSecurity = plan.getPlanSecurity();
                if (planSecurity != null) {
                    PlanSecurityType planSecurityType = PlanSecurityType.valueOfLabel(planSecurity.getType());
                    subscriptionsByPlan.get(plan.getId()).forEach(subscription -> subscription.setSecurity(planSecurityType.name()));
                }
            });
    }

    private void fillApiKeys(ExecutionContext executionContext, List<SubscriptionEntity> subscriptions) {
        subscriptions.forEach(subscriptionEntity -> {
            final List<String> keys = streamActiveApiKeys(executionContext, subscriptionEntity.getId())
                .map(ApiKeyEntity::getKey)
                .collect(toList());
            subscriptionEntity.setKeys(keys);
        });
    }

    private SubscriptionCriteria.SubscriptionCriteriaBuilder toSubscriptionCriteriaBuilder(SubscriptionQuery query) {
        SubscriptionCriteria.SubscriptionCriteriaBuilder builder = SubscriptionCriteria.builder()
            .applications(query.getApplications())
            .plans(query.getPlans())
            .from(query.getFrom())
            .to(query.getTo())
            .endingAtAfter(query.getEndingAtAfter())
            .endingAtBefore(query.getEndingAtBefore())
            .includeWithoutEnd(query.isIncludeWithoutEnd())
            .excludedApis(query.getExcludedApis());

        if (query.getReferenceTypes() != null && !query.getReferenceTypes().isEmpty()) {
            builder.referenceTypes(
                query
                    .getReferenceTypes()
                    .stream()
                    .map(type -> SubscriptionReferenceType.valueOf(type.name()))
                    .collect(toSet())
            );
            builder.apis(query.getApis());
            builder.apiProducts(query.getApiProducts());
        } else if (query.getReferenceId() != null && query.getReferenceType() != null) {
            builder.referenceIds(Collections.singleton(query.getReferenceId()));
            builder.referenceType(SubscriptionReferenceType.valueOf(query.getReferenceType().name()));
            if (query.getReferenceType() == GenericPlanEntity.ReferenceType.API) {
                builder.apis(Collections.singleton(query.getReferenceId()));
            }
        } else if (
            query.getReferenceType() != null && query.getReferenceId() == null && (query.getApis() == null || query.getApis().isEmpty())
        ) {
            // Filter by reference type only (e.g. Portal: API subscriptions only)
            builder.referenceType(SubscriptionReferenceType.valueOf(query.getReferenceType().name()));
        } else if (query.getApis() != null && !query.getApis().isEmpty()) {
            builder.referenceIds(query.getApis());
            builder.referenceType(SubscriptionReferenceType.API);
            builder.apis(query.getApis());
        } else if (query.getApiProducts() != null && !query.getApiProducts().isEmpty()) {
            builder.referenceIds(query.getApiProducts());
            builder.referenceType(SubscriptionReferenceType.API_PRODUCT);
        }

        if (query.getStatuses() != null) {
            builder.statuses(query.getStatuses().stream().map(Enum::name).collect(toSet()));
        }

        if (query.getPlanSecurityTypes() != null) {
            builder.planSecurityTypes(query.getPlanSecurityTypes());
        }

        return builder;
    }

    /** A federated plan the latest ingest no longer found is kept for its subscriptions but takes no new one. */
    private static boolean isNotFoundInProvider(GenericPlanEntity plan) {
        return plan instanceof BasePlanEntity basePlan && basePlan.getNotFoundInProviderSince() != null;
    }

    @Override
    public SubscriptionEntity transfer(
        ExecutionContext executionContext,
        final TransferSubscriptionEntity transferSubscription,
        String userId
    ) {
        try {
            log.debug("Subscription {} transferred by {}", transferSubscription.getId(), userId);

            GenericPlanEntity transferGenericPlanEntity = planSearchService.findById(executionContext, transferSubscription.getPlan());

            Subscription subscription = subscriptionRepository
                .findById(transferSubscription.getId())
                .orElseThrow(() -> new SubscriptionNotFoundException(transferSubscription.getId()));
            GenericPlanEntity subscriptionGenericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
            String transferReferenceId = transferGenericPlanEntity.getReferenceId();
            String subscriptionReferenceId = subscription.getIdentifier();
            if (
                !transferReferenceId.equals(subscriptionReferenceId) || //Don't transfer to another API/API Product
                transferGenericPlanEntity.getPlanStatus() != PlanStatus.PUBLISHED || //Don't transfer to a non published plan
                (transferGenericPlanEntity.getPlanSecurity() == null && subscriptionGenericPlanEntity.getPlanSecurity() != null) || //Don't transfer to a plan with security (Mode STANDARD) if the plan to transfer has no security (Mode PUSH)
                (transferGenericPlanEntity.getPlanSecurity() != null && subscriptionGenericPlanEntity.getPlanSecurity() == null) || //Don't transfer to a plan with no security (Mode PUSH) if the plan to transfer has security (Mode STANDARD)
                (transferGenericPlanEntity.getPlanSecurity() != null &&
                    !transferGenericPlanEntity
                        .getPlanSecurity()
                        .getType()
                        .equals(subscriptionGenericPlanEntity.getPlanSecurity().getType())) || //Don't transfer to a plan with a different security type (Both mode STANDARD)
                (transferGenericPlanEntity.getGeneralConditions() != null && !transferGenericPlanEntity.getGeneralConditions().isEmpty()) || //Don't transfer to a plan with general conditions
                isNotFoundInProvider(transferGenericPlanEntity)
            ) {
                throw new TransferNotAllowedException(transferGenericPlanEntity.getId());
            }

            Subscription previousSubscription = new Subscription(subscription);

            subscription.setUpdatedAt(new Date());
            subscription.setPlan(transferSubscription.getPlan());

            subscription = updateUnlessAlreadySubscribed(subscription, transferSubscription.getPlan());
            // Properly update underlying api key to redeploy them on the gateway
            Set<ApiKey> apiKeys = apiKeyRepository.findBySubscription(subscription.getId());
            if (apiKeys != null) {
                for (ApiKey apiKey : apiKeys) {
                    if (
                        (apiKey.getSubscriptions() != null && apiKey.getSubscriptions().contains(transferSubscription.getId())) ||
                        (apiKey.getSubscription() != null && apiKey.getSubscription().equals(transferSubscription.getId()))
                    ) {
                        apiKey.setUpdatedAt(new Date());
                        if (apiKey.getPlan() != null) {
                            apiKey.setPlan(transferSubscription.getPlan());
                        }
                        apiKeyRepository.update(apiKey);
                    }
                }
            }
            final ApplicationEntity application = applicationService.findById(executionContext, subscription.getApplication());
            final String referenceId = subscriptionGenericPlanEntity.getReferenceId();
            boolean isApiProduct = subscriptionGenericPlanEntity.getReferenceType() == GenericPlanEntity.ReferenceType.API_PRODUCT;
            GenericApiModel genericApiModel = null;
            if (!isApiProduct && referenceId != null) {
                genericApiModel = apiTemplateService.findByIdForTemplates(executionContext, referenceId);
            }
            final PrimaryOwnerEntity owner = application.getPrimaryOwner();
            createAudit(
                executionContext,
                referenceId,
                subscription.getReferenceType(),
                subscription.getApplication(),
                SUBSCRIPTION_UPDATED,
                subscription.getUpdatedAt(),
                previousSubscription,
                subscription
            );

            SubscriptionEntity subscriptionEntity = convert(subscription);

            if (isApiProduct) {
                triggerSubscriptionNotificationsForApiProduct(
                    executionContext,
                    referenceId,
                    application.getId(),
                    application,
                    subscriptionGenericPlanEntity,
                    subscriptionEntity,
                    Optional.empty(),
                    false,
                    ApiProductHook.SUBSCRIPTION_TRANSFERRED
                );
            } else if (owner != null) {
                triggerSubscriptionNotificationsForApi(
                    executionContext,
                    referenceId,
                    application.getId(),
                    owner,
                    genericApiModel,
                    subscriptionGenericPlanEntity,
                    application,
                    subscriptionEntity,
                    null,
                    ApiHook.SUBSCRIPTION_TRANSFERRED
                );
            }
            return subscriptionEntity;
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to transfer subscription %s by %s", transferSubscription.getId(), userId),
                ex
            );
        }
    }

    @Override
    public String exportAsCsv(Collection<SubscriptionEntity> subscriptions, Map<String, Map<String, Object>> metadata) {
        final StringBuilder sb = new StringBuilder();
        prepareSubscriptionCsvHeaders(sb);
        if (subscriptions == null || subscriptions.isEmpty()) {
            return sb.toString();
        }
        prepareSubscriptionCsvRows(subscriptions, metadata, sb);
        return sb.toString();
    }

    private void prepareSubscriptionCsvRows(
        Collection<SubscriptionEntity> subscriptions,
        Map<String, Map<String, Object>> metadata,
        StringBuilder sb
    ) {
        for (final SubscriptionEntity subscription : subscriptions) {
            final Object plan = metadata.get(subscription.getPlan());
            Collection<String> cells = new ArrayList<>();
            cells.add(getName(plan));
            final Object application = metadata.get(subscription.getApplication());
            cells.add(getName(application));

            prepareDateCell(subscription.getCreatedAt(), cells);
            prepareDateCell(subscription.getProcessedAt(), cells);
            prepareDateCell(subscription.getStartingAt(), cells);
            prepareDateCell(subscription.getEndingAt(), cells);

            cells.add(subscription.getStatus().name());
            sb.append(String.join(separator, cells)).append(lineSeparator());
        }
    }

    private void prepareDateCell(Date date, Collection<String> cells) {
        if (date != null) {
            cells.add(dateFormatter.format(date));
        } else {
            cells.add("");
        }
    }

    private void prepareSubscriptionCsvHeaders(StringBuilder sb) {
        sb.append("Plan");
        sb.append(separator);
        sb.append("Application");
        sb.append(separator);
        sb.append("Creation date");
        sb.append(separator);
        sb.append("Process date");
        sb.append(separator);
        sb.append("Start date");
        sb.append(separator);
        sb.append("End date date");
        sb.append(separator);
        sb.append("Status");
        sb.append(lineSeparator());
    }

    @Override
    public Set<String> findReferenceIdsOrderByNumberOfSubscriptions(SubscriptionQuery query, Order order) {
        try {
            return subscriptionRepository.findReferenceIdsOrderByNumberOfSubscriptions(toSubscriptionCriteriaBuilder(query).build(), order);
        } catch (TechnicalException ex) {
            throw new TechnicalManagementException(
                String.format("An error occurs while trying to findReferenceIdsOrderByNumberOfSubscriptions for subscriptions: %s", query),
                ex
            );
        }
    }

    private String getName(Object map) {
        return map == null ? "" : ((Map) map).get("name").toString();
    }

    @Override
    public Metadata getMetadata(ExecutionContext executionContext, SubscriptionMetadataQuery query) {
        Metadata metadata = new Metadata();
        Collection<SubscriptionEntity> subscriptions = query.getSubscriptions();

        final Optional<Map<String, ApplicationListItem>> applicationsById = query
            .ifApplications()
            .map(withApplications -> {
                Set<String> appIds = subscriptions.stream().map(SubscriptionEntity::getApplication).collect(toSet());
                return applicationService
                    .findByIdsAndStatus(
                        new ExecutionContext(query.getOrganization(), query.getEnvironment()),
                        appIds,
                        ApplicationStatus.ACTIVE
                    )
                    .stream()
                    .collect(toMap(ApplicationListItem::getId, Function.identity()));
            });

        final Optional<Map<String, GenericApiEntity>> apisById = query
            .ifApis()
            .map(withApis -> {
                Set<String> apiIds = subscriptions
                    .stream()
                    .filter(sub -> SubscriptionReferenceType.API.name().equals(sub.getReferenceType()) && sub.getReferenceId() != null)
                    .map(SubscriptionEntity::getReferenceId)
                    .collect(toSet());
                return apiSearchService
                    .findGenericByEnvironmentAndIdIn(executionContext, apiIds)
                    .stream()
                    .collect(toMap(GenericApiEntity::getId, Function.identity()));
            });

        final Optional<Map<String, ApiProduct>> apiProductsById = query
            .ifApiProducts()
            .map(withApiProducts -> {
                Set<String> apiProductIds = subscriptions
                    .stream()
                    .filter(
                        sub -> SubscriptionReferenceType.API_PRODUCT.name().equals(sub.getReferenceType()) && sub.getReferenceId() != null
                    )
                    .map(SubscriptionEntity::getReferenceId)
                    .collect(toSet());
                if (apiProductIds.isEmpty()) {
                    return Collections.<String, ApiProduct>emptyMap();
                }
                try {
                    return apiProductsRepository.findByIds(apiProductIds).stream().collect(toMap(ApiProduct::getId, Function.identity()));
                } catch (TechnicalException ex) {
                    throw new TechnicalManagementException(
                        "An error occurs while trying to find API Products for subscription metadata",
                        ex
                    );
                }
            });
        final Optional<Map<String, String>> productIdToPrimaryOwnerDisplayName = apiProductsById.map(products ->
            getProductIdToPrimaryOwnerDisplayNameMap(executionContext, products.keySet())
        );

        final Optional<Map<String, GenericPlanEntity>> plansById = query
            .ifPlans()
            .map(withPlans -> {
                Set<String> planIds = subscriptions.stream().map(SubscriptionEntity::getPlan).collect(toSet());
                return planSearchService
                    .findByIdIn(executionContext, planIds)
                    .stream()
                    .collect(toMap(GenericPlanEntity::getId, Function.identity()));
            });

        final Optional<Map<String, UserEntity>> subscribersById = query
            .ifSubscribers()
            .map(withSubscribers -> {
                Set<String> subscriberIds = subscriptions.stream().map(SubscriptionEntity::getSubscribedBy).collect(toSet());
                return userService
                    .findByIds(executionContext, subscriberIds)
                    .stream()
                    .collect(toMap(UserEntity::getId, Function.identity()));
            });

        subscriptions.forEach(subscription -> {
            applicationsById.ifPresent(byId -> fillApplicationMetadata(byId, metadata, subscription));
            apisById.ifPresent(byId -> fillApiMetadata(executionContext, byId, metadata, subscription, query));
            apiProductsById.ifPresent(byId ->
                fillApiProductMetadata(byId, metadata, subscription, productIdToPrimaryOwnerDisplayName.orElse(Collections.emptyMap()))
            );
            plansById.ifPresent(byId -> fillPlanMetadata(byId, metadata, subscription));
            subscribersById.ifPresent(byId -> fillSubscribersMetadata(byId, metadata, subscription));
        });

        return metadata;
    }

    private Metadata fillApplicationMetadata(
        Map<String, ApplicationListItem> applications,
        Metadata metadata,
        SubscriptionEntity subscription
    ) {
        if (applications.containsKey(subscription.getApplication())) {
            ApplicationListItem application = applications.get(subscription.getApplication());
            metadata.put(application.getId(), "name", application.getName());
        }
        return metadata;
    }

    private Metadata fillPlanMetadata(Map<String, GenericPlanEntity> plans, Metadata metadata, SubscriptionEntity subscription) {
        if (plans.containsKey(subscription.getPlan())) {
            GenericPlanEntity plan = plans.get(subscription.getPlan());
            metadata.put(plan.getId(), "name", plan.getName());
            metadata.put(plan.getId(), "planMode", plan.getPlanMode().name());
            if (plan.getPlanSecurity() != null) {
                metadata.put(plan.getId(), "securityType", PlanSecurityType.valueOfLabel(plan.getPlanSecurity().getType()).name());
            }
        }
        return metadata;
    }

    private Metadata fillApiMetadata(
        ExecutionContext executionContext,
        Map<String, GenericApiEntity> apis,
        Metadata metadata,
        SubscriptionEntity subscription,
        SubscriptionMetadataQuery query
    ) {
        if (subscription.getReferenceId() != null && apis.containsKey(subscription.getReferenceId())) {
            GenericApiEntity api = apis.get(subscription.getReferenceId());
            metadata.put(api.getId(), "name", api.getName());
            metadata.put(api.getId(), "definitionVersion", api.getDefinitionVersion());
            metadata.put(api.getId(), "apiVersion", api.getApiVersion());
            metadata.put(api.getId(), "apiPrimaryOwner", api.getPrimaryOwner().getDisplayName());
            if (query.hasDetails()) {
                metadata.put(api.getId(), "state", api.getLifecycleState());
                metadata.put(api.getId(), "version", api.getApiVersion());

                List<ApiEntrypointEntity> apiEntrypoints = apiEntrypointService.getApiEntrypoints(executionContext, api);
                metadata.put(api.getId(), "entrypoints", apiEntrypoints);
            }
            query.getApiDelegate().forEach(delegate -> delegate.apply(metadata, api));
        }
        return metadata;
    }

    private Map<String, String> getProductIdToPrimaryOwnerDisplayNameMap(
        ExecutionContext executionContext,
        Collection<String> apiProductIds
    ) {
        if (apiProductIds == null || apiProductIds.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> productIdToOwnerUserId = apiProductIds
            .stream()
            .map(productId -> {
                String ownerUserId = getPrimaryOwnerUserIdOrNull(executionContext, productId);
                return ownerUserId != null ? Map.entry(productId, ownerUserId) : null;
            })
            .filter(Objects::nonNull)
            .collect(toMap(Map.Entry::getKey, Map.Entry::getValue));
        if (productIdToOwnerUserId.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<String, String> userIdToDisplayName = userService
            .findByIds(executionContext, productIdToOwnerUserId.values())
            .stream()
            .collect(toMap(UserEntity::getId, user -> Objects.requireNonNullElse(user.getDisplayName(), "")));
        return productIdToOwnerUserId
            .entrySet()
            .stream()
            .collect(toMap(Map.Entry::getKey, entry -> userIdToDisplayName.getOrDefault(entry.getValue(), "")));
    }

    private String getPrimaryOwnerUserIdOrNull(ExecutionContext executionContext, String productId) {
        try {
            return membershipService.getPrimaryOwnerUserId(
                executionContext.getOrganizationId(),
                MembershipReferenceType.API_PRODUCT,
                productId
            );
        } catch (Exception ex) {
            log.debug("Could not resolve primary owner for API Product {}", productId, ex);
            return null;
        }
    }

    private Metadata fillApiProductMetadata(
        Map<String, ApiProduct> apiProducts,
        Metadata metadata,
        SubscriptionEntity subscription,
        Map<String, String> primaryOwnerDisplayNameByProductId
    ) {
        if (
            SubscriptionReferenceType.API_PRODUCT.name().equals(subscription.getReferenceType()) &&
            subscription.getReferenceId() != null &&
            apiProducts.containsKey(subscription.getReferenceId())
        ) {
            ApiProduct apiProduct = apiProducts.get(subscription.getReferenceId());
            metadata.put(apiProduct.getId(), "name", apiProduct.getName());
            metadata.put(apiProduct.getId(), "apiVersion", apiProduct.getVersion() != null ? apiProduct.getVersion() : "");
            metadata.put(apiProduct.getId(), "apiPrimaryOwner", primaryOwnerDisplayNameByProductId.getOrDefault(apiProduct.getId(), ""));
        }
        return metadata;
    }

    private Metadata fillSubscribersMetadata(Map<String, UserEntity> users, Metadata metadata, SubscriptionEntity subscription) {
        if (users.containsKey(subscription.getSubscribedBy())) {
            UserEntity user = users.get(subscription.getSubscribedBy());
            metadata.put(user.getId(), "name", user.getDisplayName());
        }
        return metadata;
    }

    private SubscriptionEntity convert(Subscription subscription) {
        SubscriptionEntity entity = new SubscriptionEntity();

        entity.setId(subscription.getId());
        entity.setEnvironmentId(subscription.getEnvironmentId());
        entity.setReferenceId(subscription.getReferenceId());
        entity.setReferenceType(subscription.getReferenceType() != null ? subscription.getReferenceType().name() : null);
        entity.setApi(
            subscription.getReferenceType() != SubscriptionReferenceType.API_PRODUCT
                ? (subscription.getApi() != null ? subscription.getApi() : subscription.getReferenceId())
                : null
        );
        entity.setPlan(subscription.getPlan());
        entity.setProcessedAt(subscription.getProcessedAt());
        entity.setStatus(SubscriptionStatus.valueOf(subscription.getStatus().name()));
        if (subscription.getConsumerStatus() != null) {
            entity.setConsumerStatus(SubscriptionConsumerStatus.valueOf(subscription.getConsumerStatus().name()));
        }
        entity.setProcessedBy(subscription.getProcessedBy());
        entity.setRequest(subscription.getRequest());
        entity.setReason(subscription.getReason());
        entity.setApplication(subscription.getApplication());
        entity.setApplicationName(subscription.getApplicationName());
        entity.setStartingAt(subscription.getStartingAt());
        entity.setEndingAt(subscription.getEndingAt());
        entity.setCreatedAt(subscription.getCreatedAt());
        entity.setUpdatedAt(subscription.getUpdatedAt());
        entity.setSubscribedBy(subscription.getSubscribedBy());
        entity.setClosedAt(subscription.getClosedAt());
        entity.setClientId(subscription.getClientId());
        if (subscription.getClientCertificate() != null) {
            entity.setClientCertificate(new String(Base64.getDecoder().decode(subscription.getClientCertificate())));
        }
        entity.setPausedAt(subscription.getPausedAt());
        entity.setConsumerPausedAt(subscription.getConsumerPausedAt());
        entity.setDaysToExpirationOnLastNotification(subscription.getDaysToExpirationOnLastNotification());
        if (subscription.getConfiguration() != null) {
            try {
                var configuration = objectMapper.readValue(subscription.getConfiguration(), SubscriptionConfigurationEntity.class);
                entity.setConfiguration(configuration);
            } catch (IOException ioe) {
                log.error("Unexpected error while generating API definition", ioe);
            }
        }
        entity.setMetadata(subscription.getMetadata());
        entity.setFederatedMtlsCommonName(subscription.getFederatedMtlsCommonName());
        entity.setFailureCause(subscription.getFailureCause());
        entity.setOrigin(subscription.getOrigin());
        return entity;
    }

    private void createAudit(
        ExecutionContext executionContext,
        String referenceId,
        SubscriptionReferenceType referenceType,
        String applicationId,
        Audit.AuditEvent event,
        Date createdAt,
        Subscription oldValue,
        Subscription newValue
    ) {
        final boolean isApiProduct = SubscriptionReferenceType.API_PRODUCT == referenceType;

        AuditService.AuditLogData auditData = AuditService.AuditLogData.builder()
            .event(event)
            .createdAt(createdAt)
            .oldValue(oldValue)
            .newValue(newValue)
            .properties(Collections.singletonMap(APPLICATION, applicationId))
            .build();

        if (isApiProduct) {
            auditService.createApiProductAuditLog(executionContext, auditData, referenceId);
        } else {
            auditService.createApiAuditLog(executionContext, auditData, referenceId);
        }
        auditService.createApplicationAuditLog(
            executionContext,
            AuditService.AuditLogData.builder()
                .properties(Collections.singletonMap(isApiProduct ? API_PRODUCT : API, referenceId))
                .event(event)
                .createdAt(createdAt)
                .oldValue(oldValue)
                .newValue(newValue)
                .build(),
            applicationId
        );
    }

    private long countApiKeySubscriptions(ExecutionContext executionContext, ApplicationEntity application) {
        SubscriptionQuery subscriptionQuery = new SubscriptionQuery();
        subscriptionQuery.setApplication(application.getId());
        subscriptionQuery.setStatuses(Set.of(SubscriptionStatus.ACCEPTED, SubscriptionStatus.PAUSED, SubscriptionStatus.PENDING));
        return search(executionContext, subscriptionQuery)
            .stream()
            .filter(subscription -> {
                GenericPlanEntity genericPlanEntity = planSearchService.findById(executionContext, subscription.getPlan());
                if (genericPlanEntity.getPlanMode() != PlanMode.STANDARD) {
                    return false;
                }
                PlanSecurityType planSecurityType = PlanSecurityType.valueOfLabel(genericPlanEntity.getPlanSecurity().getType());
                return planSecurityType == PlanSecurityType.API_KEY;
            })
            .count();
    }

    private Stream<ApiKeyEntity> streamActiveApiKeys(ExecutionContext executionContext, String subscriptionId) {
        return apiKeyService
            .findBySubscription(executionContext, subscriptionId)
            .stream()
            .filter(apiKey -> !apiKey.isRevoked() && !apiKey.isExpired());
    }
}
