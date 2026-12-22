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
package io.gravitee.rest.api.service.notifiers.impl;

import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_API;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_API_PRODUCT;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_APPLICATION;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_OWNER;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_PLAN;
import static io.gravitee.rest.api.service.notification.NotificationParamsBuilder.PARAM_SUBSCRIPTION;

import io.gravitee.apim.core.notification.model.ApiNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.apim.core.notification.model.PlanNotificationTemplateData;
import io.gravitee.apim.core.notification.model.PrimaryOwnerNotificationTemplateData;
import io.gravitee.apim.core.notification.model.SubscriptionNotificationTemplateData;
import io.gravitee.common.http.HttpMethod;
import io.gravitee.repository.management.model.GenericNotificationConfig;
import io.gravitee.rest.api.model.ApplicationEntity;
import io.gravitee.rest.api.model.BasePlanEntity;
import io.gravitee.rest.api.model.PlanEntity;
import io.gravitee.rest.api.model.PrimaryOwnerEntity;
import io.gravitee.rest.api.model.SubscriptionEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiEntity;
import io.gravitee.rest.api.model.v4.api.GenericApiModel;
import io.gravitee.rest.api.service.exceptions.AbstractManagementException;
import io.gravitee.rest.api.service.notification.ApiProductTemplateModel;
import io.gravitee.rest.api.service.notification.Hook;
import io.gravitee.rest.api.service.notifiers.WebNotifierService;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierPolicy;
import io.gravitee.rest.api.service.notifiers.WebhookNotifierService;
import io.gravitee.rest.api.service.sanitizer.UrlSanitizerUtils;
import io.gravitee.rest.api.service.spring.ImportConfiguration;
import io.vertx.core.json.JsonObject;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import lombok.CustomLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * @author Nicolas GERAUD (nicolas.geraud at graviteesource.com)
 * @author GraviteeSource Team
 */
@CustomLog
@Component
public class WebhookNotifierServiceImpl implements WebhookNotifierService {

    @Autowired
    WebNotifierService webNotifierService;

    @Autowired
    WebhookNotifierPolicy webhookNotifierPolicy;

    @Autowired
    ImportConfiguration importConfiguration;

    @Override
    public void trigger(
        String organizationId,
        final Hook hook,
        GenericNotificationConfig genericNotificationConfig,
        final Map<String, Object> params
    ) {
        if (!webhookNotifierPolicy.isAllowed(genericNotificationConfig.getConfig())) {
            log.warn(
                "Webhook notification {} not sent: webhook notifiers are disabled or its URL is not in notifiers.webhook.whitelist",
                genericNotificationConfig.getId()
            );
            return;
        }
        try {
            UrlSanitizerUtils.checkAllowed(
                genericNotificationConfig.getConfig(),
                webhookNotifierPolicy.getWhitelist(),
                importConfiguration.isAllowImportFromPrivate()
            );
        } catch (AbstractManagementException e) {
            log.warn("Webhook notification {} not sent: destination is not allowed", genericNotificationConfig.getId());
            return;
        }

        //body
        String body = toJson(hook, params);

        //headers
        Map<String, String> headers = new HashMap();
        headers.put("X-Gravitee-Event", hook.name());
        headers.put("X-Gravitee-Event-Scope", hook.getScope().name());

        webNotifierService.request(
            organizationId,
            HttpMethod.POST,
            genericNotificationConfig.getConfig(),
            headers,
            body,
            genericNotificationConfig.isUseSystemProxy()
        );
    }

    private String toJson(final Hook hook, final Map<String, Object> params) {
        JsonObject content = new JsonObject();
        //hook
        content.put("event", hook.name());
        content.put("scope", hook.getScope().name());

        // Generalized method to populate JSON objects
        addJsonObject(params, PARAM_API, content, "api", GenericApiModel.class, GenericApiEntity.class, ApiNotificationTemplateData.class);
        addJsonObject(params, PARAM_API_PRODUCT, content, "apiProduct", ApiProductTemplateModel.class);

        addJsonObject(
            params,
            PARAM_APPLICATION,
            content,
            "application",
            ApplicationEntity.class,
            ApplicationNotificationTemplateData.class
        );

        addJsonObject(params, PARAM_OWNER, content, "owner", PrimaryOwnerEntity.class, PrimaryOwnerNotificationTemplateData.class);

        addJsonObject(
            params,
            PARAM_PLAN,
            content,
            "plan",
            PlanEntity.class,
            io.gravitee.rest.api.model.v4.plan.PlanEntity.class,
            PlanNotificationTemplateData.class,
            BasePlanEntity.class
        );

        addJsonObject(
            params,
            PARAM_SUBSCRIPTION,
            content,
            "subscription",
            SubscriptionEntity.class,
            SubscriptionNotificationTemplateData.class
        );

        addJsonObject(params, PARAM_CLIENT_CERTIFICATE, content, "clientCertificate", ClientCertificateNotificationData.class);

        return content.encode();
    }

