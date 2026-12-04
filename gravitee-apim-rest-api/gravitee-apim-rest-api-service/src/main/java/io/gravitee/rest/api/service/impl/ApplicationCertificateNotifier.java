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

import io.gravitee.apim.core.notification.model.ApplicationNotificationTemplateData;
import io.gravitee.apim.core.notification.model.ClientCertificateNotificationData;
import io.gravitee.rest.api.service.NotifierService;
import io.gravitee.rest.api.service.common.ExecutionContext;
import io.gravitee.rest.api.service.notification.ApplicationHook;
import io.gravitee.rest.api.service.notification.NotificationParamsBuilder;
import java.util.HashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ApplicationCertificateNotifier {

    private final NotifierService notifierService;

    public void trigger(
        ExecutionContext executionContext,
        ApplicationHook hook,
        String applicationId,
        ApplicationNotificationTemplateData application,
        ClientCertificateNotificationData clientCertificate
    ) {
        Map<String, Object> params = new HashMap<>();
        if (application != null) {
            params.put(NotificationParamsBuilder.PARAM_APPLICATION, application);
        }
        if (clientCertificate != null) {
            params.put(NotificationParamsBuilder.PARAM_CLIENT_CERTIFICATE, clientCertificate);
        }
        notifierService.trigger(executionContext, hook, applicationId, params);
    }
}
