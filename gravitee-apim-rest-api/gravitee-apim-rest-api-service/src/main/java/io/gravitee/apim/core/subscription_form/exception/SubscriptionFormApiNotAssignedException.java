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
package io.gravitee.apim.core.subscription_form.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

/**
 * Thrown when the options of a subscription form are asked for an API the form is not dedicated to.
 *
 * @author Gravitee.io Team
 */
public class SubscriptionFormApiNotAssignedException extends ValidationDomainException {

    public SubscriptionFormApiNotAssignedException(String apiId, String subscriptionFormId) {
        super(
            "API '" + apiId + "' is not assigned to the subscription form '" + subscriptionFormId + "'.",
            Map.of("apiId", apiId, "subscriptionFormId", subscriptionFormId)
        );
    }
}