    private void addJsonObject(Map<String, Object> params, String paramKey, JsonObject content, String jsonKey, Class<?>... dataTypes) {
        if (params.containsKey(paramKey)) {
            Object object = params.get(paramKey);
            JsonObject jsonObject = new JsonObject();

            for (Class<?> dataType : dataTypes) {
                if (dataType.isInstance(object)) {
                    populateJson(jsonObject, object, dataType);
                    content.put(jsonKey, jsonObject);
                    return;
                }
            }
            throw new IllegalArgumentException("Unsupported type for " + jsonKey + ": " + object.getClass().getName());
        }
    }

    private void populateJson(JsonObject jsonObject, Object object, Class<?> dataType) {
        if (dataType == GenericApiModel.class) {
            GenericApiModel model = (GenericApiModel) object;
            jsonObject.put("id", model.getId());
            jsonObject.put("name", model.getName());
            jsonObject.put("version", model.getApiVersion());
        } else if (dataType == GenericApiEntity.class) {
            GenericApiEntity entity = (GenericApiEntity) object;
            jsonObject.put("id", entity.getId());
            jsonObject.put("name", entity.getName());
            jsonObject.put("version", entity.getApiVersion());
        } else if (dataType == ApiNotificationTemplateData.class) {
            ApiNotificationTemplateData data = (ApiNotificationTemplateData) object;
            jsonObject.put("id", data.getId());
            jsonObject.put("name", data.getName());
            jsonObject.put("version", data.getVersion());
        } else if (dataType == ApplicationEntity.class) {
            ApplicationEntity application = (ApplicationEntity) object;
            jsonObject.put("id", application.getId());
            jsonObject.put("name", application.getName());
        } else if (dataType == ApplicationNotificationTemplateData.class) {
            ApplicationNotificationTemplateData notificationData = (ApplicationNotificationTemplateData) object;
            jsonObject.put("id", notificationData.getId());
            jsonObject.put("name", notificationData.getName());
        } else if (dataType == PrimaryOwnerEntity.class) {
            PrimaryOwnerEntity owner = (PrimaryOwnerEntity) object;
            jsonObject.put("id", owner.getId());
            jsonObject.put("username", owner.getDisplayName());
        } else if (dataType == PrimaryOwnerNotificationTemplateData.class) {
            PrimaryOwnerNotificationTemplateData notificationData = (PrimaryOwnerNotificationTemplateData) object;
            jsonObject.put("id", notificationData.getId());
            jsonObject.put("username", notificationData.getDisplayName());
        } else if (dataType == PlanEntity.class) {
            PlanEntity plan = (PlanEntity) object;
            jsonObject.put("id", plan.getId());
            jsonObject.put("name", plan.getName());
            jsonObject.put("security", plan.getSecurity());
        } else if (dataType == io.gravitee.rest.api.model.v4.plan.PlanEntity.class) {
            io.gravitee.rest.api.model.v4.plan.PlanEntity plan = (io.gravitee.rest.api.model.v4.plan.PlanEntity) object;
            jsonObject.put("id", plan.getId());
            jsonObject.put("name", plan.getName());
            jsonObject.put("security", plan.getSecurity());
        } else if (dataType == BasePlanEntity.class) {
            BasePlanEntity plan = (BasePlanEntity) object;
            jsonObject.put("id", plan.getId());
            jsonObject.put("name", plan.getName());
            jsonObject.put("security", plan.getSecurity());
        } else if (dataType == PlanNotificationTemplateData.class) {
            PlanNotificationTemplateData notificationData = (PlanNotificationTemplateData) object;
            jsonObject.put("id", notificationData.getId());
            jsonObject.put("name", notificationData.getName());
            jsonObject.put("security", notificationData.getSecurity());
        } else if (dataType == SubscriptionEntity.class) {
            SubscriptionEntity subscription = (SubscriptionEntity) object;
            jsonObject.put("id", subscription.getId());
            jsonObject.put("status", subscription.getStatus());
        } else if (dataType == SubscriptionNotificationTemplateData.class) {
            SubscriptionNotificationTemplateData notificationData = (SubscriptionNotificationTemplateData) object;
            jsonObject.put("id", notificationData.getId());
            jsonObject.put("status", notificationData.getStatus());
        } else if (dataType == ApiProductTemplateModel.class) {
            ApiProductTemplateModel apiProduct = (ApiProductTemplateModel) object;
            jsonObject.put("id", apiProduct.getId());
            jsonObject.put("name", apiProduct.getName());
            jsonObject.put("version", apiProduct.getVersion());
        } else if (dataType == ClientCertificateNotificationData.class) {
            ClientCertificateNotificationData certificate = (ClientCertificateNotificationData) object;
            jsonObject.put("id", certificate.getId());
            jsonObject.put("name", certificate.getName());
            if (certificate.getPem() != null) {
                jsonObject.put("pem", certificate.getPem());
            }
            if (certificate.getExpiresAt() != null) {
                jsonObject.put("expiresAt", formatDate(certificate.getExpiresAt()));
            }
        }
    }

    private static String formatDate(Date date) {
        return DateTimeFormatter.ISO_LOCAL_DATE.format(date.toInstant().atZone(ZoneOffset.UTC));
    }
}
