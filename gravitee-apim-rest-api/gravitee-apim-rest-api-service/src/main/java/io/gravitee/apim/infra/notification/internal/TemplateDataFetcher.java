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
package io.gravitee.apim.infra.notification.internal;

import static io.gravitee.rest.api.service.notification.ApiHook.SUBSCRIPTION_ACCEPTED;
import static io.gravitee.rest.api.service.notification.ApiHook.SUBSCRIPTION_NEW;
import static io.gravitee.rest.api.service.notification.ApiHook.SUBSCRIPTION_REJECTED;

import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService;
import io.gravitee.apim.core.api.domain_service.ApiMetadataDecoderDomainService.ApiMetadataDecodeContext;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateCrudService;
import io.gravitee.apim.core.application_certificate.crud_service.ClientCertificateRequestCrudService;
import io.gravitee.apim.core.application_certificate.model.ClientCertificate;
import io.gravitee.apim.core.documentation.model.PrimaryOwnerApiTemplateData;
import io.gravitee.apim.core.membership.domain_service.ApiPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApiProductPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.domain_service.ApplicationPrimaryOwnerDomainService;
import io.gravitee.apim.core.membership.exception.ApiPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.membership.exception.ApiProductPrimaryOwnerNotFoundException;
import io.gravitee.apim.core.notification.model.ApiNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.apim.core.notification.model.IntegrationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.PlanNotificationTemplateData;
import io.gravitee.apim.core.notification.model.PrimaryOwnerNotificationTemplateData;
import io.gravitee.apim.core.notification.model.SubscriptionNotificationTemplateData;
import io.gravitee.apim.core.notification.model.hook.HookContext;
import io.gravitee.apim.core.notification.model.hook.HookContextEntry;
import io.gravitee.apim.core.user.crud_service.UserCrudService;
import io.gravitee.apim.core.user.model.BaseUserEntity;
import io.gravitee.apim.infra.adapter.UserAdapter;
import io.gravitee.repository.exceptions.TechnicalException;
import io.gravitee.repository.management.api.ApiProductsRepository;
import io.gravitee.repository.management.api.ApiRepository;
import io.gravitee.repository.management.api.ApplicationRepository;
import io.gravitee.repository.management.api.IntegrationRepository;
import io.gravitee.repository.management.api.PlanRepository;
import io.gravitee.repository.management.api.SubscriptionRepository;
import io.gravitee.repository.management.model.ApiProduct;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.UserEntity;
import io.gravitee.rest.api.service.exceptions.ClientCertificateNotFoundException;
import io.gravitee.rest.api.service.exceptions.TechnicalManagementException;
import io.gravitee.rest.api.service.notification.ApiProductTemplateModel;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.CustomLog;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

@Service
@CustomLog
public class TemplateDataFetcher {

    private final ApiRepository apiRepository;
    private final ApiProductsRepository apiProductsRepository;
    private final ApplicationRepository applicationRepository;
    private final PlanRepository planRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final IntegrationRepository integrationRepository;
    private final ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService;
    private final ApiProductPrimaryOwnerDomainService apiProductPrimaryOwnerDomainService;
    private final ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService;
    private final ApiMetadataDecoderDomainService apiMetadataDecoderDomainService;
    private final UserCrudService userCrudService;
    private final ClientCertificateCrudService clientCertificateCrudService;
    private final ClientCertificateRequestCrudService clientCertificateRequestCrudService;

