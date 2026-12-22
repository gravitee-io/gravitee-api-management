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
package io.gravitee.rest.api.service.exceptions;

import static java.util.Collections.singletonMap;

import io.gravitee.common.http.HttpStatusCode;
import java.util.Map;

/**
 * @author GraviteeSource Team
 */
public class SubscriptionNotRestorableException extends AbstractManagementException {

    private final String subscription;
    private final String reason;

    public SubscriptionNotRestorableException(String subscription) {
        this(
            subscription,
            "is a federated mTLS subscription and cannot be restored: subscribe to the plan again to check the application certificates."
        );
    }

    private SubscriptionNotRestorableException(String subscription, String reason) {
        this.subscription = subscription;
        this.reason = reason;
    }

    public static SubscriptionNotRestorableException accessLeftInProvider(String subscription) {
        return new SubscriptionNotRestorableException(
            subscription,
            "cannot be restored while its access may still be live in the provider: release the access and wait for its deletion."
        );
    }

    @Override
    public String getMessage() {
        return "Subscription [" + subscription + "] " + reason;
    }

    @Override
    public int getHttpStatusCode() {
        return HttpStatusCode.BAD_REQUEST_400;
    }

    @Override
    public String getTechnicalCode() {
        return "subscription.notRestorable";
    }

    @Override
    public Map<String, String> getParameters() {
        return singletonMap("subscription", subscription);
    }
}
