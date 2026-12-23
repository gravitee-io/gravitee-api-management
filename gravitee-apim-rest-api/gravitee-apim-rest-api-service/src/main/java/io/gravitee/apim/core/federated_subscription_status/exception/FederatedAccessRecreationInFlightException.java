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
package io.gravitee.apim.core.federated_subscription_status.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;

/** Another recreation of the same access was sent, and the agent has not answered yet: this one sends nothing. */
public class FederatedAccessRecreationInFlightException extends ValidationDomainException {

    public static final String MESSAGE = "The access is already being recreated: retry once the agent has answered";

    public FederatedAccessRecreationInFlightException(String subscriptionId) {
        super(MESSAGE, Map.of("subscription", subscriptionId));
    }
}