    public TemplateDataFetcher(
        @Lazy ApiRepository apiRepository,
        @Lazy ApiProductsRepository apiProductsRepository,
        @Lazy ApplicationRepository applicationRepository,
        @Lazy PlanRepository planRepository,
        @Lazy SubscriptionRepository subscriptionRepository,
        @Lazy IntegrationRepository integrationRepository,
        ApiPrimaryOwnerDomainService apiPrimaryOwnerDomainService,
        ApiProductPrimaryOwnerDomainService apiProductPrimaryOwnerDomainService,
        ApplicationPrimaryOwnerDomainService applicationPrimaryOwnerDomainService,
        ApiMetadataDecoderDomainService apiMetadataDecoderDomainService,
        UserCrudService userCrudService,
        ClientCertificateCrudService clientCertificateCrudService,
        ClientCertificateRequestCrudService clientCertificateRequestCrudService
    ) {
        this.apiRepository = apiRepository;
        this.apiProductsRepository = apiProductsRepository;
        this.applicationRepository = applicationRepository;
        this.planRepository = planRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.integrationRepository = integrationRepository;
        this.apiPrimaryOwnerDomainService = apiPrimaryOwnerDomainService;
        this.apiProductPrimaryOwnerDomainService = apiProductPrimaryOwnerDomainService;
        this.applicationPrimaryOwnerDomainService = applicationPrimaryOwnerDomainService;
        this.apiMetadataDecoderDomainService = apiMetadataDecoderDomainService;
        this.userCrudService = userCrudService;
        this.clientCertificateCrudService = clientCertificateCrudService;
        this.clientCertificateRequestCrudService = clientCertificateRequestCrudService;
    }

