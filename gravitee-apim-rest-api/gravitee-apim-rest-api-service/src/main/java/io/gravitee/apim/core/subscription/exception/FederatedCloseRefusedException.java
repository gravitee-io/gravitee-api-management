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
package io.gravitee.apim.core.subscription.exception;

import io.gravitee.apim.core.exception.ValidationDomainException;
import java.util.Map;
import lombok.Getter;

/**
 * The provider did not confirm that it removed the access of a federated subscription: the subscription is not closed.
 * The message carries the provider's reason; {@link #MESSAGE} alone is the part that names no provider detail.
 */
public class FederatedCloseRefusedException extends ValidationDomainException {

    public static final String MESSAGE = "The provider could not remove the access: the subscription is still active";

    /** Tells the callers that closing in Gravitee only is the way out, apart from the other refusals. */
    public static final String TECHNICAL_CODE = "subscription.closeRefusedByProvider";

    /** The provider's reason, null for a refusal of a close of several subscriptions. */
    @Getter
    private final String reason;

    public FederatedCloseRefusedException(String subscriptionId, String reason) {
        super(MESSAGE + ". Reason: " + reason, Map.of("subscriptionId", subscriptionId), TECHNICAL_CODE);
        this.reason = reason;
    }

    /** A refusal of a close of several subscriptions: the message says which ones are not closed. */
    public FederatedCloseRefusedException(String message, Map<String, String> parameters) {
        super(message, parameters, TECHNICAL_CODE);
        this.reason = null;
    }
}
