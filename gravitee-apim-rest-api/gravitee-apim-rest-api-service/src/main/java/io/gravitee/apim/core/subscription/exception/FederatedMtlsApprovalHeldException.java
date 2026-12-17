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

/** A federated mTLS approval that waits in Gravitee: nothing is sent, and it is decided again at each status sync. */
@Getter
public class FederatedMtlsApprovalHeldException extends ValidationDomainException {

    public static final String RETRIED = ", retried automatically at each status sync";

    private final String reason;

    /** @param prefix what is held, followed by the reason in the message */
    public FederatedMtlsApprovalHeldException(String prefix, String reason, String subscriptionId) {
        super(prefix + reason + RETRIED, Map.of("subscriptionId", subscriptionId));
        this.reason = reason;
    }
}