    public Map<String, Object> fetchData(String organizationId, HookContext hookContext) {
        return hookContext
            .getProperties()
            .entrySet()
            .stream()
            .map(entry -> toDataEntry(organizationId, hookContext.getHook().name(), entry))
            .filter(Optional::isPresent)
            .map(Optional::get)
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private Optional<Map.Entry<String, Object>> toDataEntry(
        String organizationId,
        String hookName,
        Map.Entry<HookContextEntry, String> entry
    ) {
        return switch (entry.getKey()) {
            case API_ID -> buildApiNotificationTemplateData(organizationId, entry.getValue()).map(templateData ->
                Map.entry("api", (Object) templateData)
            );
            case API_PRODUCT_ID -> buildApiProductNotificationTemplateData(organizationId, entry.getValue()).map(templateData ->
                Map.entry("apiProduct", (Object) templateData)
            );
            case APPLICATION_ID -> buildApplicationNotificationTemplateData(organizationId, entry.getValue()).map(templateData ->
                Map.entry("application", (Object) templateData)
            );
            case PLAN_ID -> buildPlanNotificationTemplateData(entry.getValue()).map(templateData ->
                Map.entry("plan", (Object) templateData)
            );
            case SUBSCRIPTION_ID -> buildSubscriptionNotificationTemplateData(entry.getValue()).map(templateData ->
                Map.entry("subscription", (Object) templateData)
            );
            case INTEGRATION_ID -> buildIntegrationNotificationTemplateData(entry.getValue()).map(templateData ->
                Map.entry("integration", (Object) templateData)
            );
            case API_KEY -> Optional.of(Map.entry("apiKey", (Object) entry.getValue()));
            case OWNER -> buildOwnerNotificationTemplateData(hookName, entry.getValue()).map(templateData ->
                Map.entry("owner", (Object) templateData)
            );
            case USER_ID -> buildUserNotificationTemplateData(entry.getValue());
            case CLIENT_CERTIFICATE_REQUEST_ID -> buildCsrNotificationData(entry.getValue()).map(templateData ->
                Map.entry("clientCertificate", (Object) templateData)
            );
            case CLIENT_CERTIFICATE_ID -> buildCertificateNotificationData(hookName, entry.getValue()).map(templateData ->
                Map.entry("clientCertificate", (Object) templateData)
            );
            case INTEGRATION_ERROR -> Optional.of(Map.entry("integrationError", (Object) entry.getValue()));
            case PROVIDER_ACCESS_STATUS -> Optional.of(Map.entry("providerAccessStatus", (Object) entry.getValue()));
            case PROVIDER_ACCESS_MESSAGE -> Optional.of(Map.entry("providerAccessMessage", (Object) entry.getValue()));
            case PROVIDER_REGISTRATION_ID -> Optional.of(Map.entry("registrationId", (Object) entry.getValue()));
            case PROVIDER_ACCESS_REQUEST_ID -> Optional.of(Map.entry("accessRequestId", (Object) entry.getValue()));
            case CERTIFICATE_ONLY_HOLD_REASON -> Optional.of(Map.entry("certificateOnlyHoldReason", (Object) entry.getValue()));
            case CERTIFICATE_ONLY_HOLD_ISSUES -> Optional.of(Map.entry("certificateOnlyHoldIssues", (Object) entry.getValue()));
        };
    }

    private Optional<ApiProductTemplateModel> buildApiProductNotificationTemplateData(String organizationId, String apiProductId) {
        try {
            return apiProductsRepository
                .findById(apiProductId)
                .map(apiProduct -> {
                    ApiProductTemplateModel model = toApiProductTemplateModel(apiProduct);
                    try {
                        var primaryOwner = apiProductPrimaryOwnerDomainService.getApiProductPrimaryOwner(organizationId, apiProductId);
                        model.setPrimaryOwner(
                            new PrimaryOwnerEntity(
                                primaryOwner.id(),
                                primaryOwner.email(),
                                primaryOwner.displayName(),
                                primaryOwner.type() != null ? primaryOwner.type().name() : null
                            )
                        );
                    } catch (ApiProductPrimaryOwnerNotFoundException e) {
                        log.debug("No primary owner found for API Product {}", apiProductId);
                    }
                    return model;
                });
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }

    private ApiProductTemplateModel toApiProductTemplateModel(ApiProduct apiProduct) {
        return ApiProductTemplateModel.builder()
            .id(apiProduct.getId())
            .name(apiProduct.getName())
            .version(apiProduct.getVersion() != null ? apiProduct.getVersion() : "")
            .build();
    }

    private Optional<ClientCertificateNotificationData> buildCsrNotificationData(String requestId) {
        return clientCertificateRequestCrudService
            .findById(requestId)
            .filter(request -> request.getCsr() != null)
            .map(request -> ClientCertificateNotificationData.builder().id(request.getId()).pem(request.getCsr().pem()).build());
    }

    private Optional<ClientCertificateNotificationData> buildCertificateNotificationData(String hookName, String certificateId) {
        try {
            ClientCertificate certificate = clientCertificateCrudService.findById(certificateId);
            var data = ClientCertificateNotificationData.builder()
                .id(certificate.id())
                .name(certificate.name())
                .expiresAt(expiryDate(certificate));
            if (!ApplicationHook.CERTIFICATE_EXPIRY.name().equals(hookName)) {
                data.pem(certificate.certificate());
            }
            return Optional.of(data.build());
        } catch (ClientCertificateNotFoundException notFound) {
            return Optional.empty();
        }
    }

    private static Date expiryDate(ClientCertificate certificate) {
        Date expiration = certificate.certificateExpiration();
        Date endsAt = certificate.endsAt();
        if (expiration == null) {
            return endsAt;
        }
        if (endsAt == null || !endsAt.before(expiration)) {
            return expiration;
        }
        return endsAt;
    }

    private Optional<Map.Entry<String, Object>> buildUserNotificationTemplateData(String userId) {
        if (userId == null || userId.isEmpty()) {
            return Optional.empty();
        }
        return userCrudService
            .findBaseUserById(userId)
            .map(UserAdapter.INSTANCE::toUserEntity)
            .map(UserAdapter.INSTANCE::toUserNotificationTemplateData)
            .map(user -> Map.entry("user", user));
    }

    private Optional<PrimaryOwnerNotificationTemplateData> buildOwnerNotificationTemplateData(String hook, String userId) {
        if (List.of(SUBSCRIPTION_NEW.name(), SUBSCRIPTION_ACCEPTED.name(), SUBSCRIPTION_REJECTED.name()).contains(hook)) {
            try {
                var user = userCrudService.getBaseUser(userId);
                return Optional.of(
                    PrimaryOwnerNotificationTemplateData.builder()
                        .id(user.getId())
                        .displayName(user.displayName())
                        .email(user.getEmail())
                        .build()
                );
            } catch (ApiPrimaryOwnerNotFoundException e) {
                throw new TechnicalManagementException(e);
            }
        }
        return Optional.empty();
    }

    private Optional<ApiNotificationTemplateData> buildApiNotificationTemplateData(String organizationId, String apiId) {
        try {
            return apiRepository
                .findById(apiId)
                .map(api -> {
                    var apiPrimaryOwner = apiPrimaryOwnerDomainService.getApiPrimaryOwner(organizationId, apiId);
                    var metadata = apiMetadataDecoderDomainService.decodeMetadata(
                        api.getEnvironmentId(),
                        apiId,
                        ApiMetadataDecodeContext.builder()
                            .name(api.getName())
                            .description(api.getDescription())
                            .createdAt(api.getCreatedAt())
                            .updatedAt(api.getUpdatedAt())
                            .primaryOwner(
                                new PrimaryOwnerApiTemplateData(
                                    apiPrimaryOwner.id(),
                                    apiPrimaryOwner.displayName(),
                                    apiPrimaryOwner.email(),
                                    apiPrimaryOwner.type().name()
                                )
                            )
                            .build()
                    );

                    return ApiNotificationTemplateData.builder()
                        .id(api.getId())
                        .name(api.getName())
                        .apiVersion(api.getVersion())
                        .description(api.getDescription())
                        .definitionVersion(api.getDefinitionVersion())
                        .createdAt(api.getCreatedAt())
                        .updatedAt(api.getUpdatedAt())
                        .deployedAt(api.getDeployedAt())
                        .primaryOwner(PrimaryOwnerNotificationTemplateData.from(apiPrimaryOwner))
                        .metadata(metadata)
                        .build();
                });
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }

    private Optional<ApplicationNotificationTemplateData> buildApplicationNotificationTemplateData(
        String organizationId,
        String applicationId
    ) {
        try {
            return applicationRepository
                .findById(applicationId)
                .map(application -> {
                    var primaryOwner = applicationPrimaryOwnerDomainService.getApplicationPrimaryOwner(organizationId, applicationId);
                    return ApplicationNotificationTemplateData.builder()
                        .id(application.getId())
                        .name(application.getName())
                        .type(application.getType().name())
                        .description(application.getDescription())
                        .status(application.getStatus().name())
                        .primaryOwner(PrimaryOwnerNotificationTemplateData.from(primaryOwner))
                        .createdAt(application.getCreatedAt())
                        .updatedAt(application.getUpdatedAt())
                        .apiKeyMode(application.getApiKeyMode().name())
                        .build();
                });
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }

    private Optional<PlanNotificationTemplateData> buildPlanNotificationTemplateData(String planId) {
        try {
            return planRepository
                .findById(planId)
                .map(plan ->
                    PlanNotificationTemplateData.builder()
                        .id(plan.getId())
                        .name(plan.getName())
                        .description(plan.getDescription())
                        .order(plan.getOrder())
                        .createdAt(plan.getCreatedAt())
                        .updatedAt(plan.getUpdatedAt())
                        .publishedAt(plan.getPublishedAt())
                        .closedAt(plan.getClosedAt())
                        .commentMessage(plan.getCommentMessage())
                        .security(plan.getSecurity() != null ? plan.getSecurity().name() : null)
                        .validation(plan.getValidation().name())
                        .build()
                );
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }

    private Optional<SubscriptionNotificationTemplateData> buildSubscriptionNotificationTemplateData(String subscriptionId) {
        try {
            return subscriptionRepository
                .findById(subscriptionId)
                .map(subscription ->
                    SubscriptionNotificationTemplateData.builder()
                        .id(subscription.getId())
                        .reason(subscription.getReason())
                        .request(subscription.getRequest())
                        .status(subscription.getStatus().name())
                        .build()
                );
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }

    private Optional<IntegrationNotificationTemplateData> buildIntegrationNotificationTemplateData(String integrationId) {
        try {
            return integrationRepository
                .findByIntegrationId(integrationId)
                .map(subscription ->
                    IntegrationNotificationTemplateData.builder()
                        .id(subscription.getId())
                        .name(subscription.getName())
                        .provider(subscription.getProvider())
                        .build()
                );
        } catch (TechnicalException e) {
            throw new TechnicalManagementException(e);
        }
    }
}
